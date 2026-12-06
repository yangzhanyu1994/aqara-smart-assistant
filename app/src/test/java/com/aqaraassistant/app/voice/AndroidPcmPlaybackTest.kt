package com.aqaraassistant.app.voice

import com.aqaraassistant.voice.AudioFrame
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class AndroidPcmPlaybackTest {
    @Test
    fun multiChunkStreamDrainsCompletelyBeforeSessionEnds() = runTest {
        val fixture = Fixture(this)
        val session = fixture.playback.open()
        val pcm = ByteArray(480 * 2) { if (it % 2 == 0) 0 else 1 }
        repeat(4) { session.enqueue(AudioFrame(pcm.copyOf())) }
        session.drain()
        runCurrent()
        assertTrue(fixture.track.samples.size >= 480 * 4)
        assertTrue(fixture.track.released)
        fixture.playback.close()
    }

    private class Fixture(scope: TestScope) {
        val track = Track()
        private val dispatcher = StandardTestDispatcher(scope.testScheduler)
        val playback = AndroidPcmPlayback({ track }, dispatcher)
    }

    private class Track : PcmTrack {
        val samples = mutableListOf<Short>()
        var released = false
        override fun write(samples: ShortArray, count: Int): Int {
            check(!released)
            for (i in 0 until count) this.samples += samples[i]
            return count
        }
        override fun play() = Unit
        override fun playedFrames(): Int = samples.size
        override fun pause() = Unit
        override fun flush() = Unit
        override fun release() {
            released = true
        }
    }
}