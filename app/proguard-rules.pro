# R8 / ProGuard rules for SHIFY (Offline-First File Converter)

# Keep Room database & entities
-keep class com.shify.app.data.db.** { *; }
-keepclassmembers class * extends androidx.room.RoomDatabase { *; }

# Keep WorkManager worker instantiated by reflection
-keep class com.shify.app.engine.ConversionWorker { *; }

# Keep FFmpegKit native JNI callbacks and exception classes
-keep class com.arthenica.ffmpegkit.** { *; }
-dontwarn com.arthenica.ffmpegkit.**
-keep class com.arthenica.smartexception.** { *; }

# Keep Kotlin enums invoked via entries / valueOf
-keepclassmembers enum com.shify.app.** {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}

# Preserve line numbers for crash stack readability without tracking
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
