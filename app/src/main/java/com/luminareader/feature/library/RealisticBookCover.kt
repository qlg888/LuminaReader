package com.luminareader.feature.library

import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.luminareader.core.database.entity.BookEntity
import com.luminareader.core.datastore.ProceduralCoverStyle
import com.luminareader.core.designsystem.IosCard
import com.luminareader.core.designsystem.LuminaThemeAccess
import com.luminareader.core.designsystem.iosClickable
import java.io.File
import kotlin.math.abs

private data class EditorialCoverPalette(
    val bgTop: Color,
    val bgBottom: Color,
    val titleColor: Color,
    val accentLine: Color,
)

private val EditorialPalettes = listOf(
    EditorialCoverPalette(Color(0xFFF6EFE4), Color(0xFFE7DAC6), Color(0xFF2B221B), Color(0xFFB57B4C)), // 宣纸暖金
    EditorialCoverPalette(Color(0xFF21333B), Color(0xFF132026), Color(0xFFF2ECE1), Color(0xFF7FA6B5)), // 典藏藏青
    EditorialCoverPalette(Color(0xFF3E2F2C), Color(0xFF251B19), Color(0xFFF5E9DC), Color(0xFFD09C72)), // 胡桃木棕
    EditorialCoverPalette(Color(0xFFE4ECE5), Color(0xFFCDDDC9), Color(0xFF1F3024), Color(0xFF567D5E)), // 松烟豆绿
    EditorialCoverPalette(Color(0xFF2C2C38), Color(0xFF1A1A24), Color(0xFFEFEFF5), Color(0xFF8B8EB5)), // 暮霭黛青
    EditorialCoverPalette(Color(0xFFEDE2D3), Color(0xFFDCCBB4), Color(0xFF3B2A1E), Color(0xFF9C5D3B)), // 羊皮古卷
    EditorialCoverPalette(Color(0xFFE3EBF0), Color(0xFFCEDCE5), Color(0xFF1F2F3B), Color(0xFF4F7B99)), // 海盐雾蓝
    EditorialCoverPalette(Color(0xFFF0E4DF), Color(0xFFE0CBC2), Color(0xFF3A241E), Color(0xFFB56652)), // 晚霞陶土
)
// 预构建静态渐变 Brush，300~10,000 本大书库滚屏期间零 Brush 堆分配
private val EditorialBrushes = EditorialPalettes.map { p ->
    Brush.verticalGradient(listOf(p.bgTop, p.bgBottom))
}

val LocalProceduralCoverStyle = compositionLocalOf { ProceduralCoverStyle.MODERN_EDITORIAL }

private val BookCoverShape = RoundedCornerShape(
    topStart = 3.dp,
    bottomStart = 3.dp,
    topEnd = 9.dp,
    bottomEnd = 9.dp,
)
private val EditorialInnerShape = RoundedCornerShape(3.dp)
private val FormatBadgeShape = RoundedCornerShape(5.dp)
private val SpineCreaseBrush = Brush.horizontalGradient(
    0.0f to Color.Black.copy(alpha = 0.28f),
    0.28f to Color.White.copy(alpha = 0.22f),
    0.50f to Color.Black.copy(alpha = 0.14f),
    0.72f to Color.White.copy(alpha = 0.14f),
    1.0f to Color.Transparent,
)

/**
 * Apple Books 级拟真精装书封组件（300~10,000 本大书库极致滚屏优化）：
 * - 零主线程 File.exists()/length() 磁盘 syscall，封面解码 100% 交由 Coil 后台 IO 降采样至 320×448
 * - 复用静态 Shape 与 Brush 常量，滚动期间零对象堆分配
 */
