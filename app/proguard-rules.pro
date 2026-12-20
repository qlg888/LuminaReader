# ==============================================================================
# LuminaReader Release R8 / ProGuard 完整防混淆与优化规则
# ==============================================================================

# Room & KSP 生成类
-keep class * extends androidx.room.RoomDatabase
-keep @androidx.room.Entity class * { *; }
-keep class com.luminareader.core.database.**_Impl { *; }
-dontwarn androidx.room.paging.**

# DataStore JSON / 枚举持久化序列化（防止 Enum.valueOf / entries 被 R8 裁剪或改名）
-keepclassmembers enum com.luminareader.** {
    public static **[] values();
    public static ** valueOf(java.lang.String);
    public static kotlin.enums.EnumEntries getEntries();
}
-keep enum com.luminareader.** { *; }

# Jsoup（EPUB / HTML / FB2 / MOBI 解析）
-keeppackagenames org.jsoup.nodes
-dontwarn org.jsoup.**

# juniversalchardet（GBK / GB18030 / Big5 / UTF-16 自动编码探测）
-keep class org.mozilla.universalchardet.** { *; }

# CommonMark（Markdown 解析）
-keep class org.commonmark.** { *; }

# libarchive JNI（CBZ / CBR 漫画压缩包原生解包，严禁混淆 JNI 类与回调方法）
-keep class me.zhanghai.android.libarchive.** { *; }
-keepclasseswithmembernames class * {
    native <methods>;
}

# Kotlin Coroutines & Compose Runtime
-dontwarn kotlinx.coroutines.**
-dontwarn kotlin.**

# Coil 3 图像加载器
-dontwarn coil3.**

# 正式版自动裁剪冗余调试日志（零运行时字符串拼接与 Logcat 开销）
-assumenosideeffects class android.util.Log {
    public static boolean isLoggable(java.lang.String, int);
    public static int v(...);
    public static int d(...);
}
