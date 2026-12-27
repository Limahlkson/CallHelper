package com.example.callhelper

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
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
import androidx.compose.foundation.verticalScroll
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
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    internal val vm: CallViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContent { MaterialTheme { Surface(Modifier.fillMaxSize()) { Screen(vm) } } }
    }
}

@Composable
private fun Screen(vm: CallViewModel) {
    val mic = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) vm.listen() else vm.status = "Allow the microphone so the app can hear the other person."
    }
    val focus = LocalFocusManager.current
    var menu by remember { mutableStateOf(false) }
    var settings by remember { mutableStateOf(false) }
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
            TextButton(onClick = { vm.newCall() }) { Text("New call") }
            Box {
                TextButton(onClick = { menu = true }, Modifier.testTag("menu")) { Text("Menu") }
                DropdownMenu(menu, { menu = false }) {
                    DropdownMenuItem(
                        text = { Text(if (CallEarService.on) "Calls on this phone: on" else "Use for calls on this phone") },
                        onClick = { menu = false; vm.askSetup = true },
                    )
                    DropdownMenuItem(
                        text = { Text(if (vm.hasKey) "AI hints: on" else "Add API key") },
                        onClick = { menu = false; vm.clearKeyStatus(); settings = true },
                    )
                }
            }
        }

        if (setup) Row(verticalAlignment = Alignment.CenterVertically) {
            LangPicker("I speak", vm.mine, Modifier.weight(1f)) { vm.pickMine(it) }
            TextButton(onClick = { vm.swapLanguages() }) { Text("Swap") }
            LangPicker("They speak", vm.theirs, Modifier.weight(1f)) { vm.pickTheirs(it) }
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

        if (vm.preparing) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
            Text("Getting ${vm.mine.name} and ${vm.theirs.name} ready. The first time downloads language packs.", style = MaterialTheme.typography.bodySmall)
        }
        if (vm.info.isNotBlank()) Text(vm.info, style = MaterialTheme.typography.bodyMedium)
        if (vm.status.isNotBlank()) {
            Text(vm.status, Modifier.testTag("status"), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
        }

        LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = list, reverseLayout = vm.bubbles.isNotEmpty(), verticalArrangement = if (vm.bubbles.isEmpty()) Arrangement.Top else Arrangement.spacedBy(6.dp, Alignment.Bottom)) {
            // Newest at the bottom, always in view.
            if (vm.partial.isNotBlank()) item { Text("${vm.partial}…", style = MaterialTheme.typography.bodyMedium) }
            if (vm.bubbles.isEmpty()) item {
                Text(
                    if (CallEarService.on) "Start the call, turn on speaker, then come back here and tap Listen. Tap a phrase to translate it, and read it aloud if they can't hear the app."
                    else "To use this during a call on this phone, open Menu and choose Use for calls on this phone. Or make the call on another phone, on speaker, next to this one.",
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            items(vm.bubbles.reversed()) { b -> BubbleView(b) { vm.repeatAloud(b) } }
        }

        if (roomy && vm.hints.isNotEmpty()) {
            Text("Say next", style = MaterialTheme.typography.labelLarge)
            vm.hints.forEach { p ->
                OutlinedButton(
                    onClick = { vm.tap(p) }, enabled = !vm.busy, shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    modifier = Modifier.fillMaxWidth().testTag("hint"),
                ) { Text(p.text, Modifier.fillMaxWidth(), maxLines = 2, overflow = TextOverflow.Ellipsis) }
            }
        }
        if (roomy && vm.phrases.isNotEmpty()) {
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
            modifier = Modifier.fillMaxWidth().height(56.dp).testTag("listen"),
        ) { Text(if (vm.listening) "Listening… tap to stop" else "Listen to them (${vm.theirs.name})") }
    }
    }

    if (settings) KeyDialog(vm) { settings = false }
    if (vm.askSetup) CallSetupDialog(vm) { vm.askSetup = false }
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
        placeholder = { Text("Type in ${vm.mine.name}") }, maxLines = 3,
    )
}

@Composable
private fun CallSetupDialog(vm: CallViewModel, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    LaunchedEffect(CallEarService.on) { if (CallEarService.on) vm.prepareEar() }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Calls on this phone") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (CallEarService.on) {
                    Text("Switched on. During a call: turn on speaker, open Call Helper and tap Listen.", Modifier.testTag("earOn"))
                    if (vm.info.isNotBlank()) Text(vm.info)
                    if (!vm.ear.isDownloaded(vm.theirs) && vm.info.isBlank())
                        TextButton(onClick = { scope.launch { vm.prepareEar() } }) { Text("Download ${vm.theirs.name} speech") }
                } else {
                    Text("Android only lets an app hear during a call if you switch it on under Accessibility.")
                    Text("1. Open Accessibility, find Call Helper (often under Downloaded apps) and switch it on.")
                    OutlinedButton(onClick = { ctx.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }) { Text("Open Accessibility") }
                    Text("2. If it says Restricted setting: open App info, tap the three dots at the top, choose Allow restricted settings, then do step 1 again.")
                    OutlinedButton(onClick = {
                        ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", ctx.packageName, null)))
                    }) { Text("Open App info") }
                }
                Text("Tell the other person you are using a translation app. No audio is saved.", style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text("Close") } },
    )
}

@Composable
private fun KeyDialog(vm: CallViewModel, onClose: () -> Unit) {
    var key by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("AI reply hints") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    if (vm.hasKey) "A key is saved on this phone. Paste a new one to replace it."
                    else "Paste a Claude API key to get smarter hints. It is stored encrypted on this phone. The app works without one."
                )
                Text("With a key, the text of the conversation is sent to Anthropic to write the hints.", style = MaterialTheme.typography.bodySmall)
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
private fun LangPicker(label: String, value: Lang, modifier: Modifier, onPick: (Lang) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        OutlinedButton(onClick = { open = true }, Modifier.fillMaxWidth(), contentPadding = PaddingValues(8.dp)) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(label, style = MaterialTheme.typography.labelSmall)
                Text(value.name, maxLines = 1)
            }
        }
        DropdownMenu(open, { open = false }) {
            LANGUAGES.forEach { l -> DropdownMenuItem(text = { Text(l.name) }, onClick = { open = false; onPick(l) }) }
        }
    }
}

@Composable
private fun BubbleView(b: Bubble, onTap: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth(), horizontalAlignment = if (b.mine) Alignment.End else Alignment.Start) {
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = if (b.mine) scheme.primaryContainer else scheme.secondaryContainer,
            modifier = Modifier.widthIn(max = 320.dp).testTag(if (b.mine) "mine" else "theirs").clickable(enabled = b.mine, onClick = onTap),
        ) {
            Column(Modifier.padding(10.dp)) {
                Text(if (b.mine) "You (tap to repeat)" else "Them", style = MaterialTheme.typography.labelSmall)
                if (b.mine && CallEarService.on) { // same phone: the user may need to read the translation out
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
