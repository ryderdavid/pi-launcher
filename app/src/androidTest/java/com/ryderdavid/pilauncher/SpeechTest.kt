package com.ryderdavid.pilauncher

import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.ryderdavid.pilauncher.voice.Ear
import com.ryderdavid.pilauncher.voice.Heard
import com.ryderdavid.pilauncher.voice.PhoneEar
import com.ryderdavid.pilauncher.voice.RATE
import com.ryderdavid.pilauncher.voice.Sound
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** The phone speaks into a file, and then listens to that file. No sound is made, and no microphone is used. */
@RunWith(AndroidJUnit4::class)
class SpeechTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext

    @Test fun `The phone understands speech by itself`() {
        assumeTrue("this Android has recognition on the phone", PhoneEar(context).way == Ear.Way.OnPhone)
        val heard = listen(stay = false, "What time is my first meeting tomorrow?")
        assertTrue("$heard", heard.any { it is Heard.Said && it.text.contains("first meeting tomorrow", true) })
        assertTrue("words come while they are said: $heard", heard.any { it is Heard.Sofar })
        assertTrue("$heard", heard.last() == Heard.Over(null))
    }

    @Test fun `Two answers after each other`() {
        assumeTrue("this Android has recognition on the phone", PhoneEar(context).way == Ear.Way.OnPhone)
        val heard = listen(stay = true, "Yes, go ahead.", "No, leave it.").filterIsInstance<Heard.Said>().map { it.text.lowercase() }
        assertTrue("$heard", heard.any { "go ahead" in it } && heard.any { "leave it" in it })
    }

    private fun listen(stay: Boolean, vararg words: String): List<Heard> {
        val sound = words.map(::spoken).fold(ByteArray(RATE)) { all, one -> all + one + ByteArray(RATE * 2 * 3) }
        val heard = mutableListOf<Heard>(); val over = CountDownLatch(1)
        // At the speed of speech, as from a microphone.
        val ear = PhoneEar(context, object : Sound { override fun open(): InputStream = object : InputStream() {
            private val from = ByteArrayInputStream(sound)
            override fun read() = throw UnsupportedOperationException()
            override fun read(b: ByteArray, off: Int, len: Int): Int = from.read(b, off, len).also { if (it > 0) Thread.sleep(it * 1000L / (RATE * 2)) }
        } }) { Locale.US }
        instrumentation.runOnMainSync { ear.start(stay) { if (it !is Heard.Level) { android.util.Log.i("PiSpeech", "$it"); heard += it }; if (it is Heard.Over) over.countDown() } }
        over.await(60, TimeUnit.SECONDS)
        instrumentation.runOnMainSync { ear.stop() }
        return heard
    }

    private fun spoken(words: String): ByteArray {
        val ready = CountDownLatch(1); val done = CountDownLatch(1)
        val file = File(context.cacheDir, "spoken.wav")
        val voice = TextToSpeech(context, { ready.countDown() }, "com.google.android.tts")
        assertTrue(ready.await(20, TimeUnit.SECONDS))
        voice.language = Locale.US
        voice.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(id: String) = Unit
            override fun onDone(id: String) = done.countDown()
            @Deprecated("Android still calls it") override fun onError(id: String) = done.countDown()
        })
        voice.synthesizeToFile(words, null, file, "one")
        assertTrue("speaking into a file", done.await(30, TimeUnit.SECONDS)); voice.shutdown()
        val bytes = file.readBytes().also { file.delete() }
        val head = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val rate = head.getInt(24)
        // To the speed the recognizer gets.
        val from = ShortArray((bytes.size - 44) / 2) { head.getShort(44 + it * 2) }
        val out = ByteArrayOutputStream()
        for (i in 0 until (from.size.toLong() * RATE / rate).toInt()) { val v = from[(i.toLong() * rate / RATE).toInt()].toInt(); out.write(v and 0xff); out.write(v shr 8) }
        return out.toByteArray()
    }
}
