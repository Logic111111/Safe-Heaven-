# Release shrinking rules. Libraries (ML Kit, CameraX, OkHttp, Compose) ship their own consumer rules.

# osmdroid loads tile providers and overlays by class; keep it whole rather than chase reflection.
-keep class org.osmdroid.** { *; }
-dontwarn org.osmdroid.**

# Crash reports stay readable.
-keepattributes SourceFile,LineNumberTable