@Composable
fun RealisticBookCover(
    book: BookEntity,
    modifier: Modifier = Modifier,
    elevation: Dp = 4.dp,
    showFormatBadge: Boolean = true,
) {
    val context = LocalContext.current
    val coverPath = book.coverPath?.takeIf { it.isNotBlank() }
    val coverRequest = remember(coverPath) {
        coverPath?.let { path ->
            ImageRequest.Builder(context)
                .data(File(path))
                .size(320, 448)
                .crossfade(140)
                .build()
        }
    }
    val paletteIdx = remember(book.title) {
        abs(book.title.hashCode()) % EditorialPalettes.size
    }
    val palette = EditorialPalettes[paletteIdx]
    val editorialBrush = EditorialBrushes[paletteIdx]
    val coverStyle = LocalProceduralCoverStyle.current

    Box(
        modifier = modifier
            .aspectRatio(0.71f)
            .shadow(
                elevation = elevation,
                shape = BookCoverShape,
                ambientColor = Color.Black.copy(alpha = 0.18f),
                spotColor = Color.Black.copy(alpha = 0.22f),
            )
            .clip(BookCoverShape),
    ) {
        // 轻量出版级精装底图（支持现代排印 / 古籍线装 / 留白艺术 3 套风格，无封面或解码前无缝兜底）
        when (coverStyle) {
            ProceduralCoverStyle.MODERN_EDITORIAL -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(editorialBrush)
                        .padding(start = 13.dp, end = 9.dp, top = 10.dp, bottom = 10.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .border(0.5.dp, palette.accentLine.copy(alpha = 0.42f), EditorialInnerShape)
                            .padding(
                                start = 7.dp,
                                end = 7.dp,
                                top = if (showFormatBadge) 18.dp else 8.dp,
                                bottom = 7.dp,
                            ),
                    ) {
                        Column(
                            modifier = Modifier.fillMaxSize(),
                            verticalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(16.dp)
                                    .height(2.dp)
                                    .background(palette.accentLine),
                            )
                            Text(
                                text = book.title,
                                fontFamily = FontFamily.Serif,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 12.sp,
                                lineHeight = 16.sp,
                                color = palette.titleColor,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = book.author,
                                fontSize = 9.5.sp,
                                color = palette.titleColor.copy(alpha = 0.65f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }

            ProceduralCoverStyle.CLASSIC_THREAD -> {
                // 古籍四眼线装风格：传统靛蓝/宣纸/黛青底 + 右侧装订线 + 左上竖排题签条 + 朱红小印
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(editorialBrush),
                ) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val stitchX = size.width * 0.87f
                        val threadColor = palette.titleColor.copy(alpha = 0.34f)
                        drawLine(threadColor, Offset(stitchX, 0f), Offset(stitchX, size.height), strokeWidth = 1.dp.toPx())
                        val notchRatios = floatArrayOf(0.18f, 0.40f, 0.60f, 0.82f)
                        for (r in notchRatios) {
                            val y = size.height * r
                            drawLine(threadColor, Offset(stitchX, y), Offset(size.width, y), strokeWidth = 1.dp.toPx())
                        }
                    }
                    // 宣纸题签条
                    Column(
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(start = 15.dp, top = 12.dp, bottom = 14.dp)
                            .fillMaxHeight(0.76f)
                            .width(34.dp)
                            .background(Color(0xFFF7F2E7))
                            .border(0.7.dp, Color(0xFF5A4A3A).copy(alpha = 0.55f))
                            .padding(horizontal = 4.dp, vertical = 6.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.SpaceBetween,
                    ) {
                        val verticalChars = remember(book.title) {
                            book.title.trim().take(7).toCharArray().joinToString("\n")
                        }
                        Text(
                            text = verticalChars,
                            fontFamily = FontFamily.Serif,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 10.sp,
                            lineHeight = 12.sp,
                            color = Color(0xFF1F1A17),
                            textAlign = TextAlign.Center,
                        )
                        Box(
                            modifier = Modifier
                                .size(9.dp)
                                .background(Color(0xFFB83B2A)),
                        )
                    }
                    Text(
                        text = book.author,
                        fontSize = 8.5.sp,
                        color = palette.titleColor.copy(alpha = 0.68f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .padding(start = 15.dp, end = 24.dp, bottom = 10.dp),
                    )
                }
            }

            ProceduralCoverStyle.MINIMAL_ART -> {
                // 现代画廊留白艺术风：极简暖白卡纸 + 左下莫兰迪几何色块 + 极轻衬线排版
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color(0xFFF7F4EE)),
                ) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .fillMaxWidth(0.54f)
                            .fillMaxHeight(0.32f)
                            .background(palette.accentLine.copy(alpha = 0.24f)),
                    )
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(start = 16.dp, end = 12.dp, top = if (showFormatBadge) 24.dp else 16.dp, bottom = 14.dp),
                        verticalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = book.title,
                            fontFamily = FontFamily.Serif,
                            fontWeight = FontWeight.Medium,
                            fontSize = 12.5.sp,
                            lineHeight = 17.sp,
                            color = Color(0xFF1E1D1B),
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            Box(
                                modifier = Modifier
                                    .width(18.dp)
                                    .height(2.dp)
                                    .background(palette.accentLine),
                            )
                            Text(
                                text = book.author,
                                fontSize = 9.sp,
                                color = Color(0xFF6B665F),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }

        if (coverRequest != null) {
            AsyncImage(
                model = coverRequest,
                contentDescription = book.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }

        // 拟真书脊立体折痕（复用静态 Brush 零每项分配）
        Box(
            modifier = Modifier
                .fillMaxHeight()
                .fillMaxWidth(0.12f)
                .align(Alignment.CenterStart)
                .background(SpineCreaseBrush),
        )

        // 右上角精简格式徽标（2~4 字符紧凑显示，绝不压挡封内书名）
        if (showFormatBadge) {
            val shortTag = when (book.format.name) {
                "MD", "MARKDOWN" -> "MD"
                else -> book.format.displayName
            }
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 4.dp, end = 4.dp)
                    .clip(FormatBadgeShape)
                    .background(Color.Black.copy(alpha = 0.46f))
                    .padding(horizontal = 5.dp, vertical = 1.5.dp),
            ) {
                Text(
                    text = shortTag,
                    fontSize = 8.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White,
                    maxLines = 1,
                )
            }
        }

        // 喜爱置顶徽标
        if (book.isPinned) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(start = 10.dp, top = 5.dp)
                    .size(18.dp)
                    .clip(CircleShape)
                    .background(Color(0xDCC85D74)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.PushPin,
                    contentDescription = "已置顶",
                    tint = Color.White,
                    modifier = Modifier.size(11.dp),
                )
            }
        }

        // 已读完柔和翡翠徽标（位于右下角，与右上格式标互不冲突）
        if (book.isFinished || book.readingProgress >= 0.99f) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(bottom = 5.dp, end = 5.dp)
                    .size(18.dp)
                    .clip(CircleShape)
                    .background(Color(0xE01E9B78)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = "已读完",
                    tint = Color.White,
                    modifier = Modifier.size(11.dp),
                )
            }
        }

        // 书架封底 2dp 极细阅读进度微光条（仅在读状态显示，一眼直观辨识阅读进度）
        if (!book.isFinished && book.readingProgress in 0.01f..0.989f) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(2.5.dp)
                    .background(Color.Black.copy(alpha = 0.16f)),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxHeight()
                        .fillMaxWidth(book.readingProgress.coerceIn(0.04f, 1f))
                        .background(Color(0xE6FFFFFF)),
                )
            }
        }

        // 精致 0.5dp 边缘高光
        Box(
            modifier = Modifier
                .fillMaxSize()
                .border(0.5.dp, Color.White.copy(alpha = 0.28f), BookCoverShape),
        )
    }
}

