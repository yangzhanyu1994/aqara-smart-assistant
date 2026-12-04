plugins { id("com.android.application"); id("org.jetbrains.kotlin.android"); id("org.jetbrains.kotlin.plugin.compose") }
android {
    namespace = "com.aqaraassistant.app"
    compileSdk = 35
    defaultConfig { applicationId = "com.aqaraassistant.app"; minSdk = 33; targetSdk = 35; versionCode = 1; versionName = "0.1.0" }
    buildTypes {
        getByName("debug") { applicationIdSuffix = ".m1check" }
        create("preview") {
            initWith(getByName("debug"))
            applicationIdSuffix = ".v3preview"
            matchingFallbacks += listOf("debug")
        }
    }
    buildFeatures { compose = true }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
}
kotlin { jvmToolchain(17) }
dependencies {
    implementation(project(":core:host"))
    implementation(project(":core:mcp"))
    implementation(project(":designsystem"))
    implementation(project(":core:llm"))
    implementation(project(":core:voice"))
    implementation(project(":core:skills"))
    testImplementation(kotlin("test-junit"))
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.10.2")
    implementation("io.coil-kt:coil-compose:2.7.0")
    implementation("io.coil-kt:coil-svg:2.7.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-ktx:2.8.7")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    debugImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.compose.material3:material3")
}
