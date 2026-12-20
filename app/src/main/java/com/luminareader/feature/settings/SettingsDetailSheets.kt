package com.luminareader.feature.settings

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.luminareader.LuminaContainer
import com.luminareader.core.datastore.WebDavConfig
import com.luminareader.core.designsystem.IosBottomSheetContainer
import com.luminareader.core.designsystem.IosCard
import com.luminareader.core.designsystem.IosHairlineDivider
import com.luminareader.core.designsystem.IosPillButton
import com.luminareader.core.designsystem.IosSegmentedControl
import com.luminareader.core.designsystem.IosSlider
import com.luminareader.core.designsystem.IosSwitch
import com.luminareader.core.designsystem.LuminaThemeAccess
import com.luminareader.core.designsystem.iosClickable
import com.luminareader.core.font.FontSourceType
import com.luminareader.core.model.ChineseConversionMode
import com.luminareader.core.model.ReadingConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

/**
 * 设置页独立模态抽屉集合：
 * - [WebDavSyncSheet]：WebDAV 云同步配置（支持 Keystore 加密存储密码与自动同步开关）
 * - [StorageManagerSheet]：存储空间统计与安全清理缓存
 * - [WifiTransferSheet]：局域网 Wi-Fi 双向传书控制台
 * - [SettingsFontManagerSheet]：全局超级字体管家
 */
