# Keep generic signatures & annotations for Gson, Hilt, Room, and Kotlin Serialization
-keepattributes Signature
-keepattributes *Annotation*
-keepattributes InnerClasses,EnclosingMethod

# Jetpack Lifecycle 2.8.x reflects into Compose UI 1.6.x AndroidCompositionLocals_androidKt.getLocalLifecycleOwner()
-keep class androidx.compose.ui.platform.AndroidCompositionLocals_androidKt {
    public static androidx.compose.runtime.ProvidableCompositionLocal getLocalLifecycleOwner();
}

# Gson & Remote API DTOs
-keep class com.smartclock.data.remote.dto.** { *; }
-keep class com.google.gson.reflect.TypeToken { *; }
-keep class * extends com.google.gson.reflect.TypeToken

# Kotlinx Serialization (Wear RPC DTOs)
-keepattributes RuntimeVisibleAnnotations,AnnotationDefault
-keepclassmembers class com.smartclock.wear.dto.** {
    *** Companion;
}
-keepclasseswithmembers class com.smartclock.wear.dto.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.smartclock.wear.dto.**$$serializer { *; }
-keep class com.smartclock.wear.dto.** { *; }

# Enums serialized/deserialized by name (DataStore, WorkManager, Navigation)
-keepclassmembers enum com.smartclock.** {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}

# Room entities & database classes
-keep class com.smartclock.data.local.** { *; }

# DataStore Protobuf
-keep class com.google.protobuf.** { *; }

# Huawei Wear Engine & HMS tasks
-keep class com.huawei.wearengine.** { *; }
-keep class com.huawei.hmf.** { *; }
-keep class com.huawei.hms.** { *; }
-dontwarn com.huawei.wearengine.**
-dontwarn com.huawei.hmf.**
-dontwarn com.huawei.hms.**

# Chinese Lunar & Holiday library
-keep class com.nlf.calendar.** { *; }

# JavaMail / AndroidMail (IMAP SSL) & Jsoup (HTML email parsing)
-keep class javax.mail.** { *; }
-keep class com.sun.mail.** { *; }
-keep class javax.activation.** { *; }
-keep class org.jsoup.** { *; }
-dontwarn javax.mail.**
-dontwarn com.sun.mail.**
-dontwarn javax.activation.**
-dontwarn java.awt.**
-dontwarn java.beans.**
-dontwarn org.jsoup.**

# OkHttp3 optional platform providers
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
