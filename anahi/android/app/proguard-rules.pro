# Código propio intacto (modelos serializables, Room, reflexión mínima)
-keep class com.anahi.app.** { *; }
-keepattributes *Annotation*, InnerClasses, Signature
-dontwarn org.slf4j.**
-dontwarn okhttp3.internal.platform.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
