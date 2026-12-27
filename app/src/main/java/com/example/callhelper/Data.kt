package com.example.callhelper

import com.google.mlkit.nl.translate.TranslateLanguage
import java.util.Locale

data class Lang(val name: String, val ml: String, val tag: String) {
    val locale: Locale get() = Locale.forLanguageTag(tag)
}

val LANGUAGES = listOf(
    Lang("English", TranslateLanguage.ENGLISH, "en-GB"),
    Lang("German", TranslateLanguage.GERMAN, "de-DE"),
    Lang("Spanish", TranslateLanguage.SPANISH, "es-ES"),
    Lang("French", TranslateLanguage.FRENCH, "fr-FR"),
    Lang("Italian", TranslateLanguage.ITALIAN, "it-IT"),
    Lang("Portuguese", TranslateLanguage.PORTUGUESE, "pt-PT"),
    Lang("Polish", TranslateLanguage.POLISH, "pl-PL"),
    Lang("Turkish", TranslateLanguage.TURKISH, "tr-TR"),
)
val ENGLISH = LANGUAGES[0]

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

/** Up to 3 replies in English, given what they said (English) and what I have already said (English). */
fun offlineHints(heardEnglish: String?, scenario: Scenario, used: Set<String>): List<Phrase> {
    val out = LinkedHashSet<Phrase>()
    if (heardEnglish != null) {
        val h = heardEnglish.lowercase()
        REPLIES.filter { it.first.containsMatchIn(h) }.forEach { out.addAll(it.second) }
    }
    val understood = out.isNotEmpty()
    val next = scenario.phrases.filter { it.text !in used }
    if (understood) return (out.take(2) + REPEAT).take(3)
    return (next.take(2) + REPEAT).take(3)
}

data class Bubble(val mine: Boolean, val original: String, val translated: String, val theirLang: String)
