package com.example.callhelper

import org.junit.Assert.*
import org.junit.Test

class PhoneticTest {
    private fun de(s: String) = Phonetic.of(s, "de")
    @Test fun german() {
        assertEquals("HAH-loh, ikh MERKH-tuh EYE-nen tish BOO-khen.", de("Hallo, ich möchte einen Tisch buchen."))
        assertEquals("EYE-nen tish fewr feer per-ZOH-nen, BIT-uh.", de("Einen Tisch für vier Personen, bitte."))
        assertEquals("KERN-ten zee dahss BIT-uh LAHNG-zah-mer vee-der-HOH-len?", de("Könnten Sie das bitte langsamer wiederholen?"))
        assertEquals("fer-VEN-duh", de("verwende"))
    }
    @Test fun germanNumbers() {
        assertEquals("oom ZEE-ben oor", de("um 7 Uhr"))
        assertEquals("oom noyn-tsayn oor DRY-sikh", de("um 19:30 Uhr"))
        assertEquals("oom TSVAHN-tsikh oor", de("um 20:00 Uhr"))
        assertEquals("fewnf-oont-TSVAHN-tsikh", de("25"))
        assertEquals("nool drei nool".replace("drei", "dry"), de("030"))
    }
    @Test fun others() {
        assertEquals("OO-nah MEH-sah PAH-rah KWAH-troh pehr-SOH-nahs, pohr fah-BOHR.", Phonetic.of("Una mesa para cuatro personas, por favor.", "es"))
        assertEquals("mair-SEE boh-KOO", Phonetic.of("Merci beaucoup", "fr"))
        assertNull(Phonetic.of("おはよう", "ja"))
    }
    @Test fun languageListHasTheMainOnes() {
        assertEquals(59, LANGUAGES.size)
        assertEquals("German", GERMAN.name)
        assertEquals(emptySet<String>(), SPEECH_MODELS.keys - LANGUAGES.map { it.ml }.toSet())
    }
}
