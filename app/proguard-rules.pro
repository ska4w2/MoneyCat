# SQLCipher and Tesseract use JNI; keep their Java entry points if minification is enabled later.
-keep class net.zetetic.database.** { *; }
-keep class com.googlecode.tesseract.android.** { *; }
