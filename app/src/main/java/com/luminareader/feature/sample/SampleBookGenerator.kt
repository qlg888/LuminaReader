package com.luminareader.feature.sample

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import com.luminareader.core.parser.BookImportManager
import com.luminareader.core.parser.ImportedBookResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.charset.Charset
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * 阶段二实机自检样本生成器：
 * 在应用私有目录生成真实有效的 GBK 编码 TXT、EPUB 3、DOCX、Markdown、HTML、RTF 与 CBZ 样本，
 * 直接走真实 `BookParserRegistry` + `BookImportManager` 验证全链路解析、防乱码探测与 Room 入库。
 */
object SampleBookGenerator {

    data class BatchVerificationReport(
        val results: List<FormatCheckItem>,
        val importedBooks: List<ImportedBookResult>,
    )

    data class FormatCheckItem(
        val formatLabel: String,
        val success: Boolean,
        val summary: String,
    )

    suspend fun generateAndVerifyAllFormats(
        context: Context,
        database: com.luminareader.core.database.LuminaDatabase,
        importManager: BookImportManager,
    ): BatchVerificationReport = withContext(Dispatchers.IO) {
        val sampleDir = File(context.filesDir, "stage2_samples").apply { mkdirs() }
        val files = listOf(
            "TXT (GB18030 防乱码)" to createGbkTxtSample(sampleDir),
            "EPUB 3 (多级目录)" to createEpubSample(sampleDir),
            "DOCX (Word OOXML)" to createDocxSample(sampleDir),
            "Markdown (AST)" to createMarkdownSample(sampleDir),
            "HTML (网页语义)" to createHtmlSample(sampleDir),
            "RTF (中文转义)" to createRtfSample(sampleDir),
            "CBZ (漫画压缩包)" to createCbzSample(sampleDir),
        )

        val reportItems = mutableListOf<FormatCheckItem>()
        val imported = mutableListOf<ImportedBookResult>()

        for ((label, file) in files) {
            runCatching {
                val res = importManager.importLocalFile(file, groupName = "阶段二自检")
                imported.add(res)
                val chapters = database.chapterIndexDao().getChapters(res.book.id)
                val firstChapter = chapters.firstOrNull()?.let { ch ->
                    importManager.loadChapter(res.book, ch)
                }
                val previewLen = firstChapter?.plainText?.length ?: 0
                val imageInfo = if (firstChapter?.isFixedLayoutImagePage == true && firstChapter.imagePagePath != null) {
                    " · 已流式解出图像页"
                } else {
                    " · 首章提取 $previewLen 字"
                }
                FormatCheckItem(
                    formatLabel = label,
                    success = true,
                    summary = "《${res.book.title}》· 编码 ${res.book.encoding} · ${res.chaptersCount} 章/页$imageInfo",
                )
            }.onSuccess {
                reportItems.add(it)
            }.onFailure { err ->
                reportItems.add(
                    FormatCheckItem(
                        formatLabel = label,
                        success = false,
                        summary = "解析失败：${err.message}",
                    )
                )
            }
        }

        BatchVerificationReport(reportItems, imported)
    }

    private fun createGbkTxtSample(dir: File): File {
        val file = File(dir, "雪国夜话_GBK测试.txt")
        val content = """
            楔子 踏雪寻墨
            这是一份使用 GB18030 编码保存的本地中文 TXT 文档，用于实机验证自动编码探测与流式字节偏移分章引擎，彻底杜绝乱码。

            第一章 初见Lumina阅读器2026
            穿过县界长长的隧道，便是雪国。夜空下一片白茫茫。火车在信号所前停了下来。
            在Android 12实机上开启盘古之白后，中英文和数字之间会自动拉开舒适呼吸感。

            第二章 字体与留白的美学
            好的排版像透明的玻璃器皿，既不喧宾夺主，又能让每一段文字呈现出如纸质精装书般的沉静质感。
        """.trimIndent()
        val gbk = runCatching { Charset.forName("GB18030") }.getOrDefault(Charsets.UTF_8)
        file.writeBytes(content.toByteArray(gbk))
        return file
    }

    private fun createEpubSample(dir: File): File {
        val file = File(dir, "极简排版艺术.epub")
        ZipOutputStream(FileOutputStream(file)).use { zip ->
            zip.putText("mimetype", "application/epub+zip")
            zip.putText(
                "META-INF/container.xml",
                """
                <?xml version="1.0"?>
                <container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container">
                  <rootfiles>
                    <rootfile full-path="OEBPS/content.opf" media-type="application/oebps-package+xml"/>
                  </rootfiles>
                </container>
                """.trimIndent()
            )
            zip.putText(
                "OEBPS/content.opf",
                """
                <?xml version="1.0" encoding="utf-8"?>
                <package xmlns="http://www.idpf.org/2007/opf" version="3.0">
                  <metadata xmlns:dc="http://purl.org/dc/elements/1.1/">
                    <dc:title>极简排版艺术</dc:title>
                    <dc:creator>Lumina 实验室</dc:creator>
                    <dc:description>EPUB 3 多级目录与富文本实机验证样例</dc:description>
                  </metadata>
                  <manifest>
                    <item id="nav" href="nav.xhtml" media-type="application/xhtml+xml" properties="nav"/>
                    <item id="ch1" href="ch1.xhtml" media-type="application/xhtml+xml"/>
                    <item id="ch2" href="ch2.xhtml" media-type="application/xhtml+xml"/>
                  </manifest>
                  <spine>
                    <itemref idref="ch1"/>
                    <itemref idref="ch2"/>
                  </spine>
                </package>
                """.trimIndent()
            )
            zip.putText(
                "OEBPS/nav.xhtml",
                """
                <html xmlns="http://www.w3.org/1999/xhtml" xmlns:epub="http://www.idpf.org/2007/ops">
                <body><nav epub:type="toc"><ol>
                  <li><a href="ch1.xhtml">第一章 纸张与光影</a></li>
                  <li><a href="ch2.xhtml">第二章 中西文混排之道</a></li>
                </ol></nav></body></html>
                """.trimIndent()
            )
            zip.putText(
                "OEBPS/ch1.xhtml",
                "<html><body><h1>第一章 纸张与光影</h1><p>EPUB 3 容器解析成功！支持提取封面、多级目录、引用块与内嵌插图。</p><blockquote>排版是文字的建筑学。</blockquote></body></html>"
            )
            zip.putText(
                "OEBPS/ch2.xhtml",
                "<html><body><h1>第二章 中西文混排之道</h1><p>中文采用人文宋体，English 与数字 2026 自动切换 Georgia 衬线体。</p></body></html>"
            )
        }
        return file
    }

