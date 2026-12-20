package com.luminareader.core.parser

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 专门覆盖书名智能清洗与作者提取的核心规则（不依赖 Android Context）。
 */
class SmartBookTitleCleanerTest {

    @Test
    fun cleansTagsAndExtractsAuthorFromFilename() {
        val result = BookTitleCleaner.clean("《三体》【精校版】_作者：刘慈欣", "本地文档")
        assertEquals("三体", result.first)
        assertEquals("刘慈欣", result.second)
    }

    @Test
    fun preservesRealAuthorWhenAlreadyPresent() {
        val result = BookTitleCleaner.clean("明朝那些事儿[全本完结]-完整版", "当年明月")
        assertEquals("明朝那些事儿", result.first)
        assertEquals("当年明月", result.second)
    }

    @Test
    fun extractsByAuthorForPdfPlaceholder() {
        val result = BookTitleCleaner.clean("Clean Architecture (未删减) by Robert", "PDF 文档")
        assertEquals("Clean Architecture", result.first)
        assertEquals("Robert", result.second)
    }
}
