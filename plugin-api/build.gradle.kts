plugins {
    id("com.android.library")
    alias(libs.plugins.kotlin.android)
}

group = "com.ahu.ahutong"
version = "2.0.0"

android {
    namespace = "com.ahu.ahutong.core.plugin"
    compileSdk = 36
    defaultConfig { minSdk = 26 }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
}

kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_11) } }