    private fun createDocxSample(dir: File): File {
        val file = File(dir, "产品架构设计笔记.docx")
        ZipOutputStream(FileOutputStream(file)).use { zip ->
            zip.putText(
                "docProps/core.xml",
                """<cp:coreProperties xmlns:cp="http://schemas.openxmlformats.org/package/2006/metadata/core-properties" xmlns:dc="http://purl.org/dc/elements/1.1/"><dc:title>产品架构设计笔记</dc:title><dc:creator>架构师</dc:creator></cp:coreProperties>"""
            )
            zip.putText(
                "word/document.xml",
                """
                <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
                  <w:body>
                    <w:p><w:pPr><w:pStyle w:val="Heading1"/></w:pPr><w:r><w:t>一、Clean Architecture 分层</w:t></w:r></w:p>
                    <w:p><w:r><w:t>本段来自原生 OOXML DOCX 解析引擎，自动识别 Heading 样式切分目录。</w:t></w:r></w:p>
                    <w:p><w:pPr><w:pStyle w:val="Heading2"/></w:pPr><w:r><w:t>二、高性能分页测量</w:t></w:r></w:p>
                    <w:p><w:r><w:t>基于 Compose TextMeasurer 精准测算视口行尾，严禁垂直裁断最后一行文字。</w:t></w:r></w:p>
                  </w:body>
                </w:document>
                """.trimIndent()
            )
        }
        return file
    }

    private fun createMarkdownSample(dir: File): File {
        val file = File(dir, "Compose设计指南.md")
        file.writeText(
            """
            # Lumina Compose 设计指南

            这是一段基于 **CommonMark AST** 解析的 Markdown 正文，支持 Kotlin 与 Jetpack Compose 代码块。

            > 好的交互应当具备物理惯性与呼吸感。

            ## 弹簧动效参数

            ```kotlin
            val pressSpec = spring<Float>(dampingRatio = 0.72f, stiffness = 620f)
            ```
            """.trimIndent(),
            Charsets.UTF_8,
        )
        return file
    }

    private fun createHtmlSample(dir: File): File {
        val file = File(dir, "移动端设计随笔.html")
        file.writeText(
            """
            <!DOCTYPE html>
            <html lang="zh-CN">
            <head><meta charset="utf-8"><meta name="author" content="设计师"><title>移动端设计随笔</title></head>
            <body>
              <h1>极简主义的克制</h1>
              <p>去掉多余的水波纹与高饱和阴影，让 0.5dp 极细分割线与高斯模糊毛玻璃托起内容层次。</p>
              <h2>阅读器的本质</h2>
              <p>无论何种格式，最终都应归于统一、宁静且可控的阅读流。</p>
            </body>
            </html>
            """.trimIndent(),
            Charsets.UTF_8,
        )
        return file
    }

    private fun createRtfSample(dir: File): File {
        val file = File(dir, "随感摘录.rtf")
        file.writeText(
            """{\rtf1\ansi\deff0{\fonttbl{\f0 SimSun;}}Lumina \u38405?\u35835?\u22120? RTF \u35299?\u26512?\u25104?\u21151?\par \u25903?\u25345? Unicode \u19982? GBK \u21313?\u20845?\u36827?\u21046?\u36716?\u20041?\u12290?}""",
            Charsets.US_ASCII,
        )
        return file
    }

    private fun createCbzSample(dir: File): File {
        val file = File(dir, "黑白线稿示例漫画.cbz")
        ZipOutputStream(FileOutputStream(file)).use { zip ->
            for (page in 1..3) {
                val bmp = Bitmap.createBitmap(480, 680, Bitmap.Config.ARGB_8888)
                val canvas = Canvas(bmp)
                canvas.drawColor(if (page % 2 == 0) Color.parseColor("#F8F1E3") else Color.parseColor("#ECECEC"))
                val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.parseColor("#1D1D1F")
                    textSize = 44f
                    textAlign = Paint.Align.CENTER
                }
                canvas.drawText("CBZ PAGE $page", 240f, 340f, paint)
                val baos = ByteArrayOutputStream()
                bmp.compress(Bitmap.CompressFormat.JPEG, 82, baos)
                bmp.recycle()
                zip.putNextEntry(ZipEntry("page_0$page.jpg"))
                zip.write(baos.toByteArray())
                zip.closeEntry()
            }
        }
        return file
    }

    private fun ZipOutputStream.putText(entryName: String, content: String) {
        putNextEntry(ZipEntry(entryName))
        write(content.toByteArray(Charsets.UTF_8))
        closeEntry()
    }
}
