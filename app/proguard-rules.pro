# HARSH PDF release rules (R8). Glasmio ships its own consumer rules (JNI field etc.).

# --- PDFBox-Android -------------------------------------------------------------------------------------------
# Security handlers are created through reflection (Class.getDeclaredConstructor(...).newInstance), so keep them.
-keep class com.tom_roush.pdfbox.pdmodel.encryption.** { *; }
# Resource loader that reads fonts/cmaps/glyph lists from assets.
-keep class com.tom_roush.pdfbox.android.** { *; }
# Optional image/crypto back ends that PDFBox only touches when they are present.
-dontwarn com.gemalto.jp2.**
-dontwarn org.bouncycastle.**
-dontwarn org.apache.commons.logging.**
-dontwarn javax.**
-dontwarn java.awt.**
-dontwarn org.w3c.dom.**
-dontwarn com.tom_roush.harmony.**

# --- App ------------------------------------------------------------------------------------------------------
# Strip debug/verbose logging from release builds.
-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
    public static int i(...);
}
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
