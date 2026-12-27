package com.example.callhelper

import android.app.Application
import android.content.Context
import android.content.Intent
import android.media.AudioManager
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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

class CallViewModel(app: Application) : AndroidViewModel(app) {
    var mine by mutableStateOf(LANGUAGES[0]); private set
    var theirs by mutableStateOf(LANGUAGES[1]); private set
    var scenarioIndex by mutableStateOf(0); private set
    var customGoal by mutableStateOf("")
    var draft by mutableStateOf("")
    var status by mutableStateOf("")
    var preparing by mutableStateOf(false); private set
    var listening by mutableStateOf(false); private set
    var partial by mutableStateOf(""); private set
    var busy by mutableStateOf(false); private set
    var keyStatus by mutableStateOf(""); private set
    var hasKey by mutableStateOf(false); private set

    val bubbles = mutableStateListOf<Bubble>()
    val hints = mutableStateListOf<Phrase>()
    val phrases = mutableStateListOf<Phrase>()

    val scenario get() = SCENARIOS[scenarioIndex]

    internal val keys = KeyStorage(app)
    private val translator = OfflineTranslator()
    private val audio = app.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private var tts: TextToSpeech? = null
    internal var ttsReady = false; private set
    private var recognizer: SpeechRecognizer? = null
    private var loadJob: Job? = null
    private var hintJob: Job? = null
    /** Translated phrase -> English original, so offline hints know what has been said already. */
    private val englishOf = mutableMapOf<String, String>()
    private val usedEnglish = mutableSetOf<String>()

    init {
        tts = TextToSpeech(app) { ttsReady = it == TextToSpeech.SUCCESS }
        hasKey = keys.load().isNotBlank()
        prepare()
    }

    fun pickScenario(i: Int) { scenarioIndex = i; newCall() }
    fun pickMine(l: Lang) { if (l == theirs) theirs = mine; mine = l; newCall() }
    fun pickTheirs(l: Lang) { if (l == mine) mine = theirs; theirs = l; newCall() }
    fun swapLanguages() { val m = mine; mine = theirs; theirs = m; newCall() }

    fun newCall() {
        hintJob?.cancel(); stopListening(); tts?.stop()
        bubbles.clear(); hints.clear(); usedEnglish.clear(); draft = ""
        prepare()
    }

    private fun prepare() {
        loadJob?.cancel()
        phrases.clear()
        loadJob = viewModelScope.launch {
            preparing = true; status = ""
            try {
                val out = scenario.phrases.map { localise(it) }
                phrases.clear(); phrases.addAll(out)
                translator.translate("Hello", mine, theirs) // fetch both directions before the call starts
                translator.translate("Hello", theirs, mine)
                preparing = false
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                preparing = false
                status = "Could not download the ${mine.name} / ${theirs.name} language packs. Check your internet, then tap New call."
            }
        }
    }

    private suspend fun localise(p: Phrase): Phrase {
        val t = translator.translate(p.text, ENGLISH, mine)
        englishOf[t] = p.text
        return p.copy(text = t)
    }

    /** Phrases with a gap go to the text box to be completed; the rest are said straight away. */
    fun tap(p: Phrase) {
        if (!p.fill && !p.text.contains("…")) { say(p.text); return }
        englishOf[p.text]?.let { usedEnglish.add(it) }
        draft = p.text
    }

    /** Say something written in MY language: translate it, show it, speak it to the other person. */
    fun say(text: String) {
        val clean = text.trim()
        if (clean.isBlank() || busy) return
        englishOf[clean]?.let { usedEnglish.add(it) }
        viewModelScope.launch {
            busy = true; status = ""
            try {
                val out = translator.translate(clean, mine, theirs)
                bubbles.add(Bubble(true, clean, out, theirs.name))
                draft = ""
                speak(out)
                refreshHints(heard = null)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                status = "Could not translate that. Check your internet if this is the first use."
            } finally { busy = false }
        }
    }

    fun repeatAloud(b: Bubble) { if (b.mine) speak(b.translated) }

