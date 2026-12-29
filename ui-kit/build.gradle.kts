import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.skyfire.piano.uikit"
    compileSdk = 37
    compileSdkMinor = 1

    defaultConfig {
        minSdk = 31
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }

    buildFeatures {
        compose = true
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_21)
    }
}

dependencies {
    // 四套 UI 引擎：组件层（ui.kit/theme/liquid）与多语言都在这个模块；
    // app 仍按需直接使用引擎类型，所以这里用 api 暴露。
    api("io.github.itoseo:coui:0.0.1-alpha24")
    api("io.github.itoseo:coui-icons:0.0.1-alpha24")
    api("top.yukonga.miuix.kmp:miuix-ui-android:0.9.4")
    api("top.yukonga.miuix.kmp:miuix-blur:0.9.4")
    api("org.jetbrains.compose.material3:material3-android:1.13.0")
    api("com.materialkolor:material-color-utilities:5.0.1")
}
