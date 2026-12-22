package com.ryderdavid.pilauncher.ask

import com.ryderdavid.pilauncher.pi.Block
import com.ryderdavid.pilauncher.pi.wire
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient
import kotlinx.serialization.json.decodeFromJsonElement
import java.text.NumberFormat
import java.time.LocalDate
import java.time.LocalDateTime

// The twelve blocks as data. The service checked them already; they are checked again here, because
// a block that can't be drawn must show its words and never break the answer.

@Serializable data class Tap(val label: String, val say: String) { fun words(choice: String) = say.replace("{choice}", choice) }

sealed interface Shape { val name: String }

@Serializable data class Timeline(val title: String? = null, val items: List<Moment>) : Shape {
    init { require(items.isNotEmpty() && items.all { it.to >= it.from }) }
    override val name get() = title ?: "The plan"
}
@Serializable data class Moment(val label: String, val start: String, val end: String? = null, val tone: String = "plain") {
    val from: LocalDateTime get() = LocalDateTime.parse(start)
    val to: LocalDateTime get() = end?.let(LocalDateTime::parse) ?: from
}
@Serializable data class Compare(val title: String? = null, val wants: List<Want>, val options: List<Option>, val button: Tap? = null) : Shape {
    init { require(wants.isNotEmpty() && options.size in 2..6 && options.all { it.scores.size == wants.size }) }
    override val name get() = title ?: "The options"
    /** From 0 to 1, by what the owner weighs. With nothing weighed, all are equal. */
    fun score(option: Option, weights: List<Float>): Float { val all = weights.sum(); return if (all <= 0f) .5f else option.scores.zip(weights) { s, w -> s * w }.sum() / all / 100f }
    /** Best first. What Pi put first wins a tie. */
    fun order(weights: List<Float>): List<Int> = options.indices.sortedByDescending { score(options[it], weights) }
}
@Serializable data class Want(val name: String, val weight: Float)
@Serializable data class Option(val name: String, val facts: List<String> = emptyList(), val scores: List<Float>, val why: String? = null)
@Serializable data class Slots(
    val title: String? = null, val slots: List<String>, val button: Tap? = null, val minutes: Int = 60, val message: String? = null, val to: String? = null, val phone: String? = null,
    /** From the owner's calendar, put in by the service. */ val days: List<BusyDay>? = null, val unchecked: String? = null,
) : Shape {
    init { require(slots.isNotEmpty() && minutes > 0) }
    override val name get() = title ?: "The times"
    /** Null when Pi wrote them as words. */
    @Transient val times: List<LocalDateTime>? = runCatching { slots.map { require(it.length == 16); LocalDateTime.parse(it) } }.getOrNull()
    fun clash(i: Int): String? = days?.firstNotNullOfOrNull { it.clashes[slots[i]] }
}
@Serializable data class BusyDay(val day: String, val busy: List<Busy> = emptyList(), val clashes: Map<String, String> = emptyMap()) { @Transient val date: LocalDate = LocalDate.parse(day) }
@Serializable data class Busy(val title: String, val start: String, val end: String) { @Transient val from: LocalDateTime = LocalDateTime.parse(start); @Transient val to: LocalDateTime = LocalDateTime.parse(end) }
@Serializable data class Ticks(val title: String? = null, val items: List<Tick>, val button: Tap? = null) : Shape { init { require(items.isNotEmpty()) }; override val name get() = title ?: "The list" }
@Serializable data class Tick(val text: String, val done: Boolean = false)
@Serializable data class Question(val question: String, val effect: String? = null, val yes: String = "Yes", val no: String = "No") : Shape { override val name get() = question }
@Serializable data class Trend(val title: String? = null, val unit: String = "", val points: List<Point>, val limit: Limit? = null) : Shape { init { require(points.size >= 2 && points.all { it.value.isFinite() }) }; override val name get() = title ?: "The trend" }
@Serializable data class Point(val label: String, val value: Double)
@Serializable data class Limit(val label: String, val value: Double)
@Serializable data class Dial(val title: String, val value: Float, val min: Float, val max: Float, val step: Float = 1f, val unit: String = "", val button: Tap? = null) : Shape { init { require(min < max && value in min..max && step > 0) }; override val name get() = title }
@Serializable data class Switches(val title: String? = null, val items: List<Switch>, val button: Tap? = null) : Shape { init { require(items.isNotEmpty()) }; override val name get() = title ?: "The steps" }
@Serializable data class Switch(val label: String, val on: Boolean)
@Serializable data class Draft(val to: String? = null, val phone: String? = null, val text: String, val button: Tap? = null) : Shape { override val name get() = if (to != null) "The draft to $to" else "The draft" }
@Serializable data class Progress(val title: String, val done: Int, val of: Int, val detail: String? = null) : Shape { init { require(of in 1..40 && done in 0..of) }; override val name get() = title }
@Serializable data class Pick(val title: String? = null, val options: List<Taste>, val button: Tap? = null) : Shape { init { require(options.isNotEmpty()) }; override val name get() = title ?: "The choice" }
@Serializable data class Taste(val label: String, val detail: String? = null, val colour: String? = null) {
    val rgb: Long? get() = colour?.removePrefix("#")?.takeIf { it.length == 6 }?.toLongOrNull(16)?.or(0xFF000000)
}
@Serializable data class Receipt(val text: String, val item: String) : Shape { override val name get() = text }

/** Null when it can't be drawn as it is. */
fun shapeOf(block: Block): Shape? = runCatching {
    when (block.name) {
        "Timeline" -> wire.decodeFromJsonElement<Timeline>(block.props)
        "Compare" -> wire.decodeFromJsonElement<Compare>(block.props)
        "Slots" -> wire.decodeFromJsonElement<Slots>(block.props)
        "Ticks" -> wire.decodeFromJsonElement<Ticks>(block.props)
        "Ask" -> wire.decodeFromJsonElement<Question>(block.props)
        "Trend" -> wire.decodeFromJsonElement<Trend>(block.props)
        "Dial" -> wire.decodeFromJsonElement<Dial>(block.props)
        "Switches" -> wire.decodeFromJsonElement<Switches>(block.props)
        "Draft" -> wire.decodeFromJsonElement<Draft>(block.props)
        "Progress" -> wire.decodeFromJsonElement<Progress>(block.props)
        "Pick" -> wire.decodeFromJsonElement<Pick>(block.props)
        "Receipt" -> wire.decodeFromJsonElement<Receipt>(block.props)
        else -> null
    }
}.getOrNull()

private val MONEY = setOf("$", "€", "£", "¥")
fun amount(value: Double, unit: String): String {
    val number = NumberFormat.getNumberInstance().apply { maximumFractionDigits = 2 }.format(value)
    return if (unit in MONEY) unit + number else if (unit.isEmpty() || !unit[0].isLetter()) number + unit else "$number $unit"
}
fun listed(words: List<String>) = if (words.isEmpty()) "none of them" else words.joinToString(", ")