@Composable
internal fun WebDavSyncSheet(
    container: LuminaContainer,
    onSyncedBanner: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val colors = LuminaThemeAccess.colors
    val savedConfig by container.preferencesRepository.webDavConfigFlow.collectAsState(initial = WebDavConfig())

    var serverUrl by remember(savedConfig.serverUrl) { mutableStateOf(savedConfig.serverUrl) }
    var username by remember(savedConfig.username) { mutableStateOf(savedConfig.username) }
    var password by remember(savedConfig.password) { mutableStateOf(savedConfig.password) }
    var remoteFolder by remember(savedConfig.remoteFolder) { mutableStateOf(savedConfig.remoteFolder) }
    var autoSyncExit by remember(savedConfig.autoSyncOnExitReader) { mutableStateOf(savedConfig.autoSyncOnExitReader) }
    var autoSyncStart by remember(savedConfig.autoSyncOnAppStart) { mutableStateOf(savedConfig.autoSyncOnAppStart) }
    var showPassword by remember { mutableStateOf(false) }
    var isBusy by remember { mutableStateOf(false) }
    var statusText by remember { mutableStateOf<String?>(null) }

    fun currentDraft() = WebDavConfig(
        serverUrl = serverUrl.trim(),
        username = username.trim(),
        password = password,
        remoteFolder = remoteFolder.trim().ifBlank { "LuminaReader" },
        lastSyncEpochMs = savedConfig.lastSyncEpochMs,
        autoSyncOnExitReader = autoSyncExit,
        autoSyncOnAppStart = autoSyncStart,
    )

    IosBottomSheetContainer(
        title = "WebDAV 云同步",
        trailingAction = {
            Text(
                text = "保存",
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                color = colors.accent,
                modifier = Modifier.iosClickable(hapticOnClick = true) {
                    scope.launch {
                        container.preferencesRepository.saveWebDavConfig(currentDraft())
                        onDismiss()
                    }
                },
            )
        },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedTextField(
                value = serverUrl,
                onValueChange = { serverUrl = it },
                label = { Text("服务器地址") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = username,
                onValueChange = { username = it },
                label = { Text("账号") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = password,
                onValueChange = { password = it },
                label = { Text("应用密码") },
                singleLine = true,
                visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                trailingIcon = {
                    Icon(
                        imageVector = if (showPassword) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                        contentDescription = if (showPassword) "隐藏密码" else "显示密码",
                        tint = colors.labelTertiary,
                        modifier = Modifier
                            .size(20.dp)
                            .iosClickable(pressedScale = 0.9f) { showPassword = !showPassword },
                    )
                },
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = remoteFolder,
                onValueChange = { remoteFolder = it },
                label = { Text("远程目录") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("退出阅读自动上传", fontSize = 14.sp, color = colors.labelPrimary)
                IosSwitch(
                    checked = autoSyncExit,
                    onCheckedChange = { autoSyncExit = it },
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("启动自动拉取同步", fontSize = 14.sp, color = colors.labelPrimary)
                IosSwitch(
                    checked = autoSyncStart,
                    onCheckedChange = { autoSyncStart = it },
                )
            }

            if (!statusText.isNullOrBlank()) {
                Text(
                    text = statusText.orEmpty(),
                    fontSize = 12.sp,
                    color = if (statusText.orEmpty().contains("失败") || statusText.orEmpty().contains("错误")) {
                        colors.destructive
                    } else {
                        colors.positive
                    },
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                IosPillButton(
                    text = "测试连接",
                    enabled = !isBusy,
                    containerColor = colors.heroCardSurface,
                    contentColor = colors.labelPrimary,
                    modifier = Modifier.weight(1f),
                    onClick = {
                        scope.launch {
                            isBusy = true
                            val cfg = currentDraft()
                            container.preferencesRepository.saveWebDavConfig(cfg)
                            container.webDavSyncManager.testConnection(cfg)
                                .onSuccess { statusText = "$it ✓" }
                                .onFailure { statusText = "连接失败：${it.message}" }
                            isBusy = false
                        }
                    },
                )
                IosPillButton(
                    text = "上传备份",
                    enabled = !isBusy,
                    modifier = Modifier.weight(1f),
                    onClick = {
                        scope.launch {
                            isBusy = true
                            val cfg = currentDraft()
                            container.preferencesRepository.saveWebDavConfig(cfg)
                            container.webDavSyncManager.uploadBackup(cfg)
                                .onSuccess { bytes ->
                                    val kb = (bytes / 1024).coerceAtLeast(1)
                                    val msg = "WebDAV 上传完成 ✓ ($kb KB)"
                                    statusText = msg
                                    onSyncedBanner(msg)
                                }
                                .onFailure { statusText = "上传失败：${it.message}" }
                            isBusy = false
                        }
                    },
                )
                IosPillButton(
                    text = "拉取恢复",
                    enabled = !isBusy,
                    containerColor = colors.heroCardSurface,
                    contentColor = colors.positive,
                    modifier = Modifier.weight(1f),
                    onClick = {
                        scope.launch {
                            isBusy = true
                            val cfg = currentDraft()
                            container.preferencesRepository.saveWebDavConfig(cfg)
                            container.webDavSyncManager.downloadAndRestore(cfg)
                                .onSuccess { s ->
                                    val msg = "WebDAV 恢复完成 ✓：进度 ${s.restoredProgressCount} 本 · 书签 ${s.restoredBookmarksCount} · 划线 ${s.restoredHighlightsCount}"
                                    statusText = msg
                                    onSyncedBanner(msg)
                                }
                                .onFailure { statusText = "恢复失败：${it.message}" }
                            isBusy = false
                        }
                    },
                )
            }
        }
    }
}

@Composable
internal fun StorageManagerSheet(
    onCleared: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val colors = LuminaThemeAccess.colors

    var booksBytes by remember { mutableLongStateOf(0L) }
    var cacheBytes by remember { mutableLongStateOf(0L) }
    var fontsBytes by remember { mutableLongStateOf(0L) }
    var isScanning by remember { mutableStateOf(true) }
    var isCleaning by remember { mutableStateOf(false) }

    fun dirSizeBytes(dir: File): Long {
        if (!dir.exists()) return 0L
        var sum = 0L
        dir.walkTopDown().forEach { f ->
            if (f.isFile) sum += f.length()
        }
        return sum
    }

    fun formatBytes(bytes: Long): String = when {
        bytes >= 1024L * 1024L * 1024L -> String.format(Locale.US, "%.2f GB", bytes / (1024f * 1024f * 1024f))
        bytes >= 1024L * 1024L -> String.format(Locale.US, "%.1f MB", bytes / (1024f * 1024f))
        bytes >= 1024L -> "${bytes / 1024L} KB"
        else -> "$bytes B"
    }

    val cleanableSubDirs = remember {
        listOf(
            "parser_cache/epub_images",
            "parser_cache/comic_pages",
            "parser_cache/pdf_pages",
            "parser_cache/fb2_images",
            "exports",
            "quote_cards",
        )
    }

    suspend fun refreshSizes() {
        isScanning = true
        val (b, c, f) = withContext(Dispatchers.IO) {
            val books = dirSizeBytes(File(context.filesDir, "books"))
            val tempParserAndExports = cleanableSubDirs.sumOf { sub -> dirSizeBytes(File(context.filesDir, sub)) }
            val tempBookUploads = File(context.filesDir, "books").listFiles()
                ?.filter { it.isFile && (it.name.startsWith("tmp_") || it.name.startsWith("wifi_tmp_")) }
                ?.sumOf { it.length() } ?: 0L
            val appCache = dirSizeBytes(context.cacheDir)
            val fonts = dirSizeBytes(File(context.filesDir, "fonts"))
            Triple((books - tempBookUploads).coerceAtLeast(0L), tempParserAndExports + tempBookUploads + appCache, fonts)
        }
        booksBytes = b
        cacheBytes = c
        fontsBytes = f
        isScanning = false
    }

    LaunchedEffect(Unit) {
        refreshSizes()
    }

    IosBottomSheetContainer(
        title = "存储空间与缓存管理",
        trailingAction = {
            Text(
                text = "完成",
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                color = colors.accent,
                modifier = Modifier.iosClickable(onClick = onDismiss),
            )
        },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            IosCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("私有藏书文件", fontSize = 14.sp, color = colors.labelPrimary)
                        Text(
                            text = if (isScanning) "计算中..." else formatBytes(booksBytes),
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium,
                            color = colors.labelSecondary,
                        )
                    }
                    IosHairlineDivider()
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("临时解析与图片缓存", fontSize = 14.sp, color = colors.labelPrimary)
                        Text(
                            text = if (isScanning) "计算中..." else formatBytes(cacheBytes),
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium,
                            color = colors.accent,
                        )
                    }
                    IosHairlineDivider()
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("外部导入字体", fontSize = 14.sp, color = colors.labelPrimary)
                        Text(
                            text = if (isScanning) "计算中..." else formatBytes(fontsBytes),
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium,
                            color = colors.labelSecondary,
                        )
                    }
                }
            }

            IosPillButton(
                text = if (isCleaning) "正在清理..." else "一键清理临时缓存（可释放 ${formatBytes(cacheBytes)}）",
                enabled = !isScanning && !isCleaning && cacheBytes > 0L,
                modifier = Modifier.fillMaxWidth(),
                onClick = {
                    scope.launch {
                        isCleaning = true
                        val before = cacheBytes
                        withContext(Dispatchers.IO) {
                            cleanableSubDirs.forEach { sub ->
                                runCatching { File(context.filesDir, sub).deleteRecursively() }
                            }
                            runCatching {
                                context.cacheDir.listFiles()?.forEach { it.deleteRecursively() }
                            }
                            runCatching {
                                File(context.filesDir, "books").listFiles()
                                    ?.filter { it.isFile && (it.name.startsWith("tmp_") || it.name.startsWith("wifi_tmp_")) }
                                    ?.forEach { it.delete() }
                            }
                        }
                        refreshSizes()
                        isCleaning = false
                        val freed = (before - cacheBytes).coerceAtLeast(0L)
                        onCleared(formatBytes(freed))
                    }
                },
            )
        }
    }
}

