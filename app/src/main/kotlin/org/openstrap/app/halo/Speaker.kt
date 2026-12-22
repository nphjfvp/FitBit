package org.openstrap.app.halo

import android.app.Application
import android.speech.tts.TextToSpeech
import kotlinx.coroutines.suspendCancellableCoroutine
import java.util.Locale
import kotlin.coroutines.resume

/** The phone's own voice: a phrase in Mandarin, slowly, and what it means. */
class Speaker(private val app: Application) {
    @Volatile private var voice: TextToSpeech? = null

    /** True once the voice is up and has Chinese installed. */
    suspend fun ready(): Boolean {
        val v = voice ?: connect().also { voice = it }
        return v != null && v.isLanguageAvailable(Locale.SIMPLIFIED_CHINESE) >= TextToSpeech.LANG_AVAILABLE
    }

    // Made on the main thread, which also brings its answer: that can't come before the voice is there to hand on.
    private suspend fun connect(): TextToSpeech? = suspendCancellableCoroutine { done ->
        app.mainExecutor.execute {
            var made: TextToSpeech? = null
            made = TextToSpeech(app) { status -> if (done.isActive) done.resume(made.takeIf { status == TextToSpeech.SUCCESS }) }
        }
    }

    /** Says [p] in place of anything still being said, with its [meaning] after it. */
    fun say(p: Mandarin.Phrase, meaning: Boolean) {
        val v = voice ?: return
        v.chinese(p, TextToSpeech.QUEUE_FLUSH)
        if (!meaning) return
        v.playSilentUtterance(PAUSE_MS, TextToSpeech.QUEUE_ADD, null)
        v.german(p, TextToSpeech.QUEUE_ADD)
    }

    /** Asks for [p]: what it means, time to say it yourself, then how it's said. */
    fun ask(p: Mandarin.Phrase) {
        val v = voice ?: return
        v.german(p, TextToSpeech.QUEUE_FLUSH)
        v.playSilentUtterance(THINK_MS, TextToSpeech.QUEUE_ADD, null)
        v.chinese(p, TextToSpeech.QUEUE_ADD)
    }

    private fun TextToSpeech.chinese(p: Mandarin.Phrase, queue: Int) {
        setLanguage(Locale.SIMPLIFIED_CHINESE)
        setSpeechRate(SLOW)
        speak(p.hanzi, queue, null, p.hanzi)
    }

    private fun TextToSpeech.german(p: Mandarin.Phrase, queue: Int) {
        setLanguage(Locale.GERMAN)
        setSpeechRate(1f)
        speak(p.german, queue, null, p.german)
    }

    fun stop() {
        voice?.stop()
    }

    private companion object {
        const val SLOW = 0.8f
        const val PAUSE_MS = 500L
        const val THINK_MS = 4_000L
    }
}
