plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
    id("com.google.devtools.ksp")
}

// CI release signing: values are injected as env vars by the workflow (see
// .github/workflows/build.yml). Without them (e.g. local builds) the release
// build stays unsigned.
val keystoreFile = System.getenv("KEYSTORE_FILE")
val keystorePassword = System.getenv("KEYSTORE_PASSWORD")
val hasSigning = !keystoreFile.isNullOrEmpty() && !keystorePassword.isNullOrEmpty()

android {
    namespace = "com.furflix.app"
    compileSdk {
        version = release(37) {
            minorApiLevel = 2
        }
    }

    signingConfigs {
        if (hasSigning) {
            create("release") {
                storeFile = file(keystoreFile!!)
                storePassword = keystorePassword
                keyAlias = System.getenv("KEY_ALIAS") ?: "furflix-release"
                keyPassword = System.getenv("KEY_PASSWORD") ?: keystorePassword
                storeType = "PKCS12"
            }
        }
    }

    defaultConfig {
        applicationId = "com.furflix.app"
        minSdk = 26
        targetSdk = 36
        // 独立版本线:与上游(FurrychX)的 versionCode/versionName 完全脱钩,
        // 只在本线内单调递增;上游的 7/1.7beta 不再是合并时需要采纳的对齐项。
        // CI 构建通过 -PappVersionCode / -PappVersionName 注入自动递增的语义化版本
        // (见 .github/workflows/next_version.py 与 .github/workflows/build.yml);未传参时回落基线值。
        versionCode = (project.findProperty("appVersionCode") as? String)
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?.toInt()
            ?: 2
        versionName = (project.findProperty("appVersionName") as? String)
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: "1.1"

        // CI release builds pass -Pabi=arm64-v8a; builds without the property stay universal
        (project.findProperty("abi") as? String)
            ?.split(",")
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() }
            ?.let { ndk { abiFilters += it } }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            // WebP 图标资源无需 PNG 阶段压缩(crunch),跳过可缩短构建时间
            // (采纳自上游 1.7beta 的构建配置)
            isCrunchPngs = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            if (hasSigning) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
    }

    androidResources {
        // Keep only the app's supported locales (drops ~80 unused AAR locale tables)
        localeFilters += listOf("en", "ru", "uk", "zh-rCN")
        // Already Brotli-11 compressed assets (.brbin avoids double compression in APK)
        noCompress += listOf("brbin")
    }

    lint {
        // i18n audit is report-style: missing/extra translations surface in the lint
        // report but must not break CI during upstream rebase windows.
        warning += listOf("MissingTranslation", "ExtraTranslation")
    }

    packaging {
        jniLibs {
            // Compress native .so binaries inside the APK to reduce installer download size
            useLegacyPackaging = true
        }
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
            excludes += "META-INF/versions/9/OSGI-INF/MANIFEST.MF"
            // PdfBox-Android 与 BouncyCastle 各自带了许可证/依赖清单，
            // 合并时同名冲突会让打包失败——这些元数据运行时用不到
            excludes += "META-INF/DEPENDENCIES"
            excludes += "META-INF/LICENSE*"
            excludes += "META-INF/NOTICE*"
            // Strip unused coroutine debug probes, tooling descriptors, AAR version stamps,
            // and BouncyCastle post-quantum (Picnic/SIKE) lookup tables (~4 MB) unused by PDFBox
            excludes += "DebugProbesKt.bin"
            excludes += "kotlin-tooling-metadata.json"
            excludes += "META-INF/com/android/build/gradle/app-metadata.properties"
            excludes += "META-INF/*.version"
            excludes += "META-INF/androidx.*.version"
            excludes += "META-INF/kotlinx_*.version"
            excludes += "org/bouncycastle/pqc/**"
            excludes += "org/bouncycastle/x509/CertPathReviewerMessages*.properties"
        }
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2026.12.00")
    implementation(composeBom)

    implementation("androidx.core:core-ktx:1.20.0")
    implementation("androidx.appcompat:appcompat:1.8.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.11.1")
    implementation("androidx.core:core-splashscreen:1.2.0")
    implementation("androidx.activity:activity-compose:1.13.1")

    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.compose.animation:animation")
    implementation("androidx.compose.foundation:foundation")

    implementation("dev.chrisbanes.haze:haze:2.2.0")
    implementation("dev.chrisbanes.haze:haze-blur:2.2.0")

    implementation("androidx.navigation:navigation-compose:2.10.2")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.11.1")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.11.1")
    implementation("androidx.lifecycle:lifecycle-process:2.11.1")

    implementation("io.coil-kt.coil3:coil-compose:3.7.0")
    implementation("io.coil-kt.coil3:coil-gif:3.7.0")
    implementation("io.coil-kt.coil3:coil-network-okhttp:3.7.0")

    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.13.0")

    implementation("com.squareup.okhttp3:okhttp:5.5.1")
    implementation("com.squareup.okhttp3:logging-interceptor:5.5.1")
    // br + zstd + gzip 解压：OkHttp 5.5 起提供 CompressionInterceptor，联合装配
    // Zstd + Brotli + Gzip 三套解码器（OkHttp 降级路径使用；Android 14+ HttpEngine
    // 路径由系统原生 C++ 引擎负责 br/gzip/HTTP3 协商）。
    implementation("com.squareup.okhttp3:okhttp-brotli:5.5.1")
    implementation("com.squareup.okhttp3:okhttp-zstd:5.5.1")

    implementation("org.jsoup:jsoup:1.24.1")

    // PDF 文本层抽取（文档查看器：复制/翻译 PDF 文字）。系统 PdfRenderer 只能
    // 栅格化页面、拿不到文字，故引 Apache PDFBox 的 Android 移植版（Apache 2.0）。
    implementation("com.tom-roush:pdfbox-android:2.0.27.0")

    implementation("androidx.datastore:datastore-preferences:1.3.0")
    // 下载媒体 EXIF 元数据写入（支持 JPEG / PNG / WebP 无损写作者、拍摄日期与备注）
    implementation("androidx.exifinterface:exifinterface:1.4.2")

    // 音频播放内核：ExoPlayer 走系统 MediaCodec 硬解、默认按源采样率配置 AudioTrack；
    // PlaybackParameters 变速走 Sonic，只改时长不改音高（变速不变调）。media3-session
    // 提供 MediaSessionService：后台保活 + 系统媒体通知栏/锁屏控制。
    implementation("androidx.media3:media3-exoplayer:1.11.2")
    implementation("androidx.media3:media3-session:1.11.2")
    // 音频取流必须带 FA 会话头（d.furaffinity.net 原件直链对无会话请求 403），
    // 故用 OkHttp 数据源替换 ExoPlayer 默认的 DefaultHttpDataSource。
    implementation("androidx.media3:media3-datasource-okhttp:1.11.2")

    // Baseline profile installer: applies the compiled profile at install/first-run
    implementation("androidx.profileinstaller:profileinstaller:1.4.1")

    debugImplementation("androidx.compose.ui:ui-tooling")
    debugImplementation("androidx.compose.ui:ui-test-manifest")

    // LeakCanary for memory leak detection
    debugImplementation("com.squareup.leakcanary:leakcanary-android:2.14")

    val roomVersion = "2.8.5"
    implementation("androidx.room:room-runtime:$roomVersion")
    implementation("androidx.room:room-ktx:$roomVersion")
    ksp("androidx.room:room-compiler:$roomVersion")

    // Translation engine unit tests (pure JVM, no Android framework)
    testImplementation("junit:junit:4.13.2")
}