    fun listen() {
        val ctx = getApplication<Application>()
        if (audio.mode == AudioManager.MODE_IN_CALL || audio.mode == AudioManager.MODE_IN_COMMUNICATION) {
            status = "This phone is on a call, and Android mutes the microphone for other apps during a call. Make the call on another phone, on speaker, next to this one."
            return
        }
        if (!SpeechRecognizer.isRecognitionAvailable(ctx)) {
            status = "This phone has no speech recognition. Install or enable the Google app."
            return
        }
        tts?.stop()
        recognizer?.destroy()
        status = ""; partial = ""
        val r = SpeechRecognizer.createSpeechRecognizer(ctx)
        recognizer = r
        r.setRecognitionListener(object : RecognitionListener {
            override fun onResults(results: Bundle?) {
                listening = false; partial = ""
                val heard = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                if (heard.isNullOrBlank()) status = "Didn't catch that. Tap Listen again." else onHeard(heard)
            }
            override fun onError(error: Int) {
                listening = false; partial = ""
                status = when (error) {
                    SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "Speech recognition needs internet right now."
                    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Microphone permission is needed."
                    12, 13 -> "${theirs.name} speech is not installed on this phone. Add it in the Google app's voice settings."
                    else -> "Didn't catch that. Tap Listen again."
                }
            }
            override fun onPartialResults(p: Bundle?) {
                partial = p?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
            }
            override fun onReadyForSpeech(params: Bundle?) {}
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
        listening = true
        r.startListening(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, theirs.tag)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        })
    }

    fun stopListening() { recognizer?.stopListening(); listening = false }

    /** The other person said [heard] in THEIR language. */
    internal fun onHeard(heard: String) {
        viewModelScope.launch {
            try {
                val inMine = translator.translate(heard, theirs, mine)
                bubbles.add(Bubble(false, heard, inMine, theirs.name))
                refreshHints(heard)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) { status = "Could not translate what they said." }
        }
    }

    private fun refreshHints(heard: String?) {
        hintJob?.cancel()
        hintJob = viewModelScope.launch {
            // Offline hints first, so there is always something to tap at once.
            val heardEnglish = heard?.let { translator.translate(it, theirs, ENGLISH) }
            val offline = offlineHints(heardEnglish, scenario, usedEnglish).map { localise(it) }
            hints.clear(); hints.addAll(offline)

            val key = keys.load()
            if (key.isBlank()) return@launch
            try {
                val goal = if (scenario.title == "Custom") customGoal.ifBlank { scenario.goal } else scenario.goal
                val ai = Hints.suggest(key, goal, mine, theirs, bubbles.toList())
                if (ai.isNotEmpty()) { hints.clear(); hints.addAll(ai.map { Phrase(it, fill = it.contains("…")) }) }
            } catch (e: Hints.HintError) {
                status = "AI hints are off: ${e.message}. Using built-in hints."
            }
        }
    }

    private fun speak(text: String) {
        val t = tts
        if (!ttsReady || t == null) { status = "No speech engine on this phone. Read the translation out loud."; return }
        if (t.setLanguage(theirs.locale) < TextToSpeech.LANG_AVAILABLE) {
            status = "No ${theirs.name} voice installed. Read it out loud, or add the voice in Android's text-to-speech settings."
            return
        }
        t.speak(text, TextToSpeech.QUEUE_FLUSH, null, "say")
    }

    fun saveKey(key: String) {
        val k = key.trim()
        keys.save(k)
        hasKey = k.isNotBlank()
        if (k.isBlank()) { keyStatus = "Key removed. Using built-in hints."; return }
        keyStatus = "Saved. Checking the key…"
        viewModelScope.launch {
            val problem = Hints.check(k)
            keyStatus = if (problem == null) "Saved. The key works." else "Saved, but $problem."
        }
    }

    fun clearKeyStatus() { keyStatus = "" }

    override fun onCleared() { recognizer?.destroy(); tts?.shutdown(); translator.close() }
}
