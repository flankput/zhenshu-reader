# 枕书（Zhenshu）2.0.0 R8 优化保护规则

# --- Kotlin & Coroutines ---
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod
-keep class kotlin.Metadata { *; }
-dontwarn kotlinx.coroutines.**

# --- PDFBox Android (文本与内嵌图提取，含反射构造、字体编码与资源加载) ---
-dontwarn com.tom_roush.pdfbox.**
-dontwarn com.tom_roush.fontbox.**
-dontwarn com.tom_roush.harmony.**
-dontwarn org.bouncycastle.**
-dontwarn java.awt.**
-dontwarn javax.imageio.**
-dontwarn javax.xml.**
-keep class com.tom_roush.pdfbox.** { *; }
-keep class com.tom_roush.fontbox.** { *; }
-keep class com.tom_roush.harmony.** { *; }

# --- Coil & AndroidSVG ---
-dontwarn coil.**
-dontwarn com.caverock.androidsvg.**
-keep class coil.decode.SvgDecoder$Factory { *; }
-keep class com.caverock.androidsvg.** { *; }

# --- 应用主题引擎、书库持久化与同步枚举/模型 ---
-keepclassmembers enum com.yueye.reader.** {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}
-keep class com.yueye.reader.sync.** { *; }
-keep class com.yueye.reader.data.** { *; }
-keep class com.yueye.reader.data.ImportStage { *; }
-keep class com.yueye.reader.data.ImportProgress { *; }
-keep class com.yueye.reader.tts.** { *; }
-keep class com.yueye.reader.core.BlockKind { *; }
-keep class com.yueye.reader.core.MatchConfidence { *; }
-keep class com.yueye.reader.core.ParsedSeriesName { *; }
-keep class com.yueye.reader.core.ChapterEditItem { *; }
-keep class com.yueye.reader.core.RemappedProgressTarget { *; }
-keep class com.yueye.reader.core.BookSearchHit { *; }
-keep class com.yueye.reader.core.BookSearchResult { *; }
-keep class com.yueye.reader.core.EpubImportResult { *; }
-keep class com.yueye.reader.ui.ThemeMode { *; }
-keep class com.yueye.reader.ui.BgTexture { *; }
-keep class com.yueye.reader.ui.IconStyle { *; }
-keep class com.yueye.reader.ui.ButtonStyle { *; }
-keep class com.yueye.reader.ui.IconTintMode { *; }
-keep class com.yueye.reader.ui.ContrastLevel { *; }
-keep class com.yueye.reader.ui.CustomThemePreset { *; }
-keep class com.yueye.reader.ui.MotionTokens { *; }
-keep class com.yueye.reader.ui.BookCoverBounds { *; }
-keep class com.yueye.reader.ui.BookTransitionPhase { *; }
-keep class com.yueye.reader.ui.BookTransitionSnapshot { *; }
-keep class com.yueye.reader.ui.BookTransitionFrame { *; }
-keep class com.yueye.reader.ExternalImportMode { *; }
-keep class com.yueye.reader.ExternalImportRequest { *; }
