package com.ryderdavid.pilauncher.voice

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.io.InputStream
import java.io.OutputStream
import java.util.Locale
import java.util.concurrent.LinkedBlockingDeque
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlin.math.log10
import kotlin.math.sqrt

/** What came of listening. */
sealed interface Heard {
    /** So far. It can still change. */
    data class Sofar(val text: String) : Heard
    /** One thing that was said, whole. */
    data class Said(val text: String) : Heard
    /** How loud it is, from 0 to 1. */
    data class Level(val now: Float) : Heard
    /** Listening ended by itself. [why] is for the owner, or null when nothing went wrong. */
    data class Over(val why: String? = null) : Heard
}

/** Listens. Always on the main thread, and one at a time. */
interface Ear {
    enum class Way { /** Speech stays on the phone. */ OnPhone, /** A speech service may send it to its own servers. */ Service, None }
    val way: Way
    /** [stay] keeps listening after something was said, until [stop]. */
    fun start(stay: Boolean, hear: (Heard) -> Unit)
    fun stop()
}

/** Speaks, one thing at a time. [done] says whether it was said to the end, out loud. */
interface Mouth {
    fun say(text: String, done: (Boolean) -> Unit)
    fun hush()
}

/** Where sound comes from: 16 bit, one channel, [RATE] a second. */
interface Sound { fun open(): InputStream? }
const val RATE = 16_000

/** The microphone, without what the phone itself is saying where the phone can take that out. */
class Microphone(private val context: Context) : Sound {
    @SuppressLint("MissingPermission")
    override fun open(): InputStream? {
        if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) return null
        val size = maxOf(AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT), RATE / 5 * 2)
        val record = runCatching { AudioRecord(MediaRecorder.AudioSource.VOICE_COMMUNICATION, RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, size) }.getOrNull() ?: return null
        if (record.state != AudioRecord.STATE_INITIALIZED) { record.release(); return null }
        val echo = if (AcousticEchoCanceler.isAvailable()) runCatching { AcousticEchoCanceler.create(record.audioSessionId)?.apply { enabled = true } }.getOrNull() else null
        runCatching { record.startRecording() }
        if (record.recordingState != AudioRecord.RECORDSTATE_RECORDING) { echo?.release(); record.release(); return null }
        return object : InputStream() {
            override fun read() = throw UnsupportedOperationException()
            override fun read(b: ByteArray, off: Int, len: Int): Int = record.read(b, off, len).let { if (it <= 0) -1 else it }
            override fun close() { runCatching { record.stop() }; echo?.release(); record.release() }
        }
    }
}

/**
 * Android's own recognition, fed by this app. So there is no beep, the phone's own voice can be taken out, and nothing said between two
 * sentences is lost: what comes in while the recognizer starts again waits in line.
 */
class PhoneEar(private val context: Context, private val sound: Sound = Microphone(context), private val language: () -> Locale = Locale::getDefault) : Ear {
    private val main = Handler(Looper.getMainLooper())
    override val way: Ear.Way get() = when {
        SpeechRecognizer.isOnDeviceRecognitionAvailable(context) -> Ear.Way.OnPhone
        SpeechRecognizer.isRecognitionAvailable(context) -> Ear.Way.Service
        else -> Ear.Way.None
    }

    private var turn: Turn? = null
    override fun start(stay: Boolean, hear: (Heard) -> Unit) { stop(); turn = Turn(stay, hear).also { it.begin() } }
    override fun stop() { turn?.end(); turn = null }

