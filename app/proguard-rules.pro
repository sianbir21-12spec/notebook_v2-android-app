# CampusConnect R8 / ProGuard keep rules
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod

# Preserve Firestore POJOs & @Keep/@IgnoreExtraProperties models
-keepclassmembers class com.example.data.model.** { *; }
-keep class com.example.data.model.** { *; }
-keep @androidx.annotation.Keep class * { *; }
-keep @com.google.firebase.firestore.IgnoreExtraProperties class * { *; }

# Firebase & Google Credential Manager
-keepclassmembers class * {
    @com.google.firebase.firestore.PropertyName <fields>;
    @com.google.firebase.firestore.PropertyName <methods>;
}
-keepnames class com.google.android.libraries.identity.googleid.** { *; }
-dontwarn com.google.errorprone.annotations.**
-dontwarn javax.annotation.**
