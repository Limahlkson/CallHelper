package com.example.callhelper

import android.Manifest
import android.content.Intent
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

class MainActivity : ComponentActivity() {
    internal val vm: CallViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (savedInstanceState == null) vm.receive(intent)
        setContent {
            MaterialTheme {
                Surface(Modifier.fillMaxSize()) {
                    if (vm.languagesOpen) LanguagesScreen(vm) else if (vm.trainingOpen) TrainingScreen(vm) else if (vm.detailsOpen) DetailsScreen(vm) else if (vm.askSetup) SetupScreen(vm) else if (vm.contactsOpen) ContactsScreen(vm) else if (vm.dialOpen) DialScreen(vm) else if (vm.historyOpen) HistoryScreen(vm) else Screen(vm)
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); vm.receive(intent) }
    override fun onResume() { super.onResume(); vm.onResume() }
    override fun onPause() { vm.onPause(); super.onPause() }
    override fun onWindowFocusChanged(hasFocus: Boolean) { super.onWindowFocusChanged(hasFocus); if (hasFocus) vm.onFocus() }
}

@Composable
private fun Screen(vm: CallViewModel) {
    val mic = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) vm.listen() else vm.status = "Allow the microphone so the app can hear the other person."
    }
    val focus = LocalFocusManager.current
    val ctx = LocalContext.current
    LaunchedEffect(Unit) { while (true) { vm.refreshCall(); delay(700) } }
    var menu by remember { mutableStateOf(false) }
    var settings by remember { mutableStateOf(false) }
    var soundsInfo by remember { mutableStateOf(false) }
    val list = rememberLazyListState()
    LaunchedEffect(vm.bubbles.size) { if (vm.bubbles.isNotEmpty()) list.scrollToItem(0) }

    BoxWithConstraints(Modifier.fillMaxSize()) {
    // With the keyboard open there is little room: keep only the conversation, text box and buttons.
    val roomy = maxHeight > 600.dp
    // Once talking, the set-up rows make way for the conversation. New call brings them back.
    val setup = roomy && vm.bubbles.isEmpty()
    Column(Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Call Helper", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
            if (vm.onCall && ctx.allowed(*PHONE_PERMISSIONS)) Button(
                onClick = { vm.endCall() }, colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
            ) { Text("End call") }
            else TextButton(onClick = { vm.openDialler() }) { Text("New call") }
            Box {
                TextButton(onClick = { menu = true }, Modifier.testTag("menu")) { Text("Menu") }
                DropdownMenu(menu, { menu = false }) {
                    DropdownMenuItem(
                        text = { Text("Setup helper") },
                        onClick = { menu = false; vm.askSetup = true },
                    )
                    DropdownMenuItem(text = { Text("Your details") }, onClick = { menu = false; vm.detailsOpen = true })
                    DropdownMenuItem(text = { Text(if (vm.knowsMyVoice) "Your voice: known" else "Teach it your voice") }, onClick = { menu = false; vm.openTraining() })
                    DropdownMenuItem(text = { Text("Languages") }, onClick = { menu = false; vm.openLanguages(forMine = false) })
                    DropdownMenuItem(text = { Text(if (vm.sounds) "Say it like: on" else "Say it like: off") }, onClick = { menu = false; soundsInfo = true })
                    DropdownMenuItem(text = { Text("Previous talks") }, onClick = { menu = false; vm.historyOpen = true })
                    DropdownMenuItem(text = { Text("Clear conversation") }, onClick = { menu = false; vm.newCall() })
                    DropdownMenuItem(
                        text = { Text(if (!vm.hasKey) "Add API key" else if (vm.claudeTranslates) "Claude: hints and translation" else "Claude: hints") },
                        onClick = { menu = false; vm.clearKeyStatus(); settings = true },
                    )
                }
            }
        }

        if (setup) Row(verticalAlignment = Alignment.CenterVertically) {
            LangPicker(vm, true, Modifier.weight(1f))
            TextButton(onClick = { vm.swapLanguages() }) { Text("Swap") }
            LangPicker(vm, false, Modifier.weight(1f))
        }

        if (setup) Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            SCENARIOS.forEachIndexed { i, s ->
                FilterChip(selected = vm.scenarioIndex == i, onClick = { vm.pickScenario(i) }, label = { Text(s.title) })
            }
        }
        if (setup && vm.scenario.title == "Custom") {
            OutlinedTextField(
                vm.customGoal, { vm.customGoal = it }, Modifier.fillMaxWidth(),
                label = { Text("What is this call about?") }, singleLine = true,
            )
        }

        if (roomy) ModeRow(vm)

        if (vm.preparing) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
            Text("Getting ${vm.mine.name} and ${vm.theirs.name} ready. The first time downloads language packs.", style = MaterialTheme.typography.bodySmall)
        }
        if (vm.info.isNotBlank()) Text(vm.info, style = MaterialTheme.typography.bodyMedium)
        if (vm.status.isNotBlank()) {
            Text(vm.status, Modifier.testTag("status"), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
            if (!vm.translationReady && !vm.preparing) OutlinedButton(onClick = { vm.retry() }) { Text("Try again") }
        }

        LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = list, reverseLayout = vm.bubbles.isNotEmpty(), verticalArrangement = if (vm.bubbles.isEmpty()) Arrangement.Top else Arrangement.spacedBy(6.dp, Alignment.Bottom)) {
            // Newest at the bottom, always in view.
            if (vm.partial.isNotBlank()) item { Text("${vm.partial}…", style = MaterialTheme.typography.bodyMedium) }
            if (vm.bubbles.isEmpty()) item {
                Text(
                    if (vm.onCall && CallEarService.on) "${vm.mode.what} If they can't hear the app, read the line aloud. For a menu (press 1 for…), use the keypad on the phone's own call screen."
                    else if (CallEarService.on) "Tap New call to dial or find a business on Google Maps. ${vm.mode.what}"
                    else "To use this during a call on this phone, open Menu and choose Setup helper. Or make the call on another phone, on speaker, next to this one.",
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            if (vm.bubbles.isEmpty() && !vm.onCall && vm.talks.isNotEmpty()) item {
                OutlinedButton(onClick = { vm.historyOpen = true }, Modifier.padding(top = 12.dp)) { Text("Previous talks (${vm.talks.size})") }
            }
            items(vm.bubbles.reversed()) { b -> BubbleView(b, vm.sounds && vm.mine == ENGLISH) { vm.repeatAloud(b) } }
        }

        if (vm.swapTo.isNotBlank() && vm.listening) TextButton(onClick = { vm.swapSpeaker() }, Modifier.align(Alignment.CenterHorizontally)) { Text(vm.swapTo) }
        if (vm.mode == Mode.AI && (vm.aiThinking || vm.aiAsk.isNotBlank() || vm.aiDone)) Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.tertiaryContainer, modifier = Modifier.fillMaxWidth().testTag("aiBox")) {
            Text(
                if (vm.aiThinking) "The AI is thinking…" else if (vm.aiAsk.isNotBlank()) "The AI asks you: ${vm.aiAsk}" else "The AI thinks everything is settled. You can end the call.",
                Modifier.padding(12.dp), style = MaterialTheme.typography.bodyLarge,
            )
        }
        if (roomy && vm.hints.isNotEmpty()) {
            Text(if (vm.mode == Mode.GUIDE) "Read one of these out" else "Say next", style = MaterialTheme.typography.labelLarge)
            vm.hints.forEach { p ->
                OutlinedButton(
                    onClick = { vm.tap(p) }, enabled = !vm.busy, shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    modifier = Modifier.fillMaxWidth().testTag("hint"),
                ) {
                    val says = vm.hintSays[p.text]
                    if (says == null) Text(p.text, Modifier.fillMaxWidth(), maxLines = 2, overflow = TextOverflow.Ellipsis)
                    else Column(Modifier.fillMaxWidth()) {
                        val like = remember(says, vm.sounds) { if (vm.sounds && vm.mine == ENGLISH) Phonetic.of(says, vm.theirs.ml) else null }
                        Text(like ?: says, Modifier.testTag("hintSays"), style = MaterialTheme.typography.titleMedium)
                        Text(if (like == null) p.text else "$says · ${p.text}", style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
        if (roomy && vm.phrases.isNotEmpty() && !(vm.mode == Mode.GUIDE && vm.hints.isNotEmpty())) {
            Text("Phrases", style = MaterialTheme.typography.labelLarge)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                vm.phrases.forEach { p ->
                    SuggestionChip(onClick = { vm.tap(p) }, enabled = !vm.busy, label = { Text(p.text) }, modifier = Modifier.testTag("phrase"))
                }
            }
        }

        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            DraftField(vm, Modifier.weight(1f))
            Button(onClick = { focus.clearFocus(); vm.say(vm.draft) }, enabled = vm.draft.isNotBlank() && !vm.draft.contains("…") && !vm.busy) { Text("Say") }
        }
        if (vm.listening && vm.level > 0f) LinearProgressIndicator({ vm.level }, Modifier.fillMaxWidth())
        Button(
            onClick = { if (vm.listening) vm.stopListening() else mic.launch(Manifest.permission.RECORD_AUDIO) },
            colors = ButtonDefaults.buttonColors(containerColor = if (vm.listening) CallGreen else MaterialTheme.colorScheme.primary),
            modifier = Modifier.fillMaxWidth().height(56.dp).testTag("listen"),
        ) { Text(if (vm.listening) "Listening to both… tap to pause" else "Start listening") }
    }
    }

    if (settings) KeyDialog(vm) { settings = false }
    if (soundsInfo) SoundsDialog(vm) { soundsInfo = false }
}

/** Text box. When a phrase with a gap arrives, the gap is selected so typing replaces it. */
@Composable
private fun DraftField(vm: CallViewModel, modifier: Modifier) {
    var value by remember { mutableStateOf(TextFieldValue("")) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(vm.draft) {
        if (vm.draft != value.text) {
            val gap = vm.draft.indexOf('…')
            value = TextFieldValue(vm.draft, if (gap >= 0) TextRange(gap, gap + 1) else TextRange(vm.draft.length))
            if (gap >= 0) focus.requestFocus()
        }
    }
    OutlinedTextField(
        value, { value = it; vm.draft = it.text }, modifier.focusRequester(focus).testTag("draft"),
        placeholder = { Text(if (vm.mode == Mode.AI && vm.hasKey) "Tell the AI something" else "Type in ${vm.mine.name}") }, maxLines = 3,
    )
}

@Composable
private fun KeyDialog(vm: CallViewModel, onClose: () -> Unit) {
    var key by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Claude") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    if (vm.hasKey) "A key is saved on this phone. Paste a new one to replace it."
                    else "Paste a Claude API key to get smarter hints, and AI that can hold a real conversation. It is stored encrypted on this phone. The app works without one."
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(if (vm.hasKey) "Claude translates what they say" else "Claude translates what they say (needs a key)", Modifier.weight(1f))
                    Switch(vm.claudeTranslates, { vm.setClaudeTranslates(it) }, Modifier.testTag("claudeSwitch"), enabled = vm.hasKey)
                }
                Text("Better with times and half-heard sentences. It costs a little per call.", style = MaterialTheme.typography.bodySmall)
                Text("With a key, the text of the conversation is sent to Anthropic. Sound is never sent.", style = MaterialTheme.typography.bodySmall)
                OutlinedTextField(
                    key, { key = it }, Modifier.fillMaxWidth().testTag("apiKey"), singleLine = true,
                    label = { Text("API key") }, visualTransformation = PasswordVisualTransformation(),
                )
                if (vm.keyStatus.isNotBlank()) Text(vm.keyStatus, Modifier.testTag("keyStatus"))
            }
        },
        confirmButton = { TextButton(onClick = { vm.saveKey(key); key = "" }, enabled = key.isNotBlank()) { Text("Save key") } },
        dismissButton = {
            Row {
                if (vm.hasKey) TextButton(onClick = { vm.saveKey("") }) { Text("Remove key") }
                TextButton(onClick = onClose) { Text("Close") }
            }
        },
    )
}

