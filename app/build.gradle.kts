import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}


// 发布签名：keystore.properties 不进版本库；没有它时回退 debug 签名，保证本地能编译。
val keystorePropertiesFile = rootProject.file("keystore.properties")
val keystoreProperties = Properties().apply {
    if (keystorePropertiesFile.isFile) {
        keystorePropertiesFile.inputStream().use { load(it) }
    }
}

// debug 包有 16 个 dex，GSI 上又没 dexopt；压缩 dex 会把 debug 冷启动从 3.3s 拉到 3.9s。
// 所以只对 release 压缩：debug 保持 Stored，release 走 Defl（6.81MB → 4.33MB）。
// 依据：docs/audit/APK_SIZE.md §4.1 / docs/audit/STARTUP.md。
val debugOnlyBuild = gradle.startParameter.taskNames.isNotEmpty() &&
    gradle.startParameter.taskNames.all { it.contains("Debug", ignoreCase = true) }

android {
    namespace = "com.skyfire.piano"
    compileSdk = 37
    compileSdkMinor = 1

    defaultConfig {
        applicationId = "com.skyfire.piano"
        // 只跑 Android 12（API 31）以上；target 跟进到 Android 17（API 37）
        minSdk = 31
        targetSdk = 37
        versionCode = 156
        versionName = "1.10.77"
        ndk {
            // 只带 arm64 采样；模拟器 x86_64 也能跑（采样是 PCM，不依赖 ABI）
            abiFilters += listOf("arm64-v8a", "x86_64")
        }
    }

    signingConfigs {
        create("release") {
            if (keystorePropertiesFile.isFile) {
                storeFile = rootProject.file(keystoreProperties.getProperty("storeFile"))
                storePassword = keystoreProperties.getProperty("storePassword")
                keyAlias = keystoreProperties.getProperty("keyAlias")
                keyPassword = keystoreProperties.getProperty("keyPassword")
                enableV1Signing = true
                enableV2Signing = true
                enableV3Signing = true
            }
        }
    }

    buildTypes {
        debug {
            isMinifyEnabled = false
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = if (keystorePropertiesFile.isFile) signingConfigs.getByName("release") else signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }

    buildFeatures {
        compose = true
    }

    // 内置采样是 16bit PCM（未压缩）。AAPT2 对 .wav 这类媒体扩展名默认不压缩，
    // 所以 assets 里改名为 <n>.pcm（见 InstrumentStore.readSample）：15 个采样
    // 2.67MB → 1.79MB，APK 少约 860KB。别再加 noCompress("wav")，那只会明确禁用压缩。
    packaging {
        resources.excludes += setOf(
            "/META-INF/{AL2.0,LGPL2.1}",
            "/META-INF/*.version",
            // commons-compress 硬依赖 commons-codec，但只有 DoubleMetaphone 会读这些
            // 音译表；本项目用不到（Archive.kt 只用 tar/bzip2/gzip/zip）。
            // 128 个 txt ≈ 97KB 压缩体积，R8 删不掉 Java 资源，只能打包时排除。
            "/org/apache/commons/codec/**",
            // 库自带的许可文本/调试探针，发布物里不需要（AAR 里仍有）
            "/META-INF/**/LICENSE.txt",
            "/DebugProbesKt.bin",
            "/kotlin-tooling-metadata.json",
        )
        // uinput 键盘的 JNI 库要按绝对路径 System.load，必须解压到 nativeLibraryDir
        jniLibs.useLegacyPackaging = true
        // 侧载分发：压缩 classes.dex，APK 6.81MB → 4.33MB（实测，见 docs/audit/APK_SIZE.md §4.1）。
        // debug 不压（16 dex + 无 dexopt，压了冷启动 3.3s→3.9s）；release 才压。
        dex.useLegacyPackaging = !debugOnlyBuild
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_21)
    }
}

dependencies {
    // 纯 JVM 核心逻辑：谱面 / 键位 / 时间轴 / 编辑器编解码
    implementation(project(":core"))
    // 声明式云曲库引擎（纯 JVM，Android 侧只补存储/TLS/Keystore）
    implementation(project(":cloud-engine"))
    // 四套 UI 引擎的 kit/theme/liquid 与 i18n（Android library）
    implementation(project(":ui-kit"))
    // COUI-Kit：ColorOS 17 风格组件（第四套界面引擎）
    implementation("io.github.itoseo:coui:0.0.1-alpha24")
    // COUI 官方图标（底栏、箭头、菜单指示）
    implementation("io.github.itoseo:coui-icons:0.0.1-alpha24")
    implementation("top.yukonga.miuix.kmp:miuix-ui-android:0.9.4")
    // Miuix 官方 preference 组件：SuperDropdown 的 0.9.x 继任者（WindowDropdownPreference）
    implementation("top.yukonga.miuix.kmp:miuix-preference-android:0.9.4")
    // 液态玻璃：backdrop 录制 + blur + 折射（SukiSU-Ultra / miuix 官方 blur 模块）
    implementation("top.yukonga.miuix.kmp:miuix-blur:0.9.4")
    // Miuix Navigation3：二级页模板（NavDisplay + 预测性返回 + 左滑返回）
    implementation("top.yukonga.miuix.kmp:miuix-nav-android:0.9.4")
    // Material 3 界面引擎：和 Miuix 引擎二选一（版本跟 miuix 0.9.4 的 window-size-class 对齐）
    implementation("org.jetbrains.compose.material3:material3-android:1.13.0")
    // 主题引擎的调色盘生成：Miuix 运行时本来就带这个库，这里显式声明才能编译期调用
    implementation("com.materialkolor:material-color-utilities:5.0.1")
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.core:core-ktx:1.19.1")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.11.1")
    implementation("dev.rikka.shizuku:api:13.1.5")
    implementation("dev.rikka.shizuku:provider:13.1.5")
    // 解压：tar / tar.gz / tgz / gz / bz2（7z、rar 另说，见 Archive.kt）
    implementation("org.apache.commons:commons-compress:1.28.0")
    // 乐谱核心格式转换（独立仓库 sky-sheet-kit-kotlin，com.skysheet 包）
    implementation("com.skysheet:sky-sheet-kit:1.2.0")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}