@Composable
fun WifiTransferSheet(
    container: LuminaContainer,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val view = LocalView.current
    val colors = LuminaThemeAccess.colors
    val wifiState by container.wifiTransferServer.state.collectAsState()
    var copiedTip by remember { mutableStateOf(false) }

    DisposableEffect(Unit) {
        val prevKeepOn = view.keepScreenOn
        view.keepScreenOn = true
        container.wifiTransferServer.start()
        onDispose {
            view.keepScreenOn = prevKeepOn
            container.wifiTransferServer.stop()
        }
    }

    IosBottomSheetContainer(
        title = "Wi-Fi 局域网双向传书",
        trailingAction = {
            Text(
                text = "停止并关闭",
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                color = colors.destructive,
                modifier = Modifier.iosClickable(onClick = onDismiss),
            )
        },
    ) {
        if (wifiState.isRunning) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(colors.heroCardSurface)
                    .padding(18.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text("同一 Wi-Fi 下浏览器访问：", fontSize = 13.sp, color = colors.labelSecondary)
                Text(
                    text = wifiState.serverUrl,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.labelPrimary,
                )
                IosPillButton(
                    text = if (copiedTip) "已复制网址 ✓" else "复制传书地址",
                    containerColor = colors.cardSurface,
                    contentColor = colors.labelPrimary,
                    onClick = {
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                        cm?.setPrimaryClip(ClipData.newPlainText("Lumina Wi-Fi Transfer", wifiState.serverUrl))
                        copiedTip = true
                    },
                )
            }
            if (!wifiState.errorMessage.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = wifiState.errorMessage.orEmpty(),
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.labelSecondary,
                )
            }
        } else {
            Text(
                text = wifiState.errorMessage ?: "正在启动局域网传书服务...",
                style = MaterialTheme.typography.bodyMedium,
                color = colors.destructive,
            )
        }

        Spacer(modifier = Modifier.height(14.dp))

        if (wifiState.receivedLogs.isEmpty()) {
            Text(
                text = "等待连接...",
                style = MaterialTheme.typography.labelMedium,
                color = colors.labelTertiary,
            )
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 200.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                items(wifiState.receivedLogs) { line ->
                    Text(line, style = MaterialTheme.typography.bodyMedium, color = colors.labelPrimary)
                }
            }
        }
    }
}

