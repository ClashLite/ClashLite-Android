plugins {
    id("com.android.application") version "8.11.0"
    id("org.jetbrains.kotlin.android") version "2.1.21"
    id("org.jetbrains.kotlin.plugin.compose") version "2.1.21"
}

// 未配置校验值时关闭本地预览入口。配置文件只含盐和派生值。
val debugAccess = providers.gradleProperty("clashLiteDebugAccessFile").orNull
    ?.let { file(it) }
    ?: providers.environmentVariable("LOCALAPPDATA").orNull
        ?.let { file("$it/ClashLite-Signing/debug-access.txt") }
val debugVerifier = debugAccess?.let { providers.fileContents(layout.file(provider { it })).asText.orNull }
    ?.trim().orEmpty()
require(debugVerifier.isEmpty() || debugVerifier.matches(Regex("[a-zA-Z0-9+/]{22}==[.][a-zA-Z0-9+/]{43}=")))

android {
    namespace = "app.clashlite"
    compileSdk = 36
    androidResources { localeFilters += listOf("en", "zh") }
    defaultConfig {
        applicationId = "app.clashlite"
        ndk { abiFilters += "arm64-v8a" }
        minSdk = 26
        targetSdk = 36
        buildConfigField("String", "DEBUG_VERIFIER", "\"$debugVerifier\"")
        versionCode = 7
        versionName = "0.1.4"
    }
    packaging { jniLibs.useLegacyPackaging = true }
    buildFeatures { compose = true; buildConfig = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
        }
    }
}

kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }

tasks.withType<Test>().configureEach {
    inputs.files("src/main/res/raw/mainland.yaml", "src/main/res/raw/overseas.yaml")
    val cases = layout.buildDirectory.dir("routing/$name")
    outputs.dir(cases)
    systemProperty("routing.output", cases.get().asFile.absolutePath)
}

dependencies {
    testImplementation("junit:junit:4.13.2")
    implementation("com.google.zxing:core:3.5.3")
    implementation("org.snakeyaml:snakeyaml-engine:2.9")
    implementation(platform("androidx.compose:compose-bom:2025.06.01"))
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.compose.material3:material3")
}