    private inner class Turn(private val stay: Boolean, private val hear: (Heard) -> Unit) {
        private val parts = LinkedBlockingDeque<ByteArray>()
        @Volatile private var over = false
        private var recognizer: SpeechRecognizer? = null
        private var out: OutputStream? = null
        private var sofar = ""
        private var failed = 0
        /** Android doesn't notice the end of a sentence when an app brings the sound, so a pause decides. */
        private val paused = Runnable { if (!over && out != null) { out = null; main.postDelayed(late, LATE) } }
        private val late = Runnable { if (!over && recognizer != null) next(sofar) }
        private val nothing = Runnable { if (!over && sofar.isEmpty()) finish(null) }

        fun begin() {
            if (way == Ear.Way.None) return finish("This phone has no speech recognition. You can type instead.")
            if (!stay) main.postDelayed(nothing, NOTHING)
            thread(name = "pi-ear") {
                val from = sound.open()
                if (from == null) { main.post { finish("The microphone can't be used right now. Another app may have it.") }; return@thread }
                from.use {
                    val part = ByteArray(RATE / 10 * 2)
                    var told = 0L
                    while (!over) {
                        val n = it.read(part, 0, part.size)
                        if (n < 0) break
                        parts.add(part.copyOf(n))
                        // Never more than a few seconds behind.
                        while (parts.size > 40) parts.poll()
                        val now = System.nanoTime()
                        if (now - told > 80_000_000) { told = now; val level = loudness(part, n); main.post { if (!over) hear(Heard.Level(level)) } }
                    }
                    parts.add(END)
                }
            }
            listen()
        }

        private fun listen() {
            if (over) return
            val (read, write) = ParcelFileDescriptor.createPipe()
            val to = ParcelFileDescriptor.AutoCloseOutputStream(write).also { out = it }
            thread(name = "pi-ear-feed") {
                runCatching {
                    while (!over && out === to) {
                        val part = parts.poll(200, TimeUnit.MILLISECONDS) ?: continue
                        if (part === END) { parts.add(END); break }
                        to.write(part)
                    }
                }
                runCatching { to.close() }
            }
            val onPhone = way == Ear.Way.OnPhone
            val ears = if (onPhone) SpeechRecognizer.createOnDeviceSpeechRecognizer(context) else SpeechRecognizer.createSpeechRecognizer(context)
            recognizer = ears
            sofar = ""
            ears.setRecognitionListener(object : RecognitionListener {
                private fun best(b: Bundle?) = b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.trim().orEmpty()
                private val mine get() = !over && recognizer === ears
                override fun onPartialResults(b: Bundle?) { val text = best(b); if (mine && text.isNotEmpty() && text != sofar) { sofar = text; main.removeCallbacks(paused); if (out != null) main.postDelayed(paused, PAUSE); hear(Heard.Sofar(text)) } }
                override fun onResults(b: Bundle?) { if (mine) { failed = 0; next(best(b).ifEmpty { sofar }) } }
                override fun onError(code: Int) {
                    if (!mine) return
                    val quiet = code == SpeechRecognizer.ERROR_NO_MATCH || code == SpeechRecognizer.ERROR_SPEECH_TIMEOUT
                    when {
                        // What it understood before it gave up still counts.
                        sofar.isNotEmpty() || quiet -> { failed = 0; next(sofar) }
                        code in LANGUAGE -> { fetchLanguage(ears); finish("Your phone is still missing the speech pack for ${language().displayLanguage}. It is being downloaded, so try again in a few minutes.") }
                        ++failed <= 3 -> { drop(); main.postDelayed(::listen, 250L * failed) }
                        else -> finish("Your phone couldn't listen just now. You can type instead.")
                    }
                }
                override fun onReadyForSpeech(b: Bundle?) = Unit
                override fun onBeginningOfSpeech() = Unit
                override fun onRmsChanged(db: Float) = Unit
                override fun onBufferReceived(b: ByteArray?) = Unit
                override fun onEndOfSpeech() = Unit
                override fun onEvent(type: Int, b: Bundle?) = Unit
            })
            ears.startListening(intent(onPhone).apply {
                putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE, read)
                putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_CHANNEL_COUNT, 1)
                putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_ENCODING, AudioFormat.ENCODING_PCM_16BIT)
                putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_SAMPLING_RATE, RATE)
            })
        }

        /** One session ended, with these words or none. */
        private fun next(text: String) {
            drop()
            if (text.isNotEmpty()) hear(Heard.Said(text))
            if (over) return
            if (stay && parts.peek() !== END) listen() else finish(null)
        }
        private fun drop() { main.removeCallbacks(paused); main.removeCallbacks(late); val was = recognizer; recognizer = null; out = null; was?.destroy() }
        private fun finish(why: String?) { if (over) return; end(); hear(Heard.Over(why)) }
        fun end() { over = true; main.removeCallbacks(nothing); drop(); if (turn === this) turn = null }
    }

    private fun intent(onPhone: Boolean) = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
        putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        putExtra(RecognizerIntent.EXTRA_LANGUAGE, language().toLanguageTag())
        putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, context.packageName)
        putExtra(RecognizerIntent.EXTRA_ENABLE_FORMATTING, RecognizerIntent.FORMATTING_OPTIMIZE_LATENCY)
        if (!onPhone) putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
    }
    private fun fetchLanguage(ears: SpeechRecognizer) { runCatching { ears.triggerModelDownload(intent(true)) } }

    private companion object {
        val END = ByteArray(0)
        /** Quiet this long after a word, and it was a whole sentence. */
        const val PAUSE = 1_300L
        /** The last word on it usually comes within a moment. */
        const val LATE = 1_500L
        /** A tap on the microphone and then not a word. */
        const val NOTHING = 9_000L
        val LANGUAGE = setOf(SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE, SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED)
        operator fun Array<ParcelFileDescriptor>.component1() = this[0]
        operator fun Array<ParcelFileDescriptor>.component2() = this[1]
        /** From a whisper to loud speech. */
        fun loudness(part: ByteArray, n: Int): Float {
            var sum = 0.0
            for (i in 0 until n - 1 step 2) { val v = (part[i].toInt() and 0xff) or (part[i + 1].toInt() shl 8); sum += v.toDouble() * v }
            val db = 20 * log10((sqrt(sum / (n / 2).coerceAtLeast(1)) / 32768).coerceAtLeast(1e-6))
            return ((db + 55) / 40).toFloat().coerceIn(0f, 1f)
        }
    }
}

