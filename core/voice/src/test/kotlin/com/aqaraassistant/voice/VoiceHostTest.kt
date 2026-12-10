package com.aqaraassistant.voice

import kotlin.coroutines.Continuation
import kotlin.coroutines.resume
import kotlin.coroutines.suspendCoroutine
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.InternalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.FlowCollector
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest

@OptIn(ExperimentalCoroutinesApi::class, InternalCoroutinesApi::class)
class VoiceHostTest {
    private val frame = AudioFrame(byteArrayOf(1))
    private val recognized = StreamingStt { flowOf(Transcript.Final("打开灯")) }
    private val request = VoiceResolver { VoiceResolution.DeviceRequest("fake-command") }

    private class Output : PlaybackOutput {
        val sinks = mutableListOf<Sink>()
        override fun open() = Sink().also { sinks.add(it) }
        class Sink : PlaybackOutput.Session {
            var enqueued = 0
            var aborted = false
            var drained = false
            override fun enqueue(frame: AudioFrame) {
                check(!aborted)
                enqueued++
            }
            override suspend fun drain() {
                drained = true
            }
            override fun abort() { aborted = true }
        }
    }

    @Test
    fun doesNotResolveInterimOrSpeakBeforeVerifiedResult() = runTest {
        val allowFinal = CompletableDeferred<Unit>()
        val allowResult = CompletableDeferred<DeviceOutcome>()
        val prompts = mutableListOf<String>()
        val output = Output()
        var executions = 0
        val host = VoiceHost(
            this,
            StreamingStt {
                flow {
                    emit(Transcript.Interim("打开"))
                    allowFinal.await()
                    emit(Transcript.Final("打开灯"))
                }
            },
            request,
            DeviceExecutor { executions++; allowResult.await() },
            StreamingTts { prompts.add(it); flowOf(frame) },
            output,
        )
        host.start(emptyFlow())
        runCurrent()
        assertEquals("打开", assertIs<VoiceState.Listening>(host.state.value).interim)
        assertEquals(0, executions)
        allowFinal.complete(Unit)
        runCurrent()
        assertIs<VoiceState.AwaitingDeviceResult>(host.state.value)
        assertEquals(1, executions)
        assertTrue(prompts.isEmpty())
        assertTrue(output.sinks.isEmpty())
        allowResult.complete(DeviceOutcome.CONFIRMED)
        runCurrent()
        assertEquals(listOf(DeviceSpeech().confirmed), prompts)
        assertEquals(1, output.sinks.single().enqueued)
        assertEquals(DeviceOutcome.CONFIRMED, assertIs<VoiceState.Completed>(host.state.value).outcome)
        assertEquals(1, executions)
    }

    @Test
    fun uncertainToolFailureSpeaksUncertaintyWithoutRetry() = runTest {
        val prompts = mutableListOf<String>()
        var calls = 0
        val host = VoiceHost(
            this, recognized, request, DeviceExecutor { calls++; error("transport timeout") },
            StreamingTts { prompts.add(it); flowOf(frame) }, Output(),
        )
        host.start(emptyFlow())
        runCurrent()
        assertEquals(listOf(DeviceSpeech().unknown), prompts)
        assertEquals(DeviceOutcome.UNKNOWN, assertIs<VoiceState.Completed>(host.state.value).outcome)
        assertEquals(1, calls)
    }

    @Test
    fun lateSuccessfulDeviceResultAfterInterruptCannotSpeakOrReviveTurn() = runTest {
        lateinit var lateResult: Continuation<DeviceOutcome>
        val output = Output()
        val host = VoiceHost(
            this, recognized, request,
            DeviceExecutor { suspendCoroutine { lateResult = it } },
            StreamingTts { error("must not start synthesis") }, output,
        )
        val id = host.start(emptyFlow())
        runCurrent()
        assertIs<VoiceState.AwaitingDeviceResult>(host.state.value)
        host.interrupt()
        lateResult.resume(DeviceOutcome.CONFIRMED)
        runCurrent()
        assertEquals(VoiceState.Interrupted(id), host.state.value)
        assertTrue(output.sinks.isEmpty())
    }

    @Test
    fun replacementFlushesOutputAndRejectsLateTtsFrames() = runTest {
        lateinit var lateFrame: Continuation<Unit>
        val output = Output()
        var resolutions = 0
        val host = VoiceHost(
            this, recognized,
            VoiceResolver { VoiceResolution.Reply((++resolutions).toString()) },
            DeviceExecutor { error("must not execute") },
            StreamingTts {
                if (it == "1") {
                    // Deliberately non-cooperative fake to exercise the host's own gate.
                    object : Flow<AudioFrame> {
                        override suspend fun collect(collector: FlowCollector<AudioFrame>) {
                            collector.emit(frame)
                            suspendCoroutine<Unit> { lateFrame = it }
                            collector.emit(frame)
                        }
                    }
                } else flowOf(frame)
            },
            output,
        )
        host.start(emptyFlow())
        runCurrent()
        val firstSink = output.sinks.single()
        assertEquals(1, firstSink.enqueued)
        assertIs<VoiceState.Speaking>(host.state.value)
        val nextId = host.start(emptyFlow())
        assertTrue(firstSink.aborted)
        lateFrame.resume(Unit)
        runCurrent()
        assertEquals(1, firstSink.enqueued)
        assertEquals(1, output.sinks[1].enqueued)
        assertEquals(VoiceState.Completed(nextId, null), host.state.value)
    }

