package com.ryderdavid.pilauncher.pi

import androidx.compose.runtime.Immutable
import com.agui.core.types.ActivitySnapshotEvent
import com.agui.core.types.AgUiJson
import com.agui.core.types.BaseEvent
import com.agui.core.types.RunErrorEvent
import com.agui.core.types.RunFinishedCancelledOutcome
import com.agui.core.types.RunFinishedEvent
import com.agui.core.types.RunStartedEvent
import com.agui.core.types.TextMessageContentEvent
import com.agui.core.types.TextMessageEndEvent
import com.agui.core.types.TextMessageStartEvent
import com.agui.core.types.ToolCallResultEvent
import com.agui.core.types.ToolCallStartEvent
import com.agui.core.types.UserMessage
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.decodeFromJsonElement

// This file is the only one that knows AG-UI. The rest of the app sees a conversation made of parts.

/** Null for something newer than this app knows: it is left out, and the rest still shows. */
fun readEvent(body: String): BaseEvent? = runCatching { AgUiJson.decodeFromString(BaseEvent.serializer(), body) }.getOrNull()

/** One thing in a conversation, in the order it happened. */
@Immutable
sealed interface Part {
    val key: String

    /** What the owner said. [problem] when it hasn't reached the Mac. */
    data class Mine(override val key: String, val text: String, val problem: String? = null) : Part
    data class Words(override val key: String, val text: String, val open: Boolean = true) : Part
    /** What Pi looked at before answering, as one line. */
    data class Looked(override val key: String, val run: String, val tools: List<Check>, val from: Long, val to: Long) : Part
    data class Blocks(override val key: String, val blocks: List<Block>) : Part
    /** A card or something done alone. What it says comes from the feed. */
    data class Entry(override val key: String) : Part
    data class Passed(override val key: String, val from: String, val to: String) : Part
    data class Trouble(override val key: String, val run: String, val text: String) : Part
    data class Stopped(override val key: String) : Part
    /** What the answer rests on, and how sure it is. */
    data class Why(override val key: String, val why: Reasons) : Part
    /** From here on it is worked out without these. */
    data class Without(override val key: String, val titles: List<String>) : Part
}
@Immutable data class Check(val id: String, val label: String, val state: State = State.Busy, val why: String? = null) { enum class State { Busy, Done, Failed } }
/** One block, with whatever Pi filled in. */
@Immutable data class Block(val name: String, val props: JsonObject)

