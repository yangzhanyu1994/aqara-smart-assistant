package com.aqaraassistant.app

import android.app.Activity
import android.content.Intent
import android.os.Bundle

/**
 * Android System Digital Assistant entry point (ACTION_ASSIST / VOICE_COMMAND / VOICE_ASSIST).
 * Waking the device's default digital assistant launches MainActivity directly into AI voice mode.
 */
class AssistActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val launch = Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            putExtra(MainActivity.EXTRA_LAUNCH_ASSIST_VOICE, true)
        }
        startActivity(launch)
        finish()
    }
}
