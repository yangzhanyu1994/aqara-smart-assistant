package com.aqaraassistant.app.voice

import kotlinx.coroutines.CompletableDeferred

/** Fresh instance per proposal; only the trusted confirmation dialog may answer it. */
internal class VoiceLightConsent {
    private val result = CompletableDeferred<Boolean>()
    fun respond(approved: Boolean): Boolean = result.complete(approved)
    suspend fun awaitApproval(): Boolean = result.await()
}
