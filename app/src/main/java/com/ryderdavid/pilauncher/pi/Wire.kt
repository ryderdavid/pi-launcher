package com.ryderdavid.pilauncher.pi

import androidx.compose.runtime.Immutable
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

/** What the service sends. Unknown fields are skipped, so the Mac can be updated before the phone. */
val wire = Json { ignoreUnknownKeys = true; explicitNulls = false; coerceInputValues = true; encodeDefaults = true }

@Immutable @Serializable
data class Entry(
    val subject: String, val version: Long = 0, val at: Long = 0, val gone: Boolean = false, val alert: String = "none",
    val section: String = "done", val kind: String = "news", val role: String = "pi", val title: String = "", val detail: String? = null,
    val card: Card? = null, val item: Item? = null, val run: Run? = null, val progress: Float? = null,
    /** Part of the morning brief, which has its own screen. */ val brief: Boolean = false,
)

@Immutable @Serializable
data class Card(
    val id: String, val role: String = "pi", val chat: String = "", /** The role that passed this on. */ val askedBy: String? = null, val status: String = "pending", val digest: String = "", val items: List<Item> = emptyList(),
    val needsFingerprint: Boolean = false, val fromPi: FromPi = FromPi(), val note: String? = null, val createdAt: Long = 0, val expiresAt: Long = 0,
)

@Immutable @Serializable
data class FromPi(val why: String? = null, val next: String? = null)

@Immutable @Serializable
data class Item(
    val id: String, val action: String = "", val args: JsonObject = JsonObject(emptyMap()), val level: String = "ask", val status: String = "pending",
    val unknownOf: String? = null, val reason: String? = null, val title: String = "", val lines: List<String> = emptyList(), /** What to notice before saying yes. */ val warn: List<String> = emptyList(), val verb: String = "Do it",
    val canUndo: Boolean = false, val canStopUntil: Long? = null, val edited: Boolean = false, val fields: List<Field> = emptyList(), val canAlways: Boolean = false,
    val againDigest: String? = null, /** When it is in the calendar, once it is done. */ val place: Place? = null,
)

@Immutable @Serializable
data class Place(val title: String = "", val start: Long, val end: Long, val allDay: Boolean = false, /** The event that moves there. */ val moves: String? = null)

@Immutable @Serializable
data class Field(val key: String, val label: String, val long: Boolean = false, val value: String = "")

@Immutable @Serializable
data class Run(val id: String, val status: String = "", val canContinue: Boolean = false, val startedAt: Long? = null, /** The conversation it belongs to. */ val chat: String = "")

@Serializable
data class FeedPage(val feed: String, val version: Long, val reset: Boolean = false, val entries: List<Entry> = emptyList(), /** Pi has a draft of a tile for this phone to try. */ val draft: Boolean = false)

@Serializable
data class Paired(val phone: String, val token: String, val feed: String)

@Serializable
data class Proof(val phone: String, val signature: String)

@Serializable
data class Refusal(val code: String = "", val message: String = "", val card: Card? = null, val digest: String? = null)

@Immutable @Serializable
data class Settings(val quiet: Quiet = Quiet(), val urgent: List<String> = emptyList())

@Immutable @Serializable
data class Quiet(val on: Boolean = true, val from: String = "22:30", val to: String = "07:00")

/** One conversation, as the list of earlier ones shows it. */
@Immutable @Serializable
data class ChatLine(val id: String, val title: String = "", val role: String = "pi", val running: String? = null, val updatedAt: Long = 0, val last: String? = null)

/** One kind of thing Pi can propose, and whether it asks first. */
@Immutable @Serializable
data class Level(val action: String, val label: String = "", val level: String = "ask", val usual: String = "ask", val min: String = "ask")

/** The day at a glance, and what can be cleared from it. */
@Immutable @Serializable
data class Brief(
    val day: String, val at: Long = 0, val line: String = "", val from: Long = 0, val to: Long = 0, val events: List<DayEvent> = emptyList(), val free: List<Gap> = emptyList(),
    val unread: Int? = null, val missing: List<Missing> = emptyList(), val looked: Looked? = null, val card: Card? = null, val every: Every? = null,
)
@Immutable @Serializable
data class DayEvent(val id: String, val title: String = "", val start: Long, val end: Long, val allDay: Boolean = false, val where: String? = null, val about: String = "")
@Immutable @Serializable
data class Gap(val start: Long, val end: Long)
@Immutable @Serializable
data class Missing(val source: String, val why: String = "")
/** Desk's look through the mail. */
@Immutable @Serializable
data class Looked(val run: String, val status: String = "", val at: Long = 0, val said: String? = null)
@Immutable @Serializable
data class Every(val id: String, val on: Boolean = true, val `when`: String = "")

/** Today and the two days after it. */
@Immutable @Serializable
data class Days(val at: Long = 0, val connected: Boolean = false, val problem: String? = null, val days: List<DayOf> = emptyList())
@Immutable @Serializable
data class DayOf(val day: String, val start: Long, val end: Long, val events: List<DayEvent> = emptyList())

/** Something Pi read, by its number in the conversation. Its text stays on the Mac until it is opened. */
@Immutable @Serializable
data class Source(val n: Int, val title: String = "", val detail: String? = null, val url: String? = null, val at: Long = 0, val text: String? = null)
/** One reason, and the words it rests on. [checked] when the Mac found those words in the source. */
@Immutable @Serializable
data class Claim(val claim: String, val source: Int, val quote: String = "", val checked: Boolean = false)
@Immutable @Serializable
data class Reasons(val sure: String = "guess", val claims: List<Claim> = emptyList())
@Immutable @Serializable
data class LeftOut(val sources: List<Source> = emptyList())

/** The web page beside a conversation, as the owner sees it. */
@Immutable @Serializable
data class WebPageText(val url: String, val title: String = "", val text: String = "")
