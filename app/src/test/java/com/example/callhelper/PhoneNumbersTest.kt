package com.example.callhelper

import org.junit.Assert.*
import org.junit.Test

class PhoneNumbersTest {
    @Test fun findsNumbersInSharedText() {
        assertEquals("+493012345678", PhoneNumbers.find("Restaurant Adler\nHauptstr. 12, 10115 Berlin\n+49 30 12345678\nhttps://maps.app.goo.gl/a1234567890"))
        assertEquals("03012345678", PhoneNumbers.find("(030) 1234-5678"))
        assertEquals("+493012345678", PhoneNumbers.find("+49 (0)30 1234 5678"))
        assertEquals("08912345", PhoneNumbers.find("089/12345"))
        assertEquals("912345678", PhoneNumbers.find("912 345 678"))
    }
    @Test fun ignoresAddressesAndLinks() {
        assertNull(PhoneNumbers.find("Restaurant Adler\nhttps://maps.app.goo.gl/0123456789012"))
        assertNull(PhoneNumbers.find("Hauptstr. 12 10115 Berlin"))
        assertNull(PhoneNumbers.find("Adler 4.5 (1200)"))
    }
    @Test fun stripsNetworkControlCodes() = assertEquals("21012345", PhoneNumbers.clean("*21*012345#"))
    @Test fun sameNumberWithAndWithoutCountryCode() {
        assertTrue(PhoneNumbers.same("491711234567", "01711234567")); assertTrue(PhoneNumbers.same("+491711234567", "0171 1234567"))
        assertFalse(PhoneNumbers.same("491711234567", "01711234568")); assertFalse(PhoneNumbers.same("110", "0110"))
    }
    @Test fun nameSkipsLinks() = assertEquals("Restaurant Adler", PhoneNumbers.nameIn("https://maps.app.goo.gl/abc\nRestaurant Adler"))
}
