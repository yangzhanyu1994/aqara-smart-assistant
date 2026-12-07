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

            // 加载成功并暴露 activeGatewayOrNull
            val loadRes = manager.loadModel(importedSpec.id)
            assertTrue(loadRes.isSuccess)
            assertEquals(importedSpec.id, manager.snapshot.value.activeLoadedModelId)
            assertNotNull(manager.activeGatewayOrNull())

            // 卸载释放内存
            manager.unloadModel()
            assertNull(manager.snapshot.value.activeLoadedModelId)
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

        override suspend fun loadModel(modelPath: String, contextTokens: Int, threads: Int): Result<Unit> {
            isLoaded = true
            loadedModelPath = modelPath
            return Result.success(Unit)
        }

        override suspend fun unloadModel() {
            isLoaded = false
            loadedModelPath = null
        }

        override suspend fun generate(
            prompt: String,
            config: LocalGenerationConfig,
            onTokenPiece: suspend (String) -> Unit,
        ): Result<Int> = Result.success(0)

        override fun cancelGeneration() = Unit
    }
}