/**
 * 3 列拟真书架单元格。
 */
@Composable
fun ShelfGridBookItem(
    book: BookEntity,
    onOpenBook: () -> Unit,
    onOpenMenu: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LuminaThemeAccess.colors
    val progressPct = (book.readingProgress * 100f).toInt().coerceIn(0, 100)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .iosClickable(pressedScale = 0.96f, hapticOnClick = true, onClick = onOpenBook),
        verticalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        RealisticBookCover(
            book = book,
            modifier = Modifier.fillMaxWidth(),
        )

        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = book.title,
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontWeight = FontWeight.Medium,
                    fontSize = 13.sp,
                    lineHeight = 17.sp,
                ),
                color = colors.labelPrimary,
                minLines = 2,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = if (progressPct > 0) "已读 $progressPct%" else "未读",
                    style = MaterialTheme.typography.labelMedium.copy(fontSize = 11.sp),
                    color = if (progressPct > 0) colors.accent else colors.labelTertiary,
                    maxLines = 1,
                )
                Icon(
                    imageVector = Icons.Rounded.MoreHoriz,
                    contentDescription = "书籍选项",
                    tint = colors.labelTertiary,
                    modifier = Modifier
                        .size(20.dp)
                        .clip(CircleShape)
                        .iosClickable(pressedScale = 0.9f, onClick = onOpenMenu)
                        .padding(2.dp),
                )
            }
        }
    }
}

