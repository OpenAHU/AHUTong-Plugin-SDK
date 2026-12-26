plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
}

android {
    namespace = "org.openahu.example"
    compileSdk = 36
    defaultConfig {
        applicationId = "org.openahu.example"
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "1.0.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    buildTypes {
        debug { applicationIdSuffix = ".preview" }
        release { isMinifyEnabled = false }
    }
    sourceSets["debug"].assets.srcDir("ahup")
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
}

kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_11) } }

abstract class PreparePayload : DefaultTask() {
    @get:InputFile abstract val apk: RegularFileProperty
    @get:OutputDirectory abstract val output: DirectoryProperty

    @TaskAction fun copyPayload() {
        apk.get().asFile.copyTo(output.file("payload.apk").get().asFile, overwrite = true)
    }
}

val testPayload = tasks.register<PreparePayload>("prepareTestPayload") {
    dependsOn("assembleRelease")
    apk.set(layout.buildDirectory.file("outputs/apk/release/plugin-release-unsigned.apk"))
}

androidComponents.onVariants(androidComponents.selector().withBuildType("debug")) { variant ->
    variant.androidTest?.sources?.assets?.addGeneratedSourceDirectory(testPayload, PreparePayload::output)
}

dependencies {
    // The host supplies the contract at runtime. Only the standalone preview embeds it.
    debugImplementation(project(":plugin-api"))
    debugImplementation(libs.activity)
    releaseCompileOnly(project(":plugin-api"))
    testImplementation(libs.junit)
    androidTestImplementation(libs.runner)
    androidTestImplementation(libs.android.junit)
}
