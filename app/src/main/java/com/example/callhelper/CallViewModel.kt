package com.example.callhelper

import android.annotation.SuppressLint
import android.app.Application
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.telecom.TelecomManager
import android.telephony.PhoneNumberUtils
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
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
    private val prefs = app.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private fun savedLang(key: String, default: Lang) = LANGUAGES.firstOrNull { it.ml == prefs.getString(key, null) } ?: default
    var mine by mutableStateOf(savedLang("mine", ENGLISH)); private set
    var theirs by mutableStateOf(savedLang("theirs", GERMAN)); private set
    var scenarioIndex by mutableStateOf(0); private set
    var customGoal by mutableStateOf("")
    var draft by mutableStateOf("")
    var status by mutableStateOf("")
    var preparing by mutableStateOf(false); private set
    var listening by mutableStateOf(false); private set
    /** The user is speaking their own language to be translated. */
    var talking by mutableStateOf(false); private set
    private var talkJob: Job? = null
    private var talkRecognizer: SpeechRecognizer? = null

    /** Show translations spelled the way they sound. */
    var sounds by mutableStateOf(prefs.getBoolean("sounds", true)); private set
    @JvmName("changeSounds") fun setSounds(on: Boolean) { sounds = on; prefs.edit().putBoolean("sounds", on).apply() }

    // Language packs
    var languagesOpen by mutableStateOf(false); private set
    var pickingMine by mutableStateOf(false); private set
    var packs by mutableStateOf(setOf("en")); private set
    var speechPacks by mutableStateOf(setOf<String>()); private set
    val packProgress = mutableStateMapOf<String, String>()
    var packError by mutableStateOf(""); private set
    var partial by mutableStateOf(""); private set
    var busy by mutableStateOf(false); private set
    var keyStatus by mutableStateOf(""); private set
    var hasKey by mutableStateOf(false); private set

    /** Microphone level 0..1 while our own recogniser is running. */
    var level by mutableStateOf(0f); private set
    var info by mutableStateOf(""); private set
    /** The setup helper is open. It opens by itself the first time. */
    var askSetup by mutableStateOf(!prefs.getBoolean("setup_done", false))
    var translationReady by mutableStateOf(false); private set
    var micTesting by mutableStateOf(false); private set
    var micHeard by mutableStateOf(false); private set
    var triedAccessibility by mutableStateOf(false)
    var phonePrepDone by mutableStateOf(prefs.getBoolean("phone_prep_done", false)); private set
    internal var isVivo = listOf(Build.MANUFACTURER, Build.BRAND).any { it.equals("vivo", true) || it.equals("iqoo", true) }

    // Previous talks
    private val store = HistoryStore(app)
    val talks = mutableStateListOf<Talk>().apply { addAll(store.load()) } // newest first
    var historyOpen by mutableStateOf(false)
    var keepHistory by mutableStateOf(prefs.getBoolean("keep_history", true)); private set
    private var talkId = 0L
    private var talkName = ""
    private var talkNumber = ""

    // Dialler
    var dialOpen by mutableStateOf(false)
    var number by mutableStateOf("")
    var placeName by mutableStateOf("")
    var mapsQuery by mutableStateOf("")
    var dialNote by mutableStateOf("")
    var onCall by mutableStateOf(false); private set
    var contactsOpen by mutableStateOf(false)
    internal var whatsApp by mutableStateOf(WhatsApp.installed(app))
    private var watchJob: Job? = null
    private var leftForMapsAt = 0L
    private var listenOnReturn = false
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
        refreshPacks()
    }

    private fun unmuteSoon() { viewModelScope.launch { delay(250); if (tts?.isSpeaking != true) ear.muted = false } }

    fun inCall() = audio.mode == AudioManager.MODE_IN_CALL || audio.mode == AudioManager.MODE_IN_COMMUNICATION

    fun pickScenario(i: Int) { scenarioIndex = i; newCall() }
    fun pickMine(l: Lang) { if (l == theirs) theirs = mine; mine = l; saveLangs(); newCall() }
    fun pickTheirs(l: Lang) { if (l == mine) mine = theirs; theirs = l; saveLangs(); newCall() }
    fun swapLanguages() { val m = mine; mine = theirs; theirs = m; saveLangs(); newCall() }
    private fun saveLangs() = prefs.edit().putString("mine", mine.ml).putString("theirs", theirs.ml).apply()
    fun retry() = prepare()

    fun newCall() {
        hintJob?.cancel(); stopListening(); stopTalking(); tts?.stop()
        bubbles.clear(); hints.clear(); usedEnglish.clear(); draft = ""; lastSaid = null
        talkId = 0L; talkName = ""; talkNumber = ""
        prepare()
    }

    private fun prepare() {
        loadJob?.cancel()
        phrases.clear(); englishOf.clear()
        loadJob = viewModelScope.launch {
            preparing = true; translationReady = false; status = ""
            try {
                val out = scenario.phrases.map { localise(it) }
                phrases.clear(); phrases.addAll(out)
                translator.translate("Hello", mine, theirs) // fetch both directions before the call starts
                translator.translate("Hello", theirs, mine)
                translationReady = true
                refreshPacks()
                if (CallEarService.on) { if (ear.hasModel(mine)) prepareEar(mine); if (ear.hasModel(theirs)) prepareEar(theirs) }
                preparing = false
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                preparing = false
                status = "Could not download the ${mine.name} / ${theirs.name} language packs. Check your internet, then tap Try again."
            }
        }
    }

    /** Gets the offline speech recogniser for [l]. Returns false if it could not. */
    suspend fun prepareEar(l: Lang = theirs): Boolean {
        if (!ear.hasModel(l)) { status = "${l.name} speech can't be recognised during calls. Type instead, or ask if they speak English."; return false }
        return try {
            if (!ear.isDownloaded(l)) info = "Downloading ${l.name} speech recognition…"
            ear.prepare(l) { pct -> viewModelScope.launch { info = if (pct < 100) "Downloading ${l.name} speech recognition: $pct%" else "" } }
            info = ""; refreshPacks(); true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            info = ""; status = "Could not download ${l.name} speech recognition. Check your internet and try again."; false
        }
    }

    /** For the setup helper: speech for both sides. */
    suspend fun prepareSpeech() { if (!ear.ready(mine) && !prepareEar(mine)) return; if (ear.hasModel(theirs)) prepareEar(theirs) }

    fun openLanguages(forMine: Boolean) { pickingMine = forMine; packError = ""; languagesOpen = true }
    fun closeLanguages() { languagesOpen = false }
    fun refreshPacks() {
        viewModelScope.launch {
            speechPacks = LANGUAGES.filter { ear.isDownloaded(it) }.map { it.ml }.toSet()
            runCatching { packs = Packs.downloaded() }
        }
    }
    fun useLanguage(l: Lang) { languagesOpen = false; if (pickingMine) pickMine(l) else pickTheirs(l) }
    fun downloadLanguage(l: Lang) {
        if (l.ml in packProgress) return
        packProgress[l.ml] = "Downloading translation…"; packError = ""
        viewModelScope.launch {
            try {
                Packs.download(l.ml)
                if (!ear.ready(l)) {
                    packProgress[l.ml] = "Waiting to download speech…"
                    ear.fetch(l) { pct -> viewModelScope.launch { if (l.ml in packProgress) packProgress[l.ml] = "Downloading speech: $pct%" } }
                }
            } catch (e: CancellationException) { throw e
            } catch (e: Exception) { packError = "Could not download ${l.name}. Check your internet and try again."
            } finally { packProgress.remove(l.ml); refreshPacks() }
        }
    }
    fun deleteLanguage(l: Lang) {
        viewModelScope.launch {
            runCatching { Packs.delete(l.ml); ear.delete(l) }.onFailure { packError = "Could not delete ${l.name}." }
            refreshPacks()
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
        viewModelScope.launch { sayNow(text) }
    }

    private suspend fun sayNow(text: String) {
        val clean = text.trim()
        if (clean.isBlank() || busy) return
        englishOf[clean]?.let { usedEnglish.add(it) }
        usedEnglish.add(INTRO.text) // no point introducing the app halfway through
        busy = true; status = ""
        try {
            val out = translator.translate(clean, mine, theirs)
            addLine(Bubble(true, clean, out, theirs.name))
            draft = ""; lastSaid = out; lastSaidAt = System.currentTimeMillis()
            speak(out)
            refreshHints(heard = null)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            status = "Could not translate that. Check your internet if this is the first use."
        } finally { busy = false }
    }

    /** Shows a line and saves the talk so far, so nothing is lost if the app closes mid-call. */
    private fun addLine(b: Bubble) {
        bubbles.add(b)
        if (!keepHistory) return
        if (talkId == 0L) talkId = System.currentTimeMillis()
        val t = Talk(talkId, talkName, talkNumber, scenario.title, mine.name, theirs.name, bubbles.toList())
        val at = talks.indexOfFirst { it.id == talkId }
        if (at >= 0) talks[at] = t else talks.add(0, t)
        while (talks.size > 300) talks.removeAt(talks.lastIndex)
        store.save(talks.toList())
    }

    @JvmName("changeKeepHistory")
    fun setKeepHistory(on: Boolean) { keepHistory = on; prefs.edit().putBoolean("keep_history", on).apply() }
    fun deleteTalk(id: Long) { talks.removeAll { it.id == id }; store.save(talks.toList()) }
    fun deleteAllTalks() { talks.clear(); store.save(emptyList()) }

    fun callAgain(t: Talk) {
        LANGUAGES.firstOrNull { it.name == t.mine }?.let { mine = it }
        LANGUAGES.firstOrNull { it.name == t.theirs }?.let { theirs = it }
        saveLangs()
        pickScenario(SCENARIOS.indexOfFirst { it.title == t.scenario }.coerceAtLeast(0))
        number = t.number; placeName = t.name; dialNote = ""; historyOpen = false; contactsOpen = false; dialOpen = true
    }

    fun repeatAloud(b: Bubble) { if (b.mine) speak(b.translated) }

    fun listen() {
        val ctx = getApplication<Application>()
        val call = inCall()
        if (call && !CallEarService.on) { askSetup = true; return }
        // Google's recogniser is muted during calls, and missing on some phones: use our own instead.
        if (call || !SpeechRecognizer.isRecognitionAvailable(ctx)) { listenWithEar(call); return }
        tts?.stop(); stopTalking()
        recognizer?.destroy()
        status = ""; partial = ""; listening = true
        recognizer = phoneRecogniser(theirs) { heard ->
            listening = false; partial = ""
            if (heard.isNullOrBlank()) { if (status.isBlank()) status = "Didn't catch that. Tap Listen again." } else onHeard(heard)
        }
    }

    /** The phone's own recogniser: one sentence, best quality, but Android mutes it during calls. */
    private fun phoneRecogniser(lang: Lang, onResult: (String?) -> Unit): SpeechRecognizer {
        val r = SpeechRecognizer.createSpeechRecognizer(getApplication())
        fun first(b: Bundle?) = b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
        r.setRecognitionListener(object : RecognitionListener {
            override fun onResults(results: Bundle?) = onResult(first(results))
            override fun onError(error: Int) {
                when (error) {
                    SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> status = "Speech recognition needs internet right now."
                    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> status = "Microphone permission is needed."
                    12, 13 -> status = "${lang.name} speech is not installed on this phone. Add it in the Google app's voice settings."
                }
                onResult(null)
            }
            override fun onPartialResults(p: Bundle?) { partial = first(p).orEmpty() }
            override fun onReadyForSpeech(params: Bundle?) {}
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
        r.startListening(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, lang.tag)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        })
        return r
    }

    /** Talk mode: the user speaks, the app says it in the other language, then listens to them again. */
    fun talk() {
        val call = inCall()
        if (call && !CallEarService.on) { askSetup = true; return }
        tts?.stop(); stopListening(); talkJob?.cancel()
        status = ""; partial = ""; talking = true
        if (call || !SpeechRecognizer.isRecognitionAvailable(getApplication())) {
            talkJob = viewModelScope.launch { talkWithEar(call) }
        } else {
            talkRecognizer?.destroy()
            talkRecognizer = phoneRecogniser(mine) { said -> talkJob = viewModelScope.launch { finishTalk(said.orEmpty(), call = false) } }
        }
    }

    /** The user tapped Done: use what was said so far. */
    fun doneTalking() { if (talkRecognizer != null) talkRecognizer?.stopListening() else talking = false }

    private fun stopTalking() {
        if (!talking) return
        talking = false; talkJob?.cancel(); talkRecognizer?.destroy(); talkRecognizer = null; ear.stop(); partial = ""; level = 0f
    }

    private suspend fun talkWithEar(call: Boolean) {
        if (!prepareEar(mine)) { talking = false; return }
        val said = StringBuilder(); var open = ""
        val began = System.currentTimeMillis(); var last = began
        ear.muted = false
        ear.start(object : Ear.Listener {
            private fun ui(block: () -> Unit) { viewModelScope.launch(Dispatchers.Main) { block() } }
            override fun onPartial(text: String) = ui { open = text; if (text.isNotBlank()) last = System.currentTimeMillis(); if (talking) partial = "$said $text".trim() }
            override fun onHeard(text: String) = ui { said.append(' ').append(text); open = ""; last = System.currentTimeMillis() }
            override fun onLevel(peak: Int, silenced: Boolean) = ui { lastPeak = peak; lastSilenced = silenced; if (talking) level = (peak / 12000f).coerceAtMost(1f) }
            override fun onFailed(reason: String) = ui { status = "Could not listen: $reason."; talking = false }
        })
        // A sentence is over after a short pause; give up if nothing is said at all.
        while (talking) {
            delay(150)
            val now = System.currentTimeMillis()
            if (said.isNotBlank() && open.isBlank() && now - last > 1300) break
            if (said.isBlank() && open.isBlank() && now - began > 12_000) break
        }
        ear.stop(); delay(200) // the last words arrive just after stopping
        finishTalk(said.toString(), call)
    }

    private suspend fun finishTalk(raw: String, call: Boolean) {
        talkRecognizer?.destroy(); talkRecognizer = null
        talking = false; partial = ""; level = 0f
        val text = tidy(raw)
        if (text.isBlank()) { if (status.isBlank()) status = "Didn't catch that. Tap Talk again." }
        else sayNow(text)
        if (call) { if (inCall()) listenWithEar(call = true, afterTalk = true) }
        else if (text.isNotBlank()) {
            delay(400); while (tts?.isSpeaking == true) delay(200) // let the app finish speaking first
            if (!talking && !listening) listen()
        }
    }

    private fun tidy(raw: String): String {
        val t = raw.trim().replace(Regex("\\s+"), " ")
        return (if (mine == ENGLISH) t.replace(Regex("\\bi\\b"), "I") else t).replaceFirstChar { it.uppercase() }
    }

    private fun listenWithEar(call: Boolean, afterTalk: Boolean = false) {
        earJob?.cancel()
        stopTalking()
        if (!afterTalk) { tts?.stop(); status = "" } // after Talk the app is still speaking: let it finish
        partial = ""; listening = true
        earJob = viewModelScope.launch {
            if (!prepareEar()) { listening = false; return@launch }
            var quietSince = System.currentTimeMillis()
            if (!afterTalk || tts?.isSpeaking != true) ear.muted = false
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
                addLine(Bubble(false, heard, inMine, theirs.name))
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

    // ---- Setup helper ----

    fun finishSetup() { prefs.edit().putBoolean("setup_done", true).apply(); askSetup = false }
    fun markPhonePrepDone() { prefs.edit().putBoolean("phone_prep_done", true).apply(); phonePrepDone = true }
    fun hasVoice() = ttsReady && (tts?.isLanguageAvailable(theirs.locale) ?: -2) >= TextToSpeech.LANG_AVAILABLE
    fun testVoice() { viewModelScope.launch { runCatching { speak(translator.translate("Hello, I would like to book a table.", ENGLISH, theirs)) } } }

    fun testMic() {
        if (micTesting || listening || talking) return
        viewModelScope.launch {
            if (!prepareEar()) return@launch
            micTesting = true; micHeard = false; ear.muted = false
            ear.start(object : Ear.Listener {
                override fun onPartial(text: String) {}
                override fun onHeard(text: String) {}
                override fun onLevel(peak: Int, silenced: Boolean) {
                    viewModelScope.launch { if (micTesting) { level = (peak / 12000f).coerceAtMost(1f); if (peak > 2000) micHeard = true } }
                }
                override fun onFailed(reason: String) { viewModelScope.launch { micTesting = false } }
            })
            val end = System.currentTimeMillis() + 10_000
            while (micTesting && !micHeard && System.currentTimeMillis() < end) delay(200)
            delay(600)
            ear.stop(); micTesting = false; level = 0f
        }
    }

    // ---- Dialler and Google Maps ----

    fun openDialler() { dialNote = ""; whatsApp = whatsApp || WhatsApp.installed(getApplication()); dialOpen = true }
    fun pickContact(e: PhoneEntry) { number = e.number; placeName = e.name; dialNote = ""; contactsOpen = false; dialOpen = true }

    /** WhatsApp decides about its own speaker button, so Call Helper comes forward once the user turns speaker on. */
    fun whatsAppCall(ctx: Context) {
        val n = PhoneNumbers.clean(number)
        val direct = if (ctx.allowed(android.Manifest.permission.READ_CONTACTS)) runCatching { WhatsApp.callIntent(ctx, n) }.getOrNull() else null
        if (direct != null && ctx.openFirst(direct)) { watchForCall(placedHere = false, name = placeName, called = n); return }
        val chat = WhatsApp.chatIntent(ctx, n)
        if (chat == null || !ctx.openFirst(chat)) { dialNote = "WhatsApp could not open this number."; return }
        dialNote = "In WhatsApp, tap the phone icon to call, then turn on speaker."
        watchForCall(placedHere = false, name = placeName, called = n)
    }

    /** A number tapped in another app, or a place shared from Google Maps. It is only filled in, never dialled by itself. */
    fun receive(intent: Intent?) {
        when (intent?.action) {
            Intent.ACTION_DIAL, Intent.ACTION_VIEW -> {
                val n = PhoneNumbers.clean(intent.data?.schemeSpecificPart ?: return)
                if (n.isBlank()) return
                number = n; placeName = ""; dialNote = ""; askSetup = false; historyOpen = false; contactsOpen = false; dialOpen = true
            }
            Intent.ACTION_SEND -> {
                val text = listOfNotNull(intent.getStringExtra(Intent.EXTRA_SUBJECT), intent.getStringExtra(Intent.EXTRA_TEXT)).joinToString("\n")
                if (text.isBlank()) return
                val n = PhoneNumbers.find(text)
                number = n.orEmpty(); placeName = PhoneNumbers.nameIn(text).orEmpty()
                dialNote = if (n == null) "Google Maps did not include the phone number. Hold the number in Maps to copy it, then tap Paste." else ""
                askSetup = false; historyOpen = false; contactsOpen = false; dialOpen = true
            }
        }
    }

    fun openMaps(ctx: Context) {
        val q = Uri.encode(mapsQuery.trim().ifBlank { scenario.mapsSearch.takeIf { scenario.title != "Custom" } ?: "" })
        val ok = ctx.openFirst(
            Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=$q")).setPackage("com.google.android.apps.maps"),
            Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/maps/search/?api=1&query=$q")),
        )
        if (!ok) { dialNote = "Google Maps could not be opened."; return }
        leftForMapsAt = System.currentTimeMillis()
        watchForCall(placedHere = false) // if they call straight from Maps, still come back to help
    }

    /** Called when our window has focus again (Android only lets us see the clipboard then). */
    fun onFocus() {
        if (leftForMapsAt == 0L) return
        val since = leftForMapsAt; leftForMapsAt = 0L
        val cb = getApplication<Application>().getSystemService(ClipboardManager::class.java)
        if ((cb.primaryClipDescription?.timestamp ?: 0L) >= since) clipboardNumber()?.let {
            number = it; placeName = ""; dialNote = "Filled in the number you copied."; dialOpen = true
        }
    }

    private fun clipboardNumber(): String? {
        val cb = getApplication<Application>().getSystemService(ClipboardManager::class.java)
        return cb.primaryClip?.getItemAt(0)?.coerceToText(getApplication())?.toString()?.let { PhoneNumbers.find(it) }
    }

    fun pasteNumber() {
        val n = clipboardNumber()
        if (n != null) { number = n; dialNote = "" } else dialNote = "No phone number copied."
    }

    @SuppressLint("MissingPermission") // the button asks for it first
    fun placeCall() {
        val app = getApplication<Application>()
        val telecom = app.getSystemService(TelecomManager::class.java)
        val uri = Uri.fromParts("tel", PhoneNumbers.clean(number), null)
        @Suppress("DEPRECATION")
        val emergency = runCatching { PhoneNumberUtils.isEmergencyNumber(number) }.getOrDefault(false) || number in setOf("110", "112", "911", "999")
        if (emergency) { // must go through the phone's own app, with nothing in the way
            app.openFirst(Intent(Intent.ACTION_DIAL, uri).setPackage(telecom.defaultDialerPackage), Intent(Intent.ACTION_DIAL, uri))
            return
        }
        newCall()
        talkName = placeName; talkNumber = PhoneNumbers.clean(number)
        try {
            telecom.placeCall(uri, Bundle().apply { putBoolean(TelecomManager.EXTRA_START_CALL_WITH_SPEAKERPHONE, true) })
        } catch (e: SecurityException) { dialNote = "Allow Phone so the app can dial."; return }
        dialOpen = false
        watchForCall(placedHere = true)
    }

    @Suppress("DEPRECATION")
    internal fun speakerOn() = audio.isSpeakerphoneOn

    /** Once the call is up and on speaker, bring Call Helper back over the call screen and start listening. */
    private fun watchForCall(placedHere: Boolean, name: String = "", called: String = "") {
        watchJob?.cancel()
        watchJob = viewModelScope.launch {
            val giveUp = System.currentTimeMillis() + if (placedHere) 60_000 else 600_000
            while (!inCall()) { if (System.currentTimeMillis() > giveUp) return@launch; delay(400) }
            leftForMapsAt = 0L
            val since = System.currentTimeMillis()
            if (placedHere) {
                while (inCall() && !speakerOn() && System.currentTimeMillis() - since < 5000) delay(400)
            } else {
                // Right after a call starts Android can still report the speaker setting of the previous one,
                // so ignore the first seconds and only believe it once it has held for a moment.
                delay(3000)
                var steady = 0
                while (inCall() && steady < 4) { steady = if (speakerOn()) steady + 1 else 0; delay(300) }
            }
            delay(1200) // let the phone's own call screen open first
            if (!inCall()) return@launch
            if (!placedHere) { newCall(); talkName = name; talkNumber = called; dialOpen = false; contactsOpen = false }
            listenOnReturn = CallEarService.on
            if (resumed) resumeListening() else CallEarService.bringAppToFront()
        }
    }

    private var resumed = false
    fun onResume() { resumed = true; CallEarService.returnWhenOn = false; refreshCall(); resumeListening() }
    fun onPause() { resumed = false }
    private fun resumeListening() { if (listenOnReturn && inCall()) { listenOnReturn = false; askSetup = false; historyOpen = false; listen() } }

    /** Polled while the app is on screen. */
    fun refreshCall() {
        val now = inCall()
        if (onCall && !now) { if (listening) stopListening(); stopTalking(); status = "" }
        onCall = now
    }

    @SuppressLint("MissingPermission")
    @Suppress("DEPRECATION")
    fun endCall() {
        val ok = Build.VERSION.SDK_INT >= 28 && runCatching { getApplication<Application>().getSystemService(TelecomManager::class.java).endCall() }.getOrDefault(false)
        if (!ok) status = "Could not hang up from here. Hang up in the app you are calling with."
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

    override fun onCleared() { recognizer?.destroy(); talkRecognizer?.destroy(); ear.close(); tts?.shutdown(); translator.close() }

    private companion object {
        const val QUIET = "I can't hear anything. Turn on speaker in the call and turn it up."
    }
}