/**
 * 杂志风列表项（左封右文 + 极细 iOS 进度条 + 分组/编码/字数元信息）。
 */
@Composable
fun MagazineListBookItem(
    book: BookEntity,
    onOpenBook: () -> Unit,
    onOpenMenu: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LuminaThemeAccess.colors
    val progressPct = (book.readingProgress * 100f).toInt().coerceIn(0, 100)

    IosCard(
        modifier = modifier
            .fillMaxWidth()
            .iosClickable(pressedScale = 0.98f, hapticOnClick = true, onClick = onOpenBook),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RealisticBookCover(
                book = book,
                modifier = Modifier.width(64.dp),
                elevation = 5.dp,
                showFormatBadge = false,
            )

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Top,
                ) {
                    Text(
                        text = book.title,
                        style = MaterialTheme.typography.titleMedium.copy(fontSize = 16.sp),
                        color = colors.labelPrimary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Icon(
                        imageVector = Icons.Rounded.MoreHoriz,
                        contentDescription = "书籍选项",
                        tint = colors.labelTertiary,
                        modifier = Modifier
                            .size(24.dp)
                            .clip(CircleShape)
                            .iosClickable(onClick = onOpenMenu)
                            .padding(2.dp),
                    )
                }

                Text(
                    text = "${book.author} · ${book.format.displayName} · ${book.totalChapters} 章/页",
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.labelSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )

                // iOS 极细进度条
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(3.5.dp)
                            .clip(CircleShape)
                            .background(colors.separator.copy(alpha = 0.28f)),
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxHeight()
                                .fillMaxWidth(book.readingProgress.coerceIn(0f, 1f))
                                .clip(CircleShape)
                                .background(colors.accent),
                        )
                    }
                    Text(
                        text = "$progressPct%",
                        style = MaterialTheme.typography.labelMedium,
                        color = colors.labelTertiary,
                    )
                }
            }
        }
    }
}

/**
 * 通过 FileProvider 安全分享本地原始电子书文件给其他设备或应用（微信 / QQ / 邮件 / 网盘等）。
 */
fun shareOriginalBookFile(context: Context, book: BookEntity) {
    val file = File(book.filePath)
    if (!file.exists()) {
        Toast.makeText(context, "本地书源文件不存在，无法分享", Toast.LENGTH_SHORT).show()
        return
    }
    runCatching {
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file,
        )
        val mime = when (book.format.name) {
            "TXT" -> "text/plain"
            "EPUB" -> "application/epub+zip"
            "PDF" -> "application/pdf"
            "HTML" -> "text/html"
            "MD" -> "text/markdown"
            "RTF" -> "application/rtf"
            "DOCX" -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
            "CBZ" -> "application/zip"
            else -> "application/octet-stream"
        }
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = mime
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, book.title)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(
            Intent.createChooser(intent, "分享《${book.title}》")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }.onFailure { err ->
        Toast.makeText(context, "分享失败：${err.message}", Toast.LENGTH_SHORT).show()
    }
}
