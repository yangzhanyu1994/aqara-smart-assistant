package com.aqaraassistant.app

import android.app.Application
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import com.aqaraassistant.app.storage.AppLanguagePreference
import com.aqaraassistant.app.storage.LocalPreferencesStore
import com.aqaraassistant.app.update.AppUpdateChecker
import com.aqaraassistant.app.update.UpdateCheckResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.osmdroid.config.Configuration

class AqaraApplication : Application(), ViewModelStoreOwner {
    private val appViewModelStore = ViewModelStore()
    override val viewModelStore: ViewModelStore get() = appViewModelStore

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val prefs by lazy { LocalPreferencesStore(this) }
    @Volatile var backgroundUpdateMessage: String? = null
    @Volatile var backgroundUpdateManifest: com.aqaraassistant.app.update.AppUpdateManifest? = null
    @Volatile var lowMemoryTrimHandler: (() -> Unit)? = null

    @Suppress("DEPRECATION")
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        // TRIM_MEMORY_UI_HIDDEN (20) 和 TRIM_MEMORY_BACKGROUND (40) 数值大于 RUNNING_CRITICAL (15)，
        // 仅在真正极端低内存告警时卸载端侧模型，防止切后台或息屏误卸载。
        if (level == TRIM_MEMORY_RUNNING_CRITICAL || level >= TRIM_MEMORY_COMPLETE) {
            lowMemoryTrimHandler?.invoke()
        }
    }

    override fun onCreate() {
        super.onCreate()
        runCatching {
            Configuration.getInstance().userAgentValue = packageName
            applyLanguage(prefs.appLanguage())
        }
        if (prefs.autoUpdateEnabled()) {
            appScope.launch {
                runCatching {
                    val checker = AppUpdateChecker(this@AqaraApplication)
                    when (
                        val result = checker.checkForUpdate(
                            prefs.updateManifestUrl(),
                            BuildConfig.VERSION_CODE,
                        )
                    ) {
                        UpdateCheckResult.Unavailable -> Unit
                        is UpdateCheckResult.UpToDate -> {
                            prefs.setLastUpdateCheckAtMs(System.currentTimeMillis())
                        }
                        is UpdateCheckResult.UpdateAvailable -> {
                            backgroundUpdateManifest = result.manifest
                            backgroundUpdateMessage = getString(
                                R.string.update_available_toast,
                                result.manifest.version,
                            )
                            prefs.setLastUpdateCheckAtMs(System.currentTimeMillis())
                        }
                    }
                }
            }
        }
    }

    fun applyLanguage(preference: AppLanguagePreference) {
        val tag = preference.tag
        val locales = if (tag == null) LocaleListCompat.getEmptyLocaleList()
        else LocaleListCompat.forLanguageTags(tag)
        AppCompatDelegate.setApplicationLocales(locales)
    }
}