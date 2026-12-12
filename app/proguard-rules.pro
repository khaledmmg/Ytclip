# The download engine (yt-dlp / Python / FFmpeg / aria2c bridge) loads classes by name and calls native code.
-keep class com.yausername.** { *; }
-dontwarn com.yausername.**

# The bridge to the Rust engine: the library looks its native methods up by name, and the engine finds
# `call` by reflection.
-keep class rustanything.** { *; }

# Custom views inflated from XML.
-keep class com.khaledmmg.ytclip.SpeedGraphView {
    public <init>(android.content.Context, android.util.AttributeSet);
}

# Keep line numbers so crash reports stay readable.
-keepattributes SourceFile,LineNumberTable
