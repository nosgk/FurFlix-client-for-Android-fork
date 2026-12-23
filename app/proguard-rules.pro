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

# Keep WebView @JavascriptInterface bridges (e.g. Ruffle Flash FPS/status bridge)
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}

# Keep JSoup
-keeppackagenames org.jsoup.nodes

# Android 14+ (API 34+) native HTTP/3 QUIC HttpEngine (guarded by SDK_INT >= 34)
-dontwarn android.net.http.**

# OkHttp Zstd (zstd-kmp JNI bindings)
-keep class com.squareup.zstd.** { *; }
-dontwarn com.squareup.zstd.**

# PDFBox-Android & BouncyCastle: 仅保留运行时真正通过反射实例化的类
# （SecurityProvider 反射构造 BouncyCastleProvider；SecurityHandlerFactory 反射
# 构造 StandardSecurityHandler/PublicKeySecurityHandler；BouncyCastleProvider
# 按算法名反射加载 PDF 加密常用的对称加密与摘要算法）。
# 放行 R8 裁切其余数千个未使用的后量子/椭圆曲线/CMS/X509/渲染类，在不损失任何
# PDF 文本与插图抽取质量的前提下可缩减 ~3.5 MB DEX 体积。
-keep class com.tom_roush.pdfbox.android.PDFBoxResourceLoader { *; }
-keep class com.tom_roush.pdfbox.pdmodel.encryption.SecurityHandler { *; }
-keep class * extends com.tom_roush.pdfbox.pdmodel.encryption.SecurityHandler {
    public <init>(...);
}
-keep class com.tom_roush.pdfbox.pdmodel.encryption.ProtectionPolicy { *; }
-keep class * extends com.tom_roush.pdfbox.pdmodel.encryption.ProtectionPolicy { *; }
-keep class org.bouncycastle.jce.provider.BouncyCastleProvider {
    public <init>();
}
-keep class org.bouncycastle.jcajce.provider.symmetric.AES** { *; }
-keep class org.bouncycastle.jcajce.provider.symmetric.ARC4** { *; }
-keep class org.bouncycastle.jcajce.provider.digest.MD5** { *; }
-keep class org.bouncycastle.jcajce.provider.digest.SHA1** { *; }
-keep class org.bouncycastle.jcajce.provider.digest.SHA256** { *; }
-keep class org.bouncycastle.jcajce.provider.digest.SHA384** { *; }
-keep class org.bouncycastle.jcajce.provider.digest.SHA512** { *; }
-dontwarn org.apache.**
-dontwarn com.tom_roush.pdfbox.**
-dontwarn com.tom_roush.fontbox.**
-dontwarn org.bouncycastle.**

# Keep data models
-keep class com.furflix.app.data.model.** { *; }

# Keep Kotlin serialization
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt

-keepclassmembers @kotlinx.serialization.Serializable class com.furflix.app.data.model.** {
    *** Companion;
}
-keepclasseswithmembers class com.furflix.app.data.model.**$Companion {
    kotlinx.serialization.KSerializer serializer(...);
}

# Translation feature: kotlinx.serialization models live outside data.model
-keepclassmembers class com.furflix.app.translate.** {
    *** Companion;
}
-keepclasseswithmembers class com.furflix.app.translate.**$Companion {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.furflix.app.translate.**$$serializer { *; }

# Liquid Glass: kotlinx.serialization models embedded in DataStore and JSON settings backup
-keepclassmembers class com.furflix.app.ui.glass.LiquidGlassConfig {
    *** Companion;
}
-keepclasseswithmembers class com.furflix.app.ui.glass.LiquidGlassConfig$Companion {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.furflix.app.ui.glass.LiquidGlassConfig$$serializer { *; }
-keep enum com.furflix.app.ui.glass.LiquidGlassPreset { *; }
-keep enum com.furflix.app.ui.glass.LiquidGlassTint { *; }

# Theme & Monet: kotlinx.serialization models embedded in DataStore and JSON settings backup
-keepclassmembers class com.furflix.app.ui.theme.ThemeConfig {
    *** Companion;
}
-keepclasseswithmembers class com.furflix.app.ui.theme.ThemeConfig$Companion {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.furflix.app.ui.theme.ThemeConfig$$serializer { *; }
-keep enum com.furflix.app.ui.theme.WallpaperMode { *; }
-keep enum com.furflix.app.ui.theme.ThemeAccentSource { *; }
-keep enum com.furflix.app.ui.theme.ThemePaletteStyle { *; }
-keep enum com.furflix.app.ui.theme.ThemeColorSpec { *; }
