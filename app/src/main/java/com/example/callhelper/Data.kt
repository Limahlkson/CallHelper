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

/** Scripted phrases are written in English and translated on demand. */
data class Scenario(val title: String, val goal: String, val phrases: List<String>, val nextHints: List<String>)

val SCENARIOS = listOf(
    Scenario(
        "Book a table",
        "Book a table at a restaurant",
        listOf(
            "Hello, I would like to book a table, please.",
            "A table for two people, please.",
            "For tonight at 7 pm, if possible.",
            "Do you have anything a bit later?",
            "Could you put it under the name Smith?",
            "I have a food allergy. Can you note that?",
            "Thank you, that is perfect. Goodbye!",
        ),
        listOf("For how many people?", "At what time?", "What name is it under?"),
    ),
    Scenario(
        "Doctor's appointment",
        "Book a doctor's appointment",
        listOf(
            "Hello, I would like to make an appointment with the doctor.",
            "It is not an emergency, but I would like to be seen soon.",
            "Do you have anything this week?",
            "Can I come in the morning?",
            "My date of birth is...",
            "Do I need to bring anything with me?",
            "Could you repeat that more slowly, please?",
            "Thank you, see you then.",
        ),
        listOf("Are you registered with us?", "What is it about?", "What is your date of birth?"),
    ),
    Scenario(
        "Make an enquiry",
        "Ask for information",
        listOf(
            "Hello, I have a question, please.",
            "What are your opening hours?",
            "How much does it cost?",
            "Do I need to book in advance?",
            "Could you spell that, please?",
            "Could you send me the details by email?",
            "Thank you for your help.",
        ),
        listOf("How can I help you?", "Can I take your name?", "Please hold the line."),
    ),
    Scenario("Custom", "Custom request (the user types what they want)", emptyList(), emptyList()),
)

data class Bubble(val mine: Boolean, val original: String, val translated: String)