    @Test
    fun ordinaryStreamingReplySpeaksBeforeModelFinishAndCancelsWithTurn() = runTest {
        val prompts = mutableListOf<String>()
        val output = Output()
        var cancelled = false
        val host = VoiceHost(
            this, recognized,
            VoiceResolver { VoiceResolution.StreamingReply(flow {
                try {
                    emit("第一句。")
                    awaitCancellation()
                } finally {
                    cancelled = true
                }
            }) },
            DeviceExecutor { error("ordinary conversation must not execute a tool") },
            StreamingTts { prompts.add(it); flowOf(frame) },
            output,
        )
        val id = host.start(emptyFlow())
        runCurrent()
        assertEquals(listOf("第一句。"), prompts)
        assertEquals(1, output.sinks.single().enqueued)
        assertEquals(VoiceState.Speaking(id, null), host.state.value)
        host.interrupt()
        runCurrent()
        assertTrue(cancelled)
        assertTrue(output.sinks.single().aborted)
        assertEquals(VoiceState.Interrupted(id), host.state.value)
    }

    @Test
    fun synthesisFailureAfterPartialAudioDrainsBeforeAbort() = runTest {
        val output = Output()
        val host = VoiceHost(
            this, recognized, VoiceResolver { VoiceResolution.Reply("较长的回复文本。") },
            DeviceExecutor { error("must not execute") },
            StreamingTts {
                flow {
                    emit(frame)
                    emit(frame)
                    throw DoubaoTtsException(DoubaoTtsFailure.PROTOCOL)
                }
            },
            output,
        )
        host.start(emptyFlow())
        runCurrent()
        val sink = output.sinks.single()
        assertEquals(2, sink.enqueued)
        assertTrue(sink.drained)
        assertTrue(sink.aborted)
        assertEquals(VoiceState.Failed(1, VoiceState.Phase.PLAYBACK, null, synthesisFailure = DoubaoTtsFailure.PROTOCOL), host.state.value)
    }

    @Test
    fun synthesisFailureAfterReplyReportsFailure() = runTest {
        val host = VoiceHost(
            this, recognized, VoiceResolver { VoiceResolution.Reply("你好。") },
            DeviceExecutor { error("must not execute") },
            StreamingTts { throw DoubaoTtsException(DoubaoTtsFailure.TRANSPORT) },
            Output(),
        )
        host.start(emptyFlow())
        runCurrent()
        assertEquals(VoiceState.Failed(1, VoiceState.Phase.PLAYBACK, null, synthesisFailure = DoubaoTtsFailure.TRANSPORT), host.state.value)
    }

    @Test
    fun emptySynthesisReportsProtocolFailure() = runTest {
        val host = VoiceHost(
            this, recognized, VoiceResolver { VoiceResolution.Reply("你好。") },
            DeviceExecutor { error("ordinary conversation must not execute a tool") },
            StreamingTts { emptyFlow() }, Output(),
        )
        host.start(emptyFlow())
        runCurrent()
        assertEquals(VoiceState.Failed(1, VoiceState.Phase.PLAYBACK, null, synthesisFailure = DoubaoTtsFailure.PROTOCOL), host.state.value)
    }

    @Test
    fun diagnosticRecordsOneTerminalTurnWithoutPrivateText() = runTest {
        val lines = mutableListOf<String>()
        val host = VoiceHost(
            this,
            StreamingStt { flowOf(Transcript.Final("private-transcript")) },
            VoiceResolver { VoiceResolution.Reply("private-reply") },
            DeviceExecutor { error("must not execute") },
            StreamingTts { flowOf(frame) },
            Output(),
            onDiagnostic = { lines.add(it) },
        )
        host.start(emptyFlow())
        runCurrent()
        assertIs<VoiceState.Completed>(host.state.value)
        val line = lines.single()
        assertTrue(line.startsWith("voice status=completed"))
        assertTrue(Regex("asrMs=[0-9]+").containsMatchIn(line))
        assertTrue(Regex("resolveMs=[0-9]+").containsMatchIn(line))
        assertTrue(Regex("firstAudioMs=[0-9]+").containsMatchIn(line))
        assertTrue(Regex("drainMs=[0-9]+").containsMatchIn(line))
        assertTrue(line.contains("deviceMs=-1"))
        assertTrue(!line.contains("private-"))
    }

    @Test
    fun interruptListeningCancelsRecognition() = runTest {
        var closed = false
        val host = VoiceHost(
            this,
            StreamingStt {
                flow {
                    try { awaitCancellation() } finally { closed = true }
                }
            },
            VoiceResolver { error("must not resolve") },
            DeviceExecutor { error("must not execute") },
            StreamingTts { error("must not speak") },
            Output(),
        )
        val id = host.start(emptyFlow())
        runCurrent()
        host.interrupt()
        runCurrent()
        assertTrue(closed)
        assertEquals(VoiceState.Interrupted(id), host.state.value)
    }
}