/** Android's own voice, one that needs no network. Other sound gets quieter while it speaks. */
class PhoneMouth(private val context: Context) : Mouth {
    private val main = Handler(Looper.getMainLooper())
    private val audio = context.getSystemService(AudioManager::class.java)
    private val how = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANT).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK).setAudioAttributes(how).setOnAudioFocusChangeListener { if (it == AudioManager.AUDIOFOCUS_LOSS) hush() }.build()
    private var voice: TextToSpeech? = null
    private var ready: Boolean? = null
    private var count = 0
    private var saying: Triple<String, String, (Boolean) -> Unit>? = null

    override fun say(text: String, done: (Boolean) -> Unit) {
        hush()
        // Nobody would hear it, and what wasn't heard can't be agreed to.
        if (audio.getStreamVolume(AudioManager.STREAM_MUSIC) == 0) { main.post { done(false) }; return }
        saying = Triple("say${++count}", text, done)
        if (voice == null) voice = TextToSpeech(context) { status -> main.post { ready = status == TextToSpeech.SUCCESS; if (ready == true) prepare(); begin() } }
        else if (ready != null) begin()
    }
    private fun prepare() = voice!!.run {
        setAudioAttributes(how)
        val now = voice
        if (now?.isNetworkConnectionRequired == true) voices?.filter { !it.isNetworkConnectionRequired && it.locale == now.locale }?.maxByOrNull { it.quality }?.let { setVoice(it) }
        setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(id: String) = Unit
            override fun onDone(id: String) = ended(id, true)
            override fun onStop(id: String, interrupted: Boolean) = ended(id, false)
            @Deprecated("Android still calls it") override fun onError(id: String) = ended(id, false)
            override fun onError(id: String, code: Int) = ended(id, false)
        })
    }
    private fun begin() {
        val (id, text) = saying ?: return
        if (ready != true) { ready = null; voice?.shutdown(); voice = null; return ended("$id/end", false) }
        audio.requestAudioFocus(focus)
        val pieces = sentences(text, TextToSpeech.getMaxSpeechInputLength().coerceAtMost(900))
        pieces.forEachIndexed { i, piece ->
            val name = if (i == pieces.lastIndex) "$id/end" else "$id/$i"
            if (voice!!.speak(piece, if (i == 0) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD, null, name) != TextToSpeech.SUCCESS) return ended("$id/end", false)
        }
    }
    private fun ended(id: String, whole: Boolean) {
        main.post {
            val now = saying ?: return@post
            if (id.substringBefore('/') != now.first || (whole && !id.endsWith("/end"))) return@post
            saying = null
            audio.abandonAudioFocusRequest(focus)
            now.third(whole)
        }
    }
    override fun hush() {
        val was = saying ?: return
        saying = null
        voice?.stop()
        audio.abandonAudioFocusRequest(focus)
        was.third(false)
    }
    fun close() { hush(); voice?.shutdown(); voice = null; ready = null }
}

/** Cut where a speaker would breathe, in pieces no longer than [most]. */
fun sentences(text: String, most: Int): List<String> {
    val out = mutableListOf<String>()
    var rest = text.trim()
    while (rest.length > most) {
        val cut = Regex("[.!?:;]\\s").findAll(rest.take(most)).lastOrNull()?.range?.first?.plus(1) ?: rest.lastIndexOf(' ', most).takeIf { it > 0 } ?: most
        out += rest.take(cut).trim(); rest = rest.drop(cut).trim()
    }
    if (rest.isNotEmpty() || out.isEmpty()) out += rest
    return out
}
