package com.luminareader.feature.reader.quote

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.luminareader.core.designsystem.IosTokens
import com.luminareader.core.designsystem.LuminaThemeAccess
import com.luminareader.core.designsystem.ReaderThemePalette
import com.luminareader.core.designsystem.iosClickable
import kotlinx.coroutines.launch

/**
 * 通用 4 风格金句卡片实时预览弹窗（阅读器划词 / 书内笔记 / 全局笔记中心统一复用）：
 * - 4 套高质感风格即时切换：随主题 / 暖纸 / 素白 / 黑金
 * - 一键直存系统相册（Pictures/LuminaReader）或系统分享高清 PNG
 */
@Composable
fun QuoteCardPreviewDialog(
    quoteText: String,
    noteText: String?,
    bookTitle: String,
    author: String,
    chapterTitle: String,
    palette: ReaderThemePalette,
    onResultToast: (String) -> Unit,
    onDismiss: () -> Unit,
    onCompleted: () -> Unit = onDismiss,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val colors = LuminaThemeAccess.colors
    var selectedTemplate by remember { mutableStateOf(QuoteCardTemplate.FOLLOW_THEME) }
    val previewPalette = remember(selectedTemplate, palette) {
        QuoteCardGenerator.resolveTemplatePalette(selectedTemplate, palette)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.elevatedSurface,
        shape = RoundedCornerShape(IosTokens.CardCornerRadius),
        title = { Text("金句卡片", color = colors.labelPrimary) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    QuoteCardTemplate.entries.forEach { tpl ->
                        val active = selectedTemplate == tpl
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(9.dp))
                                .background(if (active) colors.accent else colors.groupedBackground)
                                .iosClickable(pressedScale = 0.94f, hapticOnClick = true) {
                                    selectedTemplate = tpl
                                }
                                .padding(vertical = 7.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = tpl.label,
                                fontSize = 12.sp,
                                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                                color = if (active) Color.White else colors.labelPrimary,
                            )
                        }
                    }
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(previewPalette.background)
                        .border(0.5.dp, previewPalette.divider, RoundedCornerShape(14.dp))
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = "“",
                        fontSize = 26.sp,
                        color = previewPalette.accent.copy(alpha = 0.65f),
                        lineHeight = 20.sp,
                    )
                    Text(
                        text = quoteText,
                        fontSize = 14.sp,
                        lineHeight = 21.sp,
                        color = previewPalette.text,
                        maxLines = 5,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (!noteText.isNullOrBlank()) {
                        Text(
                            text = "批注 · $noteText",
                            fontSize = 11.sp,
                            color = previewPalette.secondaryText,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(0.5.dp)
                            .background(previewPalette.divider),
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "《$bookTitle》",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                            color = previewPalette.secondaryText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            text = "Lumina 墨韵",
                            fontSize = 10.sp,
                            color = previewPalette.accent,
                        )
                    }
                }
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(
                    onClick = {
                        scope.launch {
                            QuoteCardGenerator.saveToGallery(
                                context = context,
                                quoteText = quoteText,
                                noteText = noteText,
                                bookTitle = bookTitle,
                                author = author,
                                chapterTitle = chapterTitle,
                                palette = palette,
                                template = selectedTemplate,
                            ).onSuccess {
                                onResultToast("已保存至相册")
                                onCompleted()
                            }.onFailure { err ->
                                onResultToast("保存失败：${err.message}")
                            }
                        }
                    },
                ) {
                    Text("存相册", color = colors.labelPrimary)
                }
                TextButton(
                    onClick = {
                        scope.launch {
                            runCatching {
                                QuoteCardGenerator.generateAndShare(
                                    context = context,
                                    quoteText = quoteText,
                                    noteText = noteText,
                                    bookTitle = bookTitle,
                                    author = author,
                                    chapterTitle = chapterTitle,
                                    palette = palette,
                                    template = selectedTemplate,
                                )
                            }.onSuccess {
                                onResultToast("已生成金句长图")
                                onCompleted()
                            }.onFailure { err ->
                                onResultToast("生成失败：${err.message}")
                            }
                        }
                    },
                ) {
                    Text("分享", color = colors.accent, fontWeight = FontWeight.SemiBold)
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消", color = colors.labelSecondary)
            }
        },
    )
}
