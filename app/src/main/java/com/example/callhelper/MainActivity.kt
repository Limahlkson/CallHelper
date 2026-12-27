package com.example.callhelper

import android.Manifest
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

class MainActivity : ComponentActivity() {
    private val vm: CallViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { MaterialTheme { Surface(Modifier.fillMaxSize()) { Screen(vm) } } }
    }
}

@Composable
private fun Screen(vm: CallViewModel) {
    val micPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) vm.listen() else vm.status = "Microphone permission is needed to hear the other person."
    }
    var typed by remember { mutableStateOf("") }
    val listState = rememberLazyListState()
    LaunchedEffect(vm.bubbles.size) { if (vm.bubbles.isNotEmpty()) listState.animateScrollToItem(vm.bubbles.lastIndex) }

    Column(Modifier.fillMaxSize().systemBarsPadding().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        // Languages
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            LangPicker("I speak", vm.mine, Modifier.weight(1f)) { vm.pickMine(it) }
            TextButton(onClick = { vm.swapLanguages() }) { Text("⇄") }
            LangPicker("They speak", vm.theirs, Modifier.weight(1f)) { vm.pickTheirs(it) }
        }

        // Scenarios
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            SCENARIOS.forEachIndexed { i, s ->
                FilterChip(selected = vm.scenarioIndex == i, onClick = { vm.pickScenario(i) }, label = { Text(s.title) })
            }
        }
        if (vm.scenario.title == "Custom") {
            OutlinedTextField(
                value = vm.customGoal, onValueChange = { vm.customGoal = it },
                label = { Text("What is this call about?") }, modifier = Modifier.fillMaxWidth(), singleLine = true,
            )
        }

        if (vm.status.isNotBlank()) Text(vm.status, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)

        // Conversation
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = listState, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (vm.bubbles.isEmpty()) item {
                Text("Tap a phrase below, or type your own. Put the call on speaker, then tap Listen when they talk.",
                    style = MaterialTheme.typography.bodyMedium)
            }
            items(vm.bubbles) { b -> BubbleView(b, vm.mine, vm.theirs) }
        }

        // Hints / phrases
        val chips = if (vm.hints.isNotEmpty()) vm.hints.toList() else vm.phrases.toList()
        Text(if (vm.hints.isNotEmpty()) "Suggested next:" else "Phrases:", style = MaterialTheme.typography.labelMedium)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            chips.forEach { p -> SuggestionChip(onClick = { vm.say(p) }, label = { Text(p) }) }
        }

        // Input row
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedTextField(
                value = typed, onValueChange = { typed = it }, modifier = Modifier.weight(1f),
                placeholder = { Text("Type in ${vm.mine.name}…") }, singleLine = true,
            )
            Button(onClick = { vm.say(typed); typed = "" }, enabled = typed.isNotBlank() && !vm.busy) { Text("Say") }
        }
        Button(
            onClick = { if (vm.listening) vm.stopListening() else micPermission.launch(Manifest.permission.RECORD_AUDIO) },
            modifier = Modifier.fillMaxWidth().height(56.dp),
        ) { Text(if (vm.listening) "Listening… tap to stop" else "🎤 Listen to ${vm.theirs.name}") }
    }
}

@Composable
private fun LangPicker(label: String, value: Lang, modifier: Modifier, onPick: (Lang) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        OutlinedButton(onClick = { open = true }, Modifier.fillMaxWidth()) { Text("$label: ${value.name}", maxLines = 1) }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            LANGUAGES.forEach { l -> DropdownMenuItem(text = { Text(l.name) }, onClick = { open = false; onPick(l) }) }
        }
    }
}

@Composable
private fun BubbleView(b: Bubble, mine: Lang, theirs: Lang) {
    val align = if (b.mine) Alignment.End else Alignment.Start
    Column(Modifier.fillMaxWidth(), horizontalAlignment = align) {
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = if (b.mine) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.secondaryContainer,
            modifier = Modifier.widthIn(max = 320.dp),
        ) {
            Column(Modifier.padding(10.dp)) {
                // Show both: what was said in their language and what it means in mine.
                if (b.mine) {
                    Text(b.original, style = MaterialTheme.typography.bodyLarge)
                    Text("${theirs.name}: ${b.translated}", style = MaterialTheme.typography.bodySmall)
                } else {
                    Text(b.translated, style = MaterialTheme.typography.bodyLarge)
                    Text("${theirs.name}: ${b.original}", style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}
