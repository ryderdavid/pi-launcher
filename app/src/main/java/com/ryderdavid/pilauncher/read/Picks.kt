package com.ryderdavid.pilauncher.read

import androidx.compose.runtime.Immutable
import com.ryderdavid.pilauncher.ask.Clock
import com.ryderdavid.pilauncher.pi.Days
import com.ryderdavid.pilauncher.pi.Saved
import com.ryderdavid.pilauncher.pi.Shelf
import com.ryderdavid.pilauncher.pi.Stop
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.ceil

/** How long the owner has. */
enum class Room { Tonight, Ten, Deep, All }

/** Something to read. [left] is how many minutes are still to go, and [why] is why it is here, from facts only. */
@Immutable
data class Pick(val item: Saved, val left: Int?, val share: Float, val why: String) { val begun get() = begun(share) }
@Immutable
data class Picks(val lead: Pick? = null, val carry: Pick? = null, val more: List<Pick> = emptyList(), /** Said instead of a pick when nothing fits. */ val none: String? = null)

private fun begun(share: Float) = share > .03f && share < .97f
fun minutesLeft(minutes: Int, share: Float) = if (begun(share)) ceil(minutes * (1 - share)).toInt().coerceAtLeast(1) else minutes
fun minutes(n: Int) = if (n == 1) "1 minute" else "$n minutes"

/** The longest stretch without anything in the calendar between six and eleven in the evening. */
sealed interface Evening {
    data object Unknown : Evening
    data object Full : Evening
    data class Free(val start: Long, val end: Long, val whole: Boolean) : Evening { val minutes get() = ((end - start) / 60_000).toInt() }
}
fun evening(days: Days?, day: LocalDate, time: Long, zone: ZoneId): Evening {
    val known = days?.takeIf { it.connected && it.problem == null && time - it.at < 12 * 3_600_000 }?.days?.firstOrNull { it.day == day.toString() } ?: return Evening.Unknown
    val from = day.atTime(18, 0).atZone(zone).toInstant().toEpochMilli()
    val end = day.atTime(23, 0).atZone(zone).toInstant().toEpochMilli()
    if (time >= end) return Evening.Unknown
    var at = maxOf(from, time)
    val busy = known.events.filter { !it.allDay && it.end > at && it.start < end }.sortedBy { it.start }
    if (busy.isEmpty()) return Evening.Free(at, end, time <= from)
    var best = 0L to 0L
    for (event in busy) { if (event.start - at > best.second - best.first) best = at to event.start; at = maxOf(at, event.end) }
    if (end - at > best.second - best.first) best = at to end
    return if (best.second - best.first < 10 * 60_000) Evening.Full else Evening.Free(best.first, best.second, false)
}

/** What fits. Only what has a known length can fit into a time. */
fun picks(shelf: Shelf, stops: Map<String, Stop>, days: Days?, room: Room, time: Long, zone: ZoneId, clock: Clock): Picks {
    val today = Instant.ofEpochMilli(time).atZone(zone).toLocalDate()
    val unread = shelf.items.filter { !it.done }.sortedByDescending { it.added.orEmpty() }
    val tonight = if (room == Room.Tonight) evening(days, today, time, zone) else Evening.Unknown
    val most = when (room) {
        Room.Tonight -> when (tonight) { is Evening.Free -> minOf(tonight.minutes, 60); Evening.Full -> 10; Evening.Unknown -> 30 }
        Room.Ten -> 10
        else -> Int.MAX_VALUE
    }
    val all = unread.map { item -> val share = stops[item.id]?.share ?: 0f; Triple(item, item.minutes?.let { minutesLeft(it, share) }, share) }
    val fits = all.filter { (_, left) -> room == Room.All || left != null && left <= most && (room != Room.Deep || left >= DEEP) }
    if (fits.isEmpty()) return Picks(none = when {
        all.none { it.second != null } -> "Your Mac doesn't know yet how long these are."
        room == Room.Deep -> "Nothing on your list takes longer than $DEEP minutes."
        else -> "Nothing on your list fits in ${minutes(most)}."
    })
    val shortest = all.mapNotNull { it.second }.sorted().let { if (it.size > 1 && it[0] < it[1]) it[0] else null }
    fun saved(item: Saved): String? {
        val on = item.added ?: return null
        val date = runCatching { LocalDate.parse(on) }.getOrNull()
        val month = (date ?: runCatching { LocalDate.parse("$on-01") }.getOrNull() ?: return null)
        val year = if (month.year == today.year) "" else " ${month.year}"
        val name = month.month.getDisplayName(TextStyle.FULL, Locale.getDefault())
        return if (date == null) "Saved in $name$year." else if (date == today) "Saved today." else if (date == today.minusDays(1)) "Saved yesterday." else "Saved on ${date.dayOfMonth} $name$year."
    }
    fun reason(item: Saved, left: Int?, share: Float, first: Boolean): String {
        if (first && begun(share)) return "Carry on where you stopped."
        if (first) when (room) {
            Room.Tonight -> when (tonight) {
                is Evening.Free -> return if (tonight.whole) "Your evening is free." else listOfNotNull("You're free", if (tonight.start > time) "from ${clock.time(at(tonight.start, zone))}" else if (isLast(tonight.end, zone)) "now" else null, if (isLast(tonight.end, zone)) null else (if (tonight.start > time) "to " else "until ") + clock.time(at(tonight.end, zone))).joinToString(" ") + "."
                Evening.Full -> return "Your evening is full, and this is short."
                Evening.Unknown -> Unit
            }
            Room.Ten -> if (left != null && left == shortest) return "The shortest thing on your list."
            Room.Deep -> (0L..2L).firstOrNull { (evening(days, today.plusDays(it), time, zone) as? Evening.Free)?.whole == true }?.let { n ->
                return "You have an open evening ${when (n) { 0L -> "today"; 1L -> "tomorrow"; else -> "on ${today.plusDays(n).dayOfWeek.getDisplayName(TextStyle.FULL, Locale.getDefault())}" }}."
            }
            Room.All -> return "The newest on your list."
        }
        return if (item.note != null) "You have a note about it." else saved(item) ?: item.site?.let { "From $it." } ?: ""
    }
    fun pick(one: Triple<Saved, Int?, Float>, first: Boolean) = Pick(one.first, one.second, one.third, reason(one.first, one.second, one.third, first))
    val begun = fits.filter { begun(it.third) }.maxByOrNull { stops.getValue(it.first.id).at }
    // What can be read here comes before what only opens as a page.
    val fresh = fits.filter { it != begun }.let { if (room == Room.All) it else it.sortedByDescending { one -> one.first.state == "ready" } }
    val lead = fresh.firstOrNull { it.first.state == "ready" } ?: begun ?: fresh.first()
    return Picks(pick(lead, true), begun?.takeIf { it != lead }?.let { pick(it, false) }, fresh.filter { it != lead }.map { pick(it, false) })
}
private const val DEEP = 20
private fun at(time: Long, zone: ZoneId) = Instant.ofEpochMilli(time).atZone(zone).toLocalDateTime()
private fun isLast(time: Long, zone: ZoneId) = at(time, zone).hour == 23

/** The first words of a passage, enough to know it again. */
fun inShort(text: String): String {
    val first = Regex("""^.{20,}?[.!?…](?=\s|$)""").find(text)?.value ?: text
    return if (first.length <= 110) first else first.take(110).substringBeforeLast(' ').trimEnd(',', ';', ':', ' ') + "…"
}
