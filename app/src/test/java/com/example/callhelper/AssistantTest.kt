package com.example.callhelper

import org.junit.Assert.*
import org.junit.Test

class AssistantTest {
    private val d = Details("Dave", "4", "tomorrow", "7:30 pm", "0171 1234567")
    private fun reply(s: String, d: Details = this.d) = Assistant.builtInReply(s, d)?.text

    @Test fun saysItIsAMachineFirst() {
        assertEquals("Hallo, hier spricht ein automatischer Assistent. Ich rufe im Auftrag von Dave an.", Assistant.introductionIn(GERMAN, d))
        assertEquals("Hello, this is an automated assistant. I am calling on behalf of a customer.", Assistant.introductionIn(ENGLISH, Details()))
        assertEquals("I would like to book a table for 4 people, tomorrow at 7:30 pm.", Assistant.request(d, SCENARIOS[0], ""))
    }
    @Test fun answersFromDetails() {
        assertEquals("For 4 people, please.", reply("For how many people?"))
        assertEquals("At 7:30 pm, please.", reply("What time would you like?"))
        assertEquals("My name is Dave.", reply("What name is it under?"))
        assertEquals("My phone number is 0171 1234567", reply("And your phone number?"))
        assertEquals("Yes, of course. I will wait.", reply("One moment please"))
    }
    @Test fun neverInventsOrAgrees() {
        assertNull(reply("What is your date of birth?")); assertNull(reply("And your phone number?", Details("Dave")))
        assertNull(reply("Would that suit you?")); assertNull(reply("Unfortunately we are fully booked."))
        assertNull(reply("We need a deposit of 50 euros."))
    }
    @Test fun whoDecides() {
        fun t(m: String, a: Double, s: String, b: Double, v: DoubleArray? = null) = Turn(Side(m, a), Side(s, b), v, if (v == null) 0 else 200)
        val me = doubleArrayOf(1.0, 0.0); val other = doubleArrayOf(0.0, 1.0); val who = Who(me)
        assertTrue(who.score(t("i would like to book a table", 1.0, "ein gut", 0.7), 0.0) > 0)
        assertTrue(who.score(t("the to run", 0.5, "restaurant adler", 0.9), 0.0) < 0)
        assertTrue("tie, my voice", who.score(t("yeah", 1.0, "ja", 1.0, me), 0.0) > 0)
        assertTrue("tie, not my voice", who.score(t("yeah", 1.0, "ja", 1.0, other), 0.0) < 0)
        assertTrue("tie, first words of the call", Who().score(t("hello", 1.0, "hallo", 1.0), Who.clue(t("hello", 1.0, "hallo", 1.0), "hello", true, null, emptyList())) < 0)
    }
}
