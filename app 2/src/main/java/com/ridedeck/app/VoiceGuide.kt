package com.ridedeck.app

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.Locale

/**
 * Speaks short navigation prompts using the phone's own text-to-speech voice (change it in
 * the phone's Text-to-speech settings). Music is ducked while a prompt plays, then restored.
 */
class VoiceGuide(context: Context) {

    private val app = context.applicationContext
    private val prefs = app.getSharedPreferences("ridedeck", Context.MODE_PRIVATE)
    private val audio = app.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private var tts: TextToSpeech? = null
    private var ready = false
    private var focus: AudioFocusRequest? = null

    private val attrs = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()

    /** Remembered between launches. */
    var enabled: Boolean = prefs.getBoolean("voice", true)
        set(value) {
            field = value
            prefs.edit().putBoolean("voice", value).apply()
            if (!value) stop()
        }

    init {
        tts = TextToSpeech(app) { status ->
            val engine = tts
            if (status == TextToSpeech.SUCCESS && engine != null) {
                val r = engine.setLanguage(Locale.getDefault())
                if (r == TextToSpeech.LANG_MISSING_DATA || r == TextToSpeech.LANG_NOT_SUPPORTED) {
                    engine.setLanguage(Locale.US)
                }
                engine.setAudioAttributes(attrs)
                engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {}
                    override fun onDone(utteranceId: String?) = release()
                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) = release()
                })
                ready = true
            }
        }
    }

    fun speak(text: String) {
        val engine = tts ?: return
        if (!enabled || !ready) return
        val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
            .setAudioAttributes(attrs)
            .setOnAudioFocusChangeListener { }
            .build()
        focus = request
        audio.requestAudioFocus(request)
        engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, "nav")
    }

    private fun release() {
        focus?.let { audio.abandonAudioFocusRequest(it) }
        focus = null
    }

    fun stop() {
        tts?.stop()
        release()
    }

    fun shutdown() {
        tts?.stop()
        tts?.shutdown()
        tts = null
        release()
    }
}
