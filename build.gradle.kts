buildscript {
    repositories {
        mavenCentral()
    }
    dependencies {
        // :winlator 构建时改写资源包里写死的包名路径（见 winlator/build.gradle.kts 的 patchPackagePaths）。
        classpath("org.apache.commons:commons-compress:1.26.2")
        classpath("com.github.luben:zstd-jni:1.5.6-3")
    }
}

plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.kotlin.serialization) apply false
}
