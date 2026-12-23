package com.ryderdavid.pilauncher.pi

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonElement
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.sse.EventSource
import okhttp3.sse.EventSourceListener
import okhttp3.sse.EventSources
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume

sealed interface Answer {
    data class Ok(val text: String) : Answer {
        inline fun <reified T> read(): T = wire.decodeFromString(text)
        /** Null when it isn't what this app knows, such as from a newer Mac. */
        inline fun <reified T> readOrNull(): T? = runCatching { read<T>() }.getOrNull()
    }
    /** The service heard it and said no. */
    data class Refused(val status: Int, val why: Refusal) : Answer
    /** It may or may not have arrived. */
    data object Unreachable : Answer
}

/** The same answer, or a refusal that says so when it can't be read as a [T]. Nothing the Mac says may stop the home screen. */
inline fun <reified T> Answer.fits(): Answer = if (this is Answer.Ok && readOrNull<T>() == null) Answer.Refused(0, Refusal("unreadable", "Your Mac answered in a way this app doesn't know. One of the two needs an update.")) else this

sealed interface Line {
    data object Open : Line
    data class Event(val seq: Long, val body: String) : Line
    /** [status] when the service refused. */
    data class Ended(val status: Int?) : Line
}

/** [proof] names the fingerprint key made for this pairing. */
data class Link(val url: String, val token: String, val phone: String, val proof: String? = null)

class Client(http: OkHttpClient = OkHttpClient.Builder().connectTimeout(6, TimeUnit.SECONDS).readTimeout(65, TimeUnit.SECONDS).retryOnConnectionFailure(true).build()) {
    /** The key goes along with every request, so none may leave in the open: only over https, inside Tailscale, or to this device itself. */
    private val http = http.newBuilder().addInterceptor { if (it.request().url.run { isHttps || SafeWay.sealed(host) }) it.proceed(it.request()) else throw IOException("Not without https") }.build()
    val okhttp get() = http
    /** The service says something at least every 15 seconds, so twice that in silence means the line is dead. */
    private val streams = EventSources.createFactory(this.http.newBuilder().readTimeout(35, TimeUnit.SECONDS).build())

    suspend fun call(link: Link, method: String, path: String, body: JsonElement? = null, key: String? = null): Answer {
        val address = (link.url.trimEnd('/') + path).toHttpUrlOrNull() ?: return Answer.Unreachable
        val request = Request.Builder().url(address).method(method, body?.toString()?.toRequestBody(JSON) ?: if (method in NEEDS_BODY) "{}".toRequestBody(JSON) else null)
        if (link.token.isNotEmpty()) request.header("Authorization", "Bearer ${link.token}")
        if (key != null) request.header("Idempotency-Key", key)
        return http.newCall(request.build()).answer()
    }

    /** Saves an answer as a file. It appears whole or not at all. */
    suspend fun fetch(link: Link, path: String, to: File): Boolean = withContext(Dispatchers.IO) {
        val part = File(to.path + ".part")
        try {
            http.newCall(Request.Builder().url(link.url.trimEnd('/') + path).header("Authorization", "Bearer ${link.token}").build()).execute().use { response ->
                if (!response.isSuccessful) return@withContext false
                part.outputStream().use { response.body.byteStream().copyTo(it) }
            }
            part.renameTo(to)
        } catch (_: IOException) { false } finally { part.delete() }
    }

    /** Follows a stream of numbered events until it ends or breaks. The last thing sent says why. */
    fun events(link: Link, path: String): Flow<Line> = callbackFlow {
        val request = Request.Builder().url(link.url.trimEnd('/') + path).header("Authorization", "Bearer ${link.token}").build()
        val source = streams.newEventSource(request, object : EventSourceListener() {
            override fun onOpen(eventSource: EventSource, response: Response) { trySend(Line.Open) }
            override fun onEvent(eventSource: EventSource, id: String?, type: String?, data: String) { id?.toLongOrNull()?.let { trySend(Line.Event(it, data)) } }
            override fun onClosed(eventSource: EventSource) { trySend(Line.Ended(null)); close() }
            override fun onFailure(eventSource: EventSource, t: Throwable?, response: Response?) { trySend(Line.Ended(response?.code?.takeIf { it >= 400 })); close() }
        })
        awaitClose { source.cancel() }
    }.buffer(Channel.UNLIMITED)

    private suspend fun Call.answer(): Answer = suspendCancellableCoroutine { waiting ->
        waiting.invokeOnCancellation { cancel() }
        enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) = waiting.resume(Answer.Unreachable)
            override fun onResponse(call: Call, response: Response) {
                val text = try { response.use { it.body.string() } } catch (_: IOException) { return waiting.resume(Answer.Unreachable) }
                waiting.resume(
                    when {
                        response.isSuccessful -> Answer.Ok(text)
                        // The Mac is on, but the service behind the address isn't.
                        response.code in 502..504 -> Answer.Unreachable
                        else -> Answer.Refused(response.code, runCatching { wire.decodeFromString<Refusal>(text) }.getOrDefault(Refusal("", "Your Mac answered with an error (${response.code}).")))
                    },
                )
            }
        })
    }

    private companion object {
        val JSON = "application/json".toMediaType()
        val NEEDS_BODY = setOf("POST", "PUT", "PATCH")
    }
}
