package com.luminareader.feature.reader.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PointMode
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.luminareader.core.database.entity.HighlightEntity
import com.luminareader.core.designsystem.ReaderThemePalette
import com.luminareader.core.designsystem.iosClickable
import com.luminareader.core.font.TypographyTextProcessor
import com.luminareader.core.model.HighlightStyle
import com.luminareader.core.model.PaperTextureStyle
import com.luminareader.core.model.ReadingConfig
import com.luminareader.feature.reader.engine.PageRenderItem
import com.luminareader.feature.reader.engine.PaginatedPage
import java.io.File

/**
 * 单页精准渲染视图（与 ChapterPaginator 使用完全一致的字号/行距/页边距参数，确保零裁断）。
 * 同时支持实时渲染本页的 4 色划线批注与 TTS 当前朗读句高亮！
 */
@Composable
fun ReaderSinglePageCanvas(
    page: PaginatedPage?,
    bookTitle: String = "",
    totalPagesInChapter: Int,
    overallProgressPercent: Int,
    clockText: String,
    batteryPercent: Int,
    config: ReadingConfig,
    palette: ReaderThemePalette,
    chineseFontFamily: FontFamily,
    topSafeInsetDp: Dp = 28.dp,
    bottomSafeInsetDp: Dp = 14.dp,
    horizontalCutoutInsetDp: Dp = 0.dp,
    extraSymmetricSideClearanceDp: Dp = 0.dp,
    extraBottomClearanceDp: Dp = 0.dp,
    maxContentWidthDp: Dp = 680.dp,
    backgroundImageFile: File? = null,
    chapterHighlights: List<HighlightEntity> = emptyList(),
    ttsHighlightSentence: String? = null,
    searchHighlightQuery: String? = null,
    isBookmarked: Boolean = false,
    onImageClick: ((localPath: String, caption: String?) -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val context = LocalContext.current
    val baseStyle = remember(
        chineseFontFamily,
        config.fontSizeSp,
        config.lineHeightMultiplier,
        config.letterSpacingEm,
        config.fontWeight,
        palette.text,
    ) {
        TextStyle(
            fontFamily = chineseFontFamily,
            fontSize = config.fontSizeSp.sp,
            lineHeight = (config.fontSizeSp * config.lineHeightMultiplier).sp,
            letterSpacing = config.letterSpacingEm.em,
            fontWeight = FontWeight(config.fontWeight.coerceIn(100, 900)),
            textAlign = TextAlign.Start,
            lineBreak = LineBreak.Paragraph,
            color = palette.text,
        )
    }
    val headingStyle = remember(baseStyle, config.fontSizeSp, config.fontWeight) {
        baseStyle.copy(
            fontSize = (config.fontSizeSp * 1.24f).coerceAtMost(38f).sp,
            lineHeight = (config.fontSizeSp * 1.24f * 1.40f).sp,
            fontWeight = FontWeight((config.fontWeight + 180).coerceAtMost(800)),
            textAlign = TextAlign.Start,
        )
    }
    val quoteStyle = remember(baseStyle, config.fontSizeSp, config.lineHeightMultiplier, palette.secondaryText) {
        baseStyle.copy(
            fontSize = (config.fontSizeSp * 0.94f).sp,
            lineHeight = (config.fontSizeSp * 0.94f * config.lineHeightMultiplier).sp,
            textAlign = TextAlign.Start,
            color = palette.secondaryText,
        )
    }
    val codeStyle = remember(config.fontSizeSp, palette.text) {
        TextStyle(
            fontFamily = FontFamily.Monospace,
            fontSize = (config.fontSizeSp * 0.84f).coerceAtLeast(11f).sp,
            lineHeight = (config.fontSizeSp * 0.84f * 1.45f).sp,
            textAlign = TextAlign.Start,
            color = palette.text,
        )
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(palette.background),
    ) {
        if (backgroundImageFile != null) {
            AsyncImage(
                model = backgroundImageFile,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                alpha = if (palette.isDark) 0.22f else 0.35f,
                modifier = Modifier.fillMaxSize(),
            )
        } else if (config.paperTexture != PaperTextureStyle.NONE) {
            ProceduralPaperTextureOverlay(
                style = config.paperTexture,
                tint = palette.text,
                modifier = Modifier.fillMaxSize(),
            )
        }

        // 严格镜像对称的左右页边距（强制取左右均值 + 横屏挖孔对称补齐 + 单手窄条对称避让留白，确保视觉中轴线绝对居中且零挡字！）
        val symmetricSidePadDp = ((config.marginStartDp + config.marginEndDp) / 2f).dp +
            horizontalCutoutInsetDp +
            extraSymmetricSideClearanceDp
        val balancedTopSafeDp = maxOf(topSafeInsetDp, 24.dp)
        val balancedBottomSafeDp = maxOf(bottomSafeInsetDp, 18.dp)
        val effectiveTopPad = balancedTopSafeDp + if (config.showMinimalFooter) 30.dp else 14.dp
        val effectiveBottomPad = balancedBottomSafeDp + (if (config.showMinimalFooter) 32.dp else 14.dp) + extraBottomClearanceDp
        val extraTopPad = (config.marginTopDp - 36f).coerceAtLeast(0f).dp
        val extraBottomPad = (config.marginBottomDp - 32f).coerceAtLeast(0f).dp

        // 居中大屏宽限容器（横屏/宽屏单栏模式下仍严格居中在 680dp 黄金版心内，绝不偏左或拉散）
        Box(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxSize()
                .widthIn(max = maxContentWidthDp),
        ) {
            // 顶部极淡居中单行页眉（章节第 1 页显示书名避免与大标题重复；第 2 页起显示盘古之白章名）
            if (config.showMinimalFooter && page != null) {
                val rawHeader = if (page.pageIndex == 0 && bookTitle.isNotBlank()) {
                    bookTitle
                } else {
                    page.chapterTitle
                }
                val headerText = remember(rawHeader, config.panguSpacingEnabled) {
                    if (config.panguSpacingEnabled) TypographyTextProcessor.applyPanguSpacing(rawHeader) else rawHeader
                }
                Text(
                    text = headerText,
                    fontSize = 11.sp,
                    letterSpacing = 0.04.em,
                    color = palette.secondaryText.copy(alpha = 0.58f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .padding(horizontal = symmetricSidePadDp)
                        .padding(top = balancedTopSafeDp + 8.dp),
                )
            }

            // 右上角极简书签丝带（仅当当前页已收藏书签时浮现，Apple Books 风格燕尾丝带）
            if (isBookmarked && page != null) {
                val ribbonColor = Color(0xFFD94A3D).copy(alpha = if (palette.isDark) 0.78f else 0.84f)
                Canvas(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(end = symmetricSidePadDp, top = balancedTopSafeDp)
                        .size(width = 11.dp, height = 18.dp),
                ) {
                    val path = Path().apply {
                        moveTo(0f, 0f)
                        lineTo(size.width, 0f)
                        lineTo(size.width, size.height)
                        lineTo(size.width * 0.5f, size.height * 0.72f)
                        lineTo(0f, size.height)
                        close()
                    }
                    drawPath(path = path, color = ribbonColor)
                }
            }

            // 正文视口区（严格左右对称边距 + 两端对齐 Justify + 上下安全区对称呼吸留白）
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(
                        top = effectiveTopPad + extraTopPad,
                        bottom = effectiveBottomPad + extraBottomPad,
                        start = symmetricSidePadDp,
                        end = symmetricSidePadDp,
                    ),
            ) {
            page?.items?.forEach { item ->
                when (item) {
                    is PageRenderItem.TextChunk -> {
                        val textStyle = when {
                            item.isHeading -> headingStyle
                            item.isQuote -> quoteStyle
                            item.isCode -> codeStyle
                            else -> baseStyle
                        }
                        val blockModifier = when {
                            item.isQuote -> Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(topEnd = 8.dp, bottomEnd = 8.dp))
                                .background(palette.text.copy(alpha = if (palette.isDark) 0.07f else 0.045f))
                                .drawWithCache {
                                    val barW = 2.5.dp.toPx()
                                    val barColor = palette.accent.copy(alpha = if (palette.isDark) 0.60f else 0.48f)
                                    onDrawBehind {
                                        drawRect(
                                            color = barColor,
                                            topLeft = Offset.Zero,
                                            size = Size(barW, size.height),
                                        )
                                    }
                                }
                                .padding(start = 13.dp, end = 11.dp, top = 7.dp, bottom = 7.dp)
                            item.isCode -> Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(palette.text.copy(alpha = if (palette.isDark) 0.09f else 0.055f))
                                .padding(horizontal = 12.dp, vertical = 8.dp)
                            else -> Modifier.fillMaxWidth()
                        }

                        val decorated = remember(
                            item.annotatedText,
                            chapterHighlights,
                            ttsHighlightSentence,
                            searchHighlightQuery,
                            palette.accent,
                            palette.isDark,
                        ) {
                            decorateTextWithHighlightsAndTts(
                                source = item.annotatedText,
                                highlights = chapterHighlights,
                                ttsSentence = ttsHighlightSentence,
                                ttsBgColor = palette.accent.copy(alpha = 0.24f),
                                searchQuery = searchHighlightQuery,
                                isDarkTheme = palette.isDark,
                            )
                        }
                        val decoratedText = decorated.annotated
                        val underlineSpans = decorated.lineSpans
                        var textLayoutResult by remember(decoratedText, underlineSpans) {
                            mutableStateOf<TextLayoutResult?>(null)
                        }
                        val underlineDrawModifier = if (underlineSpans.isNotEmpty()) {
                            Modifier.drawBehind {
                                val layout = textLayoutResult ?: return@drawBehind
                                val textLen = layout.layoutInput.text.length
                                if (textLen <= 0) return@drawBehind
                                val straightStrokePx = 1.8.dp.toPx()
                                val wavyStrokePx = 1.55.dp.toPx()
                                val waveHalfPeriodPx = 3.4.dp.toPx()
                                val waveAmpPx = 1.55.dp.toPx()
                                val bottomOffsetPx = 1.5.dp.toPx()

                                for (span in underlineSpans) {
                                    val s = span.start.coerceIn(0, textLen - 1)
                                    val e = (span.end - 1).coerceIn(s, textLen - 1)
                                    val startLine = layout.getLineForOffset(s)
                                    val endLine = layout.getLineForOffset(e)
                                    for (line in startLine..endLine) {
                                        val xStart = if (line == startLine) {
                                            layout.getBoundingBox(s).left
                                        } else {
                                            layout.getLineLeft(line)
                                        }
                                        val xEnd = if (line == endLine) {
                                            layout.getBoundingBox(e).right
                                        } else {
                                            layout.getLineRight(line)
                                        }
                                        if (xEnd <= xStart + 1f) continue
                                        val yBase = (layout.getLineBottom(line) - bottomOffsetPx)
                                            .coerceAtMost(size.height - 1f)
                                        if (!span.wavy) {
                                            drawLine(
                                                color = span.color,
                                                start = Offset(xStart, yBase),
                                                end = Offset(xEnd, yBase),
                                                strokeWidth = straightStrokePx,
                                                cap = StrokeCap.Round,
                                            )
                                        } else {
                                            val path = Path()
                                            path.moveTo(xStart, yBase)
                                            var curX = xStart
                                            var dir = -1f
                                            while (curX < xEnd) {
                                                val nextX = (curX + waveHalfPeriodPx).coerceAtMost(xEnd)
                                                val midX = (curX + nextX) * 0.5f
                                                val segRatio = (nextX - curX) / waveHalfPeriodPx
                                                path.quadraticTo(
                                                    midX,
                                                    yBase + dir * waveAmpPx * segRatio,
                                                    nextX,
                                                    yBase,
                                                )
                                                curX = nextX
                                                dir = -dir
                                            }
                                            drawPath(
                                                path = path,
                                                color = span.color,
                                                style = Stroke(
                                                    width = wavyStrokePx,
                                                    cap = StrokeCap.Round,
                                                    join = StrokeJoin.Round,
                                                ),
                                            )
                                        }
                                    }
                                }
                            }
                        } else {
                            Modifier
                        }

                        Box(modifier = blockModifier) {
                            // 若用户开启自定义文字描边加粗，先绘微弱描边层增强墨水感
                            if (config.textStrokeWidthPx > 0.05f && !item.isCode) {
                                Text(
                                    text = decoratedText,
                                    style = textStyle.copy(
                                        drawStyle = Stroke(width = config.textStrokeWidthPx),
                                    ),
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                            Text(
                                text = decoratedText,
                                style = textStyle,
                                onTextLayout = { layout ->
                                    if (underlineSpans.isNotEmpty()) {
                                        textLayoutResult = layout
                                    }
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .then(underlineDrawModifier),
                            )
                        }
                        if (item.spacingBelowPx > 0) {
                            val totalSpacingDp = with(density) { item.spacingBelowPx.toDp() }
                            if (item.isHeading && totalSpacingDp >= 10.dp) {
                                // 出版级章节开篇细短横装饰线（完全嵌在原有标题下留白内，不增加任何 1px 分页高度）
                                Spacer(modifier = Modifier.height(6.dp))
                                Box(
                                    modifier = Modifier
                                        .width(28.dp)
                                        .height(1.5.dp)
                                        .clip(CircleShape)
                                        .background(palette.accent.copy(alpha = 0.42f)),
                                )
                                Spacer(modifier = Modifier.height((totalSpacingDp - 7.5.dp).coerceAtLeast(2.dp)))
                            } else {
                                Spacer(modifier = Modifier.height(totalSpacingDp))
                            }
                        }
                    }

                    is PageRenderItem.ImageChunk -> {
                        val heightDp = with(density) { item.heightPx.toDp() }
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(heightDp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                        ) {
                            val imgRequest = remember(item.localPath) {
                                ImageRequest.Builder(context)
                                    .data(File(item.localPath))
                                    .size(1080, 1080)
                                    .crossfade(120)
                                    .build()
                            }
                            AsyncImage(
                                model = imgRequest,
                                contentDescription = item.caption,
                                contentScale = ContentScale.Fit,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .weight(1f)
                                    .clip(RoundedCornerShape(8.dp))
                                    .let { m ->
                                        if (onImageClick != null) {
                                            m.iosClickable(pressedScale = 0.98f, hapticOnClick = true) {
                                                onImageClick(item.localPath, item.caption)
                                            }
                                        } else {
                                            m
                                        }
                                    },
                            )
                            if (!item.caption.isNullOrBlank()) {
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = item.caption,
                                    fontSize = 11.sp,
                                    color = palette.secondaryText,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
        }

            // Apple Books × Kindle 极简对称页脚（等宽数字防抖 + 底部 1.5dp 极细阅读进度微线）
            if (config.showMinimalFooter && page != null) {
                val footerTint = palette.secondaryText.copy(alpha = 0.64f)
                val tabularStyle = remember(footerTint) {
                    TextStyle(
                        fontSize = 11.sp,
                        color = footerTint,
                        fontFeatureSettings = "tnum",
                    )
                }
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .padding(
                            start = symmetricSidePadDp,
                            end = symmetricSidePadDp,
                            bottom = balancedBottomSafeDp + 6.dp,
                        ),
                    verticalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            modifier = Modifier.weight(1f),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(7.dp),
                        ) {
                            MinimalBatteryIcon(percent = batteryPercent, tint = footerTint)
                            Text(text = clockText, style = tabularStyle)
                            Text(
                                text = bookTitle.ifBlank { page.chapterTitle },
                                fontSize = 11.sp,
                                color = footerTint,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(text = "$overallProgressPercent%", style = tabularStyle)
                            Text(text = "${page.pageIndex + 1}/$totalPagesInChapter", style = tabularStyle)
                        }
                    }
                    // 极细 1.5dp 阅读进度微线（克制不抢眼，一眼感知全书进度）
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(1.5.dp)
                            .clip(CircleShape)
                            .background(palette.secondaryText.copy(alpha = 0.14f)),
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxHeight()
                                .fillMaxWidth((overallProgressPercent / 100f).coerceIn(0.01f, 1f))
                                .clip(CircleShape)
                                .background(palette.accent.copy(alpha = 0.42f)),
                        )
                    }
                }
            }
        }
    }
}

/**
 * 程序化纸张肌理覆盖层（使用 drawWithCache 预缓存顶点 + drawPoints 批量提交，零重算开销）。
 */
@Composable
private fun ProceduralPaperTextureOverlay(
    style: PaperTextureStyle,
    tint: Color,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier.drawWithCache {
            when (style) {
                PaperTextureStyle.RICE_PAPER -> {
                    val fiberColor = tint.copy(alpha = 0.038f)
                    val step = 36.dp.toPx()
                    val strokePx = 1.dp.toPx()
                    val lines = ArrayList<Offset>(256)
                    var seed = 1337
                    var y = step * 0.5f
                    while (y < size.height) {
                        var x = step * 0.4f
                        while (x < size.width) {
                            seed = (seed * 1103515245 + 12345) and 0x7FFFFFFF
                            val dx = ((seed % 21) - 10) * 1.4f
                            val dy = (((seed / 23) % 13) - 6) * 0.9f
                            lines.add(Offset(x, y))
                            lines.add(Offset(x + dx, y + dy))
                            x += step
                        }
                        y += step
                    }
                    onDrawBehind {
                        drawPoints(
                            points = lines,
                            pointMode = PointMode.Lines,
                            color = fiberColor,
                            strokeWidth = strokePx,
                            cap = StrokeCap.Round,
                        )
                    }
                }

                PaperTextureStyle.SOFT_DOT_GRID -> {
                    val dotColor = tint.copy(alpha = 0.08f)
                    val spacing = 20.dp.toPx()
                    val diameter = 1.8.dp.toPx()
                    val points = ArrayList<Offset>(512)
                    var y = spacing
                    while (y < size.height) {
                        var x = spacing
                        while (x < size.width) {
                            points.add(Offset(x, y))
                            x += spacing
                        }
                        y += spacing
                    }
                    onDrawBehind {
                        drawPoints(
                            points = points,
                            pointMode = PointMode.Points,
                            color = dotColor,
                            strokeWidth = diameter,
                            cap = StrokeCap.Round,
                        )
                    }
                }

                PaperTextureStyle.NONE -> onDrawBehind { }
            }
        },
    )
}

/**
 * 双栏仿真对开书页渲染器（横屏/平板或开启双栏模式时自动激活，带中缝微弱装订书脊阴影）。
 */
@Composable
fun ReaderDualPageSpreadCanvas(
    leftPage: PaginatedPage?,
    rightPage: PaginatedPage?,
    bookTitle: String,
    totalPagesInChapter: Int,
    overallProgressPercent: Int,
    clockText: String,
    batteryPercent: Int,
    config: ReadingConfig,
    palette: ReaderThemePalette,
    chineseFontFamily: FontFamily,
    topSafeInsetDp: Dp = 28.dp,
    bottomSafeInsetDp: Dp = 14.dp,
    horizontalCutoutInsetDp: Dp = 0.dp,
    extraSymmetricSideClearanceDp: Dp = 0.dp,
    extraBottomClearanceDp: Dp = 0.dp,
    backgroundImageFile: File? = null,
    chapterHighlights: List<HighlightEntity> = emptyList(),
    ttsHighlightSentence: String? = null,
    searchHighlightQuery: String? = null,
    isBookmarked: Boolean = false,
    onImageClick: ((localPath: String, caption: String?) -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    // 双栏对开严格镜像对称：左右栏宽度完全相等、外边距与中缝边距完全对称
    val symmetricOuter = (config.marginStartDp + config.marginEndDp) / 2f
    val symmetricDualConfig = config.copy(
        marginStartDp = symmetricOuter,
        marginEndDp = symmetricOuter,
    )
    Box(modifier = modifier.fillMaxSize().background(palette.background)) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = horizontalCutoutInsetDp + extraSymmetricSideClearanceDp),
        ) {
            Box(modifier = Modifier.weight(1f)) {
                ReaderSinglePageCanvas(
                    page = leftPage,
                    bookTitle = bookTitle,
                    totalPagesInChapter = totalPagesInChapter,
                    overallProgressPercent = overallProgressPercent,
                    clockText = clockText,
                    batteryPercent = batteryPercent,
                    config = symmetricDualConfig,
                    palette = palette,
                    chineseFontFamily = chineseFontFamily,
                    topSafeInsetDp = topSafeInsetDp,
                    bottomSafeInsetDp = bottomSafeInsetDp,
                    horizontalCutoutInsetDp = 0.dp,
                    extraSymmetricSideClearanceDp = 0.dp,
                    extraBottomClearanceDp = extraBottomClearanceDp,
                    maxContentWidthDp = Dp.Unspecified,
                    backgroundImageFile = backgroundImageFile,
                    chapterHighlights = chapterHighlights,
                    ttsHighlightSentence = ttsHighlightSentence,
                    searchHighlightQuery = searchHighlightQuery,
                    isBookmarked = isBookmarked && rightPage == null,
                    onImageClick = onImageClick,
                )
            }
            // 中缝仿真装订折痕光影
            Box(
                modifier = Modifier
                    .width(12.dp)
                    .fillMaxSize()
                    .background(
                        Brush.horizontalGradient(
                            0.0f to Color.Transparent,
                            0.45f to Color.Black.copy(alpha = if (palette.isDark) 0.35f else 0.10f),
                            0.55f to Color.Black.copy(alpha = if (palette.isDark) 0.45f else 0.14f),
                            1.0f to Color.Transparent,
                        )
                    ),
            )
            Box(modifier = Modifier.weight(1f)) {
                ReaderSinglePageCanvas(
                    page = rightPage,
                    bookTitle = bookTitle,
                    totalPagesInChapter = totalPagesInChapter,
                    overallProgressPercent = overallProgressPercent,
                    clockText = clockText,
                    batteryPercent = batteryPercent,
                    config = symmetricDualConfig,
                    palette = palette,
                    chineseFontFamily = chineseFontFamily,
                    topSafeInsetDp = topSafeInsetDp,
                    bottomSafeInsetDp = bottomSafeInsetDp,
                    horizontalCutoutInsetDp = 0.dp,
                    extraSymmetricSideClearanceDp = 0.dp,
                    extraBottomClearanceDp = extraBottomClearanceDp,
                    maxContentWidthDp = Dp.Unspecified,
                    backgroundImageFile = backgroundImageFile,
                    chapterHighlights = chapterHighlights,
                    ttsHighlightSentence = ttsHighlightSentence,
                    searchHighlightQuery = searchHighlightQuery,
                    isBookmarked = isBookmarked,
                    onImageClick = onImageClick,
                )
            }
        }
    }
}

/**
 * 极简细线手绘电池图标（对齐 Koodo Reader 页脚视觉细节）。
 */
@Composable
private fun MinimalBatteryIcon(
    percent: Int,
    tint: Color,
) {
    Canvas(modifier = Modifier.size(width = 21.dp, height = 11.dp)) {
        val strokePx = 1.dp.toPx()
        val bodyW = size.width - 3.dp.toPx()
        val bodyH = size.height
        // 电池外框
        drawRoundRect(
            color = tint,
            topLeft = Offset(0f, 0f),
            size = Size(bodyW, bodyH),
            cornerRadius = CornerRadius(2.2.dp.toPx(), 2.2.dp.toPx()),
            style = Stroke(width = strokePx),
        )
        // 右侧电池正极小凸起
        drawRoundRect(
            color = tint,
            topLeft = Offset(bodyW + 1.dp.toPx(), bodyH * 0.28f),
            size = Size(1.8.dp.toPx(), bodyH * 0.44f),
            cornerRadius = CornerRadius(1.dp.toPx(), 1.dp.toPx()),
        )
        // 内部剩余电量填充
        val pad = 2.dp.toPx()
        val innerMaxW = (bodyW - pad * 2f).coerceAtLeast(0f)
        val fillW = innerMaxW * (percent.coerceIn(5, 100) / 100f)
        drawRoundRect(
            color = tint.copy(alpha = 0.78f),
            topLeft = Offset(pad, pad),
            size = Size(fillW, (bodyH - pad * 2f).coerceAtLeast(0f)),
            cornerRadius = CornerRadius(1.dp.toPx(), 1.dp.toPx()),
        )
    }
}

private data class UnderlineDecorationSpan(
    val start: Int,
    val end: Int,
    val color: Color,
    val wavy: Boolean,
)

private data class DecoratedChunk(
    val annotated: AnnotatedString,
    val lineSpans: List<UnderlineDecorationSpan>,
)

private fun resolveUnderlineStrokeColor(
    hexArgb: Long,
    isDarkTheme: Boolean,
): Color {
    val raw = Color(hexArgb)
    // 浅色纸面下暖阳黄适当压深提纯，确保波浪线与实线清晰锐利
    val isYellow = hexArgb == 0x66FFD60AL
    return if (isYellow && !isDarkTheme) {
        Color(0xFFD99A00)
    } else {
        raw.copy(alpha = if (isDarkTheme) 0.90f else 0.88f)
    }
}

private fun decorateTextWithHighlightsAndTts(
    source: AnnotatedString,
    highlights: List<HighlightEntity>,
    ttsSentence: String?,
    ttsBgColor: Color,
    searchQuery: String? = null,
    isDarkTheme: Boolean,
): DecoratedChunk {
    if (highlights.isEmpty() && ttsSentence.isNullOrBlank() && searchQuery.isNullOrBlank()) {
        return DecoratedChunk(source, emptyList())
    }
    val raw = source.text
    val lineSpans = mutableListOf<UnderlineDecorationSpan>()
    val annotated = buildAnnotatedString {
        append(source)
        for (hl in highlights) {
            val needle = hl.selectedText.trim()
            if (needle.length < 2) continue
            val idx = raw.indexOf(needle)
            if (idx >= 0) {
                val end = (idx + needle.length).coerceAtMost(raw.length)
                when (hl.style) {
                    HighlightStyle.MARKER -> {
                        addStyle(SpanStyle(background = Color(hl.color.hexArgb)), idx, end)
                    }
                    HighlightStyle.UNDERLINE -> {
                        lineSpans.add(
                            UnderlineDecorationSpan(
                                start = idx,
                                end = end,
                                color = resolveUnderlineStrokeColor(hl.color.hexArgb, isDarkTheme),
                                wavy = false,
                            )
                        )
                    }
                    HighlightStyle.WAVY_LINE -> {
                        lineSpans.add(
                            UnderlineDecorationSpan(
                                start = idx,
                                end = end,
                                color = resolveUnderlineStrokeColor(hl.color.hexArgb, isDarkTheme),
                                wavy = true,
                            )
                        )
                    }
                }
            }
        }
        // 书内搜索跳转关键词定位高亮（柔和琥珀光晕，支持同页多处命中）
        val query = searchQuery?.trim()
        if (!query.isNullOrEmpty() && query.length >= 2) {
            val searchBg = if (isDarkTheme) Color(0x73FF9F0A) else Color(0x66FF9500)
            var searchFrom = 0
            while (searchFrom < raw.length) {
                val idx = raw.indexOf(query, startIndex = searchFrom, ignoreCase = true)
                if (idx < 0) break
                val end = (idx + query.length).coerceAtMost(raw.length)
                addStyle(SpanStyle(background = searchBg, fontWeight = FontWeight.SemiBold), idx, end)
                searchFrom = end.coerceAtLeast(idx + 1)
            }
        }
        val speaking = ttsSentence?.trim()
        if (!speaking.isNullOrEmpty() && speaking.length >= 2) {
            val idx = raw.indexOf(speaking)
            if (idx >= 0) {
                val end = (idx + speaking.length).coerceAtMost(raw.length)
                addStyle(SpanStyle(background = ttsBgColor), idx, end)
            }
        }
    }
    return DecoratedChunk(annotated, lineSpans)
}
