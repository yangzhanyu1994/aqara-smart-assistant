package com.aqaraassistant.app.voice

import android.content.Context
import com.aqaraassistant.voice.HoldToTalkAsrPolicy
import com.aqaraassistant.voice.Transcript
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 将 Android 端侧 `OnDeviceSpeechInput` 桥接为与云端 ASR 一致的 `Flow<Transcript>`。
 * 无需占用 `AudioRecord`，且不依赖任何远程 STT API Key，可直接配合按下说话与语音播报使用。
 */
class OnDeviceSpeechCollector(private val context: Context) {
    @Volatile private var latestInput: OnDeviceSpeechInput? = null

    /** 最近一次识别会话的音量峰值。close 之后仍然可读。 */
    val peakRmsDb: Float
        get() = latestInput?.peakRmsDb ?: Float.NaN

    fun recognize(
        stopSignal: StateFlow<Boolean>,
        locale: Locale = Locale.CHINA,
    ): Flow<Transcript> = callbackFlow {
        val input = withContext(Dispatchers.Main.immediate) {
            OnDeviceSpeechInput(context)
        }
        latestInput = input
        var lastPartial: String? = null
        val sessionId = withContext(Dispatchers.Main.immediate) {
            input.start(locale)
        }
        if (sessionId == null) {
            withContext(Dispatchers.Main.immediate) { runCatching { input.close() } }
            close(IllegalStateException("端侧语音识别正忙，请稍后再试"))
            return@callbackFlow
        }
        if (stopSignal.value) {
            withContext(Dispatchers.Main.immediate) {
                runCatching { input.stop() }
            }
        }

        val stateWatcher = launch(Dispatchers.Main.immediate) {
            input.state.collect { state ->
                when (state) {
                    is OnDeviceSpeechInput.State.Listening -> {
                        val partial = state.partial?.takeIf { it.isNotBlank() }
                        if (partial != null) {
                            lastPartial = partial
                            trySend(Transcript.Interim(partial))
                        }
                    }
                    is OnDeviceSpeechInput.State.Result -> {
                        if (state.sessionId == sessionId) {
                            trySend(Transcript.Final(state.transcript))
                            close()
                        }
                    }
                    is OnDeviceSpeechInput.State.Failed -> {
                        if (state.sessionId == sessionId) {
                            when (state.reason) {
                                OnDeviceSpeechInput.Failure.NoSpeech,
                                OnDeviceSpeechInput.Failure.NoMatch,
                                OnDeviceSpeechInput.Failure.TimedOut,
                                -> {
                                    val fallback = lastPartial?.trim().orEmpty()
                                    if (fallback.isNotBlank()) {
                                        trySend(Transcript.Final(fallback))
                                        close()
                                    } else if (state.reason == OnDeviceSpeechInput.Failure.TimedOut) {
                                        close(IllegalStateException(HoldToTalkAsrPolicy.recognizerTimeoutMessage(input.peakRmsDb)))
                                    } else {
                                        close()
                                    }
                                }
                                OnDeviceSpeechInput.Failure.MicrophonePermission ->
                                    close(SecurityException("缺少麦克风权限"))
                                OnDeviceSpeechInput.Failure.Unavailable ->
                                    close(IllegalStateException("当前手机没有可用的系统语音识别服务"))
                                else -> close(IllegalStateException("系统语音识别失败：${state.reason.name}"))
                            }
                        }
                    }
                    else -> Unit
                }
            }
        }

        val stopWatcher = launch(Dispatchers.Main.immediate) {
            stopSignal.collect { stopRequested ->
                if (stopRequested) {
                    input.stop()
                }
            }
        }

        awaitClose {
            stateWatcher.cancel()
            stopWatcher.cancel()
            launch(Dispatchers.Main.immediate) {
                runCatching { input.close() }
            }
        }
    }
}