@Composable
private fun SoundsDialog(vm: CallViewModel, onClose: () -> Unit) {
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Say it like") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Spell translations the way they sound in English", Modifier.weight(1f))
                    Switch(vm.sounds, { vm.setSounds(it) }, Modifier.testTag("soundsSwitch"))
                }
                Text("It is a guide, not perfect. It only appears when you speak English.", style = MaterialTheme.typography.bodySmall)
                Text(Phonetic.KEY, style = MaterialTheme.typography.bodyMedium)
                if (!Phonetic.available(vm.theirs.ml)) Text("Not available for ${vm.theirs.name}.", color = MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text("Close") } },
    )
}

/** Offers the languages already on the phone; the rest are one tap further. */
@Composable
fun LangPicker(vm: CallViewModel, forMine: Boolean, modifier: Modifier) {
    val value = if (forMine) vm.mine else vm.theirs
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        OutlinedButton(onClick = { open = true }, Modifier.fillMaxWidth(), contentPadding = PaddingValues(8.dp)) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(if (forMine) "I speak" else "They speak", style = MaterialTheme.typography.labelSmall)
                Text(value.name, maxLines = 1)
            }
        }
        DropdownMenu(open, { open = false }) {
            LANGUAGES.filter { it.ml in vm.packs || it == value }.forEach { l ->
                DropdownMenuItem(text = { Text(l.name) }, onClick = { open = false; if (l != value) { if (forMine) vm.pickMine(l) else vm.pickTheirs(l) } })
            }
            HorizontalDivider()
            DropdownMenuItem(text = { Text("More languages…") }, onClick = { open = false; vm.openLanguages(forMine) })
        }
    }
}

