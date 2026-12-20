package com.luminareader.core.font

import com.luminareader.core.model.ChineseConversionMode
import com.luminareader.core.model.ReadingConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class TypographyTextProcessorTest {

    @Test
    fun panguSpacingInsertsBetweenCjkAndLatinOrDigits() {
        assertEquals("使用 Kotlin2.4 构建 Android 阅读器", TypographyTextProcessor.applyPanguSpacing("使用Kotlin2.4构建Android阅读器"))
        assertEquals("第 12 章进度 85%", TypographyTextProcessor.applyPanguSpacing("第12章进度85%"))
    }

    @Test
    fun panguSpacingPureCjkReturnsSameInstanceZeroAlloc() {
        val pureChinese = "春眠不觉晓，处处闻啼鸟。"
        val result = TypographyTextProcessor.applyPanguSpacing(pureChinese)
        assertSame(pureChinese, result)
    }

    @Test
    fun chineseConverterHandlesPhrasesAndCharactersBidirectionally() {
        val simplified = "他在阅读器里发现软件界面很极简，之后整理了头发。"
        val traditional = ChineseConverter.toTraditional(simplified)
        assertEquals("他在閱讀器裡發現軟體介面很極簡，之後整理了頭髮。", traditional)
        assertEquals("他在阅读器里发现软件界面很极简，之后整理了头发。", ChineseConverter.toSimplified(traditional))
    }

    @Test
    fun preprocessPipelineAppliesReplaceConversionAndPanguInOrder() {
        val cfg = ReadingConfig(
            chineseConversionMode = ChineseConversionMode.TO_TRADITIONAL,
            panguSpacingEnabled = true,
        )
        val out = TypographyTextProcessor.preprocessText(
            rawText = "请访问[广告]Lumina阅读器2026版",
            config = cfg,
            replacePipeline = { it.replace("[广告]", "") },
        )
        assertEquals("請訪問 Lumina 閱讀器 2026 版", out)
    }

    @Test
    fun chineseConverterProtectsIdentityAndDisambiguatedPhrases() {
        val src = "皇后与太后从未干涉千里之外的邻里，白发老人吃着饼干举杯干杯。"
        val trad = ChineseConverter.toTraditional(src)
        assertEquals("皇后與太后從未干涉千里之外的鄰里，白髮老人吃著餅乾舉杯乾杯。", trad)
        assertEquals(src, ChineseConverter.toSimplified(trad))
    }
}
