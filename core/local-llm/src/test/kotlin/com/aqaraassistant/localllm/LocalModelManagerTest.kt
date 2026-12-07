package com.aqaraassistant.localllm

import kotlinx.coroutines.runBlocking
import java.io.ByteArrayInputStream
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LocalModelManagerTest {

    @Test
    fun validatesGgufMagicImportsLoadsSwitchesUnloadsAndDeletesModels() = runBlocking {
        val tempDir = Files.createTempDirectory("minicpm-mgr-test").toFile()
        try {
            val registry = InMemoryRegistry()
            val fakeEngine = RecordingEngine()
            val manager = LocalModelManager(
                modelsDir = tempDir,
                prefsStorage = registry,
                engine = fakeEngine,
                resourceReader = { DeviceResourceSnapshot(availableStorageMb = 8192, availableRamMb = 6144, totalRamMb = 12288) },
            )

            // 非 GGUF 魔数文件必须拒绝导入
            val badBytes = "NOT_A_GGUF_FILE_12345678".toByteArray()
            val badImport = manager.importLocalGguf("broken.gguf") { ByteArrayInputStream(badBytes) }
            assertTrue(badImport.isFailure)

            // 合法 GGUF 魔数导入成功并记录 SHA-256
            val validBytes = byteArrayOf(0x47, 0x47, 0x55, 0x46, 0x03, 0x00, 0x00, 0x00) + ByteArray(32) { 0x2A }
            val okImport = manager.importLocalGguf("MiniCPM5-Custom.gguf") { ByteArrayInputStream(validBytes) }
            assertTrue(okImport.isSuccess)
            val importedSpec = okImport.getOrThrow()

            // 加载成功（默认 useGpu=false）会先 cancelGeneration() 防死锁，并暴露 activeGatewayOrNull 与后端摘要
            val loadRes = manager.loadModel(importedSpec.id)
            assertTrue(loadRes.isSuccess)
            assertEquals(1, fakeEngine.cancelCalls)
            assertEquals(false, fakeEngine.lastUseGpu)
            assertEquals("CPU 6大核·KleidiAI·Q8 KV", manager.snapshot.value.activeBackendSummary)
            assertEquals(importedSpec.id, manager.snapshot.value.activeLoadedModelId)
            assertNotNull(manager.activeGatewayOrNull())

            // 系统提示词后台预热与状态提示更新可正常触发
            manager.warmupSystemPrompt("客厅有主灯")
            assertTrue(fakeEngine.lastWarmupPrompt.orEmpty().contains("<|im_start|>system\n客厅有主灯<|im_end|>"))
            manager.reportStatusNotice("检测到上次端侧模型加载异常，已安全跳过")
            assertEquals("检测到上次端侧模型加载异常，已安全跳过", manager.snapshot.value.statusBanner)

            // 卸载释放内存
            manager.unloadModel()
            assertNull(manager.snapshot.value.activeLoadedModelId)
            assertNull(manager.snapshot.value.activeBackendSummary)
            assertNull(manager.activeGatewayOrNull())

            // 删除模型释放磁盘空间
            manager.deleteModel(importedSpec.id)
            assertFalse(File(tempDir, importedSpec.fileName).exists())
            assertTrue(manager.snapshot.value.entries.none { it.spec.id == importedSpec.id })
        } finally {
            tempDir.deleteRecursively()
        }
    }

    private class InMemoryRegistry : LocalModelManager.ImportedRegistryStorage {
        private var list: List<ImportedModelRecord> = emptyList()
        override fun loadImported(): List<ImportedModelRecord> = list
        override fun saveImported(records: List<ImportedModelRecord>) {
            list = records
        }
    }

    private class RecordingEngine : LocalInferenceEngine {
        override var isLoaded: Boolean = false
            private set
        override var loadedModelPath: String? = null
            private set
        override var activeBackendSummary: String = ""
            private set
        var lastUseGpu: Boolean? = null
            private set
        var lastWarmupPrompt: String? = null
            private set
        var cancelCalls: Int = 0
            private set

        override suspend fun loadModel(modelPath: String, contextTokens: Int, threads: Int): Result<Unit> =
            loadModel(modelPath, contextTokens, threads, useGpu = true)

        override suspend fun loadModel(
            modelPath: String,
            contextTokens: Int,
            threads: Int,
            useGpu: Boolean,
        ): Result<Unit> {
            isLoaded = true
            loadedModelPath = modelPath
            lastUseGpu = useGpu
            activeBackendSummary = if (useGpu) "Vulkan GPU·Q8 KV" else "CPU 6大核·KleidiAI·Q8 KV"
            return Result.success(Unit)
        }

        override suspend fun warmupPrefix(prompt: String): Result<Unit> {
            lastWarmupPrompt = prompt
            return Result.success(Unit)
        }

        override suspend fun unloadModel() {
            isLoaded = false
            loadedModelPath = null
            activeBackendSummary = ""
        }

        override suspend fun generate(
            prompt: String,
            config: LocalGenerationConfig,
            onTokenPiece: suspend (String) -> Unit,
        ): Result<Int> = Result.success(0)

        override fun cancelGeneration() {
            cancelCalls++
        }
    }
}
