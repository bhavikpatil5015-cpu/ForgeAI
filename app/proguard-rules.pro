-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod

# Kotlinx Serialization
-dontwarn kotlinx.serialization.**
-keepattributes RuntimeVisibleAnnotations
-keepclassmembers class kotlinx.serialization.json.** { *; }
-keep,includedescriptorclasses class com.forge.ai.domain.model.**$$serializer { *; }
-keepclassmembers class com.forge.ai.domain.model.** {
    *** Companion;
    *;
}
-keepclassmembers class com.forge.ai.data.remote.**$$serializer { *; }
-keepclassmembers class com.forge.ai.data.remote.** {
    *** Companion;
    *;
}

# OkHttp & Okio
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn javax.annotation.**
-dontwarn org.conscrypt.**
-keepnames class okhttp3.internal.publicsuffix.PublicSuffixDatabase

# Coroutines
-keepnames class kotlinx.coroutines.internal.MainDispatcherFactory {}
-keepnames class kotlinx.coroutines.CoroutineExceptionHandler {}
-dontwarn kotlinx.coroutines.**

# Android Keystore & Crypto
-keep class java.security.** { *; }
-keep class javax.crypto.** { *; }

# Compose & Navigation
-keepclassmembers class * implements androidx.lifecycle.ViewModel {
    <init>(...);
}

# Enriched Markdown Native / JNI
-keep class com.swmansion.enriched.markdown.** { *; }
-dontwarn com.swmansion.enriched.markdown.**

# Installer JNI entry points

# Bundled terminal bridge methods are called from xterm JavaScript.
-keepclassmembers class * { @android.webkit.JavascriptInterface <methods>; }
