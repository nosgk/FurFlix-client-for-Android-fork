# Proguard rules for FurFlix

# 发布构建剥离调试日志(ISSUES S-001 / S-002)。
# Log.d / Log.v 是纯调试输出,且多处会打印完整 URL 与页面片段等敏感上下文
# (如 FurAffinityScraper 的 "Fetching: $url"、"Short HTML: ${html.take(500)}")。
# -assumenosideeffects 让 R8 在 release 中整条移除调用(含参数求值),
# 从而不泄漏内部信息;debug 构建不受影响,仍可正常排查。
# 保留 Log.w / Log.e:告警与错误级信息在生产中仍有诊断价值。
-assumenosideeffects class android.util.Log {
    public static *** d(...);
    public static *** v(...);
}

-keepattributes *Annotation*
-keepattributes Signature
-keepattributes InnerClasses,EnclosingMethod

# Keep JSoup
-keeppackagenames org.jsoup.nodes

# Android 14+ (API 34+) native HTTP/3 QUIC HttpEngine (guarded by SDK_INT >= 34)
-dontwarn android.net.http.**

# OkHttp Zstd (zstd-kmp JNI bindings)
-keep class com.squareup.zstd.** { *; }
-dontwarn com.squareup.zstd.**

# PDFBox-Android:字体/字形资源与 JNI 桥接靠反射与资源名定位,R8 重命名或
# 收缩会让它加载标准字体时抛异常(表现为 PDF 文本抽取整篇失败)。
# BouncyCastle 同为反射驱动(加密 PDF 的安全处理器),一并保留签名与注解。
-keep class com.tom_roush.pdfbox.** { *; }
-keep class org.apache.pdfbox.** { *; }
-keep class org.apache.fontbox.** { *; }
-dontwarn org.apache.**
-dontwarn com.tom_roush.pdfbox.**
# BouncyCastle: 仅保留 PDFBox 解密标准/证书加密 PDF 所需的经典密码学包，
# 放行 R8 裁切从未使用的后量子加密包（org.bouncycastle.pqc.**），显著减小 DEX 体积。
-keep class org.bouncycastle.jce.** { *; }
-keep class org.bouncycastle.jcajce.** { *; }
-keep class org.bouncycastle.cms.** { *; }
-keep class org.bouncycastle.asn1.** { *; }
-keep class org.bouncycastle.crypto.** { *; }
-keep class org.bouncycastle.operator.** { *; }
-keep class org.bouncycastle.cert.** { *; }
-keep class org.bouncycastle.x509.** { *; }
-keep class org.bouncycastle.util.** { *; }
-keep class org.bouncycastle.math.** { *; }
-dontwarn org.bouncycastle.**
-keepattributes *Annotation*, Signature, InnerClasses, EnclosingMethod

# Keep data models
-keep class com.furflix.app.data.model.** { *; }

# Keep Kotlin serialization
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt

-keepclassmembers @kotlinx.serialization.Serializable class com.furflix.app.data.model.** {
    *** Companion;
}
-keepclasseswithmembers class com.furflix.app.data.model.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# Translation feature: kotlinx.serialization models live outside data.model
-keepclassmembers class com.furflix.app.translate.** {
    *** Companion;
}
-keepclasseswithmembers class com.furflix.app.translate.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.furflix.app.translate.**$$serializer { *; }

# Liquid Glass: kotlinx.serialization models embedded in DataStore and JSON settings backup
-keepclassmembers class com.furflix.app.ui.glass.LiquidGlassConfig {
    *** Companion;
}
-keepclasseswithmembers class com.furflix.app.ui.glass.LiquidGlassConfig {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.furflix.app.ui.glass.LiquidGlassConfig$$serializer { *; }
-keep enum com.furflix.app.ui.glass.LiquidGlassPreset { *; }
-keep enum com.furflix.app.ui.glass.LiquidGlassTint { *; }

# Theme & Monet: kotlinx.serialization models embedded in DataStore and JSON settings backup
-keepclassmembers class com.furflix.app.ui.theme.ThemeConfig {
    *** Companion;
}
-keepclasseswithmembers class com.furflix.app.ui.theme.ThemeConfig {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.furflix.app.ui.theme.ThemeConfig$$serializer { *; }
-keep enum com.furflix.app.ui.theme.WallpaperMode { *; }
-keep enum com.furflix.app.ui.theme.ThemeAccentSource { *; }
-keep enum com.furflix.app.ui.theme.ThemePaletteStyle { *; }
-keep enum com.furflix.app.ui.theme.ThemeColorSpec { *; }
