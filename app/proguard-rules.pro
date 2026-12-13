# FloSync R8 / ProGuard Configuration
# Enables full DEX optimization and obfuscation for Google Play while keeping
# reflection-accessed Firebase RTDB models, WorkManager workers, and stack traces safe.

# Preserve stack trace line numbers for Play Console deobfuscation (with mapping.txt)
# while hiding original source file names.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# Required by Firebase Realtime Database & Kotlin generic type introspection
-keepattributes Signature,InnerClasses,EnclosingMethod,*Annotation*

# Keep classes explicitly annotated with @androidx.annotation.Keep
-keep @androidx.annotation.Keep class * {
    *;
}

# Firebase Realtime Database POJO / data classes serialized via setValue() or getValue<T>()
-keep class com.flosync.smarthome.ui.auth.UserData {
    *;
}
-keep class com.flosync.smarthome.ui.users.SubUser {
    *;
}
-keep class com.flosync.smarthome.ui.logs.LogEntry {
    *;
}

# WorkManager instantiates Worker subclasses via reflection
-keep class com.flosync.smarthome.alerts.HubStatusAlertWorker {
    public <init>(android.content.Context, androidx.work.WorkerParameters);
}

# Keep ThemeMode enum names persisted in SharedPreferences
-keepclassmembers enum com.flosync.smarthome.ui.theme.ThemeMode {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}

# Espressif EspTouch legacy SmartConfig libraries (do not bundle consumer rules)
-keep class com.espressif.iot.esptouch.** { *; }
-keep class com.espressif.iot.esptouch2.** { *; }