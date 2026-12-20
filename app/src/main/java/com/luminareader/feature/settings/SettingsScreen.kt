package com.luminareader.feature.settings

import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.AutoStories
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.AutoStories
import androidx.compose.material.icons.rounded.CloudSync
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.FontDownload
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.InsertChart
import androidx.compose.material.icons.rounded.IosShare
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.SaveAlt
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.luminareader.BuildConfig
import com.luminareader.LuminaContainer
import com.luminareader.core.datastore.AppAppearanceMode
import com.luminareader.core.datastore.ProceduralCoverStyle
import com.luminareader.core.designsystem.IosBottomSheetContainer
import com.luminareader.core.designsystem.IosCard
import com.luminareader.core.designsystem.IosHairlineDivider
import com.luminareader.core.designsystem.IosSegmentedControl
import com.luminareader.core.designsystem.IosSwitch
import com.luminareader.core.designsystem.IosTokens
import com.luminareader.core.designsystem.LuminaThemeAccess
import com.luminareader.core.designsystem.ReaderThemes
import com.luminareader.core.designsystem.iosClickable
import com.luminareader.core.model.OneHandBookOverride
import com.luminareader.core.model.OneHandControllerSettings
import com.luminareader.core.model.ReadingConfig
import com.luminareader.feature.reader.ui.OneHandQuickSettingsPanel
import com.luminareader.feature.reader.ui.PurificationManagerSheet
import com.luminareader.feature.sample.SampleBookGenerator
import kotlinx.coroutines.launch

