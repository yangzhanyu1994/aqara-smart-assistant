package com.aqaraassistant.voice

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ModelBestVoiceReferenceTest {
    @Test fun referenceMustBeAudibleAndHaveValidFormat() {
        assertNull(ModelBestVoiceReference.fromPcm24k(ByteArray(48_000)))
        val pcm = ByteArray(48_000) { if (it % 2 == 0) 0 else 16 }
        val wav = assertNotNull(ModelBestVoiceReference.fromPcm24k(pcm))
        assertTrue(ModelBestVoiceReference.isUsable(wav))
        wav[24] = 0
        assertFalse(ModelBestVoiceReference.isUsable(wav))
    }

    @Test fun differentModelsAndStylesNeverReuseTheSameCache() {
        assertNotEquals(ModelBestVoiceReference.cacheName("VoxCPM2", ""), ModelBestVoiceReference.cacheName("VoxCPM2", "(温柔、语速平缓)"))
        assertNotEquals(ModelBestVoiceReference.cacheName("VoxCPM2", ""), ModelBestVoiceReference.cacheName("other", ""))
    }
}
