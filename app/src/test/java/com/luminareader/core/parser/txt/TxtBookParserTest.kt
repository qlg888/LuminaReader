package com.luminareader.core.parser.txt

import com.luminareader.core.parser.ParseOptions
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.charset.Charset

class TxtBookParserTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun detectUtf8WithBomAndSplitChapters() = runBlocking {
        val file = tempFolder.newFile("novel_utf8.txt")
        val content = "\uFEFF" + buildString {
            appendLine("第一章 初遇风雪")
            appendLine("风雪夜归人，灯火阑珊处。")
            appendLine("第二章 长安旧梦")
            appendLine("长安一片月，万户捣衣声。")
            appendLine("第三章 沧海桑田")
            appendLine("曾经沧海难为水，除却巫山不是云。")
        }
        file.writeBytes(content.toByteArray(Charsets.UTF_8))

        val parser = TxtBookParser()
        val meta = parser.parseMetadata(file, tempFolder.newFolder("cache1"), ParseOptions())

        assertEquals("UTF-8", meta.encoding)
        assertEquals(3, meta.chapters.size)
        assertEquals("第一章 初遇风雪", meta.chapters[0].title)
        assertEquals("第二章 长安旧梦", meta.chapters[1].title)
        assertEquals("第三章 沧海桑田", meta.chapters[2].title)

        val ch2 = parser.loadChapterContent(file, meta.chapters[1], meta.encoding, tempFolder.root)
        assertTrue(ch2.plainText.contains("长安一片月"))
    }

    @Test
    fun detectGbkChineseEncodingWithoutMojibake() = runBlocking {
        val gbk = Charset.forName("GB18030")
        val file = tempFolder.newFile("novel_gbk.txt")
        val text = buildString {
            appendLine("第1章 江湖夜雨")
            repeat(20) {
                appendLine("桃李春风一杯酒，江湖夜雨十年灯。少年策马过江南，山河依旧在眼前。")
            }
            appendLine("第2章 剑气长虹")
            appendLine("十步杀一人，千里不留行。")
        }
        file.writeBytes(text.toByteArray(gbk))

        val detected = TextCharsetDetector.detect(file)
        assertTrue(
            "Expected GBK/GB18030 family, got ${detected.name()}",
            detected.name().uppercase().contains("GB"),
        )

        val parser = TxtBookParser()
        val meta = parser.parseMetadata(file, tempFolder.newFolder("cache2"), ParseOptions())
        assertEquals(2, meta.chapters.size)
        val ch2 = parser.loadChapterContent(file, meta.chapters[1], meta.encoding, tempFolder.root)
        assertTrue(ch2.plainText.contains("十步杀一人"))
    }

    @Test
    fun customChapterRegexOverridesDefault() = runBlocking {
        val file = tempFolder.newFile("custom_regex.txt")
        val text = buildString {
            appendLine("### 01 启程")
            appendLine("踏上旅途的第一天。")
            appendLine("### 02 抵达")
            appendLine("看见远方的海岸线。")
        }
        file.writeText(text, Charsets.UTF_8)

        val parser = TxtBookParser()
        val meta = parser.parseMetadata(
            file = file,
            cacheDir = tempFolder.newFolder("cache3"),
            options = ParseOptions(customChapterRegex = "^###\\s+\\d+.*$"),
        )
        assertEquals(2, meta.chapters.size)
        assertEquals("### 01 启程", meta.chapters[0].title)
        assertEquals("### 02 抵达", meta.chapters[1].title)
    }

    @Test
    fun detectUtf16LeWithBomAndSeekAccurately() = runBlocking {
        val file = tempFolder.newFile("novel_utf16le.txt")
        val bom = byteArrayOf(0xFF.toByte(), 0xFE.toByte())
        val text = "第一章 星辰\n抬头望见满天星斗。\n第二章 黎明\n东方泛起鱼肚白。\n"
        file.writeBytes(bom + text.toByteArray(Charsets.UTF_16LE))

        val parser = TxtBookParser()
        val meta = parser.parseMetadata(file, tempFolder.newFolder("cache4"), ParseOptions())
        assertEquals("UTF-16LE", meta.encoding)
        assertEquals(2, meta.chapters.size)
        val ch2 = parser.loadChapterContent(file, meta.chapters[1], meta.encoding, tempFolder.root)
        assertTrue(ch2.plainText.contains("东方泛起鱼肚白"))
    }
}
