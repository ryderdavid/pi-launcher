package com.ryderdavid.pilauncher.apps

import java.text.Normalizer

/** Finds things by name while the owner types. Pure and quick: it runs in the same frame as the key. */
object Search {
    /** Best first. [use] is how much each id is used, from 0 to 1. */
    fun <T> find(things: List<T>, typed: String, name: (T) -> String, use: (T) -> Double): List<T> {
        val query = plain(typed)
        if (query.isEmpty()) return things.sortedByDescending(use)
        return things.mapNotNull { thing -> score(plain(name(thing)), query)?.let { thing to it + use(thing) * USE_WEIGHT } }
            .sortedWith(compareByDescending<Pair<T, Double>> { it.second }.thenBy { name(it.first).length })
            .map { it.first }
    }

    /** Null when it doesn't match. Whole points separate kinds of match; use moves things within reach. */
    internal fun score(name: String, query: String): Double? {
        if (name == query) return 10.0
        if (name.startsWith(query)) return 6.0
        val words = name.split(' ', '-', '.', '_', '&').filter { it.isNotEmpty() }
        if (words.any { it.startsWith(query) }) return 5.0
        val joined = name.filter { it.isLetterOrDigit() }
        val typed = query.filter { it.isLetterOrDigit() }
        if (typed.isEmpty()) return null
        if (joined.startsWith(typed)) return 5.0
        if (typed.length >= 2 && words.size >= typed.length && words.map { it[0] }.joinToString("").startsWith(typed)) return 4.5
        if (typed.length >= 2 && joined.contains(typed)) return 3.0
        // One slip is forgiven from three letters, two from seven.
        val slips = if (typed.length >= 7) 2 else if (typed.length >= 3) 1 else 0
        if (slips > 0) {
            // People rarely get the first letter wrong, so a name that shares it wins a tie.
            return (words + joined).filter { it.isNotEmpty() }.mapNotNull { word ->
                val off = prefixDistance(typed, word)
                if (off > slips) null else 2.0 - off * .5 + if (word[0] == typed[0]) .3 else 0.0
            }.maxOrNull()
        }
        return null
    }

    /** Fewest changes that turn [typed] into the start of [word]. Two swapped letters count as one. */
    internal fun prefixDistance(typed: String, word: String): Int {
        val width = minOf(word.length, typed.length + 2)
        var before = IntArray(width + 1)
        var last = IntArray(width + 1) { it }
        for (i in 1..typed.length) {
            val row = IntArray(width + 1)
            row[0] = i
            for (j in 1..width) {
                val same = typed[i - 1] == word[j - 1]
                row[j] = minOf(last[j] + 1, row[j - 1] + 1, last[j - 1] + if (same) 0 else 1)
                if (i > 1 && j > 1 && typed[i - 1] == word[j - 2] && typed[i - 2] == word[j - 1]) row[j] = minOf(row[j], before[j - 2] + 1)
            }
            before = last
            last = row
        }
        return last.min()
    }

    fun plain(text: String): String = Normalizer.normalize(text.trim().lowercase(), Normalizer.Form.NFD).filterNot { Character.getType(it) == Character.NON_SPACING_MARK.toInt() }

    private const val USE_WEIGHT = 2.5
}
