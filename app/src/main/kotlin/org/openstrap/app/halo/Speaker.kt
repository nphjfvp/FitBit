package org.openstrap.app.halo

import android.app.Application
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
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

    /**
     * Teaches [p] by ear, its meaning after it or, [backwards], before it, with time to think in between; back once all is
     * said, or at once without a voice.
     */
    suspend fun teach(p: Mandarin.Phrase, backwards: Boolean) {
        val v = voice ?: return
        if (backwards) v.german(p, TextToSpeech.QUEUE_FLUSH) else v.chinese(p, TextToSpeech.QUEUE_FLUSH)
        v.playSilentUtterance(THINK_MS, TextToSpeech.QUEUE_ADD, null)
        if (!backwards) {
            v.german(p, TextToSpeech.QUEUE_ADD)
            v.playSilentUtterance(PAUSE_MS, TextToSpeech.QUEUE_ADD, null)
        }
        v.chinese(p, TextToSpeech.QUEUE_ADD)
        withTimeoutOrNull(LONGEST_MS) { v.finish() }
    }

    private suspend fun TextToSpeech.finish() = suspendCancellableCoroutine { done ->
        fun over(id: String?) {
            if (id == END && done.isActive) done.resume(Unit)
        }
        setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(id: String?) = Unit
            override fun onDone(id: String?) = over(id)
            override fun onStop(id: String?, interrupted: Boolean) = over(id)

            @Deprecated("Still the one to implement")
            override fun onError(id: String?) = over(id)
        })
        if (playSilentUtterance(PAUSE_MS, TextToSpeech.QUEUE_ADD, END) != TextToSpeech.SUCCESS) over(END)
    }

    /** Plays a talk of two, told apart by the pitch of their voice. */
    fun play(lines: List<Scenes.Line>) {
        val v = voice ?: return
        v.stop()
        for (l in lines) {
            v.setPitch(if (l.second) LOW else 1f)
            v.chinese(l.phrase, TextToSpeech.QUEUE_ADD)
            v.playSilentUtterance(PAUSE_MS, TextToSpeech.QUEUE_ADD, null)
        }
        v.setPitch(1f)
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
        const val LONGEST_MS = 40_000L
        const val LOW = 0.75f
        const val END = "end"
    }
}
