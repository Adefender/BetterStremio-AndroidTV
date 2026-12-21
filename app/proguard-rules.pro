# Stremio core: the Rust side finds these classes and their constructors by name over JNI.
-keep class com.stremio.core.** { *; }
-keep class pbandk.** { *; }
-keep class kotlin.Metadata { *; }
-keepattributes *Annotation*,InnerClasses,Signature,EnclosingMethod,RuntimeVisibleAnnotations

# Node.js runner: JNI methods bound by name.
-keep class io.betterstremio.tv.NodeRunner { *; }

# WebView bridge (fallback web UI).
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}

-dontwarn kotlin.reflect.**
-dontwarn org.slf4j.**

# ass-media reads these ExoPlayer fields by reflection, and libass calls back into its Kotlin classes.
-keep class androidx.media3.extractor.mkv.MatroskaExtractor { *; }
-keep class androidx.media3.extractor.mkv.MatroskaExtractor$* { *; }
-keep class io.github.peerless2012.ass.** { *; }
