import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

fun loadEnvOrLocalProperties(): Map<String, String> {
    val result = mutableMapOf<String, String>()
    listOf(
        rootProject.file("local.properties"),
        rootProject.file(".env")
    ).forEach { file ->
        if (file.exists()) {
            file.readLines().forEach { rawLine ->
                val line = rawLine.trim()
                if (line.isNotEmpty() && !line.startsWith("#") && line.contains("=")) {
                    val idx = line.indexOf('=')
                    val key = line.substring(0, idx).trim()
                    val value = line.substring(idx + 1).trim().removeSurrounding("\"").removeSurrounding("'")
                    if (key.isNotEmpty()) result[key] = value
                }
            }
        }
    }
    return result
}

val envProps = loadEnvOrLocalProperties()
val nvidiaApiKey = (envProps["NVIDIA_API_KEY"] ?: System.getenv("NVIDIA_API_KEY") ?: "")
    .replace("\"", "\\\"")
val nvidiaBaseUrl = (envProps["NVIDIA_BASE_URL"] ?: System.getenv("NVIDIA_BASE_URL") ?: "https://integrate.api.nvidia.com/v1")
    .replace("\"", "\\\"")

android {
    namespace = "com.forge.ai"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.forge.ai"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "1.0.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        buildConfigField("String", "NVIDIA_API_KEY", "\"$nvidiaApiKey\"")
        buildConfigField("String", "NVIDIA_BASE_URL", "\"$nvidiaBaseUrl\"")
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        jniLibs {
            pickFirsts += listOf("**/libc++_shared.so", "**/libfbjni.so")
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.core.splashscreen)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.graphics)
    implementation(libs.androidx.ui.tooling.preview)
    implementation(libs.androidx.material3)
    implementation(libs.androidx.material.icons.extended)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.datastore.preferences)

    implementation(libs.okhttp)
    implementation(libs.okhttp.logging)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.haze)

    implementation("com.swmansion.enriched.markdown:compose:0.3.0")
    implementation("com.swmansion.enriched.markdown:code-highlight:0.3.0")
    implementation("com.swmansion.enriched.markdown:math:0.3.0")

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    debugImplementation(libs.androidx.ui.tooling)
}
