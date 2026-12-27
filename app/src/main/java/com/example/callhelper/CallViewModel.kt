package com.example.callhelper

import android.app.Application
import android.content.Intent
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.launch

class CallViewModel(app: Application) : AndroidViewModel(app) {
    var mine by mutableStateOf(LANGUAGES[0])
    var theirs by mutableStateOf(LANGUAGES[1])
    var scenarioIndex by mutableStateOf(0)
    var customGoal by mutableStateOf("")
    var status by mutableStateOf("")
    var listening by mutableStateOf(false)
    var busy by mutableStateOf(false)

    val bubbles = mutableStateListOf<Bubble>()
    val hints = mutableStateListOf<String>()
    /** Scripted phrases for the chosen scenario, shown in MY language. */
    val phrases = mutableStateListOf<String>()

    val scenario get() = SCENARIOS[scenarioIndex]

    private val translator = OfflineTranslator()
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var recognizer: SpeechRecognizer? = null

    init {
        tts = TextToSpeech(app) { ttsReady = it == TextToSpeech.SUCCESS }
        loadPhrases()
    }

    fun pickScenario(i: Int) { scenarioIndex = i; bubbles.clear(); hints.clear(); loadPhrases() }
    fun pickMine(l: Lang) { mine = l; loadPhrases() }
    fun pickTheirs(l: Lang) { theirs = l }

    fun swapLanguages() { val m = mine; mine = theirs; theirs = m; loadPhrases() }

    private fun loadPhrases() = viewModelScope.launch {
        status = "Preparing ${mine.name} / ${theirs.name} (first run downloads language packs)…"
        try {
            val en = LANGUAGES[0]
            val out = scenario.phrases.map { translator.translate(it, en, mine) }
            phrases.clear(); phrases.addAll(out)
            // Warm up the other direction so the first call is quick.
            translator.translate("Hello", mine, theirs)
            translator.translate("Hello", theirs, mine)
            status = ""
        } catch (e: Exception) {
            status = "Language pack download failed. Check your internet connection."
        }
    }

    /** Say something (written in MY language): translate, show, speak aloud for the other person. */
    fun say(textInMyLanguage: String) {
        if (textInMyLanguage.isBlank()) return
        viewModelScope.launch {
            busy = true
            try {
                val out = translator.translate(textInMyLanguage, mine, theirs)
                bubbles.add(Bubble(mine = true, original = textInMyLanguage, translated = out))
                speak(out, theirs)
                refreshHints()
            } catch (e: Exception) {
                status = "Translation failed: ${e.message}"
            } finally { busy = false }
        }
    }

    /** Listen for the other person (speaker-phone) in THEIR language. */
    fun listen() {
        val ctx = getApplication<Application>()
        if (!SpeechRecognizer.isRecognitionAvailable(ctx)) { status = "Speech recognition not available on this phone."; return }
        recognizer?.destroy()
        val r = SpeechRecognizer.createSpeechRecognizer(ctx)
        recognizer = r
        r.setRecognitionListener(object : RecognitionListener {
            override fun onResults(results: Bundle?) {
                listening = false
                val heard = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                if (heard.isNullOrBlank()) { status = "Didn't catch that. Tap Listen again."; return }
                viewModelScope.launch {
                    try {
                        val inMine = translator.translate(heard, theirs, mine)
                        bubbles.add(Bubble(mine = false, original = heard, translated = inMine))
                        refreshHints()
                    } catch (e: Exception) { status = "Translation failed: ${e.message}" }
                }
            }
            override fun onError(error: Int) { listening = false; status = "Didn't catch that. Tap Listen again." }
            override fun onReadyForSpeech(params: Bundle?) { status = "" }
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onPartialResults(partialResults: Bundle?) {}
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, theirs.tag)
            putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
        }
        listening = true
        r.startListening(intent)
    }

    fun stopListening() { recognizer?.stopListening() }

    private suspend fun refreshHints() {
        hints.clear()
        val ai = Hints.suggest(scenario, customGoal, mine, theirs, bubbles.toList())
        if (ai != null) { hints.addAll(ai); return }
        // Offline fallback: scripted "what they usually ask" + your scenario phrases.
        val en = LANGUAGES[0]
        val fallback = (scenario.nextHints + scenario.phrases).take(3)
        hints.addAll(fallback.map { runCatching { translator.translate(it, en, mine) }.getOrDefault(it) })
    }

    private fun speak(text: String, lang: Lang) {
        if (!ttsReady) return
        tts?.language = lang.locale
        tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "say")
    }

    override fun onCleared() {
        recognizer?.destroy(); tts?.shutdown(); translator.close()
    }
}