@Immutable
data class Talk(val id: String, val role: String = "desk", val parts: List<Part> = emptyList(), val running: Set<String> = emptySet(), /** The last number this holds. */ val last: Long = 0,
    /** What Pi read, by number. */ val sources: List<Source> = emptyList(), /** The numbers the owner doesn't count. */ val without: List<Int> = emptyList(),
) {
    val busy get() = running.isNotEmpty()
    val title get() = parts.firstNotNullOfOrNull { (it as? Part.Mine)?.text }.orEmpty()

    fun with(seq: Long, event: BaseEvent?): Talk = if (seq <= last) this else change(event).copy(last = seq)

    private fun change(event: BaseEvent?): Talk = when (event) {
        is RunStartedEvent -> {
            val said = (event.input?.messages?.lastOrNull() as? UserMessage)?.content
            // Carrying on settles what went wrong before.
            val kept = if (event.metadata.text("kind") == "continue") parts.filterNot { it is Part.Trouble } else parts
            copy(role = event.metadata.text("role") ?: role, parts = kept, running = running + event.runId).let { if (said != null) it.put(Part.Mine(event.runId, said)) else it }
        }
        is TextMessageStartEvent -> put(Part.Words(event.messageId, ""))
        is TextMessageContentEvent -> each<Part.Words>(event.messageId) { it.copy(text = it.text + event.delta) }
        is TextMessageEndEvent -> if (event.metadata.flag("broken")) copy(parts = parts.filterNot { it.key == event.messageId }) else each<Part.Words>(event.messageId) { it.copy(open = false) }
        is ToolCallStartEvent -> {
            val look = Check(event.toolCallId, event.metadata.text("label") ?: event.toolCallName)
            val at = event.timestamp ?: 0
            when (val before = parts.lastOrNull()) {
                is Part.Looked -> copy(parts = parts.dropLast(1) + before.copy(tools = before.tools + look))
                else -> put(Part.Looked(event.toolCallId, "", listOf(look), at, at))
            }
        }
        is ToolCallResultEvent -> copy(parts = parts.map { part ->
            if (part !is Part.Looked || part.tools.none { it.id == event.toolCallId }) part
            else part.copy(to = event.timestamp ?: part.to, tools = part.tools.map { if (it.id != event.toolCallId) it else if (event.metadata.flag("failed")) it.copy(state = Check.State.Failed, why = event.content) else it.copy(state = Check.State.Done) })
        })
        is ActivitySnapshotEvent -> when (event.activityType) {
            "a2ui-surface" -> put(Part.Blocks(event.messageId, readSurface(event.content)))
            "pi.card" -> put(Part.Entry("card:${event.messageId}"))
            "pi.item" -> put(Part.Entry("item:${event.messageId}"))
            "pi.handover" -> put(Part.Passed(event.messageId, event.content.text("from") ?: "", event.content.text("to") ?: ""))
            "pi.source" -> event.content.read<Source>()?.let { new -> copy(sources = sources.filterNot { it.n == new.n } + new) } ?: this
            "pi.why" -> event.content.read<Reasons>()?.takeIf { it.claims.isNotEmpty() }?.let { put(Part.Why(event.messageId, it)) } ?: this
            "pi.without" -> event.content.read<LeftOut>()?.let { out -> copy(without = out.sources.map { it.n }).put(Part.Without(event.messageId, out.sources.map { it.title })) } ?: this
            else -> this
        }
        is RunFinishedEvent -> copy(running = running - event.runId).let { if (event.outcome is RunFinishedCancelledOutcome) it.put(Part.Stopped("stop_${event.runId}")) else it }
        is RunErrorEvent -> {
            val run = event.metadata.text("runId") ?: ""
            copy(running = running - run).put(Part.Trouble("err_$run", run, event.message))
        }
        else -> this
    }
    private inline fun <reified P : Part> each(key: String, how: (P) -> P) = copy(parts = parts.map { if (it.key == key && it is P) how(it) else it })
    /** No two parts ever share a key, whatever the Mac sends: the screen could not draw that. */
    private fun put(part: Part) = copy(parts = if (parts.any { it.key == part.key }) parts.map { if (it.key == part.key) part else it } else parts + part)
}

/** The answer in a list of events, as it would show in its conversation. */
fun answerIn(events: List<JsonElement>): List<Part> = events.foldIndexed(Talk("")) { i, talk, event -> talk.with(i + 1L, readEvent(event.toString())) }.parts.filter { it is Part.Words || it is Part.Blocks }

private inline fun <reified T> JsonObject.read(): T? = runCatching { wire.decodeFromJsonElement<T>(this) }.getOrNull()
private fun JsonObject?.text(key: String): String? = (this?.get(key) as? JsonPrimitive)?.contentOrNull
private fun JsonObject?.flag(key: String): Boolean = (this?.get(key) as? JsonPrimitive)?.booleanOrNull == true

/** Reads an A2UI 1.0 surface: a column of blocks. Whatever doesn't fit becomes a block without a name, which shows its text. */
fun readSurface(content: JsonObject): List<Block> {
    val steps = (content["a2ui_operations"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
    val parts = steps.flatMap { ((it["updateComponents"] as? JsonObject)?.get("components") as? JsonArray).orEmpty() }.mapNotNull { it as? JsonObject }
    val byId = parts.associateBy { it.text("id") }
    val order = (byId["root"]?.get("children") as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
    val found = order?.mapNotNull { byId[it] } ?: parts
    val known = steps.none { step -> (step["createSurface"] as? JsonObject)?.text("catalogId").let { it != null && it != CATALOG } }
    return if (found.isEmpty()) listOf(Block("", content)) else found.map { Block(if (known) it.text("component") ?: "" else "", JsonObject(it - "id" - "component")) }
}
private const val CATALOG = "pi.launcher/v1"

/** All the words in something that can't be drawn, in order. */
fun wordsIn(value: JsonElement): List<String> = when (value) {
    is JsonPrimitive -> if (value.isString) listOf(value.content) else emptyList()
    is JsonArray -> value.flatMap(::wordsIn)
    // What a button would say to Pi isn't something to read.
    is JsonObject -> value.filterKeys { it !in setOf("say", "tone", "colour", "component", "id", "version") }.values.flatMap(::wordsIn)
}
