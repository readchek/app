# R8 rules for release builds. Libraries ship their own consumer rules for
# most of what they need (kotlinx.serialization, OkHttp, Coil, Compose,
# Navigation), so these only cover what the app itself does by reflection,
# plus belt-and-braces rules where a miss would crash only in release.

# kotlinx.serialization: keep the generated serializers and the companion
# accessors that serializer<T>() and Navigation's type-safe routes look up.
-keepattributes *Annotation*, InnerClasses, Signature, EnclosingMethod
-dontnote kotlinx.serialization.AnnotationsKt

-keepclassmembers @kotlinx.serialization.Serializable class page.chek.app.** {
    *** Companion;
    *** INSTANCE;
    kotlinx.serialization.KSerializer serializer(...);
}
-keepclasseswithmembers class page.chek.app.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class page.chek.app.**$$serializer { *; }
-keepclassmembers class page.chek.app.** {
    *** Companion;
}

# Navigation builds each route's path from its serial name and reads the
# arguments back by property name, so routes keep their names.
-keep @kotlinx.serialization.Serializable class page.chek.app.nav.Routes$* { *; }
-keep class page.chek.app.nav.Routes { *; }

# The reader's host page calls ChekHost.post() through addJavascriptInterface.
# WebView finds bridge methods by name, so annotated methods must survive.
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}
-keepattributes JavascriptInterface

# OkHttp and Okio reference optional TLS providers that aren't on Android.
-dontwarn okhttp3.internal.platform.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**

# Keep source file and line numbers so release crash reports are readable.
-keepattributes SourceFile, LineNumberTable
-renamesourcefileattribute SourceFile
