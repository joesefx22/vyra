# ==============================================================================
# FocusClass Production R8 / ProGuard Rules
# ==============================================================================

# 1. Kotlin Serialization & App DTOs
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt

-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}

-keep,includedescriptorclasses class com.focusclass.app.data.model.**$$serializer { *; }
-keepclassmembers class com.focusclass.app.data.model.** {
    *** Companion;
}
-keepclasseswithmembers class com.focusclass.app.data.model.** {
    kotlinx.serialization.KSerializer serializer(...);
}

-keep,includedescriptorclasses class com.focusclass.app.data.repository.**$$serializer { *; }
-keepclassmembers class com.focusclass.app.data.repository.** {
    *** Companion;
}
-keepclasseswithmembers class com.focusclass.app.data.repository.** {
    kotlinx.serialization.KSerializer serializer(...);
}

-keep class com.focusclass.app.data.model.** { *; }
-keep class com.focusclass.app.data.repository.TeacherCardRow { *; }
-keep class com.focusclass.app.data.repository.QuestionInsertDto { *; }

# 2. Supabase Kotlin SDK & Ktor Client
-keep class io.github.jan.supabase.** { *; }
-keep class io.ktor.** { *; }
-dontwarn io.ktor.**
-dontwarn org.slf4j.**
-dontwarn java.lang.instrument.**
-dontwarn sun.misc.**
-dontwarn org.codehaus.mojo.animal_sniffer.IgnoreJRERequirement

# 3. OkHttp & Okio
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn javax.annotation.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**

# 4. Kotlin Coroutines
-keepnames class kotlinx.coroutines.internal.MainDispatcherFactory {}
-keepnames class kotlinx.coroutines.CoroutineExceptionHandler {}
-keepclassmembers class kotlinx.coroutines.** {
    volatile <fields>;
}

# 5. Google ML Kit Barcode Scanning & CameraX
-keep class com.google.mlkit.** { *; }
-keep class com.google.android.gms.** { *; }
-dontwarn com.google.mlkit.**
-keep class androidx.camera.** { *; }

# 6. ZXing QR Generator
-keep class com.google.zxing.** { *; }

# 7. AndroidX DataStore Preferences
-keep class * extends androidx.datastore.preferences.protobuf.GeneratedMessageLite { *; }

# 8. حفظ أرقام الأسطر لتسهيل تتبع الأعطال في الإنتاج
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
