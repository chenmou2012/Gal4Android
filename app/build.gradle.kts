plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "com.gal4mac.android"
    compileSdk = 36

    defaultConfig {
        // 必须与 "com.winlator" 等长，见 gradle.properties 的 gal4.applicationId。
        applicationId = providers.gradleProperty("gal4.applicationId").get()
        minSdk = 26
        // 内置 Wine 要直接执行数据目录里的 rootfs 二进制，targetSdk 29 起系统禁止（W^X），与上游 Winlator 一致。
        targetSdk = 28
        versionCode = 1
        versionName = "0.1.0-prototype"
        testInstrumentationRunner = "com.gal4mac.android.RenderingInstrumentation"
        ndk { abiFilters += "arm64-v8a" }
    }

    packaging {
        // Winlator 运行时从 nativeLibraryDir 加载 PulseAudio 等库，需要解压到磁盘。
        jniLibs.useLegacyPackaging = true
    }

    androidResources {
        // 资源包本身已经是 zstd 压缩。
        noCompress += "tzst"
    }

    lint {
        disable += "ExpiredTargetSdkVersion"
        disable += "OldTargetApi"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
    }
}

dependencies {
    implementation(project(":core"))
    implementation(project(":winlator"))
    // 导入压缩包（zip / 7z）。与 :winlator 用的版本相同。
    implementation("org.apache.commons:commons-compress:1.20")
    implementation("org.tukaani:xz:1.7")
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.material3)
    implementation(libs.compose.material.icons)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.activity.compose)
    implementation(libs.lifecycle.viewmodel.compose)
    implementation(libs.webkit)
}
