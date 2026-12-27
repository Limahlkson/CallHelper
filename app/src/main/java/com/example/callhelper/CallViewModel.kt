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
import android.speech.tts.UtteranceProgressListener
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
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

    /** Microphone level 0..1 while our own recogniser is running. */
    var level by mutableStateOf(0f); private set
    var info by mutableStateOf(""); private set
    var askSetup by mutableStateOf(false)
    internal var lastSilenced = false; private set
    internal var lastPeak = 0; private set

    val bubbles = mutableStateListOf<Bubble>()
    val hints = mutableStateListOf<Phrase>()
    val phrases = mutableStateListOf<Phrase>()

    val scenario get() = SCENARIOS[scenarioIndex]

    internal val keys = KeyStorage(app)
    internal val ear = Ear(app)
    private var earJob: Job? = null
    private var lastSaid: String? = null
    private var lastSaidAt = 0L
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
        tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(id: String?) { ear.muted = true }
            override fun onDone(id: String?) = unmuteSoon()
            override fun onStop(id: String?, interrupted: Boolean) = unmuteSoon()
            @Deprecated("Deprecated in Java") override fun onError(id: String?) = unmuteSoon()
        })
        hasKey = keys.load().isNotBlank()
        prepare()
    }

    private fun unmuteSoon() { viewModelScope.launch { delay(250); if (tts?.isSpeaking != true) ear.muted = false } }

    fun inCall() = audio.mode == AudioManager.MODE_IN_CALL || audio.mode == AudioManager.MODE_IN_COMMUNICATION

    fun pickScenario(i: Int) { scenarioIndex = i; newCall() }
    fun pickMine(l: Lang) { if (l == theirs) theirs = mine; mine = l; newCall() }
    fun pickTheirs(l: Lang) { if (l == mine) mine = theirs; theirs = l; newCall() }
    fun swapLanguages() { val m = mine; mine = theirs; theirs = m; newCall() }

    fun newCall() {
        hintJob?.cancel(); stopListening(); tts?.stop()
        bubbles.clear(); hints.clear(); usedEnglish.clear(); draft = ""; lastSaid = null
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
                if (CallEarService.on) prepareEar()
                preparing = false
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                preparing = false
                status = "Could not download the ${mine.name} / ${theirs.name} language packs. Check your internet, then tap New call."
            }
        }
    }

    /** Gets the offline speech recogniser for THEIR language. Returns false if it could not. */
    suspend fun prepareEar(): Boolean = try {
        val l = theirs
        if (!ear.isDownloaded(l)) info = "Downloading ${l.name} speech recognition…"
        ear.prepare(l) { pct -> viewModelScope.launch { info = if (pct < 100) "Downloading ${l.name} speech recognition: $pct%" else "" } }
        info = ""; true
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        info = ""; status = "Could not download ${theirs.name} speech recognition. Check your internet and try again."; false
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
        usedEnglish.add(INTRO.text) // no point introducing the app halfway through
        viewModelScope.launch {
            busy = true; status = ""
            try {
                val out = translator.translate(clean, mine, theirs)
                bubbles.add(Bubble(true, clean, out, theirs.name))
                draft = ""; lastSaid = out; lastSaidAt = System.currentTimeMillis()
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
        val call = inCall()
        if (call && !CallEarService.on) { askSetup = true; return }
        // Google's recogniser is muted during calls, and missing on some phones: use our own instead.
        if (call || !SpeechRecognizer.isRecognitionAvailable(ctx)) { listenWithEar(call); return }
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

    private fun listenWithEar(call: Boolean) {
        earJob?.cancel()
        tts?.stop(); status = ""; partial = ""; listening = true
        earJob = viewModelScope.launch {
            if (!prepareEar()) { listening = false; return@launch }
            var quietSince = System.currentTimeMillis()
            ear.muted = false
            ear.start(object : Ear.Listener {
                private fun ui(block: () -> Unit) { viewModelScope.launch(Dispatchers.Main) { if (listening) block() } }
                override fun onPartial(text: String) = ui { partial = text }
                override fun onHeard(text: String) = ui {
                    partial = ""
                    val own = System.currentTimeMillis() - lastSaidAt < 25_000 && isOwnVoice(text, lastSaid)
                    if (!own) this@CallViewModel.onHeard(text)
                }
                override fun onLevel(peak: Int, silenced: Boolean) = ui {
                    lastPeak = peak; lastSilenced = silenced
                    level = (peak / 12000f).coerceAtMost(1f)
                    val now = System.currentTimeMillis()
                    if (peak > 150 && !silenced) { quietSince = now; if (status == QUIET) status = "" }
                    else if (now - quietSince > 6000 && !ear.muted) status = QUIET
                }
                override fun onFailed(reason: String) = ui { listening = false; status = "Listening stopped: $reason." }
            })
            if (call) info = "Listening to the call. Keep speaker on and this app open."
        }
    }

    fun stopListening() {
        recognizer?.stopListening()
        earJob?.cancel(); ear.stop()
        listening = false; partial = ""; level = 0f; info = ""
    }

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
        ear.muted = true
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

    override fun onCleared() { recognizer?.destroy(); ear.close(); tts?.shutdown(); translator.close() }

    private companion object {
        const val QUIET = "I can't hear anything. Turn on speaker in the call and turn it up."
    }
}
