package com.windrr.jibrro.infrastructure.destination

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import java.util.Locale

/** Speaks subway-style announcements, but only into connected earphones. */
internal class ArrivalAnnouncer(context: Context) {
    private val audio = context.getSystemService(AudioManager::class.java)
    private var ready = false
    private var pending: String? = null
    private val focus = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
            .setAudioAttributes(attributes)
            .build()
    } else null

    private val tts = TextToSpeech(context.applicationContext) { status ->
        ready = status == TextToSpeech.SUCCESS
        if (ready) configure()
        pending?.let { pending = null; speakNow(it) }
    }

    fun earphonesConnected(): Boolean = audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS).any { it.type in EARPHONES }

    /** Returns true when the announcement was spoken (or queued) through earphones. */
    fun announce(text: String): Boolean {
        if (!earphonesConnected()) return false
        Log.i(TAG, "announce: $text")
        if (ready) speakNow(text) else pending = text
        return true
    }

    fun shutdown() {
        tts.stop()
        tts.shutdown()
        abandonFocus()
    }

    private fun configure() {
        tts.setLanguage(Locale.KOREAN)
        tts.setAudioAttributes(attributes)
        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) = Unit
            override fun onDone(utteranceId: String?) = abandonFocus()
            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) = abandonFocus()
        })
    }

    private fun speakNow(text: String) {
        if (!ready) return
        if (focus != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) audio.requestAudioFocus(focus)
        tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "jibro-arrival")
    }

    private fun abandonFocus() {
        if (focus != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) audio.abandonAudioFocusRequest(focus)
    }

    companion object {
        const val TAG = "JibroAlert"
        private val attributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build()
        // Worn audio only: speakers and car audio should get the loud alarm, not a whisper.
        private val EARPHONES = buildSet {
            add(AudioDeviceInfo.TYPE_WIRED_HEADSET)
            add(AudioDeviceInfo.TYPE_WIRED_HEADPHONES)
            add(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP)
            add(AudioDeviceInfo.TYPE_USB_HEADSET)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                add(AudioDeviceInfo.TYPE_BLE_HEADSET)
            }
        }
    }
}
