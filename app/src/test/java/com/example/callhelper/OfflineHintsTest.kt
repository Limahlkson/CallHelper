package com.example.callhelper

import org.junit.Assert.*
import org.junit.Test

class OfflineHintsTest {
    private val table = SCENARIOS[0]
    private fun hints(heard: String?, used: Set<String> = emptySet()) = offlineHints(heard, table, used).map { it.text }

    @Test fun answersHowManyPeople() = assertEquals("For … people, please.", hints("For how many people?")[0])
    @Test fun answersDateOfBirth() = assertEquals("My date of birth is …", hints("When were you born?")[0])
    @Test fun answersName() = assertEquals("My name is …", hints("What name is it under?")[0])
    @Test fun answersFullyBooked() = assertTrue(hints("Unfortunately we are full tonight.").contains("Do you have anything on another day?"))
    @Test fun unknownFallsBackToNextUnusedPhrase() =
        assertEquals(table.phrases[1].text, hints("Restaurant Adler, good evening.", setOf(table.phrases[0].text))[0])
    @Test fun ownVoiceIsIgnoredButTheirReplyIsNot() {
        val said = "Hallo, ich möchte einen Tisch buchen."
        assertTrue(isOwnVoice("hallo ich möchte einen tisch buchen", said))
        assertTrue(isOwnVoice("ich möchte einen fisch buchen", said))
        assertFalse(isOwnVoice("für wie viele personen", said))
        assertFalse(isOwnVoice("hallo", said))
        assertFalse(isOwnVoice("guten tag", null))
    }
    @Test fun alwaysOffersRepeatAndAtMostThree() {
        for (h in listOf(null, "For how many people?", "blah", "What is your name and phone number?")) {
            assertTrue(hints(h).size in 2..3); assertEquals(REPEAT.text, hints(h).last())
        }
    }
}
