package com.luminareader.feature.reader.ui

import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.luminareader.core.database.entity.HighlightEntity
import com.luminareader.core.designsystem.IosCard
import com.luminareader.core.designsystem.IosHairlineDivider
import com.luminareader.core.designsystem.IosSegmentedControl
import com.luminareader.core.designsystem.IosTokens
import com.luminareader.core.designsystem.LuminaThemeAccess
import com.luminareader.core.designsystem.ReaderThemePalette
import com.luminareader.core.designsystem.iosClickable
import com.luminareader.core.model.HighlightColor
import com.luminareader.core.model.HighlightStyle
import com.luminareader.feature.reader.engine.PaginatedPage
import com.luminareader.feature.reader.quote.QuoteCardPreviewDialog
import kotlin.math.roundToInt

/**
 * 长按正文呼出的 iOS 黑底胶囊菜单 + 划词起止微调 + 本页已有划线原地管理浮层。
 */
@Composable
fun SelectionHighlightOverlay(
    page: PaginatedPage,
    bookTitle: String,
    author: String,
    palette: ReaderThemePalette,
    pageHighlights: List<HighlightEntity> = emptyList(),
    onSaveHighlight: (selectedText: String, note: String?, color: HighlightColor, style: HighlightStyle) -> Unit,
    onUpdateHighlight: (HighlightEntity) -> Unit = {},
    onDeleteHighlight: (Long) -> Unit = {},
    onToast: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val colors = LuminaThemeAccess.colors

    val sentences = remember(page) {
        page.plainText
            .replace("\r\n", "\n")
            .split(Regex("(?<=[。！？!?][”’」』）)])|(?<=[。！？!?])(?![”’」』）)])|(?<=\\n)"))
            .map { it.trim() }
            .filter { it.length >= 2 }
            .ifEmpty { listOf(page.plainText.trim()).filter { it.isNotEmpty() } }
    }

    var activeMode by remember { mutableIntStateOf(0) } // 0=划词, 1=本页划线
    var selectedIndices by remember(sentences) {
        mutableStateOf(if (sentences.isNotEmpty()) setOf(0) else emptySet())
    }
    var activeColor by remember { mutableStateOf(HighlightColor.YELLOW) }
    var activeStyle by remember { mutableStateOf(HighlightStyle.MARKER) }
    var showNoteDialog by remember { mutableStateOf(false) }
    var noteDraft by remember { mutableStateOf("") }
    var showQuotePreviewDialog by remember { mutableStateOf(false) }
    var showDictionaryDialog by remember { mutableStateOf(false) }
    var editingExisting by remember { mutableStateOf<HighlightEntity?>(null) }

    val rawSelectedText = remember(sentences, selectedIndices) {
        selectedIndices.sorted().mapNotNull { sentences.getOrNull(it) }.joinToString("")
    }

    // 起止字词精确微调区间（当所选句子变化时自动重置为整段）
    var charRange by remember(rawSelectedText) {
        mutableStateOf(0f..rawSelectedText.length.coerceAtLeast(1).toFloat())
    }
    LaunchedEffect(pageHighlights.size) {
        if (pageHighlights.isEmpty() && activeMode == 1) activeMode = 0
    }

    val selectedText = remember(rawSelectedText, charRange) {
        if (rawSelectedText.isEmpty()) ""
        else {
            val s = charRange.start.roundToInt().coerceIn(0, (rawSelectedText.length - 1).coerceAtLeast(0))
            val e = charRange.endInclusive.roundToInt().coerceIn(s + 1, rawSelectedText.length)
            rawSelectedText.substring(s, e).trim()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.48f))
            .iosClickable(pressedScale = 1f, pressedAlpha = 1f, onClick = onDismiss)
            .padding(horizontal = 18.dp, vertical = 42.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .iosClickable(pressedScale = 1f, pressedAlpha = 1f) { /* 消费点击避免穿透关闭 */ },
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // 1. iOS 黑底胶囊悬浮菜单（划词模式显示）
            if (activeMode == 0) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .shadow(16.dp, RoundedCornerShape(22.dp))
                        .clip(RoundedCornerShape(22.dp))
                        .background(Color(0xF21C1C1E))
                        .border(0.5.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(22.dp))
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            HighlightColor.entries.forEach { hlColor ->
                                val solid = Color(hlColor.hexArgb).copy(alpha = 1f)
                                val isSelected = activeColor == hlColor
                                Box(
                                    modifier = Modifier
                                        .size(26.dp)
                                        .clip(CircleShape)
                                        .background(solid)
                                        .border(
                                            width = if (isSelected) 2.5.dp else 0.5.dp,
                                            color = if (isSelected) Color.White else Color.Transparent,
                                            shape = CircleShape,
                                        )
                                        .iosClickable(pressedScale = 0.9f, hapticOnClick = true) {
                                            activeColor = hlColor
                                            if (selectedText.isNotBlank()) {
                                                onSaveHighlight(selectedText, null, hlColor, activeStyle)
                                                onDismiss()
                                            }
                                        },
                                )
                            }
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            HighlightStyle.entries.forEach { st ->
                                val isSt = activeStyle == st
                                Text(
                                    text = st.label,
                                    fontSize = 11.sp,
                                    color = if (isSt) Color.Black else Color(0xFFD1D1D6),
                                    fontWeight = if (isSt) FontWeight.SemiBold else FontWeight.Normal,
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .background(if (isSt) Color.White else Color.White.copy(alpha = 0.12f))
                                        .iosClickable(pressedScale = 0.94f) { activeStyle = st }
                                        .padding(horizontal = 8.dp, vertical = 4.dp),
                                )
                            }
                        }
                    }

                    Box(modifier = Modifier.fillMaxWidth().height(0.5.dp).background(Color.White.copy(alpha = 0.12f)))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceAround,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        CapsuleAction(Icons.Rounded.EditNote, "写批注") {
                            if (selectedText.isNotBlank()) showNoteDialog = true
                        }
                        CapsuleAction(Icons.AutoMirrored.Rounded.MenuBook, "词典") {
                            if (selectedText.isNotBlank()) {
                                showDictionaryDialog = true
                            }
                        }
                        CapsuleAction(Icons.Rounded.ContentCopy, "复制") {
                            if (selectedText.isNotBlank()) {
                                val cm = context.getSystemService(ClipboardManager::class.java)
                                cm?.setPrimaryClip(ClipData.newPlainText("LuminaQuote", selectedText))
                                onToast("已复制")
                                onDismiss()
                            }
                        }
                        CapsuleAction(Icons.Rounded.Share, "金句卡") {
                            if (selectedText.isNotBlank()) {
                                showQuotePreviewDialog = true
                            }
                        }
                    }
                }
            }

            // 2. 句段选词 + 起止微调 / 本页已有划线管理卡片
            IosCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (pageHighlights.isNotEmpty()) {
                            Box(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                                IosSegmentedControl(
                                    items = listOf("划词", "本页划线 (${pageHighlights.size})"),
                                    selectedIndex = activeMode,
                                    onSelected = { activeMode = it },
                                )
                            }
                        } else {
                            Text(
                                text = "已选 ${selectedText.length} 字",
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = colors.labelSecondary,
                            )
                        }
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "关闭",
                            tint = colors.labelTertiary,
                            modifier = Modifier
                                .size(20.dp)
                                .iosClickable(onClick = onDismiss),
                        )
                    }

                    Spacer(modifier = Modifier.height(10.dp))
                    IosHairlineDivider()
                    Spacer(modifier = Modifier.height(8.dp))

                    if (activeMode == 0) {
                        // 起止字词精确微调区（长度 >= 4 时展示）
                        if (rawSelectedText.length >= 4) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(colors.groupedBackground)
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Text("起止微调", fontSize = 11.sp, color = colors.labelTertiary)
                                    Text("${selectedText.length} 字", fontSize = 11.sp, color = colors.accent)
                                }
                                Text(
                                    text = selectedText,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = colors.labelPrimary,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                RangeSlider(
                                    value = charRange,
                                    onValueChange = { next ->
                                        val minGap = 1f
                                        if (next.endInclusive - next.start >= minGap) {
                                            charRange = next
                                        }
                                    },
                                    valueRange = 0f..rawSelectedText.length.toFloat(),
                                    colors = SliderDefaults.colors(
                                        thumbColor = colors.accent,
                                        activeTrackColor = colors.accent,
                                    ),
                                    modifier = Modifier.height(32.dp),
                                )
                            }
                            Spacer(modifier = Modifier.height(8.dp))
                        }

                        LazyColumn(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 110.dp, max = 260.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            itemsIndexed(sentences) { idx, sentence ->
                                val isSelected = idx in selectedIndices
                                val hlBg = if (isSelected) Color(activeColor.hexArgb) else Color.Transparent
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(hlBg)
                                        .border(
                                            width = 0.5.dp,
                                            color = if (isSelected) Color(activeColor.hexArgb).copy(alpha = 0.9f) else colors.separator,
                                            shape = RoundedCornerShape(10.dp),
                                        )
                                        .iosClickable(pressedScale = 0.98f, hapticOnClick = true) {
                                            selectedIndices = if (isSelected && selectedIndices.size > 1) {
                                                selectedIndices - idx
                                            } else {
                                                selectedIndices + idx
                                            }
                                        }
                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                                ) {
                                    Text(
                                        text = sentence,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = colors.labelPrimary,
                                        maxLines = 4,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    } else {
                        // 本页已有划线原地改色 / 编注 / 删除列表
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 120.dp, max = 320.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            items(pageHighlights, key = { it.id }) { hl ->
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(colors.groupedBackground)
                                        .padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Text(
                                        text = hl.selectedText,
                                        fontSize = 14.sp,
                                        color = colors.labelPrimary,
                                        maxLines = 3,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    if (!hl.note.isNullOrBlank()) {
                                        Text(
                                            text = hl.note,
                                            fontSize = 12.sp,
                                            color = colors.labelSecondary,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            HighlightColor.entries.forEach { c ->
                                                val chosen = hl.color == c
                                                Box(
                                                    modifier = Modifier
                                                        .size(20.dp)
                                                        .clip(CircleShape)
                                                        .background(Color(c.hexArgb).copy(alpha = 1f))
                                                        .border(
                                                            width = if (chosen) 2.dp else 0.5.dp,
                                                            color = if (chosen) colors.labelPrimary else Color.Transparent,
                                                            shape = CircleShape,
                                                        )
                                                        .iosClickable(pressedScale = 0.9f, hapticOnClick = true) {
                                                            onUpdateHighlight(hl.copy(color = c))
                                                        },
                                                )
                                            }
                                        }
                                        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                                            Icon(
                                                imageVector = Icons.Rounded.EditNote,
                                                contentDescription = "编辑批注",
                                                tint = colors.labelSecondary,
                                                modifier = Modifier
                                                    .size(20.dp)
                                                    .iosClickable(hapticOnClick = true) {
                                                        editingExisting = hl
                                                        noteDraft = hl.note.orEmpty()
                                                    },
                                            )
                                            Icon(
                                                imageVector = Icons.Rounded.DeleteOutline,
                                                contentDescription = "删除划线",
                                                tint = colors.destructive,
                                                modifier = Modifier
                                                    .size(20.dp)
                                                    .iosClickable(hapticOnClick = true) {
                                                        onDeleteHighlight(hl.id)
                                                    },
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showDictionaryDialog && selectedText.isNotBlank()) {
        InAppDictionaryDialog(
            queryText = selectedText,
            onToast = onToast,
            onDismiss = { showDictionaryDialog = false },
        )
    }

    if (showQuotePreviewDialog) {
        QuoteCardPreviewDialog(
            quoteText = selectedText,
            noteText = noteDraft.takeIf { it.isNotBlank() },
            bookTitle = bookTitle,
            author = author,
            chapterTitle = page.chapterTitle,
            palette = palette,
            onResultToast = onToast,
            onDismiss = { showQuotePreviewDialog = false },
            onCompleted = {
                showQuotePreviewDialog = false
                onDismiss()
            },
        )
    }

    if (showNoteDialog || editingExisting != null) {
        val targetExisting = editingExisting
        val previewSnippet = targetExisting?.selectedText ?: selectedText
        AlertDialog(
            onDismissRequest = {
                showNoteDialog = false
                editingExisting = null
            },
            containerColor = colors.elevatedSurface,
            shape = RoundedCornerShape(IosTokens.CardCornerRadius),
            title = { Text(if (targetExisting != null) "编辑批注" else "添加批注", color = colors.labelPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "「${previewSnippet.take(64)}${if (previewSnippet.length > 64) "…" else ""}」",
                        style = MaterialTheme.typography.labelMedium,
                        color = colors.labelSecondary,
                    )
                    OutlinedTextField(
                        value = noteDraft,
                        onValueChange = { noteDraft = it },
                        placeholder = { Text("输入批注...") },
                        minLines = 3,
                        maxLines = 5,
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (targetExisting != null) {
                            onUpdateHighlight(targetExisting.copy(note = noteDraft.trim().takeIf { it.isNotEmpty() }))
                            editingExisting = null
                        } else {
                            onSaveHighlight(selectedText, noteDraft, activeColor, activeStyle)
                            showNoteDialog = false
                            onDismiss()
                        }
                    }
                ) {
                    Text("保存", color = colors.accent, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        showNoteDialog = false
                        editingExisting = null
                    }
                ) {
                    Text("取消", color = colors.labelSecondary)
                }
            },
        )
    }
}

@Composable
private fun CapsuleAction(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
) {
    Column(
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .iosClickable(pressedScale = 0.92f, hapticOnClick = true, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Icon(icon, contentDescription = label, tint = Color.White, modifier = Modifier.size(19.dp))
        Text(label, fontSize = 11.sp, color = Color(0xFFE5E5EA))
    }
}
