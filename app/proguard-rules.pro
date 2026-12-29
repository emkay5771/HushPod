-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# Keep JNI callback classes invoked from native whisper.cpp / llama.cpp
-keep class app.hushpod.automute.nativebridge.** { *; }

# Keep kotlinx.serialization serializers
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.SerializationKt
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class * {
    kotlinx.serialization.KSerializer serializer(...);
}

# Keep Room entities/DAOs
-keep class * extends androidx.room.RoomDatabase
-dontwarn androidx.room.paging.**

# Keep Google Play Billing Library
-keep class com.android.billingclient.** { *; }
-dontwarn com.android.billingclient.**
-keep class app.hushpod.billing.** { *; }

# Keep ML Kit / Google Code Scanner & reflective component registrars under R8 Full Mode
-keep class com.google.mlkit.** { *; }
-keep class com.google.android.gms.internal.mlkit_code_scanner.** { *; }
-keep class * implements com.google.firebase.components.ComponentRegistrar {
    public <init>();
}
-keep class com.google.android.datatransport.cct.CctBackendFactory {
    public <init>();
}