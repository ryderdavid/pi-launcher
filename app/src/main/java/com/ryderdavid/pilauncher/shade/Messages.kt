package com.ryderdavid.pilauncher.shade

import java.security.MessageDigest

// From Message Keeper, the owner's own app: how chats are read out of their notifications.

/** One kept message. [time] is in milliseconds. */
data class Message(
    val id: String,
    val thread: String,
    val pkg: String,
    val chat: String,
    val sender: String,
    val text: String,
    val time: Long,
    val outgoing: Boolean,
    val group: Boolean,
)

/** One line of the conversation a chat app puts in its notification. */
data class RawLine(
    val text: String,
    val time: Long,
    val sender: String?,
    val fromMe: Boolean,
)

/** What is read from a notification, without Android types so it can be tested. */
data class RawNotification(
    val pkg: String,
    val user: Int,
    val key: String,
    val appName: String,
    val shortcutId: String?,
    val title: String?,
    val text: String?,
    val conversationTitle: String?,
    val group: Boolean,
    val time: Long,
    val lines: List<RawLine>,
    val chatLike: Boolean,
)

object Messages {
    private val COUNT_SUFFIX = Regex("""\s*\(\d+ (?:new )?messages?\)""", RegexOption.IGNORE_CASE)
    private val SUMMARY = Regex("""^\d+ (?:new |unread )?messages?(?: from \d+ (?:chats?|conversations?))?$""", RegexOption.IGNORE_CASE)

    fun threadOf(raw: RawNotification): String = hash(raw.pkg, raw.user.toString(), raw.shortcutId?.takeIf { it.isNotBlank() } ?: chatOf(raw))

    fun chatOf(raw: RawNotification): String {
        val named = raw.conversationTitle?.takeIf { it.isNotBlank() } ?: raw.title?.takeIf { it.isNotBlank() }
        val last = raw.lines.lastOrNull { !it.fromMe && !it.sender.isNullOrBlank() }?.sender
        val name = if (raw.group || raw.lines.isEmpty()) named else raw.conversationTitle?.takeIf { it.isNotBlank() } ?: last ?: named
        return name?.replace(COUNT_SUFFIX, "")?.trim()?.takeIf { it.isNotEmpty() } ?: raw.appName
    }

    fun from(raw: RawNotification): List<Message> {
        val thread = threadOf(raw)
        val chat = chatOf(raw)
        if (raw.lines.isNotEmpty()) {
            return raw.lines.filter { it.text.isNotBlank() }.map {
                val sender = if (it.fromMe) "" else it.sender?.trim().orEmpty().ifEmpty { chat }
                Message(
                    id = hash(thread, it.time.toString(), if (it.fromMe) "me" else sender, it.text),
                    thread = thread,
                    pkg = raw.pkg,
                    chat = chat,
                    sender = sender,
                    text = it.text,
                    time = it.time,
                    outgoing = it.fromMe,
                    group = raw.group,
                )
            }
        }
        val text = raw.text?.trim().orEmpty()
        val title = raw.title?.trim().orEmpty()
        if (!raw.chatLike || text.isEmpty() || title.isEmpty() || title == raw.appName) return emptyList()
        if (SUMMARY.matches(text) || SUMMARY.matches(title)) return emptyList()
        return listOf(Message(hash(thread, raw.time.toString(), chat, text), thread, raw.pkg, chat, chat, text, raw.time, outgoing = false, group = raw.group))
    }

    fun hash(vararg parts: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
        for (part in parts) {
            val bytes = part.toByteArray()
            digest.update(byteArrayOf((bytes.size shr 24).toByte(), (bytes.size shr 16).toByte(), (bytes.size shr 8).toByte(), bytes.size.toByte()))
            digest.update(bytes)
        }
        return digest.digest().take(12).joinToString("") { "%02x".format(it) }
    }
}

/** Recognizes sign-in codes. In doubt a message is kept: losing one is worse than keeping a code. */
object Codes {
    private const val NUMBER = """(?<![\w$€£.,/#-])(?:[A-Z]{1,3}-)?(?:\d{4,8}|\d{3}[ -]\d{3})(?![\w/%-]|[.,:]\d)"""
    private const val PLAIN = """\bc(?:ode|[oó]digo)\b"""

    /** Words that hardly occur but with a code. */
    private val CLEAR = Regex("""\b(?:passcode|otp|one[- ]time|verification|2fa|two[- ]factor|security code|login code)\b""", RegexOption.IGNORE_CASE)
    private val CODE = Regex(NUMBER)

    /** "code" alone also means a building's or a program's, so the number has to belong to it. */
    private val PHRASES = listOf(
        Regex("""$PLAIN(?:\s+(?:is|es))?\s*[:=-]?\s*$NUMBER""", RegexOption.IGNORE_CASE),
        Regex("""$NUMBER\s+(?:is|es)\s+(?:your|the|tu)\b.{0,40}$PLAIN""", RegexOption.IGNORE_CASE),
        Regex("""\b(?:enter|use)\s+$NUMBER\s+to\s+(?:verify|confirm|log ?in|sign ?in)\b""", RegexOption.IGNORE_CASE),
    )

    fun isCode(text: String): Boolean {
        if (PHRASES.any { it.containsMatchIn(text) }) return true
        val words = CLEAR.findAll(text).map { it.range }.toList()
        return words.isNotEmpty() && CODE.findAll(text).any { code -> words.any { distance(it, code.range) <= NEAR } }
    }

    private fun distance(a: IntRange, b: IntRange) = maxOf(b.first - a.last, a.first - b.last, 0)

    private const val NEAR = 45
}
