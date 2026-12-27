package com.example.callhelper

import android.graphics.Bitmap
import android.util.Log
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Before
import org.junit.BeforeClass
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class AppTest {
    companion object {
        @JvmStatic @BeforeClass fun skipFirstRunSetup() {
            InstrumentationRegistry.getInstrumentation().targetContext.getSharedPreferences("settings", 0).edit().putBoolean("setup_done", true).commit()
        }
    }

    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val vm get() = rule.activity.vm

    @Before fun ready() {
        // First run really downloads the language packs.
        rule.waitUntil(180_000) { !vm.preparing && vm.phrases.isNotEmpty() }
    }

    private fun shot(name: String) {
        rule.waitForIdle(); Thread.sleep(700)
        val bmp = InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot() ?: return
        File(rule.activity.getExternalFilesDir(null), "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 90, it) }
    }

    @Test fun bookATableConversation() {
        shot("1_start")
        rule.onNode(hasText("Hello, I would like to book a table.") and hasClickAction()).performScrollTo().performClick()
        rule.waitUntil(30_000) { vm.bubbles.size == 1 && vm.hints.isNotEmpty() }
        val said = vm.bubbles[0]
        Log.i("CallHelperTest", "SAID ${said.original} -> ${said.translated} | ttsReady=${vm.ttsReady} status='${vm.status}'")
        assertTrue("should be German: ${said.translated}", said.translated.contains("Tisch"))

        rule.runOnUiThread { vm.onHeard("Für wie viele Personen?") }
        rule.waitUntil(30_000) { vm.bubbles.size == 2 && vm.hints.any { it.text == "Just for two people, please." } }
        val heard = vm.bubbles[1]
        Log.i("CallHelperTest", "HEARD ${heard.original} -> ${heard.translated} | hints=${vm.hints.map { it.text }}")
        shot("2_conversation")

        // A hint with a gap must go to the text box, not be spoken.
        rule.onAllNodesWithTag("hint")[0].performClick()
        rule.waitForIdle()
        assertEquals(2, vm.bubbles.size)
        assertTrue(vm.draft.contains("…"))
        shot("3_gap_with_keyboard")
        rule.onNodeWithTag("draft").performTextReplacement("For four people, please.")
        rule.onNodeWithText("Say").assertIsDisplayed().performClick()
        rule.waitUntil(30_000) { vm.bubbles.size == 3 }
        Log.i("CallHelperTest", "SAID ${vm.bubbles[2].original} -> ${vm.bubbles[2].translated}")
        assertTrue(vm.bubbles[2].translated.contains("vier", ignoreCase = true))
        rule.waitUntil(10_000) { rule.onAllNodesWithTag("hint").fetchSemanticsNodes().isNotEmpty() } // keyboard closed, hints back
        shot("4_after_reply")
        assertEquals("", vm.draft)
    }

    @Test fun speechOutputEngineConnects() {
        rule.waitUntil(30_000) { vm.ttsReady }
    }

    @Test fun everyScenarioAndSwapLoads() {
        for (i in SCENARIOS.indices) {
            rule.runOnUiThread { vm.pickScenario(i) }
            rule.waitUntil(60_000) { !vm.preparing && vm.phrases.size == SCENARIOS[i].phrases.size }
            assertEquals("", vm.status)
        }
        rule.runOnUiThread { vm.swapLanguages() }
        rule.waitUntil(60_000) { !vm.preparing && vm.phrases.isNotEmpty() }
        assertEquals("German", vm.mine.name)
        Log.i("CallHelperTest", "GERMAN PHRASES ${vm.phrases.map { it.text }}")
        shot("5_german_user")
        rule.runOnUiThread { vm.swapLanguages() } // the choice is remembered, so put it back
    }

    @Test fun apiKeyMenuSavesEncryptedAndCanBeRemoved() {
        val fake = "sk-ant-not-a-real-key"
        rule.onNodeWithTag("menu").performClick()
        rule.onNodeWithText("Add API key").performClick()
        rule.onNodeWithTag("apiKey").performTextInput(fake)
        shot("6_api_key")
        rule.onNodeWithText("Save key").performClick()
        rule.waitUntil(40_000) { vm.keyStatus.startsWith("Saved, but") }
        Log.i("CallHelperTest", "KEY STATUS ${vm.keyStatus}")
        assertEquals(fake, KeyStorage(rule.activity).load())
        assertFalse(vm.keys.rawStored()!!.contains(fake))
        rule.onNodeWithText("Remove key").performClick()
        rule.waitForIdle()
        assertEquals("", KeyStorage(rule.activity).load())
        assertFalse(vm.hasKey)
    }

    @Test fun setupHelperOpensFromMenuAndShowsVivoStep() {
        rule.onNodeWithTag("menu").performClick()
        rule.runOnUiThread { vm.isVivo = true }
        rule.onNodeWithText("Setup helper").performClick()
        rule.onNodeWithText("iQOO and vivo settings").performScrollTo().performClick()
        rule.onNodeWithText("Open Autostart").performScrollTo().assertIsDisplayed()
        shot("7_vivo_step")
        rule.onNodeWithTag("setupFinish").performClick()
        rule.onNodeWithTag("listen").assertIsDisplayed()
    }

    @Test fun pronunciationShownAndCanBeSwitchedOff() {
        rule.runOnUiThread { vm.newCall() }
        rule.waitUntil(60_000) { !vm.preparing }
        rule.runOnUiThread { vm.say("Hello, I would like to book a table.") }
        rule.waitUntil(30_000) { vm.bubbles.size == 1 }
        rule.onNodeWithTag("like", useUnmergedTree = true).assertTextEquals("HAH-loh, ikh MERKH-tuh EYE-nen tish BOO-khen.")
        shot("12_say_it_like")
        rule.onNodeWithTag("menu").performClick()
        rule.onNodeWithText("Say it like: on").performClick()
        shot("13_say_it_like_settings")
        rule.onNodeWithTag("soundsSwitch").performClick()
        rule.onNodeWithText("Close").performClick()
        rule.onNodeWithTag("like", useUnmergedTree = true).assertDoesNotExist()
        rule.runOnUiThread { vm.setSounds(true); vm.newCall() }
    }

    @Test fun downloadUseAndDeleteALanguage() {
        rule.onNodeWithTag("menu").performClick()
        rule.onNodeWithText("Languages").performClick()
        shot("14_languages")
        rule.onNodeWithTag("langSearch").performTextInput("Spanish")
        rule.onNodeWithText("Download").performClick()
        rule.waitUntil(200_000) { "es" in vm.packs && "es" in vm.speechPacks && vm.packProgress.isEmpty() }
        rule.onNodeWithText("Use").performClick()
        rule.waitUntil(60_000) { !vm.preparing && vm.phrases.isNotEmpty() }
        assertEquals("Spanish", vm.theirs.name)
        rule.runOnUiThread { vm.say("A table for four people, please.") }
        rule.waitUntil(30_000) { vm.bubbles.size == 1 }
        Log.i("CallHelperTest", "SPANISH ${vm.bubbles[0].translated} -> ${Phonetic.of(vm.bubbles[0].translated, "es")}")
        shot("15_spanish")
        rule.runOnUiThread { vm.pickTheirs(GERMAN); vm.deleteLanguage(lang("es")) }
        rule.waitUntil(30_000) { "es" !in vm.packs && "es" !in vm.speechPacks }
    }

    @Test fun talkButtonDoesNotCrash() {
        rule.onNodeWithTag("talk").performClick()
        Thread.sleep(1500)
        assertTrue(vm.talking || vm.status.isNotBlank())
        shot("16_talk")
        rule.waitUntil(30_000) { !vm.talking }
    }

    @Test fun previousTalksSavedScrolledAndCalledAgain() {
        rule.runOnUiThread { vm.deleteAllTalks(); vm.newCall() }
        rule.waitUntil(60_000) { !vm.preparing }
        rule.runOnUiThread { vm.say("For four people, please.") }
        rule.waitUntil(30_000) { vm.bubbles.size == 1 }
        rule.runOnUiThread { vm.onHeard("Um wie viel Uhr?") }
        rule.waitUntil(30_000) { vm.bubbles.size == 2 }
        assertEquals("one talk, both lines", listOf(2), HistoryStore(rule.activity).load().map { it.lines.size })
        // Older talks underneath, to prove the list scrolls
        val line = vm.bubbles[0]
        rule.runOnUiThread { for (i in 1..20) vm.talks.add(Talk(1_790_000_000_000 - i * 86_400_000L, "Restaurant $i", "+49301234$i", "Book a table", "English", "German", List(12) { line })) }
        rule.runOnUiThread { vm.newCall() }
        rule.onNodeWithText("Previous talks (21)").performClick()
        shot("10_previous_talks")
        rule.onNodeWithTag("talks").performScrollToNode(hasText("Restaurant 20"))
        rule.onNodeWithText("Restaurant 20").performClick()
        shot("11_one_talk")
        rule.onNodeWithText("Call again").performClick()
        rule.onNodeWithTag("number").assertTextEquals("+4930123420")
        rule.onNodeWithText("Restaurant 20").assertIsDisplayed()
        rule.runOnUiThread { vm.dialOpen = false; vm.deleteAllTalks() }
        assertTrue(HistoryStore(rule.activity).load().isEmpty())
    }

    /** ci/quick.sh puts Anna Adler (with a WhatsApp entry) and Ben Bauer in the phone book. */
    @Test fun contactsFillTheDialler() {
        rule.runOnUiThread { vm.whatsApp = true }
        rule.onNodeWithText("New call").performClick()
        rule.onNodeWithText("Contacts").performClick()
        rule.waitUntil(10_000) { rule.onAllNodesWithText("Ben Bauer").fetchSemanticsNodes().isNotEmpty() }
        shot("17_contacts")
        rule.onNodeWithTag("contactSearch").performTextInput("anna")
        rule.onNodeWithText("Ben Bauer").assertDoesNotExist()
        rule.onNodeWithText("Anna Adler").performClick()
        rule.onNodeWithTag("number").assertTextEquals("01711234567")
        shot("18_dialler_with_contact")
        val i = WhatsApp.callIntent(rule.activity, "01711234567")!!
        Log.i("CallHelperTest", "WHATSAPP ${i.data} ${i.type} ${i.`package`} | chat ${WhatsApp.chatIntent(rule.activity, "+49301234567")?.data}")
        assertEquals("com.whatsapp", i.`package`)
        assertNull(WhatsApp.callIntent(rule.activity, "03055566677"))
    }

    @Test fun diallerKeypad() {
        rule.onNodeWithText("New call").performClick()
        "+4930".forEach { rule.onNodeWithTag("key$it").performScrollTo().performClick() }
        rule.onNodeWithTag("number").assertTextEquals("+4930")
        rule.onNodeWithText("Delete").performClick()
        rule.onNodeWithTag("number").assertTextEquals("+493")
        shot("9_dialler")
    }

    @Test fun listenButtonDoesNotCrash() {
        rule.onNodeWithTag("listen").performClick()
        Thread.sleep(4000)
        rule.waitForIdle()
        Log.i("CallHelperTest", "LISTEN listening=${vm.listening} status='${vm.status}'")
    }
}
