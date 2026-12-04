# The download engine (yt-dlp / Python / FFmpeg / aria2c bridge) loads classes by name and calls native code.
-keep class com.yausername.** { *; }
-dontwarn com.yausername.**

# Custom views inflated from XML.
-keep class com.khaledmmg.ytclip.SpeedGraphView {
    public <init>(android.content.Context, android.util.AttributeSet);
}

# Keep line numbers so crash reports stay readable.
-keepattributes SourceFile,LineNumberTable
