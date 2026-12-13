# The download engine (yt-dlp / Python / FFmpeg / aria2c bridge) loads classes by name and calls native code.
-keep class com.yausername.** { *; }
-dontwarn com.yausername.**

# commons-compress unzips the Python files of the download engine. The first time its zip code reads a zip,
# ExtraFieldUtils registers the 13 extra-field classes (AsiExtraField, X5455_ExtendedTimestamp, ...) by
# reflection: Class.newInstance() on each of them. R8 saw nothing that needs them and removed all 13 from
# the release APK (tools/verify_apk.py checks that they are there), so the registry failed with a
# NoClassDefFoundError inside a static initialiser and every first start ended in an
# ExceptionInInitializerError. The debug builds CI tested never ran R8, which is why nobody saw it.
-keep class org.apache.commons.compress.archivers.zip.** { *; }

# The bridge to the Rust engine: the library looks its native methods up by name, and the engine finds
# `call` by reflection.
-keep class rustanything.** { *; }

# Custom views inflated from XML.
-keep class com.khaledmmg.ytclip.SpeedGraphView {
    public <init>(android.content.Context, android.util.AttributeSet);
}

# Keep line numbers so crash reports stay readable.
-keepattributes SourceFile,LineNumberTable
