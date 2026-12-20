package com.luminareader.core.transfer

import android.content.Context
import com.luminareader.core.backup.LibraryBackupManager
import com.luminareader.core.database.LuminaDatabase
import com.luminareader.core.model.BookFormat
import com.luminareader.core.parser.BookImportManager
import com.luminareader.widget.ContinueReadingWidgetProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.OutputStream
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.UUID

data class WifiTransferUiState(
    val isRunning: Boolean = false,
    val serverUrl: String = "",
    val receivedLogs: List<String> = emptyList(),
    val errorMessage: String? = null,
)

/**
 * 零外部依赖局域网 Wi-Fi 双向传书 HTTP 服务（v2）：
 * - 电脑/平板浏览器访问 `http://<手机局域网IP>:8989` 即可：
 *   1. 拖拽多选批量上传 14 种格式电子书与漫画（带实时百分比进度条、流式 32KB 写盘防 OOM、SHA-256 自动去重即时入库）
 *   2. 实时浏览手机书架全部藏书与阅读进度，并一键流式下载原书到电脑（双向传书）
 */
class WifiBookTransferServer(
    private val context: Context,
    private val database: LuminaDatabase,
    private val importManager: BookImportManager,
    private val backupManager: LibraryBackupManager? = null,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var serverSocket: ServerSocket? = null
    private var acceptJob: Job? = null

    private val _state = MutableStateFlow(WifiTransferUiState())
    val state: StateFlow<WifiTransferUiState> = _state.asStateFlow()

    fun start(preferredPort: Int = 8989) {
        if (_state.value.isRunning) return
        val ip = resolveLanIpv4Address() ?: "127.0.0.1"

        val boundSocket = (preferredPort..(preferredPort + 10)).firstNotNullOfOrNull { port ->
            runCatching { ServerSocket(port) }.getOrNull()
        }
        if (boundSocket == null) {
            _state.value = WifiTransferUiState(
                isRunning = false,
                errorMessage = "端口 $preferredPort 均被占用，启动失败",
            )
            return
        }

        serverSocket = boundSocket
        val url = "http://$ip:${boundSocket.localPort}"
        _state.value = WifiTransferUiState(
            isRunning = true,
            serverUrl = url,
            receivedLogs = emptyList(),
            errorMessage = if (ip == "127.0.0.1") "当前未检测到局域网 Wi-Fi，仅本机/USB 端口转发可访问" else null,
        )

        acceptJob = scope.launch {
            // 清理此前异常中断遗留的超过 1 小时的临时上传文件
            cleanupStaleTempUploads()
            while (isActive && !boundSocket.isClosed) {
                val client = runCatching { boundSocket.accept() }.getOrNull() ?: break
                launch { runCatching { handleClient(client) } }
            }
        }
    }

    private fun cleanupStaleTempUploads() {
        runCatching {
            val booksRoot = File(context.filesDir, "books")
            val cutoff = System.currentTimeMillis() - 3_600_000L
            booksRoot.listFiles { f -> f.isFile && f.name.startsWith("wifi_tmp_") && f.lastModified() < cutoff }
                ?.forEach { it.delete() }
        }
    }

    fun stop() {
        acceptJob?.cancel()
        acceptJob = null
        runCatching { serverSocket?.close() }
        serverSocket = null
        _state.value = _state.value.copy(isRunning = false)
    }

    private suspend fun handleClient(socket: Socket) {
        socket.use { sock ->
            sock.soTimeout = 60_000
            val input = BufferedInputStream(sock.getInputStream(), 32 * 1024)
            val output = sock.getOutputStream()

            val requestLine = readAsciiLine(input) ?: return
            val parts = requestLine.split(' ')
            if (parts.size < 2) return
            val method = parts[0].uppercase()
            val fullTarget = parts[1]

            val headers = mutableMapOf<String, String>()
            while (true) {
                val line = readAsciiLine(input) ?: break
                if (line.isEmpty()) break
                val colon = line.indexOf(':')
                if (colon > 0) {
                    headers[line.substring(0, colon).trim().lowercase()] =
                        line.substring(colon + 1).trim()
                }
            }

            when {
                method == "GET" && (fullTarget == "/" || fullTarget.startsWith("/?")) -> {
                    writeResponse(output, 200, "text/html; charset=utf-8", UPLOAD_HTML.toByteArray(Charsets.UTF_8))
                }
                method == "GET" && fullTarget.startsWith("/api/books") -> {
                    handleListBooks(output)
                }
                method == "GET" && fullTarget.startsWith("/api/backup") -> {
                    handleExportBackup(output)
                }
                method == "GET" && fullTarget.startsWith("/download") -> {
                    handleDownloadBook(fullTarget, output)
                }
                method == "POST" && fullTarget.startsWith("/upload") -> {
                    handleUpload(fullTarget, headers, input, output)
                }
                method == "OPTIONS" -> {
                    writeResponse(output, 204, "text/plain", ByteArray(0))
                }
                else -> {
                    writeResponse(output, 404, "text/plain; charset=utf-8", "Not Found".toByteArray())
                }
            }
        }
    }

    private suspend fun handleListBooks(output: OutputStream) {
        val books = database.bookDao().getAllSnapshot()
            .sortedWith(
                compareByDescending<com.luminareader.core.database.entity.BookEntity> { it.isPinned }
                    .thenByDescending { it.lastReadAtEpochMs }
                    .thenByDescending { it.addedAtEpochMs }
            )
        val arr = JSONArray()
        for (b in books) {
            val f = File(b.filePath)
            arr.put(
                JSONObject().apply {
                    put("id", b.id)
                    put("title", b.title)
                    put("author", b.author)
                    put("format", b.format.displayName)
                    put("groupName", b.groupName)
                    put("progressPercent", (b.readingProgress * 100f).toInt().coerceIn(0, 100))
                    put("fileSizeBytes", if (f.exists()) f.length() else b.fileSizeBytes)
                    put("canDownload", f.exists() && f.isFile)
                }
            )
        }
        val json = JSONObject().put("ok", true).put("total", books.size).put("books", arr).toString()
        writeResponse(output, 200, "application/json; charset=utf-8", json.toByteArray(Charsets.UTF_8))
    }

    private suspend fun handleExportBackup(output: OutputStream) {
        val manager = backupManager
        if (manager == null) {
            writeResponse(output, 503, "text/plain; charset=utf-8", "Backup unavailable".toByteArray(Charsets.UTF_8))
            return
        }
        val fileName = manager.suggestedBackupFileName()
        val bytes = manager.buildBackupJsonString().toByteArray(Charsets.UTF_8)
        val header = buildString {
            append("HTTP/1.1 200 OK\r\n")
            append("Content-Type: application/json; charset=utf-8\r\n")
            append("Content-Disposition: attachment; filename=\"$fileName\"\r\n")
            append("Content-Length: ${bytes.size}\r\n")
            append("Cache-Control: no-store\r\n")
            append("Connection: close\r\n\r\n")
        }
        output.write(header.toByteArray(Charsets.US_ASCII))
        output.write(bytes)
        output.flush()
        appendLog("已导出备份至电脑：$fileName")
    }

    private suspend fun handleDownloadBook(fullTarget: String, output: OutputStream) {
        val bookId = fullTarget.substringAfter("id=", "").substringBefore('&').toLongOrNull()
        val book = bookId?.let { database.bookDao().getById(it) }
        val file = book?.let { File(it.filePath) }
        if (book == null || file == null || !file.exists() || !file.isFile) {
            writeResponse(output, 404, "text/plain; charset=utf-8", "Book file not found".toByteArray(Charsets.UTF_8))
            return
        }

        val ext = file.extension.ifBlank { book.format.extensions.firstOrNull() ?: "bin" }
        val safeTitle = book.title.replace(Regex("[\\\\/:*?\"<>|]"), "_").ifBlank { "book_${book.id}" }
        val downloadName = if (safeTitle.endsWith(".$ext", ignoreCase = true)) safeTitle else "$safeTitle.$ext"
        val encodedName = URLEncoder.encode(downloadName, "UTF-8").replace("+", "%20")

        val header = buildString {
            append("HTTP/1.1 200 OK\r\n")
            append("Content-Type: application/octet-stream\r\n")
            append("Content-Disposition: attachment; filename=\"book.$ext\"; filename*=UTF-8''$encodedName\r\n")
            append("Content-Length: ${file.length()}\r\n")
            append("Connection: close\r\n\r\n")
        }
        output.write(header.toByteArray(Charsets.US_ASCII))
        FileInputStream(file).use { fis ->
            val buf = ByteArray(32 * 1024)
            while (true) {
                val read = fis.read(buf)
                if (read <= 0) break
                output.write(buf, 0, read)
            }
        }
        output.flush()
        appendLog("已下载至电脑：《${book.title}》")
    }

    private suspend fun handleUpload(
        fullTarget: String,
        headers: Map<String, String>,
        input: BufferedInputStream,
        output: OutputStream,
    ) {
        val contentLength = headers["content-length"]?.toLongOrNull() ?: -1L
        val rawName = fullTarget.substringAfter("name=", "")
            .substringBefore('&')
            .let { runCatching { URLDecoder.decode(it, "UTF-8") }.getOrDefault(it) }
            .ifBlank { "wifi_book_${System.currentTimeMillis()}.txt" }
            .substringAfterLast('/')
            .substringAfterLast('\\')

        val format = BookFormat.fromFileName(rawName)
        if (format == null) {
            val json = JSONObject().put("ok", false).put("error", "不支持的格式：$rawName").toString()
            writeResponse(output, 400, "application/json; charset=utf-8", json.toByteArray(Charsets.UTF_8))
            return
        }
        if (contentLength <= 0L || contentLength > 512L * 1024L * 1024L) {
            val json = JSONObject().put("ok", false).put("error", "文件大小无效或超过 512MB 上限").toString()
            writeResponse(output, 400, "application/json; charset=utf-8", json.toByteArray(Charsets.UTF_8))
            return
        }

        val booksRoot = File(context.filesDir, "books").apply { mkdirs() }
        val safeName = sanitizeUploadedFileName(rawName, format)
        val tmpFile = File(booksRoot, "wifi_tmp_${UUID.randomUUID().toString().take(8)}_$safeName")
        if (!tmpFile.canonicalPath.startsWith(booksRoot.canonicalPath + File.separator)) {
            val json = JSONObject().put("ok", false).put("error", "非法文件名").toString()
            writeResponse(output, 400, "application/json; charset=utf-8", json.toByteArray(Charsets.UTF_8))
            return
        }

        // 支持 curl / 浏览器大文件上传的 Expect: 100-continue 握手，消除 1~2 秒等待延迟
        if (headers["expect"]?.equals("100-continue", ignoreCase = true) == true) {
            output.write("HTTP/1.1 100 Continue\r\n\r\n".toByteArray(Charsets.US_ASCII))
            output.flush()
        }

        try {
            val digest = MessageDigest.getInstance("SHA-256")
            var remaining = contentLength
            FileOutputStream(tmpFile).use { out ->
                val buf = ByteArray(32 * 1024)
                while (remaining > 0L) {
                    val toRead = minOf(buf.size.toLong(), remaining).toInt()
                    val read = input.read(buf, 0, toRead)
                    if (read <= 0) break
                    out.write(buf, 0, read)
                    digest.update(buf, 0, read)
                    remaining -= read
                }
            }
            if (remaining > 0L) {
                error("连接中断，文件传输不完整（缺少 $remaining 字节）")
            }
            val hash = digest.digest().joinToString("") { "%02x".format(it) }
            val subDir = File(booksRoot, hash.take(12)).apply { mkdirs() }
            val finalFile = File(subDir, safeName)
            if (finalFile.exists()) {
                tmpFile.delete()
            } else if (!tmpFile.renameTo(finalFile)) {
                tmpFile.copyTo(finalFile, overwrite = true)
                tmpFile.delete()
            }

            val imported = importManager.importLocalFile(
                file = finalFile,
                forcedFormat = format,
                precomputedHash = hash,
                groupName = "Wi-Fi 传书",
            )
            val logLine = if (imported.alreadyExisted) {
                "已存在：《${imported.book.title}》"
            } else {
                "已接收 ✓：《${imported.book.title}》(${format.displayName} · ${imported.chaptersCount} 章/页)"
            }
            appendLog(logLine)
            if (!imported.alreadyExisted) {
                ContinueReadingWidgetProvider.requestUpdate(context)
            }
            val json = JSONObject()
                .put("ok", true)
                .put("title", imported.book.title)
                .put("chapters", imported.chaptersCount)
                .put("alreadyExisted", imported.alreadyExisted)
                .toString()
            writeResponse(output, 200, "application/json; charset=utf-8", json.toByteArray(Charsets.UTF_8))
        } catch (err: Throwable) {
            runCatching { tmpFile.delete() }
            val json = JSONObject().put("ok", false).put("error", err.message ?: "导入失败").toString()
            writeResponse(output, 500, "application/json; charset=utf-8", json.toByteArray(Charsets.UTF_8))
        }
    }

    private fun appendLog(line: String) {
        _state.update { cur ->
            cur.copy(receivedLogs = listOf(line) + cur.receivedLogs.take(24))
        }
    }

    private fun readAsciiLine(input: BufferedInputStream): String? {
        val baos = ByteArrayOutputStream(128)
        while (true) {
            val b = input.read()
            if (b == -1) return if (baos.size() == 0) null else baos.toString("UTF-8")
            if (b == '\n'.code) break
            if (b != '\r'.code) {
                if (baos.size() >= MAX_HTTP_HEADER_LINE_BYTES) error("HTTP header line too long")
                baos.write(b)
            }
        }
        return baos.toString("UTF-8")
    }

    private fun writeResponse(output: OutputStream, status: Int, contentType: String, body: ByteArray) {
        val statusText = when (status) {
            200 -> "OK"
            204 -> "No Content"
            400 -> "Bad Request"
            404 -> "Not Found"
            else -> "Error"
        }
        val header = buildString {
            append("HTTP/1.1 $status $statusText\r\n")
            append("Content-Type: $contentType\r\n")
            append("Content-Length: ${body.size}\r\n")
            append("Cache-Control: no-store\r\n")
            append("Connection: close\r\n\r\n")
        }
        output.write(header.toByteArray(Charsets.US_ASCII))
        if (body.isNotEmpty()) output.write(body)
        output.flush()
    }

    private fun resolveLanIpv4Address(): String? {
        val candidates = mutableListOf<Pair<String, String>>()
        runCatching {
            val interfaces = NetworkInterface.getNetworkInterfaces()
            while (interfaces.hasMoreElements()) {
                val nif = interfaces.nextElement()
                if (!nif.isUp || nif.isLoopback) continue
                val addrs = nif.inetAddresses
                while (addrs.hasMoreElements()) {
                    val addr = addrs.nextElement()
                    if (addr is Inet4Address && !addr.isLoopbackAddress) {
                        val ip = addr.hostAddress ?: continue
                        candidates.add(nif.name.lowercase() to ip)
                    }
                }
            }
        }
        return candidates.firstOrNull { (name, ip) -> name.startsWith("wlan") || ip.startsWith("192.168.") }?.second
            ?: candidates.firstOrNull { (_, ip) -> ip.startsWith("10.") || ip.startsWith("172.") }?.second
            ?: candidates.firstOrNull()?.second
    }

    companion object {
        private const val MAX_HTTP_HEADER_LINE_BYTES = 8 * 1024

        /** 清洗 Wi-Fi 上传文件名：去除路径分隔、控制字符与前导点，确保扩展名与安全长度 */
        internal fun sanitizeUploadedFileName(rawName: String, format: BookFormat): String {
            val cleaned = rawName
                .substringAfterLast('/')
                .substringAfterLast('\\')
                .replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "_")
                .trim()
                .trimStart('.')
                .takeLast(96)
            val fallbackExt = format.extensions.firstOrNull() ?: "txt"
            val baseName = cleaned.substringBeforeLast('.', missingDelimiterValue = "").trim()
            return if (cleaned.isBlank() || baseName.isBlank() || !cleaned.contains('.')) {
                "wifi_book_${System.currentTimeMillis()}.$fallbackExt"
            } else {
                cleaned
            }
        }

        private val UPLOAD_HTML = """
<!DOCTYPE html>
<html lang="zh-CN">
<head>
<meta charset="utf-8"/>
<meta name="viewport" content="width=device-width,initial-scale=1"/>
<title>Lumina 墨韵 · Wi-Fi 双向传书</title>
<style>
  * { box-sizing: border-box; }
  body { margin:0; font-family:-apple-system,BlinkMacSystemFont,"SF Pro Text","PingFang SC",sans-serif; background:#F6F5F3; color:#1D1D1F; display:flex; justify-content:center; padding:36px 18px 60px; }
  .wrap { width:100%; max-width:620px; display:flex; flex-direction:column; gap:18px; }
  .card { background:#fff; border-radius:22px; padding:26px; box-shadow:0 6px 26px rgba(0,0,0,.045); }
  h1 { margin:0 0 6px; font-size:22px; font-weight:600; letter-spacing:-.2px; }
  h2 { margin:0 0 12px; font-size:16px; font-weight:600; display:flex; justify-content:space-between; align-items:center; }
  p { margin:0 0 18px; color:#6E6E73; font-size:13.5px; line-height:1.6; }
  .drop { border:1.5px dashed #C7C2BA; border-radius:16px; background:#F3EFEA; padding:38px 20px; text-align:center; cursor:pointer; transition:.18s; }
  .drop.over { border-color:#1D1D1F; background:#EAE3DA; transform:scale(.995); }
  .btn { display:inline-block; margin-top:12px; background:#1D1D1F; color:#fff; padding:9px 20px; border-radius:99px; font-size:13.5px; font-weight:500; }
  #log { margin-top:16px; display:flex; flex-direction:column; gap:8px; }
  .item { background:#F7F7F8; padding:10px 14px; border-radius:12px; font-size:13px; }
  .bar-bg { height:4px; background:#E5E5EA; border-radius:99px; margin-top:7px; overflow:hidden; }
  .bar-fg { height:100%; width:0%; background:#1D1D1F; border-radius:99px; transition:width .12s; }
  .search { width:100%; border:1px solid #E5E5EA; border-radius:12px; padding:9px 13px; font-size:13.5px; outline:none; margin-bottom:12px; }
  .search:focus { border-color:#8E8E93; }
  .book { display:flex; align-items:center; justify-content:space-between; gap:12px; padding:11px 0; border-bottom:1px solid #F0F0F2; }
  .book:last-child { border-bottom:none; }
  .b-title { font-size:14px; font-weight:500; }
  .b-meta { font-size:12px; color:#8E8E93; margin-top:2px; }
  .dl { text-decoration:none; font-size:12.5px; color:#1D1D1F; background:#F2F2F5; padding:6px 12px; border-radius:99px; white-space:nowrap; }
  .dl:hover { background:#E5E5EA; }
</style>
</head>
<body>
<div class="wrap">
  <div class="card">
    <h1>Lumina 墨韵 · Wi-Fi 双向传书</h1>
    <p>拖拽或选择电子书与漫画（支持 TXT / EPUB / MOBI / AZW3 / PDF / CBZ / CBR / DOCX / MD / HTML / RTF / FB2），实时传输并自动入库手机书架。</p>
    <div id="drop" class="drop">
      <div>将书籍文件拖拽到此处</div>
      <div class="btn">选择本地文件（支持多选）</div>
      <input id="picker" type="file" multiple style="display:none"/>
    </div>
    <div id="log"></div>
  </div>
  <div class="card">
    <h2><span>手机书架藏书</span><span style="display:flex;align-items:center;gap:10px;"><a class="dl" href="/api/backup">导出全库备份</a><span id="count" style="font-size:12.5px;color:#8E8E93;font-weight:400;">加载中...</span></span></h2>
    <input id="q" class="search" placeholder="筛选书名、作者或格式..."/>
    <div id="shelf"></div>
  </div>
</div>
<script>
const drop = document.getElementById('drop');
const picker = document.getElementById('picker');
const log = document.getElementById('log');
const shelf = document.getElementById('shelf');
const countEl = document.getElementById('count');
const qInput = document.getElementById('q');
let allBooks = [];

drop.onclick = () => picker.click();
drop.ondragover = e => { e.preventDefault(); drop.classList.add('over'); };
drop.ondragleave = () => drop.classList.remove('over');
drop.ondrop = e => { e.preventDefault(); drop.classList.remove('over'); uploadFiles(e.dataTransfer.files); };
picker.onchange = () => { uploadFiles(picker.files); picker.value = ''; };
qInput.oninput = () => renderShelf();

function fmtSize(b) {
  if (!b) return '';
  if (b >= 1048576) return (b / 1048576).toFixed(1) + ' MB';
  if (b >= 1024) return Math.round(b / 1024) + ' KB';
  return b + ' B';
}

function uploadOne(file) {
  return new Promise(resolve => {
    const row = document.createElement('div');
    row.className = 'item';
    const label = document.createElement('div');
    label.textContent = '准备传输：' + file.name;
    const bg = document.createElement('div'); bg.className = 'bar-bg';
    const fg = document.createElement('div'); fg.className = 'bar-fg';
    bg.appendChild(fg); row.appendChild(label); row.appendChild(bg);
    log.prepend(row);

    const xhr = new XMLHttpRequest();
    xhr.open('POST', '/upload?name=' + encodeURIComponent(file.name));
    xhr.upload.onprogress = e => {
      if (e.lengthComputable) {
        const pct = Math.min(100, Math.round((e.loaded / e.total) * 100));
        fg.style.width = pct + '%';
        label.textContent = '正在传输：' + file.name + '（' + pct + '%）';
      }
    };
    xhr.onload = () => {
      try {
        const data = JSON.parse(xhr.responseText);
        if (data.ok) {
          fg.style.width = '100%';
          fg.style.background = '#2E7D32';
          label.textContent = (data.alreadyExisted ? '已存在：' : '✓ 已入库：') + data.title + '（' + data.chapters + ' 章/页）';
        } else {
          fg.style.background = '#D32F2F';
          label.textContent = '✕ 失败：' + (data.error || file.name);
        }
      } catch (_) {
        label.textContent = '✕ 响应异常：' + file.name;
      }
      resolve();
    };
    xhr.onerror = () => {
      fg.style.background = '#D32F2F';
      label.textContent = '✕ 网络中断：' + file.name;
      resolve();
    };
    xhr.send(file);
  });
}

async function uploadFiles(files) {
  for (const f of files) {
    await uploadOne(f);
  }
  await loadShelf();
}

async function loadShelf() {
  try {
    const res = await fetch('/api/books');
    const data = await res.json();
    if (data.ok) {
      allBooks = data.books || [];
      countEl.textContent = '共 ' + allBooks.length + ' 本';
      renderShelf();
    }
  } catch (_) {
    countEl.textContent = '读取失败';
  }
}

function renderShelf() {
  const kw = qInput.value.trim().toLowerCase();
  const list = kw ? allBooks.filter(b =>
    (b.title || '').toLowerCase().includes(kw) ||
    (b.author || '').toLowerCase().includes(kw) ||
    (b.format || '').toLowerCase().includes(kw)
  ) : allBooks;
  shelf.innerHTML = '';
  if (!list.length) {
    shelf.innerHTML = '<div style="color:#8E8E93;font-size:13px;padding:10px 0;">暂无匹配书籍</div>';
    return;
  }
  for (const b of list) {
    const div = document.createElement('div');
    div.className = 'book';
    const left = document.createElement('div');
    const t = document.createElement('div'); t.className = 'b-title'; t.textContent = b.title;
    const m = document.createElement('div'); m.className = 'b-meta';
    m.textContent = [b.format, b.author, '已读 ' + b.progressPercent + '%', fmtSize(b.fileSizeBytes)].filter(Boolean).join(' · ');
    left.appendChild(t); left.appendChild(m);
    div.appendChild(left);
    if (b.canDownload) {
      const a = document.createElement('a');
      a.className = 'dl';
      a.href = '/download?id=' + b.id;
      a.textContent = '下载原书';
      div.appendChild(a);
    }
    shelf.appendChild(div);
  }
}

loadShelf();
</script>
</body>
</html>
        """.trimIndent()
    }
}
