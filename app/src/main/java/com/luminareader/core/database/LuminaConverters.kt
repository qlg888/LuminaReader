package com.luminareader.core.database

import androidx.room.TypeConverter
import com.luminareader.core.model.BookFormat
import com.luminareader.core.model.HighlightColor
import com.luminareader.core.model.HighlightStyle

class LuminaConverters {

    @TypeConverter
    fun fromBookFormat(value: BookFormat): String = value.name

    @TypeConverter
    fun toBookFormat(value: String): BookFormat =
        runCatching { BookFormat.valueOf(value) }.getOrDefault(BookFormat.TXT)

    @TypeConverter
    fun fromHighlightColor(value: HighlightColor): String = value.name

    @TypeConverter
    fun toHighlightColor(value: String): HighlightColor =
        runCatching { HighlightColor.valueOf(value) }.getOrDefault(HighlightColor.YELLOW)

    @TypeConverter
    fun fromHighlightStyle(value: HighlightStyle): String = value.name

    @TypeConverter
    fun toHighlightStyle(value: String): HighlightStyle =
        runCatching { HighlightStyle.valueOf(value) }.getOrDefault(HighlightStyle.MARKER)
}
