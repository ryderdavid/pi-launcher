package com.ryderdavid.pilauncher.voice

import com.ryderdavid.pilauncher.pi.Item

/** What a short answer means. Anything that isn't plainly one of these is [Unclear]. */
enum class Meant { Yes, No, Again, Next, Stop, Unclear }

private val YES = phrases("yes|yeah|yep|yup|yes to all|sure|sure thing|go ahead|go for it|do it|do that|do this|do them|do all of them|do them all|please do|sounds good|of course|absolutely|definitely|certainly|thats right|thats fine|correct|approve|approve it|approved")
private val NO = phrases("no|nope|nah|no thanks|no thank you|dont|do not|leave it|leave that|not now|not that one|never|cancel|cancel that|cancel it|skip it|skip that")
private val AGAIN = phrases("again|repeat|repeat that|say again|say it again|say that again|read it again|one more time|come again|what|what was that|pardon")
private val NEXT = phrases("next|next one|the next one|skip|go on|carry on|continue|keep going|later")
private val STOP = phrases("stop|stop it|stop talking|stop listening|quiet|be quiet|enough|thats enough|thats all|thats it|thats everything|nothing else|goodbye|good bye|bye|im done|we are done|were done|never mind|nevermind|shush|hush")
/** Said around an answer without changing it. "Okay" alone is a way to say "I heard you", so it is no answer. */
private val AROUND = phrases("please|pi|hey pi|desk|scout|keeper|um|uh|er|erm|hmm|well|oh|okay|ok|alright|all right|just|then|now|thanks|thank you|with that|with it")

private fun phrases(all: String) = all.split('|').map { it.split(' ') }.sortedByDescending { it.size }
fun plainWords(text: String): List<String> = text.lowercase().replace(Regex("['’]"), "").replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim().split(' ').filter { it.isNotEmpty() }

/** [verbs] are the words on the buttons, so "send it" is a yes to sending. */
fun meant(text: String, verbs: List<String> = emptyList()): Meant {
    val words = plainWords(text)
    val mine = verbs.flatMap { verb -> plainWords(verb).firstOrNull()?.let { v -> listOf(listOf(v, "it"), listOf(v, "that"), listOf(v, "them"), plainWords(verb)) }.orEmpty() }
    val found = mutableSetOf<Meant>()
    var at = 0
    var left = 0
    while (at < words.size) {
        val rest = words.subList(at, words.size)
        fun fits(all: List<List<String>>) = all.filter { it.isNotEmpty() && rest.size >= it.size && rest.subList(0, it.size) == it }.maxOfOrNull { it.size } ?: 0
        val best = listOf(Meant.Yes to maxOf(fits(YES), fits(mine)), Meant.No to fits(NO), Meant.Again to fits(AGAIN), Meant.Next to fits(NEXT), Meant.Stop to fits(STOP), null to fits(AROUND)).maxBy { it.second }
        if (best.second == 0) {
            // "No, make it Tuesday" is a no, and the rest is for Pi.
            if (found == setOf(Meant.No)) return Meant.No
            left++; at++
        } else { best.first?.let(found::add); at += best.second }
    }
    return if (left == 0 && found.size == 1) found.first() else Meant.Unclear
}

/** What comes after the no, for Pi to go by. */
fun afterNo(text: String): String? = text.trim().replace(Regex("^(no|nope|nah)( thanks| thank you)?\\b[\\s,.!]*", RegexOption.IGNORE_CASE), "").takeIf { it.isNotBlank() && meant(it) == Meant.Unclear }

/**
 * The microphone also hears Pi. This leaves out what Pi is saying at that moment: every two words in a row that are in it too, and a
 * single word between them that was misheard. Words that only sound alike count as Pi's as well: on a real phone "by noon" came back as "no".
 */