@Composable
internal fun SettingsFontManagerSheet(
    container: LuminaContainer,
    globalConfig: ReadingConfig,
    onDismiss: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val colors = LuminaThemeAccess.colors
    val allFonts by container.fontManager.allFonts.collectAsState()
    val systemFonts by container.fontManager.systemFonts.collectAsState()
    var slot by remember { mutableIntStateOf(0) }
    var notice by remember { mutableStateOf<String?>(null) }

    val fontPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                container.fontManager.importFontFromUri(uri)
                    .onSuccess { f ->
                        container.preferencesRepository.updateGlobalConfig {
                            if (slot == 0) it.copy(chineseFontId = f.id) else it.copy(latinFontId = f.id)
                        }
                        notice = "已导入：${f.displayName}"
                    }
                    .onFailure { notice = it.message }
            }
        }
    }

    IosBottomSheetContainer(
        title = "超级字体管家",
        trailingAction = {
            Text(
                text = "完成",
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                color = colors.accent,
                modifier = Modifier.iosClickable(onClick = onDismiss),
            )
        },
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            IosPillButton(
                text = "导入外部字体",
                modifier = Modifier.weight(1f),
                onClick = { fontPicker.launch(arrayOf("*/*")) },
            )
            IosPillButton(
                text = "扫描系统字体 (${systemFonts.size})",
                modifier = Modifier.weight(1f),
                containerColor = colors.accentSoft,
                contentColor = colors.labelPrimary,
                onClick = {
                    scope.launch {
                        val scanned = container.fontManager.scanSystemFonts()
                        notice = "已扫描 /system/fonts：${scanned.size} 款"
                    }
                },
            )
        }

        if (!notice.isNullOrBlank()) {
            Spacer(modifier = Modifier.height(8.dp))
            Text(notice.orEmpty(), style = MaterialTheme.typography.labelMedium, color = colors.positive)
        }

        Spacer(modifier = Modifier.height(12.dp))
        IosSegmentedControl(
            items = listOf("中文字体", "西文/数字字体"),
            selectedIndex = slot,
            onSelected = { slot = it },
        )

        Spacer(modifier = Modifier.height(12.dp))
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("全局字重微调", style = MaterialTheme.typography.bodyMedium, color = colors.labelPrimary)
            Text("${globalConfig.fontWeight}", style = MaterialTheme.typography.labelMedium, color = colors.labelSecondary)
        }
        IosSlider(
            value = globalConfig.fontWeight.toFloat(),
            valueRange = 300f..700f,
            onValueChange = { v ->
                scope.launch {
                    container.preferencesRepository.updateGlobalConfig { it.copy(fontWeight = v.toInt()) }
                }
            },
        )

        Spacer(modifier = Modifier.height(8.dp))
        IosSegmentedControl(
            items = ChineseConversionMode.entries.map { it.label },
            selectedIndex = ChineseConversionMode.entries.indexOf(globalConfig.chineseConversionMode),
            onSelected = { idx ->
                scope.launch {
                    container.preferencesRepository.updateGlobalConfig {
                        it.copy(chineseConversionMode = ChineseConversionMode.entries[idx])
                    }
                }
            },
        )

        Spacer(modifier = Modifier.height(12.dp))
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 200.dp, max = 320.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(allFonts, key = { it.id }) { font ->
                val selected = if (slot == 0) globalConfig.chineseFontId == font.id else globalConfig.latinFontId == font.id
                val family = remember(font.id) { container.fontManager.resolvePreviewFontFamily(font) }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(if (selected) colors.heroCardSurface else colors.cardSurface)
                        .border(
                            width = if (selected) 1.dp else 0.5.dp,
                            color = if (selected) colors.accent else colors.separator,
                            shape = RoundedCornerShape(14.dp),
                        )
                        .iosClickable(hapticOnClick = true) {
                            scope.launch {
                                container.preferencesRepository.updateGlobalConfig {
                                    if (slot == 0) it.copy(chineseFontId = font.id) else it.copy(latinFontId = font.id)
                                }
                            }
                        }
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = font.displayName,
                            fontFamily = family,
                            fontSize = 16.sp,
                            color = colors.labelPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = "春风吹又生 · Typography 2026 · ${font.source.label}",
                            fontFamily = family,
                            fontSize = 12.sp,
                            color = colors.labelSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (font.source == FontSourceType.IMPORTED) {
                        Icon(
                            imageVector = Icons.Rounded.DeleteOutline,
                            contentDescription = "删除",
                            tint = colors.labelTertiary,
                            modifier = Modifier
                                .size(20.dp)
                                .iosClickable {
                                    scope.launch { container.fontManager.deleteImportedFont(font) }
                                },
                        )
                    } else if (selected) {
                        Text("✓", color = colors.accent, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}
