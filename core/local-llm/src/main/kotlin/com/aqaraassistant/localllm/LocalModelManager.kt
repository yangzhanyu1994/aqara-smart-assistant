package com.aqaraassistant.localllm

import android.app.ActivityManager
import android.content.Context
import android.net.Uri
import android.os.StatFs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.InputStream
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlin.coroutines.coroutineContext

enum class LocalModelInstallState {
    NOT_INSTALLED,
    DOWNLOADING,
    DOWNLOADED,
    LOADING,
    LOADED,
    ERROR,
}

data class LocalModelEntry(
    val spec: LocalModelSpec,
    val state: LocalModelInstallState,
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = spec.sizeBytes,
    val filePath: String? = null,
    val sha256: String? = null,
    val errorMessage: String? = null,
) {
    val progress: Float
        get() = if (totalBytes > 0L) (downloadedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else 0f
}

data class DeviceResourceSnapshot(
    val availableStorageMb: Long = 0L,
    val availableRamMb: Long = 0L,
    val totalRamMb: Long = 0L,
)

data class LocalModelsSnapshot(
    val entries: List<LocalModelEntry> = emptyList(),
    val activeLoadedModelId: String? = null,
    val activeBackendSummary: String? = null,
    val lastInferenceStats: LocalInferenceStats? = null,
    val resources: DeviceResourceSnapshot = DeviceResourceSnapshot(),
    val statusBanner: String? = null,
)

@Serializable
internal data class ImportedModelRecord(
    val id: String,
    val displayName: String,
    val fileName: String,
    val sizeBytes: Long,
    val sha256: String,
)

/**
 * 端侧 MiniCPM 模型生命周期与文件管理器：
 * - 负责模型列表展示、下载进度/取消/失败重试（支持主站与国内镜像）、GGUF 魔数与 SHA-256 校验；
 * - 本地 SAF `.gguf` 导入、加载/卸载/切换、删除空间回收；
 * - 存储空间与内存前置检查及系统内存紧张自动卸载释放。
 */
class LocalModelManager internal constructor(
    private val modelsDir: File,
    private val prefsStorage: ImportedRegistryStorage,
    private val engine: LocalInferenceEngine,
    private val resourceReader: () -> DeviceResourceSnapshot,
    private val httpClient: OkHttpClient = defaultHttpClient(),
) {
    constructor(context: Context, engine: LocalInferenceEngine = NativeLlamaEngine(context.applicationContext)) : this(
        modelsDir = File(context.applicationContext.filesDir, "local_models").apply { mkdirs() },
        prefsStorage = SharedPrefsImportedRegistry(context.applicationContext),
        engine = engine,
        resourceReader = { readAndroidResources(context.applicationContext) },
    )

    internal interface ImportedRegistryStorage {
        fun loadImported(): List<ImportedModelRecord>
        fun saveImported(records: List<ImportedModelRecord>)
    }

    private class SharedPrefsImportedRegistry(context: Context) : ImportedRegistryStorage {
        private val prefs = context.getSharedPreferences("aqara_local_models", Context.MODE_PRIVATE)
        override fun loadImported(): List<ImportedModelRecord> {
            val raw = prefs.getString("imported_records_v1", null) ?: return emptyList()
            return runCatching {
                Json.decodeFromString(ListSerializer(ImportedModelRecord.serializer()), raw)
            }.getOrDefault(emptyList())
        }

        override fun saveImported(records: List<ImportedModelRecord>) {
            val encoded = Json.encodeToString(ListSerializer(ImportedModelRecord.serializer()), records)
            prefs.edit().putString("imported_records_v1", encoded).apply()
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val downloadJobs = mutableMapOf<String, Job>()
    private val downloadProgressById = mutableMapOf<String, Pair<Long, Long>>()
    private val errorById = mutableMapOf<String, String>()
    private val sha256Cache = mutableMapOf<String, String>()
    @Volatile private var loadingModelId: String? = null
    @Volatile private var activeModelId: String? = null
    @Volatile private var activeContextTokens: Int = 2048

    private val mutableSnapshot = MutableStateFlow(LocalModelsSnapshot())
    val snapshot: StateFlow<LocalModelsSnapshot> = mutableSnapshot.asStateFlow()

    init {
        modelsDir.mkdirs()
        refreshSnapshot()
    }

    fun refreshSnapshot(banner: String? = mutableSnapshot.value.statusBanner) {
        val specs = allSpecs()
        val resources = resourceReader()
        val entries = specs.map { spec ->
            val file = File(modelsDir, spec.fileName)
            val partFile = File(modelsDir, "${spec.fileName}.part")
            val err = errorById[spec.id]
            val dl = downloadProgressById[spec.id]
            val state = when {
                loadingModelId == spec.id -> LocalModelInstallState.LOADING
                activeModelId == spec.id && engine.isLoaded -> LocalModelInstallState.LOADED
                downloadJobs[spec.id]?.isActive == true -> LocalModelInstallState.DOWNLOADING
                err != null -> LocalModelInstallState.ERROR
                file.exists() && file.length() >= MIN_GGUF_BYTES -> LocalModelInstallState.DOWNLOADED
                else -> LocalModelInstallState.NOT_INSTALLED
            }
            val downloadedBytes = when (state) {
                LocalModelInstallState.DOWNLOADING -> dl?.first ?: partFile.takeIf { it.exists() }?.length() ?: 0L
                LocalModelInstallState.DOWNLOADED, LocalModelInstallState.LOADED, LocalModelInstallState.LOADING ->
                    if (file.exists()) file.length() else 0L
                else -> 0L
            }
            val total = when (state) {
                LocalModelInstallState.DOWNLOADING -> dl?.second?.takeIf { it > 0L } ?: spec.sizeBytes
                LocalModelInstallState.DOWNLOADED, LocalModelInstallState.LOADED, LocalModelInstallState.LOADING ->
                    if (file.exists()) file.length() else spec.sizeBytes
                else -> spec.sizeBytes
            }
            LocalModelEntry(
                spec = spec,
                state = state,
                downloadedBytes = downloadedBytes,
                totalBytes = total,
                filePath = file.takeIf { it.exists() }?.absolutePath,
                sha256 = sha256Cache[spec.id],
                errorMessage = err,
            )
        }
        mutableSnapshot.update {
            it.copy(
                entries = entries,
                activeLoadedModelId = if (engine.isLoaded) activeModelId else null,
                activeBackendSummary = if (engine.isLoaded) engine.activeBackendSummary.takeIf { s -> s.isNotBlank() } else null,
                resources = resources,
                statusBanner = banner,
            )
        }
    }

    fun startDownload(modelId: String, useMirror: Boolean = true) {
        val spec = allSpecs().firstOrNull { it.id == modelId } ?: return
        if (spec.isImported) return
        if (downloadJobs[modelId]?.isActive == true) return
        val resources = resourceReader()
        if (resources.availableStorageMb > 0L && resources.availableStorageMb < spec.minStorageMb) {
            errorById[modelId] = "剩余存储不足（需 ${spec.minStorageMb} MB，当前约 ${resources.availableStorageMb} MB）"
            refreshSnapshot("存储空间不足，无法下载 ${spec.displayName}")
            return
        }
        errorById.remove(modelId)
        downloadProgressById[modelId] = 0L to spec.sizeBytes

        val url = if (useMirror && spec.mirrorUrl.isNotBlank()) spec.mirrorUrl else spec.downloadUrl
        val job = scope.launch {
            val partFile = File(modelsDir, "${spec.fileName}.part")
            val finalFile = File(modelsDir, spec.fileName)
            try {
                downloadStreamToFile(url, partFile, modelId, spec.sizeBytes)
                coroutineContext.ensureActive()
                if (!verifyGgufMagic(partFile)) {
                    partFile.delete()
                    throw IllegalStateException("下载文件校验失败：非有效 GGUF 格式")
                }
                val digest = computeSha256(partFile)
                if (spec.expectedSha256 != null && !spec.expectedSha256.equals(digest, ignoreCase = true)) {
                    partFile.delete()
                    throw IllegalStateException("SHA-256 校验不一致")
                }
                if (finalFile.exists()) finalFile.delete()
                if (!partFile.renameTo(finalFile)) {
                    partFile.copyTo(finalFile, overwrite = true)
                    partFile.delete()
                }
                sha256Cache[modelId] = digest
                downloadProgressById.remove(modelId)
                refreshSnapshot("✓ ${spec.displayName} 下载并校验完成")
            } catch (c: CancellationException) {
                downloadProgressById.remove(modelId)
                refreshSnapshot("已取消 ${spec.displayName} 下载")
                throw c
            } catch (e: Exception) {
                errorById[modelId] = e.message ?: "下载失败，请重试或切换镜像源"
                downloadProgressById.remove(modelId)
                refreshSnapshot("下载失败：${spec.displayName}")
            } finally {
                downloadJobs.remove(modelId)
                refreshSnapshot()
            }
        }
        downloadJobs[modelId] = job
        refreshSnapshot("正在下载 ${spec.displayName}…")
    }

    fun cancelDownload(modelId: String) {
        downloadJobs[modelId]?.cancel()
        downloadJobs.remove(modelId)
        File(modelsDir, "${findSpec(modelId)?.fileName ?: ""}.part").takeIf { it.isFile }?.delete()
        errorById.remove(modelId)
        refreshSnapshot()
    }

    suspend fun importLocalGguf(
        displayName: String,
        inputStreamProvider: suspend () -> InputStream?,
    ): Result<LocalModelSpec> = withContext(Dispatchers.IO) {
        val safeName = displayName.trim().ifBlank { "imported-minicpm.gguf" }
            .replace(Regex("[^A-Za-z0-9._\\-\\u4e00-\\u9fa5]"), "_")
        val fileName = if (safeName.endsWith(".gguf", ignoreCase = true)) safeName else "$safeName.gguf"
        val id = "imported-${System.currentTimeMillis()}"
        val destFile = File(modelsDir, fileName)
        val tmpFile = File(modelsDir, "$fileName.import")
        try {
            val stream = inputStreamProvider() ?: return@withContext Result.failure(IllegalStateException("无法读取所选文件"))
            stream.use { input ->
                tmpFile.outputStream().use { out ->
                    input.copyTo(out, bufferSize = 64 * 1024)
                }
            }
            if (!verifyGgufMagic(tmpFile)) {
                tmpFile.delete()
                return@withContext Result.failure(IllegalStateException("所选文件不是合法的 GGUF 模型文件"))
            }
            val sha = computeSha256(tmpFile)
            if (destFile.exists()) destFile.delete()
            if (!tmpFile.renameTo(destFile)) {
                tmpFile.copyTo(destFile, overwrite = true)
                tmpFile.delete()
            }
            val record = ImportedModelRecord(
                id = id,
                displayName = fileName.removeSuffix(".gguf"),
                fileName = fileName,
                sizeBytes = destFile.length(),
                sha256 = sha,
            )
            val updated = prefsStorage.loadImported().filterNot { it.fileName == fileName } + record
            prefsStorage.saveImported(updated)
            sha256Cache[id] = sha
            refreshSnapshot("✓ 已导入本地模型：$fileName")
            Result.success(record.toSpec())
        } catch (c: CancellationException) {
            tmpFile.delete()
            throw c
        } catch (e: Exception) {
            tmpFile.delete()
            Result.failure(e)
        }
    }

    suspend fun loadModel(
        modelId: String,
        contextTokens: Int = 0,
        useGpu: Boolean = false,
    ): Result<LocalModelSpec> = withContext(Dispatchers.IO) {
        val spec = findSpec(modelId) ?: return@withContext Result.failure(IllegalArgumentException("未知模型：$modelId"))
        val file = File(modelsDir, spec.fileName)
        if (!file.exists() || !verifyGgufMagic(file)) {
            errorById[modelId] = "模型文件缺失或格式损坏"
            refreshSnapshot()
            return@withContext Result.failure(IllegalStateException("模型文件缺失或校验失败"))
        }
        val targetContext = if (contextTokens > 0) {
            contextTokens
        } else if (spec.sizeBytes < 1_000_000_000L) {
            2048
        } else {
            3072
        }
        val resources = resourceReader()
        if (resources.availableRamMb in 1 until (spec.minRamMb / 2L)) {
            val warn = "当前可用内存偏低（约 ${resources.availableRamMb} MB），加载可能失败"
            errorById[modelId] = warn
        } else {
            errorById.remove(modelId)
        }
        loadingModelId = modelId
        refreshSnapshot("正在加载 ${spec.displayName}…")
        engine.cancelGeneration()
        val loaded = engine.loadModel(file.absolutePath, contextTokens = targetContext, useGpu = useGpu)
        loadingModelId = null
        if (loaded.isSuccess) {
            activeModelId = modelId
            activeContextTokens = targetContext
            val backendLabel = engine.activeBackendSummary.takeIf { it.isNotBlank() }?.let { " · $it" }.orEmpty()
            refreshSnapshot("✓ 端侧模型已就绪：${spec.displayName}$backendLabel")
            Result.success(spec)
        } else {
            val errMsg = loaded.exceptionOrNull()?.message ?: "模型加载失败"
            errorById[modelId] = errMsg
            activeModelId = null
            refreshSnapshot("加载失败：$errMsg")
            Result.failure(loaded.exceptionOrNull() ?: IllegalStateException(errMsg))
        }
    }

    fun selectPartialGpu(enabled: Boolean) {
        (engine as? NativeLlamaEngine)?.partialGpu = enabled
    }

    suspend fun tuneCpu(force: Boolean, idle: () -> Boolean) {
        val notice = (engine as? NativeLlamaEngine)?.calibrate(force, idle)
        if (notice != null) refreshSnapshot(notice)
        else if (force) refreshSnapshot("未完成调优，保留原设置。请在 CPU 模式、手机空闲且温度正常时重试。")
    }

    /** Precompute the exact common prefix used by the local chat template. */
    suspend fun warmupSystemPrompt(systemPrompt: String) {
        if (!engine.isLoaded || systemPrompt.isBlank()) return
        val prefix = "<|im_start|>system\n${systemPrompt.trim()}<|im_end|>\n"
        engine.warmupPrefix(prefix)
    }

    suspend fun unloadModel() {
        engine.cancelGeneration()
        engine.unloadModel()
        activeModelId = null
        activeContextTokens = 2048
        refreshSnapshot("已卸载本地模型并释放内存")
    }

    fun cancelActiveInference() {
        engine.cancelGeneration()
    }

    suspend fun deleteModel(modelId: String) {
        cancelDownload(modelId)
        if (activeModelId == modelId) {
            unloadModel()
        }
        val spec = findSpec(modelId)
        if (spec != null) {
            File(modelsDir, spec.fileName).takeIf { it.exists() }?.delete()
            File(modelsDir, "${spec.fileName}.part").takeIf { it.exists() }?.delete()
            if (spec.isImported) {
                prefsStorage.saveImported(prefsStorage.loadImported().filterNot { it.id == modelId })
            }
        }
        sha256Cache.remove(modelId)
        errorById.remove(modelId)
        refreshSnapshot("已删除模型并回收空间")
    }

    /** 若当前模型已加载则创建统一网关实例。 */
    fun activeGatewayOrNull(contextTokens: Int = activeContextTokens): LocalMiniCpmGateway? {
        val id = activeModelId ?: return null
        if (!engine.isLoaded) return null
        val spec = findSpec(id) ?: return null
        return LocalMiniCpmGateway(
            modelSpec = spec,
            engine = engine,
            contextTokens = contextTokens,
            onStatsRecorded = { stats ->
                mutableSnapshot.update { it.copy(lastInferenceStats = stats) }
            },
            onErrorRecorded = { reason ->
                if (reason.isNotBlank()) {
                    refreshSnapshot("端侧推理失败：$reason")
                }
            },
        )
    }

    fun activeModelSpec(): LocalModelSpec? = activeModelId?.let(::findSpec)

    fun reportStatusNotice(message: String) {
        refreshSnapshot(message)
    }

    fun onLowMemoryTrim() {
        if (!engine.isLoaded) return
        scope.launch {
            unloadModel()
        }
    }

    private fun allSpecs(): List<LocalModelSpec> {
        val imported = prefsStorage.loadImported().map { it.toSpec() }
        return MiniCpmModelCatalog.builtinSpecs + imported
    }

    private fun findSpec(id: String): LocalModelSpec? = allSpecs().firstOrNull { it.id == id }

    private fun ImportedModelRecord.toSpec(): LocalModelSpec = LocalModelSpec(
        id = id,
        displayName = displayName,
        family = "MiniCPM (本地导入)",
        quantization = "GGUF",
        fileName = fileName,
        sizeBytes = sizeBytes,
        minRamMb = 2048,
        minStorageMb = ((sizeBytes / (1024 * 1024)) + 64).toInt(),
        license = "Local",
        supportsTools = true,
        supportsVision = false,
        downloadUrl = "",
        mirrorUrl = "",
        expectedSha256 = sha256,
        recommended = false,
        isImported = true,
        description = "用户本地导入的 GGUF 模型文件",
    )

    private suspend fun downloadStreamToFile(
        url: String,
        destPart: File,
        modelId: String,
        fallbackTotalBytes: Long,
    ) {
        val request = Request.Builder().url(url).get().build()
        httpClient.newCall(request).execute().use { resp ->
            if (!resp.isSuccessful) {
                throw IllegalStateException("HTTP ${resp.code} 下载失败")
            }
            val body = resp.body ?: throw IllegalStateException("响应体为空")
            val total = body.contentLength().takeIf { it > 0L } ?: fallbackTotalBytes
            var downloaded = 0L
            var lastEmitAt = 0L
            body.byteStream().use { input ->
                destPart.outputStream().use { output ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        coroutineContext.ensureActive()
                        val read = input.read(buf)
                        if (read < 0) break
                        output.write(buf, 0, read)
                        downloaded += read
                        val now = System.currentTimeMillis()
                        if (now - lastEmitAt >= 250L) {
                            lastEmitAt = now
                            downloadProgressById[modelId] = downloaded to total
                            refreshSnapshot()
                        }
                    }
                }
            }
            downloadProgressById[modelId] = downloaded to total
        }
    }

    companion object {
        private const val MIN_GGUF_BYTES = 16L
        private val GGUF_MAGIC = byteArrayOf(0x47, 0x47, 0x55, 0x46) // "GGUF"

        fun verifyGgufMagic(file: File): Boolean {
            if (!file.exists() || !file.isFile || file.length() < MIN_GGUF_BYTES) return false
            return runCatching {
                file.inputStream().use { input ->
                    val head = ByteArray(4)
                    input.read(head) == 4 && head.contentEquals(GGUF_MAGIC)
                }
            }.getOrDefault(false)
        }

        fun computeSha256(file: File): String {
            val md = MessageDigest.getInstance("SHA-256")
            file.inputStream().use { input ->
                val buf = ByteArray(64 * 1024)
                while (true) {
                    val read = input.read(buf)
                    if (read < 0) break
                    md.update(buf, 0, read)
                }
            }
            return md.digest().joinToString("") { "%02x".format(it) }
        }

        private fun defaultHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()

        private fun readAndroidResources(context: Context): DeviceResourceSnapshot {
            val storageMb = runCatching {
                val stat = StatFs(context.filesDir.absolutePath)
                stat.availableBytes / (1024L * 1024L)
            }.getOrDefault(0L)
            val memInfo = ActivityManager.MemoryInfo()
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            am?.getMemoryInfo(memInfo)
            return DeviceResourceSnapshot(
                availableStorageMb = storageMb,
                availableRamMb = memInfo.availMem / (1024L * 1024L),
                totalRamMb = memInfo.totalMem / (1024L * 1024L),
            )
        }
    }
}
