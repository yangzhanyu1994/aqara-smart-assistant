import java.io.File
import java.net.URI

plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.serialization")
}

val llamaCppTag = "b13043"
val llamaCppSourceDir = providers.environmentVariable("LLAMA_CPP_DIR").orNull
    ?.takeIf { it.isNotBlank() }
    ?.let { File(it) }
    ?: file(".llama-cpp/$llamaCppTag")

val vulkanHeadersTag = "v1.3.296"
val vulkanHeadersDir = providers.environmentVariable("VULKAN_HEADERS_DIR").orNull
    ?.takeIf { it.isNotBlank() }
    ?.let { File(it) }
    ?: file(".llama-cpp/vulkan-headers-1.3.296")

fun downloadAndExtractTarGz(
    urlStr: String,
    archiveFile: File,
    extractedDirName: String,
    targetDir: File,
    markerRelativePath: String,
) {
    if (File(targetDir, markerRelativePath).exists()) {
        return
    }
    val parent = targetDir.parentFile ?: error("Invalid target dir: ${targetDir.absolutePath}")
    parent.mkdirs()
    URI(urlStr).toURL().openStream().use { input ->
        archiveFile.outputStream().use { output -> input.copyTo(output) }
    }
    val tarExit = ProcessBuilder("tar", "-xzf", archiveFile.absolutePath, "-C", parent.absolutePath)
        .inheritIO()
        .start()
        .waitFor()
    check(tarExit == 0) { "tar extract failed with $tarExit for $urlStr" }
    val extracted = File(parent, extractedDirName)
    if (extracted.exists()) {
        // Gradle outputs.dir 会预先创建空目录，必须先清理再移动解压目录
        if (targetDir.exists() && !File(targetDir, markerRelativePath).exists()) {
            targetDir.deleteRecursively()
        }
        if (!targetDir.exists()) {
            check(extracted.renameTo(targetDir)) {
                "Failed to move ${extracted.absolutePath} to ${targetDir.absolutePath}"
            }
        }
    }
    archiveFile.delete()
    check(File(targetDir, markerRelativePath).exists()) {
        "Failed to prepare $urlStr at ${targetDir.absolutePath}"
    }
}

val prepareLlamaCppSource by tasks.registering {
    outputs.dir(llamaCppSourceDir)
    doLast {
        downloadAndExtractTarGz(
            urlStr = "https://github.com/ggml-org/llama.cpp/archive/refs/tags/$llamaCppTag.tar.gz",
            archiveFile = File(llamaCppSourceDir.parentFile, "$llamaCppTag.tar.gz"),
            extractedDirName = "llama.cpp-$llamaCppTag",
            targetDir = llamaCppSourceDir,
            markerRelativePath = "include/llama.h",
        )
    }
}

val prepareVulkanHeaders by tasks.registering {
    outputs.dir(vulkanHeadersDir)
    doLast {
        downloadAndExtractTarGz(
            urlStr = "https://github.com/KhronosGroup/Vulkan-Headers/archive/refs/tags/$vulkanHeadersTag.tar.gz",
            archiveFile = File(vulkanHeadersDir.parentFile, "vulkan-headers-$vulkanHeadersTag.tar.gz"),
            extractedDirName = "Vulkan-Headers-${vulkanHeadersTag.removePrefix("v")}",
            targetDir = vulkanHeadersDir,
            markerRelativePath = "include/vulkan/vulkan.hpp",
        )
    }
}

tasks.named("preBuild") {
    dependsOn(prepareLlamaCppSource, prepareVulkanHeaders)
}

android {
    namespace = "com.aqaraassistant.localllm"
    compileSdk = 35
    ndkVersion = "27.3.13750724"

    defaultConfig {
        minSdk = 33
        consumerProguardFiles("consumer-rules.pro")
        ndk {
            abiFilters += listOf("arm64-v8a", "x86_64")
        }
        externalNativeBuild {
            cmake {
                arguments += listOf(
                    "-DCMAKE_BUILD_TYPE=Release",
                    "-DLLAMA_CPP_DIR=${llamaCppSourceDir.absolutePath}",
                    "-DVULKAN_HEADERS_DIR=${vulkanHeadersDir.absolutePath}",
                    "-DBUILD_SHARED_LIBS=OFF",
                    "-DGGML_NATIVE=OFF",
                    "-DGGML_BACKEND_DL=OFF",
                    "-DGGML_CPU_ALL_VARIANTS=OFF",
                    "-DGGML_OPENMP=OFF",
                    "-DGGML_LLAMAFILE=OFF",
                    "-DGGML_CPU_REPACK=ON",
                    "-DLLAMA_BUILD_TESTS=OFF",
                    "-DLLAMA_BUILD_EXAMPLES=OFF",
                    "-DLLAMA_BUILD_SERVER=OFF",
                    "-DLLAMA_BUILD_TOOLS=OFF",
                    "-DLLAMA_BUILD_COMMON=OFF",
                    "-DLLAMA_CURL=OFF",
                    "-DLLAMA_OPENSSL=OFF",
                )
            }
        }
    }

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin {
    jvmToolchain(17)
}

dependencies {
    api(project(":core:llm"))
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.10.2")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.9.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    testImplementation(kotlin("test-junit"))
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.10.2")
}
