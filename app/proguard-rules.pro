# Project Chero R8 / ProGuard rules

# Preserve Android manifest entry points
-keep public class com.chero.autoswipe.CheroApplication
-keep public class com.chero.autoswipe.MainActivity
-keep public class com.chero.autoswipe.service.CheroAccessibilityService

# Preserve enum constant names used for persisted SharedPreferences settings (e.g. DetectionMode.name)
-keepclassmembers enum com.chero.autoswipe.data.** {
    public static **[] values();
    public static ** valueOf(java.lang.String);
    **[] $VALUES;
}
-keep enum com.chero.autoswipe.data.DetectionMode { *; }

# Keep Parcelize / Compose state restoration compatibility if needed
-dontwarn com.google.errorprone.annotations.**
-dontwarn javax.annotation.**
