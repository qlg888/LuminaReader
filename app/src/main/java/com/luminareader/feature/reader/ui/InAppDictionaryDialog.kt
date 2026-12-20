package com.luminareader.feature.reader.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.net.toUri
import com.luminareader.core.designsystem.IosTokens
import com.luminareader.core.designsystem.LuminaThemeAccess
import com.luminareader.core.designsystem.iosClickable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

private data class ProcessTextTarget(
    val label: String,
    val packageName: String,
    val activityName: String,
)

private data class QuickTranslateResult(
    val translatedText: String,
    val phonetic: String? = null,
    val targetLangLabel: String,
)

/**
 * 阅读器内悬浮查词 / 中英互译弹窗（免跳出浏览器，不打断沉浸阅读流）：
 * - 自动识别中文/外文并执行中↔英即时互译与读音提取
 * - 自动探测系统已装词典 App（欧路 / 有道 / 深蓝 / DeepL 等 `ACTION_PROCESS_TEXT`），支持一键唤起专业词库
 * - 离线时自动保留原文复制与百科兜底入口
 */
@Composable
fun InAppDictionaryDialog(
    queryText: String,
    onToast: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val colors = LuminaThemeAccess.colors
    val cleanedQuery = remember(queryText) { queryText.trim().take(240) }
    val isMostlyChinese = remember(cleanedQuery) {
        val cjk = cleanedQuery.count { ch -> ch.code in 0x4E00..0x9FFF }
        cjk * 2 >= cleanedQuery.length.coerceAtLeast(1)
    }
    var targetLang by remember(isMostlyChinese) {
        mutableStateOf(if (isMostlyChinese) "en" else "zh-CN")
    }
    var loading by remember { mutableStateOf(true) }
    var translateResult by remember { mutableStateOf<QuickTranslateResult?>(null) }
    var errorHint by remember { mutableStateOf<String?>(null) }

    val externalDictApps = remember(context) {
        discoverProcessTextApps(context)
    }

    LaunchedEffect(cleanedQuery, targetLang) {
        if (cleanedQuery.isBlank()) {
            loading = false
            return@LaunchedEffect
        }
        loading = true
        errorHint = null
        translateResult = null
        val res = withContext(Dispatchers.IO) {
            fetchQuickTranslation(cleanedQuery, targetLang)
        }
        res.onSuccess { translateResult = it }
            .onFailure { errorHint = "当前离线或网络受限，可调用本机词典或复制查词" }
        loading = false
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.elevatedSurface,
        shape = RoundedCornerShape(IosTokens.CardCornerRadius),
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("词典与翻译", color = colors.labelPrimary, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(colors.groupedBackground)
                        .iosClickable(pressedScale = 0.94f, hapticOnClick = true) {
                            targetLang = if (targetLang == "zh-CN") "en" else "zh-CN"
                        }
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                ) {
                    Text(
                        text = if (targetLang == "zh-CN") "译为中文" else "译为英文",
                        fontSize = 11.sp,
                        color = colors.accent,
                        fontWeight = FontWeight.Medium,
                    )
                }
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                // 原文卡片
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(colors.groupedBackground)
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = cleanedQuery,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Medium,
                        color = colors.labelPrimary,
                        maxLines = 4,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "${cleanedQuery.length} 字符",
                        fontSize = 11.sp,
                        color = colors.labelTertiary,
                    )
                }

                // 译文结果区
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(colors.cardSurface)
                        .border(0.5.dp, colors.separator, RoundedCornerShape(12.dp))
                        .padding(12.dp),
                ) {
                    val resolvedResult = translateResult
                    when {
                        loading -> {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                    color = colors.accent,
                                )
                                Text("正在查询释义...", fontSize = 13.sp, color = colors.labelSecondary)
                            }
                        }
                        resolvedResult != null -> {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(
                                    text = resolvedResult.translatedText,
                                    fontSize = 15.sp,
                                    lineHeight = 22.sp,
                                    color = colors.labelPrimary,
                                )
                                if (!resolvedResult.phonetic.isNullOrBlank()) {
                                    Text(
                                        text = resolvedResult.phonetic,
                                        fontSize = 12.sp,
                                        color = colors.accent,
                                    )
                                }
                            }
                        }
                        else -> {
                            Text(
                                text = errorHint ?: "暂无释义",
                                fontSize = 13.sp,
                                color = colors.labelSecondary,
                            )
                        }
                    }
                }

                // 系统已装专业词典直达（ACTION_PROCESS_TEXT）
                if (externalDictApps.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("本机词典", fontSize = 11.sp, color = colors.labelTertiary)
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(externalDictApps, key = { "${it.packageName}/${it.activityName}" }) { app ->
                                Box(
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .background(colors.groupedBackground)
                                        .iosClickable(pressedScale = 0.94f, hapticOnClick = true) {
                                            val intent = Intent(Intent.ACTION_PROCESS_TEXT).apply {
                                                type = "text/plain"
                                                putExtra(Intent.EXTRA_PROCESS_TEXT, cleanedQuery)
                                                putExtra(Intent.EXTRA_PROCESS_TEXT_READONLY, true)
                                                setClassName(app.packageName, app.activityName)
                                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                            }
                                            runCatching { context.startActivity(intent) }
                                                .onFailure { onToast("无法打开 ${app.label}") }
                                        }
                                        .padding(horizontal = 11.dp, vertical = 5.dp),
                                ) {
                                    Text(app.label, fontSize = 12.sp, color = colors.labelPrimary, maxLines = 1)
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(
                    onClick = {
                        val copyValue = translateResult?.translatedText ?: cleanedQuery
                        val cm = context.getSystemService(ClipboardManager::class.java)
                        cm?.setPrimaryClip(ClipData.newPlainText("LuminaDict", copyValue))
                        onToast("已复制")
                        onDismiss()
                    },
                ) {
                    Text(if (translateResult != null) "复制译文" else "复制", color = colors.accent, fontWeight = FontWeight.SemiBold)
                }
            }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(
                    onClick = {
                        val keyword = Uri.encode(cleanedQuery.take(36))
                        val intent = Intent(Intent.ACTION_VIEW, "https://baike.baidu.com/item/$keyword".toUri())
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        runCatching { context.startActivity(intent) }
                            .onFailure { onToast("未找到可用浏览器") }
                    },
                ) {
                    Text("百科", color = colors.labelSecondary)
                }
                TextButton(onClick = onDismiss) {
                    Text("关闭", color = colors.labelSecondary)
                }
            }
        },
    )
}