@Composable
fun BubbleView(b: Bubble, sounds: Boolean, onTap: (() -> Unit)?) {
    val like = remember(b, sounds) { if (sounds && b.mine) LANGUAGES.firstOrNull { it.name == b.theirLang }?.let { Phonetic.of(b.translated, it.ml) } else null }
    val scheme = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth(), horizontalAlignment = if (b.mine) Alignment.End else Alignment.Start) {
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = if (b.mine) scheme.primaryContainer else scheme.secondaryContainer,
            modifier = Modifier.widthIn(max = 320.dp).testTag(if (b.mine) "mine" else "theirs").clickable(enabled = b.mine && onTap != null) { onTap?.invoke() },
        ) {
            Column(Modifier.padding(10.dp)) {
                Text(if (!b.mine) (if (b.byClaude) "Them · translated by Claude" else "Them") else (if (b.ai) "AI for you" else "You") + (if (onTap != null) " (tap to repeat)" else ""), style = MaterialTheme.typography.labelSmall)
                if (like != null) {
                    Text(like, Modifier.testTag("like"), style = if (onTap != null) MaterialTheme.typography.titleLarge else MaterialTheme.typography.bodyLarge)
                    Text("${b.theirLang}: ${b.translated}", style = MaterialTheme.typography.bodyMedium)
                    Text(b.original, style = MaterialTheme.typography.bodyMedium)
                } else if (b.mine && onTap != null && CallEarService.on) { // same phone: the user may need to read the translation out
                    Text(b.translated, style = MaterialTheme.typography.titleLarge)
                    Text(b.original, style = MaterialTheme.typography.bodyMedium)
                } else {
                    Text(if (b.mine) b.original else b.translated, style = MaterialTheme.typography.bodyLarge)
                    Text("${b.theirLang}: ${if (b.mine) b.translated else b.original}", style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }
}
