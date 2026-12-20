package com.luminareader.core.parser

import com.luminareader.core.model.BookFormat
import com.luminareader.core.parser.fixed.NaturalPathComparator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BookImportHelpersTest {

    @Test
    fun recognizesAllSupportedFormatsByExtension() {
        assertEquals(BookFormat.TXT, BookFormat.fromFileName("三体.txt"))
        assertEquals(BookFormat.EPUB, BookFormat.fromFileName("Book.EPUB"))
        assertEquals(BookFormat.CBZ, BookFormat.fromFileName("Vol01.cbz"))
        assertEquals(BookFormat.CBR, BookFormat.fromFileName("Vol02.rar"))
        assertEquals(BookFormat.MD, BookFormat.fromFileName("notes.markdown"))
        assertNull(BookFormat.fromFileName("archive.exe"))
    }

    @Test
    fun naturalPathComparatorSortsNumericComicPagesCorrectly() {
        val raw = listOf("ch1/10.jpg", "ch1/2.jpg", "ch1/1.jpg", "ch1/20.jpg", "ch1/3.jpg")
        val sorted = raw.sortedWith(NaturalPathComparator)
        assertEquals(listOf("ch1/1.jpg", "ch1/2.jpg", "ch1/3.jpg", "ch1/10.jpg", "ch1/20.jpg"), sorted)
    }
}
