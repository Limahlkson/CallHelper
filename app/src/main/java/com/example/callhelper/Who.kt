package com.example.callhelper

import kotlin.math.sqrt

/** What one language's recogniser made of a turn. [conf] is 0..1: how well the sounds fit that language. */
data class Side(val text: String, val conf: Double) {
    val words get() = text.split(' ').count { it.isNotBlank() }
}

/** One stretch of speech, understood in both languages, plus a fingerprint of the voice when there was enough of it. */
class Turn(val mine: Side, val theirs: Side, val voice: DoubleArray?, val frames: Int)

/**
 * Decides who is speaking. Three kinds of evidence are added up; above zero is the user:
 *  - which language the sounds fit (by far the strongest),
 *  - whether the voice matches the user's trained voice,
 *  - clues, such as the greeting right after dialling or "how can I help you?".
 */
class Who(var me: DoubleArray? = null) {
    private var them: DoubleArray? = null
    private var themCount = 0

    fun newCall() { them = null; themCount = 0 }

    fun language(t: Turn): Double = when {
        t.mine.text.isBlank() && t.theirs.text.isBlank() -> 0.0
        t.mine.text.isBlank() -> -0.4
        t.theirs.text.isBlank() -> 0.4
        else -> (t.mine.conf - t.theirs.conf).coerceIn(-0.5, 0.5)
    }

    fun voice(t: Turn): Double {
        val m = me ?: return 0.0
        val v = t.voice ?: return 0.0
        if (t.frames < 60) return 0.0 // under about half a second there is not enough to go on
        val like = cosine(v, m)
        val other = them?.takeIf { themCount >= 2 }?.let { cosine(v, it) } ?: 0.62
        return ((like - other) * 0.8).coerceIn(-0.2, 0.2)
    }

    /** [clue] below zero speaks for the other person, above zero for the user. */
    fun score(t: Turn, clue: Double) = language(t) + voice(t) + clue - 0.03 // a near tie counts as them: safer than speaking out of turn

    /** Learns the other person's voice during the call from turns that were clearly theirs. */
    fun learnThem(t: Turn, score: Double) {
        val v = t.voice ?: return
        if (score > -0.15 || t.frames < 90) return
        them = sum(them, unit(v)); themCount++
    }

    companion object {
        fun cosine(a: DoubleArray, b: DoubleArray): Double {
            var d = 0.0; var x = 0.0; var y = 0.0
            for (i in a.indices) { d += a[i] * b[i]; x += a[i] * a[i]; y += b[i] * b[i] }
            return if (x == 0.0 || y == 0.0) 0.0 else d / sqrt(x * y)
        }
        fun unit(v: DoubleArray): DoubleArray { val n = sqrt(v.sumOf { it * it }); return if (n == 0.0) v else DoubleArray(v.size) { v[it] / n } }
        fun sum(a: DoubleArray?, b: DoubleArray) = if (a == null) b.copyOf() else DoubleArray(b.size) { a[it] + b[it] }

        private val THEM = Regex("how (can|may) (i|we) help|what can (i|we) do|good (morning|evening|day|afternoon)|restaurant|surgery|practice|on the (phone|line)|(what|which|whose) name|how many (people|persons)|what time|one moment|hold (on|the line)|unfortunately|phone number|date of birth|goodbye|see you then")
        /** [theirsInEnglish]: the turn read as their language, in English. [phrases]: ready-made lines of the user. */
        fun clue(t: Turn, theirsInEnglish: String, first: Boolean, lastWasMe: Boolean?, phrases: List<String>): Double {
            var c = 0.0
            if (first) c -= 0.3 // whoever is called speaks first
            if (THEM.containsMatchIn(theirsInEnglish.lowercase())) c -= 0.12
            if (phrases.any { isOwnVoice(t.mine.text, it) }) c += 0.15
            if (lastWasMe != null) c += if (lastWasMe) -0.04 else 0.04 // people take turns
            return c
        }

        private val NOISE = setOf("", "the", "huh", "uh", "um", "hmm", "hm", "ah", "oh", "a", "äh", "ähm", "der", "die", "das", "und", "nun", "einen", "de", "la", "el", "e")
        fun isNoise(t: Turn) = t.mine.text in NOISE && t.theirs.text in NOISE
    }
}
