package com.example.callhelper

/** Pulling phone numbers out of what Google Maps (or any other app) shares, copies or links to. */
object PhoneNumbers {
    private val candidate = Regex("""(?:\+|\(?\d)[\d ()/.\-–\u00A0]{4,}\d""")

    /** Digits and a leading + only. Drops * and #, so a link can never smuggle in a network control code. */
    fun clean(raw: String): String {
        val s = raw.trim()
        val plus = s.startsWith("+")
        val digits = (if (plus) s.replace("(0)", "") else s).filter { it in '0'..'9' }
        return if (plus && digits.isNotEmpty()) "+$digits" else digits
    }

    fun find(text: String): String? {
        val noLinks = text.replace(Regex("""\S+://\S+"""), " ")
        return noLinks.lines().flatMap { line -> candidate.findAll(line).map { clean(it.value) }.toList() }
            .firstOrNull { n ->
                val digits = n.count { it.isDigit() }
                // Short digit runs without 0 or + in front are house numbers and postcodes.
                digits in 6..15 && (n.startsWith("+") || n.startsWith("0") || digits >= 9)
            }
    }

    /** Last digits, which stay the same with or without a country code (0171… and +49171…). */
    fun tail(n: String) = n.filter { it.isDigit() }.trimStart('0').takeLast(9)
    fun same(a: String, b: String) = tail(a).length >= 6 && (tail(a) == tail(b) || (tail(a).length < 9 && b.endsWith(tail(a))) || (tail(b).length < 9 && a.endsWith(tail(b))))

    /** The first line that is not a link or a number: the business name in a Google Maps share. */
    fun nameIn(text: String): String? = text.lines().map { it.replace(Regex("""\S+://\S+"""), "").trim() }
        .firstOrNull { l -> l.any { it.isLetter() } }?.take(60)
}