/**
 * 参考 Koodo Reader 打造的极简「设置」页（Inset Grouped 卡片风格）：
 * - 顶部暖亚麻概览卡：书库藏书数 / 已装载字体数 / 净化规则数
 * - 两组纯白 20dp 圆角卡片：字体管家、正文净化、阅读主题、简繁与盘古之白、深色外观、阅读统计与示例书库
 * - 零开发调试字样，纯粹优雅
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    container: LuminaContainer,
    appearanceMode: AppAppearanceMode,
    onSelectAppearanceMode: (AppAppearanceMode) -> Unit,
    onOpenStats: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val colors = LuminaThemeAccess.colors

    val bookCount by container.database.bookDao().observeBookCount().collectAsState(initial = 0)
    val rules by container.database.replaceRuleDao().observeAllRules().collectAsState(initial = emptyList())
    val allFonts by container.fontManager.allFonts.collectAsState()
    val globalConfig by container.preferencesRepository.globalConfigFlow.collectAsState(initial = ReadingConfig())
    val coverStyle by container.preferencesRepository.proceduralCoverStyleFlow
        .collectAsState(initial = ProceduralCoverStyle.MODERN_EDITORIAL)
    val oneHandSettings by container.preferencesRepository.globalOneHandSettingsFlow
        .collectAsState(initial = OneHandControllerSettings())
    val totalReadMs by container.database.readingStatsDao().observeTotalReadingDurationMs().collectAsState(initial = 0L)

    var showFontSheet by remember { mutableStateOf(false) }
    var showThemeSheet by remember { mutableStateOf(false) }
    var showPurificationSheet by remember { mutableStateOf(false) }
    var showOneHandSheet by remember { mutableStateOf(false) }
    var showWifiSheet by remember { mutableStateOf(false) }
    var showBackupSheet by remember { mutableStateOf(false) }
    var showWebDavSheet by remember { mutableStateOf(false) }
    var showStorageSheet by remember { mutableStateOf(false) }
    var showAboutSheet by remember { mutableStateOf(false) }
    var feedbackBanner by remember { mutableStateOf<String?>(null) }

    val restoreBackupPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                feedbackBanner = "正在从备份文件恢复阅读数据..."
                container.backupManager.restoreFromUri(uri)
                    .onSuccess { s ->
                        val prefTag = if (s.restoredPreferences) " · 已同步排版配置" else ""
                        feedbackBanner = "恢复完成 ✓：进度 ${s.restoredProgressCount} 本 · 书签 ${s.restoredBookmarksCount} · 划线 ${s.restoredHighlightsCount} · 规则 ${s.restoredRulesCount} · 统计 ${s.restoredStatsDaysCount} 条$prefTag"
                    }
                    .onFailure { err ->
                        feedbackBanner = "恢复失败：${err.message}"
                    }
            }
        }
    }

    val saveBackupLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
    ) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                feedbackBanner = "正在保存全库数据备份到本地..."
                container.backupManager.exportBackupToUri(uri)
                    .onSuccess { bytes ->
                        val kb = (bytes / 1024).coerceAtLeast(1)
                        feedbackBanner = "全库备份已保存至本地 ✓（约 $kb KB，含进度/笔记/统计/排版配置）"
                    }
                    .onFailure { err ->
                        feedbackBanner = "保存备份失败：${err.message}"
                    }
            }
        }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.groupedBackground)
            .statusBarsPadding(),
        contentPadding = PaddingValues(
            start = IosTokens.HorizontalPadding,
            end = IosTokens.HorizontalPadding,
            top = 12.dp,
            bottom = 96.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        item {
            Text(
                text = "设置",
                style = MaterialTheme.typography.displaySmall,
                color = colors.labelPrimary,
            )
        }

        // 顶部精简暖亚麻身份卡（藏书与阅读概览 + 版本徽章）
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(IosTokens.CardCornerRadius))
                    .background(colors.heroCardSurface)
                    .padding(horizontal = 18.dp, vertical = 15.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(
                        text = "Lumina 墨韵阅读",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = colors.labelPrimary,
                    )
                    Text(
                        text = "藏书 $bookCount 本 · 累计阅读 ${totalReadMs / 60_000} 分钟 · 字体 ${allFonts.size} 款",
                        fontSize = 12.sp,
                        color = colors.labelSecondary,
                    )
                }
                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(colors.cardSurface)
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                ) {
                    Text(
                        text = "v${BuildConfig.VERSION_NAME}",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.labelSecondary,
                    )
                }
            }
        }

        if (!feedbackBanner.isNullOrBlank()) {
            item {
                IosCard(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = feedbackBanner.orEmpty(),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.positive,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                    )
                }
            }
        }

        // 分组 1：外观与主题（参考 Apple iOS Settings / Mihon / Anx-Reader 清晰分类）
        item {
            SettingsSectionGroup(title = "外观与主题") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 13.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        SettingsIconBadge(Icons.Rounded.DarkMode, Color(0xFF5D6D7E))
                        Text("应用外观", style = MaterialTheme.typography.bodyLarge, color = colors.labelPrimary)
                    }
                    IosSegmentedControl(
                        items = AppAppearanceMode.entries.map { it.label },
                        selectedIndex = AppAppearanceMode.entries.indexOf(appearanceMode),
                        onSelected = { idx -> onSelectAppearanceMode(AppAppearanceMode.entries[idx]) },
                    )
                }
                IosHairlineDivider(modifier = Modifier.padding(start = 58.dp))
                val activeThemePalette = remember(globalConfig) { ReaderThemes.resolve(globalConfig) }
                SettingsRowItem(
                    icon = Icons.Rounded.Palette,
                    iconTint = Color(0xFF1E9B78),
                    title = "默认阅读主题",
                    trailingValue = globalConfig.themeId.label,
                    leadingSwatch = activeThemePalette.background,
                    onClick = { showThemeSheet = true },
                )
                IosHairlineDivider(modifier = Modifier.padding(start = 58.dp))
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 13.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        SettingsIconBadge(Icons.Rounded.AutoStories, Color(0xFFB57B4C))
                        Text("无封面书封风格", style = MaterialTheme.typography.bodyLarge, color = colors.labelPrimary)
                    }
                    IosSegmentedControl(
                        items = ProceduralCoverStyle.entries.map { it.label },
                        selectedIndex = ProceduralCoverStyle.entries.indexOf(coverStyle),
                        onSelected = { idx ->
                            scope.launch {
                                container.preferencesRepository.setProceduralCoverStyle(ProceduralCoverStyle.entries[idx])
                            }
                        },
                    )
                }
            }
        }

        // 分组 2：阅读与排版
        item {
            SettingsSectionGroup(title = "阅读与排版") {
                SettingsRowItem(
                    icon = Icons.Rounded.FontDownload,
                    iconTint = Color(0xFF2B7DA8),
                    title = "超级字体管家",
                    trailingValue = "${allFonts.size} 款",
                    onClick = { showFontSheet = true },
                )
                IosHairlineDivider(modifier = Modifier.padding(start = 58.dp))
                val oneHandDesc = if (!oneHandSettings.enabled) {
                    "已关闭"
                } else {
                    val hand = if (oneHandSettings.rightHand) "右手" else "左手"
                    val guard = if (oneHandSettings.guardPaddingDp > 0) "防误触" else "无屏蔽"
                    "$hand · $guard"
                }
                SettingsRowItem(
                    icon = Icons.Rounded.TouchApp,
                    iconTint = Color(0xFF6E5CE6),
                    title = "单手翻页按键",
                    trailingValue = oneHandDesc,
                    onClick = { showOneHandSheet = true },
                )
                IosHairlineDivider(modifier = Modifier.padding(start = 58.dp))
                SettingsRowItem(
                    icon = Icons.Rounded.AutoFixHigh,
                    iconTint = Color(0xFF3E8EBA),
                    title = "正文净化规则",
                    trailingValue = "${rules.count { it.isEnabled }} 条启用",
                    onClick = { showPurificationSheet = true },
                )
                IosHairlineDivider(modifier = Modifier.padding(start = 58.dp))
                SettingsSwitchRowItem(
                    icon = Icons.Rounded.Translate,
                    iconTint = Color(0xFF1E9B78),
                    title = "中英文自动加空格",
                    checked = globalConfig.panguSpacingEnabled,
                    onCheckedChange = { enabled ->
                        scope.launch {
                            container.preferencesRepository.updateGlobalConfig {
                                it.copy(panguSpacingEnabled = enabled)
                            }
                        }
                    },
                )
                IosHairlineDivider(modifier = Modifier.padding(start = 58.dp))
                SettingsSwitchRowItem(
                    icon = Icons.AutoMirrored.Rounded.VolumeUp,
                    iconTint = Color(0xFF8B6F47),
                    title = "音量键翻页",
                    checked = globalConfig.volumeKeyTurnPage,
                    onCheckedChange = { enabled ->
                        scope.launch {
                            container.preferencesRepository.updateGlobalConfig {
                                it.copy(volumeKeyTurnPage = enabled)
                            }
                        }
                    },
                )
            }
        }

        // 分组 3：传书与数据安全（备份/恢复整合进二级抽屉，主列表清爽不冗长）
        item {
            SettingsSectionGroup(title = "传书与数据安全") {
                SettingsRowItem(
                    icon = Icons.Rounded.Wifi,
                    iconTint = Color(0xFF1E9B78),
                    title = "Wi-Fi 局域网双向传书",
                    trailingValue = "上传/下载",
                    onClick = { showWifiSheet = true },
                )
                IosHairlineDivider(modifier = Modifier.padding(start = 58.dp))
                SettingsRowItem(
                    icon = Icons.Rounded.CloudDone,
                    iconTint = Color(0xFF2B7DA8),
                    title = "全库备份与无损恢复",
                    trailingValue = "JSON v2",
                    onClick = { showBackupSheet = true },
                )
            }
        }

        // 分组 4：存储与更多
        item {
            SettingsSectionGroup(title = "存储与更多") {
                SettingsRowItem(
                    icon = Icons.Rounded.CleaningServices,
                    iconTint = Color(0xFF6B7B8C),
                    title = "存储空间与缓存清理",
                    trailingValue = "管理",
                    onClick = { showStorageSheet = true },
                )
                IosHairlineDivider(modifier = Modifier.padding(start = 58.dp))
                SettingsRowItem(
                    icon = Icons.Rounded.InsertChart,
                    iconTint = Color(0xFFD89A36),
                    title = "阅读统计与打卡日历",
                    trailingValue = "",
                    onClick = onOpenStats,
                )
                IosHairlineDivider(modifier = Modifier.padding(start = 58.dp))
                SettingsRowItem(
                    icon = Icons.Rounded.Info,
                    iconTint = Color(0xFFC85D74),
                    title = "示例书库与关于",
                    trailingValue = "v${BuildConfig.VERSION_NAME}",
                    onClick = { showAboutSheet = true },
                )
            }
        }
    }

    // 抽屉 1：超级字体管家
    if (showFontSheet) {
        ModalBottomSheet(
            onDismissRequest = { showFontSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = Color.Transparent,
            dragHandle = null,
        ) {
            SettingsFontManagerSheet(
                container = container,
                globalConfig = globalConfig,
                onDismiss = { showFontSheet = false },
            )
        }
    }

    // 抽屉 2：6 套阅读主题快捷选择
    if (showThemeSheet) {
        ModalBottomSheet(
            onDismissRequest = { showThemeSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = Color.Transparent,
            dragHandle = null,
        ) {
            IosBottomSheetContainer(
                title = "默认阅读主题",
                trailingAction = {
                    Text(
                        text = "完成",
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = colors.accent,
                        modifier = Modifier.iosClickable { showThemeSheet = false },
                    )
                },
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    ReaderThemes.BuiltInThemes.chunked(3).forEach { row ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            row.forEach { theme ->
                                val selected = globalConfig.themeId == theme.id
                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(theme.background)
                                        .border(
                                            width = if (selected) 2.dp else 0.5.dp,
                                            color = if (selected) colors.accent else colors.separator,
                                            shape = RoundedCornerShape(14.dp),
                                        )
                                        .iosClickable(hapticOnClick = true) {
                                            scope.launch {
                                                container.preferencesRepository.updateGlobalConfig {
                                                    it.copy(themeId = theme.id)
                                                }
                                            }
                                        }
                                        .padding(vertical = 14.dp, horizontal = 8.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Text("Aa", fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = theme.text)
                                    Text(theme.name, fontSize = 11.sp, color = theme.secondaryText, maxLines = 1)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // 抽屉 3：正文净化规则管理器
    if (showPurificationSheet) {
        ModalBottomSheet(
            onDismissRequest = { showPurificationSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = Color.Transparent,
            dragHandle = null,
        ) {
            PurificationManagerSheet(
                container = container,
                currentBookId = null,
                onDismiss = { showPurificationSheet = false },
            )
        }
    }

    // 抽屉 4：局域网 Wi-Fi 无线传书服务
    if (showWifiSheet) {
        ModalBottomSheet(
            onDismissRequest = {
                container.wifiTransferServer.stop()
                showWifiSheet = false
            },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = Color.Transparent,
            dragHandle = null,
        ) {
            WifiTransferSheet(
                container = container,
                onDismiss = {
                    container.wifiTransferServer.stop()
                    showWifiSheet = false
                },
            )
        }
    }

    // 抽屉 5：存储空间分析与一键清理缓存
    if (showStorageSheet) {
        ModalBottomSheet(
            onDismissRequest = { showStorageSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = Color.Transparent,
            dragHandle = null,
        ) {
            StorageManagerSheet(
                onCleared = { freedLabel ->
                    feedbackBanner = "已清理临时缓存，释放 $freedLabel ✓"
                },
                onDismiss = { showStorageSheet = false },
            )
        }
    }

    // 抽屉 6：全局单手翻页按键设置（包进全屏 Dialog：置顶于底栏之上不遮挡，且系统返回键直接关闭面板）
    if (showOneHandSheet) {
        Dialog(
            onDismissRequest = { showOneHandSheet = false },
            properties = DialogProperties(
                usePlatformDefaultWidth = false,
                decorFitsSystemWindows = false,
            ),
        ) {
            OneHandQuickSettingsPanel(
                settings = oneHandSettings,
                bookOverride = OneHandBookOverride(),
                isLandscape = false,
                onUpdateGlobal = { transform ->
                    scope.launch { container.preferencesRepository.updateGlobalOneHandSettings(transform) }
                },
                onUpdateBookOverride = {},
                onStartEditPosition = {
                    showOneHandSheet = false
                    feedbackBanner = "提示：打开任意书籍后，可点击侧边「···」进入可视化拖拽定位"
                },
                onResetPosition = {
                    scope.launch {
                        container.preferencesRepository.updateGlobalOneHandSettings {
                            it.withPosition(false, -1f, 0.60f).withPosition(true, -1f, 0.52f)
                        }
                    }
                    feedbackBanner = "已重置横竖屏单手按键默认位置 ✓"
                },
                onDismiss = { showOneHandSheet = false },
            )
        }
    }

    // 抽屉 7：全库备份与无损恢复中心（本地另存 / 系统分享 / 幂等恢复三合一）
    if (showBackupSheet) {
        ModalBottomSheet(
            onDismissRequest = { showBackupSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = Color.Transparent,
            dragHandle = null,
        ) {
            IosBottomSheetContainer(
                title = "全库备份与无损恢复",
                trailingAction = {
                    Text(
                        text = "完成",
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = colors.accent,
                        modifier = Modifier.iosClickable { showBackupSheet = false },
                    )
                },
            ) {
                IosCard(modifier = Modifier.fillMaxWidth()) {
                    SettingsRowItem(
                        icon = Icons.Rounded.SaveAlt,
                        iconTint = Color(0xFF2B7DA8),
                        title = "保存备份到本地",
                        trailingValue = "JSON",
                        onClick = {
                            showBackupSheet = false
                            saveBackupLauncher.launch(container.backupManager.suggestedBackupFileName())
                        },
                    )
                    IosHairlineDivider(modifier = Modifier.padding(start = 58.dp))
                    SettingsRowItem(
                        icon = Icons.Rounded.IosShare,
                        iconTint = Color(0xFF1E9B78),
                        title = "导出并分享备份",
                        trailingValue = "",
                        onClick = {
                            showBackupSheet = false
                            scope.launch {
                                runCatching { container.backupManager.exportBackupAndShare() }
                                    .onSuccess { f -> feedbackBanner = "备份已导出：${f.name}" }
                                    .onFailure { err -> feedbackBanner = "备份导出失败：${err.message}" }
                            }
                        },
                    )
                    IosHairlineDivider(modifier = Modifier.padding(start = 58.dp))
                    SettingsRowItem(
                        icon = Icons.Rounded.Restore,
                        iconTint = Color(0xFF8B6F47),
                        title = "从备份恢复",
                        trailingValue = "",
                        onClick = {
                            showBackupSheet = false
                            restoreBackupPicker.launch(arrayOf("application/json", "*/*"))
                        },
                    )
                    IosHairlineDivider(modifier = Modifier.padding(start = 58.dp))
                    SettingsRowItem(
                        icon = Icons.Rounded.CloudSync,
                        iconTint = Color(0xFF6E5CE6),
                        title = "WebDAV 云同步",
                        trailingValue = "坚果云 / Alist",
                        onClick = {
                            showBackupSheet = false
                            showWebDavSheet = true
                        },
                    )
                }
            }
        }
    }

    // 抽屉 7B：WebDAV 云同步配置与双向同步
    if (showWebDavSheet) {
        ModalBottomSheet(
            onDismissRequest = { showWebDavSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = Color.Transparent,
            dragHandle = null,
        ) {
            WebDavSyncSheet(
                container = container,
                onSyncedBanner = { msg -> feedbackBanner = msg },
                onDismiss = { showWebDavSheet = false },
            )
        }
    }

    // 抽屉 8：示例书库与关于
    if (showAboutSheet) {
        ModalBottomSheet(
            onDismissRequest = { showAboutSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = Color.Transparent,
            dragHandle = null,
        ) {
            IosBottomSheetContainer(
                title = "关于 Lumina 墨韵",
                trailingAction = {
                    Text(
                        text = "完成",
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = colors.accent,
                        modifier = Modifier.iosClickable { showAboutSheet = false },
                    )
                },
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(colors.heroCardSurface)
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = "Lumina 墨韵 v${BuildConfig.VERSION_NAME}",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = colors.labelPrimary,
                        )
                        Text(
                            text = "支持 14 种本地文档与漫画格式",
                            fontSize = 12.5.sp,
                            color = colors.labelSecondary,
                        )
                    }
                    IosCard(modifier = Modifier.fillMaxWidth()) {
                        SettingsRowItem(
                            icon = Icons.Rounded.AutoStories,
                            iconTint = Color(0xFFC85D74),
                            title = "生成内置多格式演示书库",
                            trailingValue = "7 种格式",
                            onClick = {
                                showAboutSheet = false
                                scope.launch {
                                    feedbackBanner = "正在生成并解析演示书库..."
                                    val report = SampleBookGenerator.generateAndVerifyAllFormats(
                                        context = context,
                                        database = container.database,
                                        importManager = container.bookImportManager,
                                    )
                                    feedbackBanner = "已就绪：成功解析 ${report.results.count { it.success }} 种格式书籍"
                                }
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsSectionGroup(
    title: String,
    content: @Composable () -> Unit,
) {
    val colors = LuminaThemeAccess.colors
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = title,
            fontSize = 12.5.sp,
            fontWeight = FontWeight.Medium,
            color = colors.labelSecondary,
            modifier = Modifier.padding(start = 6.dp),
        )
        IosCard(modifier = Modifier.fillMaxWidth()) {
            content()
        }
    }
}

@Composable
private fun SettingsIconBadge(
    icon: ImageVector,
    tint: Color,
) {
    Box(
        modifier = Modifier
            .size(30.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(tint.copy(alpha = 0.14f)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(18.dp))
    }
}

@Composable
private fun SettingsRowItem(
    icon: ImageVector,
    iconTint: Color,
    title: String,
    trailingValue: String,
    leadingSwatch: Color? = null,
    onClick: () -> Unit,
) {
    val colors = LuminaThemeAccess.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .iosClickable(pressedScale = 0.99f, hapticOnClick = true, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 13.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.weight(1f),
        ) {
            SettingsIconBadge(icon, iconTint)
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                color = colors.labelPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (leadingSwatch != null) {
                Box(
                    modifier = Modifier
                        .size(14.dp)
                        .clip(CircleShape)
                        .background(leadingSwatch)
                        .border(0.6.dp, colors.separator, CircleShape),
                )
            }
            if (trailingValue.isNotEmpty()) {
                Text(trailingValue, style = MaterialTheme.typography.bodyMedium, color = colors.labelTertiary)
            }
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                contentDescription = null,
                tint = colors.labelTertiary,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

@Composable
private fun SettingsSwitchRowItem(
    icon: ImageVector,
    iconTint: Color,
    title: String,
    subtitle: String = "",
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    val colors = LuminaThemeAccess.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            modifier = Modifier.weight(1f).padding(end = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SettingsIconBadge(icon, iconTint)
            Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyLarge,
                    color = colors.labelPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (subtitle.isNotEmpty()) {
                    Text(
                        text = subtitle,
                        fontSize = 11.5.sp,
                        color = colors.labelTertiary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        IosSwitch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
