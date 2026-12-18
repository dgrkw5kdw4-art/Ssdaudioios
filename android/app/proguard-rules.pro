# SSDAudioAndroid ProGuard 규칙 (현재 release 빌드는 minify 비활성화)
# kotlinx.serialization 모델 보호 (minify 를 켤 경우 대비)
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.**
-keepclassmembers class com.ssdaudio.android.core.** {
    *** Companion;
}
-keepclasseswithmembers class com.ssdaudio.android.core.** {
    kotlinx.serialization.KSerializer serializer(...);
}
