# Preserve line numbers for readable crash stack traces
-keepattributes SourceFile,LineNumberTable
-keepattributes Signature
-keepattributes *Annotation*
-keepattributes EnclosingMethod,InnerClasses

# ==============================================================================
# BuildConfig (ApiKeyManager reads API keys via BuildConfig::class.java.getField)
# ==============================================================================
-keep class ch.fhnw.pepper_realtime.BuildConfig { *; }

# ==============================================================================
# Gson & App Data / Network DTOs (reflection-based serialization)
# ==============================================================================
-keep class com.google.gson.reflect.TypeToken { *; }
-keep class * extends com.google.gson.reflect.TypeToken
-keepclassmembers class * {
    @com.google.gson.annotations.SerializedName <fields>;
}
-keep class ch.fhnw.pepper_realtime.data.** { *; }
-keep class ch.fhnw.pepper_realtime.network.** { *; }
-keep class ch.fhnw.pepper_realtime.ui.ChatMessage { *; }
-keep class ch.fhnw.pepper_realtime.ui.ChatMessage$** { *; }

# Keep WebView @JavascriptInterface callbacks (used by YouTubePlayerDialog)
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}

# ==============================================================================
# Pepper QiSDK & libqi (JNI native callbacks and proxy reflection)
# ==============================================================================
-keep class com.aldebaran.** { *; }
-dontwarn com.aldebaran.**

# ==============================================================================
# Azure Cognitive Services Speech SDK (JNI native bindings)
# ==============================================================================
-keep class com.microsoft.cognitiveservices.speech.** { *; }
-dontwarn com.microsoft.cognitiveservices.speech.**

# ==============================================================================
# SSHJ & Crypto (reflection-loaded providers / algorithms)
# ==============================================================================
-keep class net.schmizz.** { *; }
-keep class com.hierynomus.** { *; }
-keep class org.bouncycastle.** { *; }
-keep class net.i2p.crypto.** { *; }
-dontwarn net.schmizz.**
-dontwarn com.hierynomus.**
-dontwarn org.bouncycastle.**
-dontwarn net.i2p.crypto.**
-dontwarn javax.naming.**
-dontwarn javax.management.**
-dontwarn org.slf4j.**

# ==============================================================================
# OkHttp / Okio / Kotlin optional JVM references
# ==============================================================================
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn org.conscrypt.**
-dontwarn org.openjsse.**
-dontwarn java.lang.invoke.**
