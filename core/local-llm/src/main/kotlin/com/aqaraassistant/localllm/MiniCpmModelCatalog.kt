package com.aqaraassistant.localllm

/** 端侧 MiniCPM 预置/导入模型规格声明。权重不打包入 APK，统一按需下载或本地导入。 */
data class LocalModelSpec(
    val id: String,
    val displayName: String,
    val family: String,
    val quantization: String,
    val fileName: String,
    val sizeBytes: Long,
    val minRamMb: Int,
    val minStorageMb: Int,
    val license: String,
    val supportsTools: Boolean,
    val supportsVision: Boolean,
    val downloadUrl: String,
    val mirrorUrl: String,
    val expectedSha256: String? = null,
    val recommended: Boolean = false,
    val isImported: Boolean = false,
    val description: String = "",
)

object MiniCpmModelCatalog {
    const val MINICPM5_2B_ID = "minicpm5-2b-q4km"
    const val MINICPM5_1B_ID = "minicpm5-1b-q4km"
    const val MINICPM_V_47_1B_ID = "minicpm-v-4.7-1b-q4km"

    val builtinSpecs: List<LocalModelSpec> = listOf(
        LocalModelSpec(
            id = MINICPM5_2B_ID,
            displayName = "MiniCPM5-2B (Q4_K_M)",
            family = "MiniCPM5",
            quantization = "Q4_K_M",
            fileName = "MiniCPM5-2B-Q4_K_M.gguf",
            sizeBytes = 1_561_318_368L,
            minRamMb = 4096,
            minStorageMb = 2048,
            license = "Apache-2.0",
            supportsTools = true,
            supportsVision = false,
            downloadUrl = "https://huggingface.co/openbmb/MiniCPM5-2B-GGUF/resolve/main/MiniCPM5-2B-Q4_K_M.gguf",
            mirrorUrl = "https://hf-mirror.com/openbmb/MiniCPM5-2B-GGUF/resolve/main/MiniCPM5-2B-Q4_K_M.gguf",
            recommended = true,
            description = "参赛主推文本 Agent 模型，2B 级别中文工具调用与多步推理能力强。",
        ),
        LocalModelSpec(
            id = MINICPM5_1B_ID,
            displayName = "MiniCPM5-1B (Q4_K_M)",
            family = "MiniCPM5",
            quantization = "Q4_K_M",
            fileName = "MiniCPM5-1B-Q4_K_M.gguf",
            sizeBytes = 688_065_920L,
            minRamMb = 2560,
            minStorageMb = 1024,
            license = "Apache-2.0",
            supportsTools = true,
            supportsVision = false,
            downloadUrl = "https://huggingface.co/openbmb/MiniCPM5-1B-GGUF/resolve/main/MiniCPM5-1B-Q4_K_M.gguf",
            mirrorUrl = "https://hf-mirror.com/openbmb/MiniCPM5-1B-GGUF/resolve/main/MiniCPM5-1B-Q4_K_M.gguf",
            recommended = false,
            description = "极速轻量档（约 656MB），内存占用极低，适合快速响应与低功耗场景。",
        ),
        LocalModelSpec(
            id = MINICPM_V_47_1B_ID,
            displayName = "MiniCPM-V-4.7-1B (Q4_K_M)",
            family = "MiniCPM-V",
            quantization = "Q4_K_M",
            fileName = "MiniCPM-V-4_7-1B-Q4_K_M.gguf",
            sizeBytes = 672_003_680L,
            minRamMb = 3072,
            minStorageMb = 1200,
            license = "Apache-2.0",
            supportsTools = true,
            supportsVision = true,
            downloadUrl = "https://huggingface.co/openbmb/MiniCPM-V-4.7-1B-gguf/resolve/main/MiniCPM-V-4_7-1B-Q4_K_M.gguf",
            mirrorUrl = "https://hf-mirror.com/openbmb/MiniCPM-V-4.7-1B-gguf/resolve/main/MiniCPM-V-4_7-1B-Q4_K_M.gguf",
            recommended = false,
            description = "轻量化高速模型（支持原生工具调用与对话，后续配合 mmproj 支持视觉感知）。",
        ),
    )

    fun findBuiltin(id: String): LocalModelSpec? = builtinSpecs.firstOrNull { it.id == id }
}
