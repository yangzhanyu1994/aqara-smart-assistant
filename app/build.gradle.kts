plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
    id("app.cash.paparazzi")
}

// CI supplies these only for the key-bearing release build. With no values,
// local builds and CI lint/tests never use a release key or fall back to debug signing.
val aqaraReleaseStoreFile = providers.environmentVariable("AQARA_RELEASE_STORE_FILE").orNull
val aqaraReleaseStorePassword = providers.environmentVariable("AQARA_RELEASE_STORE_PASSWORD").orNull
val aqaraReleaseKeyAlias = providers.environmentVariable("AQARA_RELEASE_KEY_ALIAS").orNull
val aqaraReleaseKeyPassword = providers.environmentVariable("AQARA_RELEASE_KEY_PASSWORD").orNull
val aqaraReleaseSigning = listOf(
    aqaraReleaseStoreFile,
    aqaraReleaseStorePassword,
    aqaraReleaseKeyAlias,
    aqaraReleaseKeyPassword,
)
val aqaraReleaseSigningEnabled = aqaraReleaseSigning.any { it != null }
require(!aqaraReleaseSigningEnabled || aqaraReleaseSigning.all { !it.isNullOrBlank() }) {
    "Incomplete Android release signing configuration."
}

android {
    namespace = "com.aqaraassistant.app"
    compileSdk = 35
    defaultConfig {
        applicationId = "com.aqaraassistant.app"
        minSdk = 33
        targetSdk = 35
        versionCode = 24
        versionName = "1.1.11"
    }
    signingConfigs {
        getByName("debug") {
            storeFile = file("debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
        if (aqaraReleaseSigningEnabled) {
            create("privateRelease") {
                storeFile = file(requireNotNull(aqaraReleaseStoreFile))
                storePassword = requireNotNull(aqaraReleaseStorePassword)
                keyAlias = requireNotNull(aqaraReleaseKeyAlias)
                keyPassword = requireNotNull(aqaraReleaseKeyPassword)
            }
        }
    }
    buildTypes {
        getByName("release") {
            if (aqaraReleaseSigningEnabled) {
                signingConfig = signingConfigs.getByName("privateRelease")
            }
        }
        getByName("debug") {
            applicationIdSuffix = ".m1check"
            signingConfig = signingConfigs.getByName("debug")
        }
        create("preview") {
            initWith(getByName("debug"))
            applicationIdSuffix = ".v3preview"
            matchingFallbacks += listOf("debug")
        }
    }
    buildFeatures { compose = true; buildConfig = true }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
}
kotlin { jvmToolchain(17) }
dependencies {
    implementation(project(":core:host"))
    implementation(project(":core:mcp"))
    implementation(project(":designsystem"))
    implementation(project(":core:llm"))
    implementation(project(":core:agent"))
    implementation(project(":core:local-llm"))
    implementation(project(":core:voice"))
    implementation(project(":core:skills"))
    testImplementation(kotlin("test-junit"))
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.10.2")
    testImplementation("app.cash.paparazzi:paparazzi:1.3.5")
    implementation("io.coil-kt:coil-compose:2.7.0")
    implementation("io.coil-kt:coil-svg:2.7.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-ktx:2.8.7")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    debugImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.9.0")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.work:work-runtime-ktx:2.10.0")
    implementation("io.ktor:ktor-client-okhttp:3.2.3")
    implementation("io.modelcontextprotocol:kotlin-sdk-client:0.10.0")
    implementation("org.osmdroid:osmdroid-android:6.1.20")
}
