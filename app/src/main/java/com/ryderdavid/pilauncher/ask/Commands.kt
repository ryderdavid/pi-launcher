package com.ryderdavid.pilauncher.ask

import com.ryderdavid.pilauncher.apps.Search

/** Something the phone can do by itself, without Pi. */
sealed interface Command {
    val title: String
    data class Timer(val seconds: Int, val about: String?) : Command { override val title get() = "Start a timer for ${length(seconds)}" }
    data class Alarm(val hour: Int, val minute: Int) : Command { override val title get() = "Set an alarm" }

    /** A web page, shown here with room to ask about it. */
    data class Page(val url: String) : Command { override val title get() = "Open ${url.removePrefix("https://").removePrefix("http://").removePrefix("www.").trimEnd('/').let { if (it.length > 40) it.take(39) + "…" else it }}" }
    data object Day : Command { override val title get() = "Open your day" }

    data object Talk : Command { override val title get() = "Talk with Pi, hands-free" }
    data object Scope : Command { override val title get() = "Red screen for the telescope" }

    companion object {
        private val TALK = Regex("""^(?:let'?s )?talk(?: (?:to|with) (?:me|pi|you))?$|^hands[ -]?free$""")
        private val SCOPE = Regex("""^(?:(?:at |to )?(?:the |my )?telescope(?: (?:mode|screen))?|(?:red|night)[ -](?:screen|vision)(?: mode)?|stargazing)$""")
        private val DAY = Regex("""^(?:(?:show|open) )?(?:me )?(?:(?:my |the )?(?:morning )?(?:brief|briefing)|my (?:day|morning))$""")
        private const val UNIT = "(hours?|hrs?|h|minutes?|mins?|m|seconds?|secs?|s)"
        private val TIMER = Regex("""^(?:please )?(?:set |start )?(?:a |an )?(?:timer (?:for |of )?(.+)|(.+?)[ -]timer)$""")
        private val PART = Regex("""(\d{1,4}|an?|half an?|one|two|three|four|five|ten|fifteen|twenty|thirty|forty five|forty|fifty)[ -]?$UNIT""")
        private val ALARM = Regex("""^(?:please )?(?:(?:set |make )?(?:an |a )?alarm (?:for |at )?|wake me (?:up )?at )(\d{1,2})(?:[:.](\d\d))? ?(am|pm|a\.m\.|p\.m\.)?$""")
        private val WORDS = mapOf("a" to 1.0, "an" to 1.0, "half a" to .5, "half an" to .5, "one" to 1.0, "two" to 2.0, "three" to 3.0, "four" to 4.0, "five" to 5.0, "ten" to 10.0, "fifteen" to 15.0, "twenty" to 20.0, "thirty" to 30.0, "forty" to 40.0, "forty five" to 45.0, "fifty" to 50.0)

        /** Only what is certainly meant this way. Anything unclear is Pi's to work out. */
        fun of(typed: String): Command? {
            addressIn(typed)?.let { return Page(it) }
            val said = Search.plain(typed).trimEnd('.', '!').replace(Regex("\\s+"), " ")
            if (DAY.matches(said)) return Day
            if (TALK.matches(said)) return Talk
            if (SCOPE.matches(said)) return Scope
            TIMER.matchEntire(said)?.let { found -> return timer((found.groupValues[1] + found.groupValues[2]).trim()) }
            ALARM.matchEntire(said)?.let { found ->
                val (h, m, half) = found.destructured
                var hour = h.toInt(); val minute = m.ifEmpty { "0" }.toInt()
                if (half.isNotEmpty()) { if (hour !in 1..12) return null; hour = hour % 12 + if (half[0] == 'p') 12 else 0 }
                return if (hour in 0..23 && minute in 0..59) Alarm(hour, minute) else null
            }
            return null
        }
        private fun timer(said: String): Command? {
            // "10 minutes for the pasta" names the timer.
            val (length, about) = Regex("^(.*?)(?: (?:for|called|named) (.+))?$").matchEntire(said)!!.destructured
            var left = length; var seconds = 0.0
            for (part in PART.findAll(length)) {
                val number = part.groupValues[1].let { it.toDoubleOrNull() ?: WORDS[it] ?: return null }
                seconds += number * when (part.groupValues[2][0]) { 'h' -> 3600; 'm' -> 60; else -> 1 }
                left = left.replaceFirst(part.value, "")
            }
            // Words that are left over mean something this doesn't understand.
            if (left.replace("and", "").replace(",", "").isNotBlank()) return null
            return if (seconds in 1.0..86_400.0) Timer(seconds.toInt(), about.ifEmpty { null }) else null
        }
        private fun length(seconds: Int): String {
            val parts = listOf(seconds / 3600 to "hour", seconds / 60 % 60 to "minute", seconds % 60 to "second").filter { it.first > 0 }
            return parts.joinToString(" and ") { (n, unit) -> "$n $unit" + if (n == 1) "" else "s" }
        }
    }
}

/** What Enter does with these words. It is shown before it is pressed. */
sealed interface Likely<out T> {
    data object Nothing : Likely<kotlin.Nothing>
    data object Ask : Likely<kotlin.Nothing>
    data class Do(val command: Command) : Likely<kotlin.Nothing>
    data class Open<T>(val thing: T) : Likely<T>
}
private val OPEN = Regex("^(?:open|launch|start|go to) (?:the )?(.+?)(?: app)?$")

/** [found] is best first. Asking wins unless the words are clearly a name or a command for the phone. */
fun <T> likely(typed: String, found: List<T>, name: (T) -> String): Likely<T> {
    val said = Search.plain(typed)
    if (said.isEmpty()) return Likely.Nothing
    Command.of(typed)?.let { return Likely.Do(it) }
    val best = found.firstOrNull() ?: return Likely.Ask
    val wanted = OPEN.matchEntire(said)?.groupValues?.get(1) ?: said
    val score = Search.score(Search.plain(name(best)), wanted) ?: return Likely.Ask
    val sure = if (wanted != said) 1.0 else if (' ' in said) 4.4 else if (said.length >= 3) 1.0 else 4.4
    return if (score >= sure) Likely.Open(best) else Likely.Ask
}
/** The words to look for among names: "open maps" looks for maps. */
fun wanted(typed: String) = OPEN.matchEntire(Search.plain(typed))?.groupValues?.get(1) ?: typed
