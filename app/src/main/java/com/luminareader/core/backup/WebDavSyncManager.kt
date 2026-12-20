package com.luminareader.core.backup

import android.util.Base64
import com.luminareader.BuildConfig
import com.luminareader.core.datastore.ReaderPreferencesRepository
import com.luminareader.core.datastore.WebDavConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URL
import java.net.URLEncoder
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

/**
 * 零外部依赖 WebDAV 云同步引擎（兼容坚果云 / Alist / Nextcloud / OwnCloud）：
 * - 基于 HttpURLConnection + Basic Auth，直接复用 [LibraryBackupManager] 的 Schema v2 幂等备份格式
 * - 针对 Android 原生 HttpURLConnection 不支持 MKCOL 的限制，使用零依赖 Socket/SSLSocket 发送标准 HTTP/1.1 MKCOL 建目录
 * - 支持连接测试、一键上传云端备份、一键拉取无损合并恢复
 */
class WebDavSyncManager(
    private val backupManager: LibraryBackupManager,
    private val preferencesRepository: ReaderPreferencesRepository,
) {
    private val autoSyncScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    @Volatile
    private var lastAutoUploadTriggerMs: Long = 0L

    /** 退出阅读器时后台静默上传（20 秒节流防重复，零阻塞主线程） */
    fun triggerAutoUploadOnReaderExit() {
        val now = System.currentTimeMillis()
        if (now - lastAutoUploadTriggerMs < 20_000L) return
        lastAutoUploadTriggerMs = now
        autoSyncScope.launch {
            val cfg = runCatching { preferencesRepository.webDavConfigFlow.first() }.getOrNull() ?: return@launch
            if (!cfg.isConfigured || !cfg.autoSyncOnExitReader) return@launch
            uploadBackup(cfg)
        }
    }

    /** 应用启动时自动拉取云端最新进度与批注（无损幂等合并） */
    suspend fun autoDownloadOnAppStartIfEnabled(): BackupRestoreSummary? {
        val cfg = runCatching { preferencesRepository.webDavConfigFlow.first() }.getOrNull() ?: return null
        if (!cfg.isConfigured || !cfg.autoSyncOnAppStart) return null
        return downloadAndRestore(cfg).getOrNull()
    }
    private fun authHeader(config: WebDavConfig): String {
        val token = Base64.encodeToString(
            "${config.username.trim()}:${config.password}".toByteArray(Charsets.UTF_8),
            Base64.NO_WRAP,
        )
        return "Basic $token"
    }

    private fun normalizedBaseUrl(config: WebDavConfig): String {
        val raw = config.serverUrl.trim().trimEnd('/')
        require(raw.startsWith("http://") || raw.startsWith("https://")) { "服务器地址需以 http:// 或 https:// 开头" }
        return raw
    }

    internal fun encodedFolderSegments(config: WebDavConfig): List<String> {
        val raw = config.remoteFolder.trim().trim('/').ifBlank { "LuminaReader" }
        return raw.split('/')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .map { seg -> URLEncoder.encode(seg, "UTF-8").replace("+", "%20") }
            .ifEmpty { listOf("LuminaReader") }
    }

    private fun folderUrl(config: WebDavConfig): String {
        val encodedPath = encodedFolderSegments(config).joinToString("/")
        return "${normalizedBaseUrl(config)}/$encodedPath/"
    }

    private fun backupFileUrl(config: WebDavConfig): String =
        "${folderUrl(config)}$REMOTE_BACKUP_FILENAME"

    private fun openConnection(url: String, method: String, config: WebDavConfig): HttpURLConnection {
        return (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 15_000
            readTimeout = 25_000
            useCaches = false
            setRequestProperty("Authorization", authHeader(config))
            setRequestProperty("User-Agent", "LuminaReader-WebDAV/${BuildConfig.VERSION_NAME}")
        }
    }

    /**
     * Android 原生 HttpURLConnection.setRequestMethod("MKCOL") 会直接抛 ProtocolException，
     * 因此通过标准 Socket / SSLSocket 发送符合 RFC 4918 的 HTTP/1.1 MKCOL 请求逐级创建远端目录。
     */
    private fun sendMkcolRequest(targetUrl: String, config: WebDavConfig): Int {
        val url = URL(targetUrl)
        val isHttps = url.protocol.equals("https", ignoreCase = true)
        val port = if (url.port > 0) url.port else if (isHttps) 443 else 80
        val hostHeader = if ((isHttps && port == 443) || (!isHttps && port == 80)) url.host else "${url.host}:$port"
        val rawPath = url.rawPathCompat()

        val rawSocket = Socket().apply {
            connect(InetSocketAddress(url.host, port), 12_000)
            soTimeout = 15_000
        }
        val socket: Socket = if (isHttps) {
            try {
                val ssl = (SSLSocketFactory.getDefault() as SSLSocketFactory)
                    .createSocket(rawSocket, url.host, port, true) as SSLSocket
                ssl.soTimeout = 15_000
                ssl.startHandshake()
                if (!HttpsURLConnection.getDefaultHostnameVerifier().verify(url.host, ssl.session)) {
                    runCatching { ssl.close() }
                    error("WebDAV 服务器 TLS 证书域名校验失败")
                }
                ssl
            } catch (t: Throwable) {
                runCatching { rawSocket.close() }
                throw t
            }
        } else {
            rawSocket
        }

        return socket.use { sock ->
            val request = buildString {
                append("MKCOL ").append(rawPath).append(" HTTP/1.1\r\n")
                append("Host: ").append(hostHeader).append("\r\n")
                append("Authorization: ").append(authHeader(config)).append("\r\n")
                append("User-Agent: LuminaReader-WebDAV/").append(BuildConfig.VERSION_NAME).append("\r\n")
                append("Content-Length: 0\r\n")
                append("Connection: close\r\n\r\n")
            }
            val out = sock.getOutputStream()
            out.write(request.toByteArray(Charsets.US_ASCII))
            out.flush()

            val statusLine = BufferedReader(InputStreamReader(sock.getInputStream(), Charsets.US_ASCII)).readLine()
                .orEmpty()
            statusLine.split(' ').getOrNull(1)?.toIntOrNull() ?: -1
        }
    }

    private fun URL.rawPathCompat(): String {
        val p = this.path
        return if (p.isNullOrBlank()) "/" else p
    }

    suspend fun testConnection(config: WebDavConfig): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            require(config.isConfigured) { "请填写完整的服务器地址、账号与密码" }
            val rootUrl = "${normalizedBaseUrl(config)}/"
            var code = probeEndpoint(rootUrl, "OPTIONS", config)
            // 部分 WebDAV 服务端（如部分 Alist / Nginx）对根路径 OPTIONS 返回 405/501，自动回退 HEAD 验证连通与认证
            if (code == 405 || code == 501) {
                code = probeEndpoint(rootUrl, "HEAD", config)
            }
            when {
                code in 200..299 || code == 207 -> "连接成功"
                code == 401 || code == 403 -> error("认证失败 ($code)，请检查账号或应用专用密码")
                else -> error("服务器返回状态码 $code")
            }
        }
    }

    private fun probeEndpoint(url: String, method: String, config: WebDavConfig): Int {
        val conn = openConnection(url, method, config)
        return try {
            conn.responseCode
        } finally {
            conn.disconnect()
        }
    }

    suspend fun uploadBackup(config: WebDavConfig): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            require(config.isConfigured) { "请先配置 WebDAV 账号信息" }
            // 1. 逐级创建目标目录（已存在时 WebDAV 返回 405/301/409，直接忽略继续 PUT）
            val base = normalizedBaseUrl(config)
            val segments = encodedFolderSegments(config)
            var currentPath = base
            for (seg in segments) {
                currentPath = "$currentPath/$seg"
                runCatching { sendMkcolRequest("$currentPath/", config) }
            }

            // 2. 构建全库 Schema v2 JSON 并 PUT 到云端
            val bytes = backupManager.buildBackupJsonString().toByteArray(Charsets.UTF_8)
            val put = openConnection(backupFileUrl(config), "PUT", config).apply {
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
                setFixedLengthStreamingMode(bytes.size)
            }
            try {
                put.outputStream.use { out ->
                    out.write(bytes)
                    out.flush()
                }
                val code = put.responseCode
                if (code !in 200..299) {
                    if (code == 401 || code == 403) error("认证失败 ($code)")
                    error("上传失败 (HTTP $code)")
                }
            } finally {
                put.disconnect()
            }

            preferencesRepository.saveWebDavConfig(config.copy(lastSyncEpochMs = System.currentTimeMillis()))
            bytes.size
        }
    }

    suspend fun downloadAndRestore(config: WebDavConfig): Result<BackupRestoreSummary> = withContext(Dispatchers.IO) {
        runCatching {
            require(config.isConfigured) { "请先配置 WebDAV 账号信息" }
            val get = openConnection(backupFileUrl(config), "GET", config)
            val payload = try {
                val code = get.responseCode
                when {
                    code in 200..299 -> get.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                    code == 404 -> error("云端尚未找到备份文件，请先上传")
                    code == 401 || code == 403 -> error("认证失败 ($code)")
                    else -> error("下载失败 (HTTP $code)")
                }
            } finally {
                get.disconnect()
            }

            val summary = backupManager.restoreFromJsonString(payload).getOrThrow()
            preferencesRepository.saveWebDavConfig(config.copy(lastSyncEpochMs = System.currentTimeMillis()))
            summary
        }
    }

    companion object {
        const val REMOTE_BACKUP_FILENAME = "lumina_backup_v2.json"
    }
}
