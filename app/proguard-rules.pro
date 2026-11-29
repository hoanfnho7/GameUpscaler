# Keep Shizuku API & Binder reflection
-keep class rikka.shizuku.** { *; }
-keep class moe.shizuku.** { *; }
-dontwarn rikka.shizuku.**
-dontwarn moe.shizuku.**

# Keep Android hidden reflection used for SystemProperties
-keep class android.os.SystemProperties { *; }
-dontwarn android.os.SystemProperties

# Keep all app components, ViewModels, Services, and data models
-keep class com.nho.upscaler.** { *; }
-keepclassmembers class * extends androidx.lifecycle.ViewModel {
    <init>(...);
}

# Keep FileProvider
-keep class androidx.core.content.FileProvider { *; }