private fun discoverProcessTextApps(context: android.content.Context): List<ProcessTextTarget> {
    val pm = context.packageManager
    val probeIntent = Intent(Intent.ACTION_PROCESS_TEXT).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_PROCESS_TEXT_READONLY, true)
    }
    val resolved = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.queryIntentActivities(probeIntent, PackageManager.ResolveInfoFlags.of(0L))
        } else {
            @Suppress("DEPRECATION")
            pm.queryIntentActivities(probeIntent, 0)
        }
    }.getOrDefault(emptyList())

    return resolved
        .filter { it.activityInfo.packageName != context.packageName }
        .map { ri ->
            ProcessTextTarget(
                label = ri.loadLabel(pm).toString().take(12),
                packageName = ri.activityInfo.packageName,
                activityName = ri.activityInfo.name,
            )
        }
        .distinctBy { it.label }
        .take(6)
}

private fun fetchQuickTranslation(text: String, targetLang: String): Result<QuickTranslateResult> = runCatching {
    val encoded = URLEncoder.encode(text, "UTF-8")
    val endpoint = "https://translate.googleapis.com/translate_a/single?client=gtx&sl=auto&tl=$targetLang&dt=t&dt=rm&q=$encoded"
    val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
        requestMethod = "GET"
        connectTimeout = 5_000
        readTimeout = 6_000
        setRequestProperty("User-Agent", "Mozilla/5.0")
    }
    val raw = try {
        val code = conn.responseCode
        if (code !in 200..299) error("HTTP $code")
        conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
    } finally {
        conn.disconnect()
    }
    val root = JSONArray(raw)
    val sentences = root.optJSONArray(0) ?: error("empty response")
    val sb = StringBuilder()
    var phonetic: String? = null
    for (i in 0 until sentences.length()) {
        val seg = sentences.optJSONArray(i) ?: continue
        val translatedPart = seg.optString(0)
        if (translatedPart.isNotBlank() && translatedPart != "null") {
            sb.append(translatedPart)
        }
        if (phonetic == null && seg.length() >= 4) {
            val rm = seg.optString(3)
            if (rm.isNotBlank() && rm != "null") phonetic = rm
        }
    }
    val finalText = sb.toString().trim()
    require(finalText.isNotEmpty()) { "empty translation" }
    QuickTranslateResult(
        translatedText = finalText,
        phonetic = phonetic,
        targetLangLabel = if (targetLang == "zh-CN") "中文" else "English",
    )
}
