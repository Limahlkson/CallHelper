package com.example.callhelper


/** A phrase with [fill] = true has a gap: tapping it opens it in the text box instead of saying it. */
data class Phrase(val text: String, val fill: Boolean = false)

/** [mapsSearch] is what Google Maps looks for when the user types nothing. */
data class Scenario(val title: String, val goal: String, val mapsSearch: String, val phrases: List<Phrase>)

private fun say(t: String) = Phrase(t)
private fun fill(t: String) = Phrase(t, fill = true)

val INTRO = say("Hello, I am using a translation app for this call. Is that okay?")

/** Phrases are written in English and translated on the phone into the user's language. */
val SCENARIOS = listOf(
    Scenario(
        "Book a table", "Book a table at a restaurant", "Restaurant",
        listOf(
            INTRO,
            say("Hello, I would like to book a table."),
            fill("A table for … people, please."),
            fill("For today at … o'clock, please."),
            fill("My name is …"),
            say("Do you have anything a bit later?"),
            fill("I have a food allergy: …"),
            say("Thank you, that is perfect. Goodbye!"),
        ),
    ),
    Scenario(
        "Doctor", "Book a doctor's appointment", "Doctor",
        listOf(
            INTRO,
            say("Hello, I would like to make an appointment with the doctor."),
            fill("My problem is: …"),
            say("It is not an emergency, but I would like to be seen soon."),
            say("Do you have anything this week?"),
            fill("My name is …"),
            fill("My date of birth is …"),
            say("Do I need to bring anything with me?"),
            say("Thank you, see you then."),
        ),
    ),
    Scenario(
        "Enquiry", "Ask for information", "Shop",
        listOf(
            INTRO,
            say("Hello, I have a question, please."),
            say("What are your opening hours?"),
            say("How much does it cost?"),
            say("Do I need to book in advance?"),
            say("Could you send me the details by email?"),
            say("Thank you for your help. Goodbye!"),
        ),
    ),
    Scenario(
        "Custom", "Custom request", "Business name",
        listOf(
            INTRO,
            say("Hello, I am calling with a request."),
            say("Yes, please."),
            say("No, thank you."),
            say("Thank you for your help. Goodbye!"),
        ),
    ),
)

/** Offline hints: if what THEY said (in English) matches, these are sensible answers from ME. */
private val REPLIES: List<Pair<Regex, List<Phrase>>> = listOf(
    Regex("birth|born") to listOf(fill("My date of birth is …")),
    Regex("how many|people|persons|guests") to listOf(fill("For … people, please."), say("Just for two people, please.")),
    Regex("what time|when|which day|what day|date would") to listOf(fill("At … o'clock, please."), say("As early as possible, please."), say("What times do you have free?")),
    Regex("spell") to listOf(fill("It is spelled: …")),
    Regex("name") to listOf(fill("My name is …")),
    Regex("phone|telephone|number|reach you") to listOf(fill("My phone number is …")),
    Regex("insurance|insured") to listOf(fill("My insurance is with …"), say("I will pay for it myself.")),
    Regex("patient|been here before|been with us|registered") to listOf(say("Yes, I have been to you before."), say("No, this is my first time.")),
    Regex("problem|symptom|what is it about|what's it about|complaint|reason") to listOf(fill("It is about …"), say("I have been in pain for a few days.")),
    Regex("full|booked|nothing available|no appointment|unfortunately|not possible|closed") to listOf(say("Do you have anything on another day?"), say("Is there a waiting list?"), say("Okay, thank you anyway. Goodbye!")),
    Regex("moment|hold on|hold the line|wait|one second") to listOf(say("Yes, of course. I will wait.")),
    Regex("how can i help|what can i do|can i help") to emptyList(), // falls through to the opening phrases
    Regex("does that|is that ok|would that|suit you|work for you|all right|alright|okay\\?") to listOf(say("Yes, that works for me."), say("No, that does not suit me. Do you have anything else?")),
    Regex("goodbye|bye|see you") to listOf(say("Thank you, goodbye!")),
)

val REPEAT = say("Could you repeat that more slowly, please?")

/** Answers that fit what they just said, best first. */
fun directReplies(heardEnglish: String): List<Phrase> {
    val h = heardEnglish.lowercase()
    return REPLIES.filter { it.first.containsMatchIn(h) }.flatMap { it.second }.distinct()
}

/** Up to 3 replies in English, given what they said (English) and what I have already said (English). */
fun offlineHints(heardEnglish: String?, scenario: Scenario, used: Set<String>): List<Phrase> {
    val out = LinkedHashSet<Phrase>()
    if (heardEnglish != null) {
        out.addAll(directReplies(heardEnglish))
    }
    val understood = out.isNotEmpty()
    val next = scenario.phrases.filter { it.text !in used }
    if (understood) return (out.take(2) + REPEAT).take(3)
    return (next.take(2) + REPEAT).take(3)
}

/** [ai]: said by the AI on the user's behalf. [byClaude]: translated by Claude instead of on the phone. */
data class Bubble(val mine: Boolean, val original: String, val translated: String, val theirLang: String, val ai: Boolean = false, val byClaude: Boolean = false)

private val GERMAN_HOURS = "ein|eins|zwei|drei|vier|fünf|sechs|sieben|acht|neun|zehn|elf|zwölf"
private val GERMAN_TIME = Regex("\\b(halb|drei ?viertel|viertel (?:vor|nach)) ($GERMAN_HOURS)\\b(?: uhr\\b)?", RegexOption.IGNORE_CASE)

/** "halb acht" is 7:30, which the phone's translator gets wrong. Writes such times as digits before translating. */
fun germanTimesAsDigits(text: String): String = GERMAN_TIME.replace(text) { m ->
    val hour = GERMAN_HOURS.split("|").indexOf(m.groupValues[2].lowercase()).coerceAtLeast(1)
    val before = if (hour == 1) 12 else hour - 1
    val kind = m.groupValues[1].lowercase()
    when {
        kind == "halb" -> "$before:30 Uhr"
        kind.endsWith("nach") -> "$hour:15 Uhr"
        else -> "$before:45 Uhr" // viertel vor, drei viertel
    }
}

private val GERMAN_MORNING = Regex("morgens|früh|vormittag|nachts|am morgen", RegexOption.IGNORE_CASE)
private val INVENTED_AM = Regex("(\\d{1,2}(?::\\d{2})?) ?(?:a\\.m\\.|am\\b)", RegexOption.IGNORE_CASE)

/** Germans say "halb acht" for morning and evening alike, but the translator adds "am". Takes it out unless they said so. */
fun withoutInventedAm(german: String, english: String): String =
    if (GERMAN_MORNING.containsMatchIn(german)) english else INVENTED_AM.replace(english) { it.groupValues[1] }
