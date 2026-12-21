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
        v.setLanguage(Locale.SIMPLIFIED_CHINESE)
        v.setSpeechRate(SLOW)
        v.speak(p.hanzi, TextToSpeech.QUEUE_FLUSH, null, p.hanzi)
        if (!meaning) return
        v.playSilentUtterance(PAUSE_MS, TextToSpeech.QUEUE_ADD, null)
        v.setLanguage(Locale.GERMAN)
        v.setSpeechRate(1f)
        v.speak(p.german, TextToSpeech.QUEUE_ADD, null, p.german)
    }

    fun stop() {
        voice?.stop()
    }

    private companion object {
        const val SLOW = 0.8f
        const val PAUSE_MS = 500L
    }
}