fun ownWords(heard: String, saying: String): String {
    val words = heard.trim().split(Regex("\\s+")).filter { plainWords(it).isNotEmpty() }
    val said = saying.trim().split(Regex("\\s+")).map { plainWords(it).joinToString("") }.filter { it.isNotEmpty() }
    if (said.isEmpty() || words.isEmpty()) return words.joinToString(" ")
    val plain = words.map { plainWords(it).joinToString("") }
    if (words.size == 1) return if (said.any { alike(plain[0], it) }) "" else words[0]
    val echo = BooleanArray(words.size)
    for (i in 0 until words.size - 1) if (said.indices.any { k -> k + 1 < said.size && alike(plain[i], said[k]) && alike(plain[i + 1], said[k + 1]) }) { echo[i] = true; echo[i + 1] = true }
    for (i in 1 until words.size - 1) if (echo[i - 1] && echo[i + 1]) echo[i] = true
    return words.filterIndexed { i, _ -> !echo[i] }.joinToString(" ")
}
/** The same word, the beginning of it, or one letter off. */
private fun alike(heard: String, said: String): Boolean {
    if (heard == said || heard.length >= 2 && said.startsWith(heard)) return true
    if (heard.length < 4 || kotlin.math.abs(heard.length - said.length) > 1) return false
    var a = 0; var b = 0; var off = 0
    while (a < heard.length && b < said.length) if (heard[a] == said[b]) { a++; b++ } else { if (++off > 1) return false; if (heard.length >= said.length) a++; if (said.length >= heard.length) b++ }
    return off + (heard.length - a) + (said.length - b) <= 1
}
/** Enough to stop talking for. [again] is true when the same was heard a moment ago too: one odd word that passes is more likely Pi itself, misheard. */
fun cutsIn(own: String, again: Boolean) = plainWords(own).size >= 2 || again && meant(own) != Meant.Unclear

/** Text as it is said: without the marks that are only there to be looked at. */
fun spoken(text: String): String = text
    .replace(Regex("```[\\s\\S]*?(```|$)"), " ")
    .replace(Regex("!?\\[([^\\]]*)]\\([^)]*\\)"), "$1")
    .replace(Regex("https?://(?:www\\.)?([^/\\s)]+)\\S*"), "$1")
    .lines().joinToString("\n") { it.replace(Regex("^\\s*(#{1,6}|[-*•]|>|\\d+[.)])\\s+"), "").replace(Regex("[*_`]{1,3}(\\S(?:.*?\\S)?)[*_`]{1,3}"), "$1") }
    .replace(Regex("[ \\t]+"), " ").trim()

private val END = Regex("(?<=[.!?…:])[\"')\\]”’]*\\s+|\\n+")
/** The sentences in [text]. While [open], the last one may still be growing, so it is left out. */
fun sentencesOf(text: String, open: Boolean = false): Pair<List<String>, /** How far that was. */ Int> {
    val out = mutableListOf<String>()
    var at = 0
    for (end in END.findAll(text)) {
        val piece = text.substring(at, end.range.last + 1)
        // "Dr. Smith" and "at 9 a.m. sharp" go on.
        if (end.value.contains('\n').not() && Regex("(?:\\b(?:Dr|Mr|Mrs|Ms|St|vs|e\\.g|i\\.e|a\\.m|p\\.m|No)|\\b\\p{Lu}|^\\s*\\d+)\\.\\s*$").containsMatchIn(piece)) continue
        spoken(piece).takeIf { it.isNotBlank() }?.let(out::add)
        at = end.range.last + 1
    }
    if (!open) { spoken(text.substring(at)).takeIf { it.isNotBlank() }?.let(out::add); at = text.length }
    return out to at
}

/** The real action, all of it, as the Mac wrote it. What Pi says about it is not in here. */
fun readAloud(item: Item): String = (listOf(item.title) + item.lines + item.warn.map { "Careful: $it" }).map { spoken(it).trim() }.filter { it.isNotEmpty() }.joinToString("\n") { if (it.last() in ".!?:") it else "$it." }
