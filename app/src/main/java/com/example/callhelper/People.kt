package com.example.callhelper

import android.Manifest
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/** Who talks: the user, the AI, or the user with the app prompting. Can be changed in the middle of a call. */
@Composable
fun ModeRow(vm: CallViewModel) {
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Mode.entries.forEach { m -> FilterChip(vm.mode == m, { vm.chooseMode(m) }, { Text(m.title) }, Modifier.testTag("mode${m.name}")) }
    }
    if (vm.mode == Mode.AI) Row(verticalAlignment = Alignment.CenterVertically) {
        Text(vm.details.summary.ifBlank { "The AI needs your details first." }, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
        TextButton(onClick = { vm.detailsOpen = true }) { Text(if (vm.details.summary.isBlank()) "Add details" else "Change") }
    }
}

@Composable
fun DetailsScreen(vm: CallViewModel) {
    var d by remember { mutableStateOf(vm.details) }
    BackHandler { vm.detailsOpen = false }
    Column(Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Your details", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
            TextButton(onClick = { vm.detailsOpen = false }) { Text("Close") }
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("These fill in your phrases, and are all the AI may tell them. Leave out what you don't want said.", style = MaterialTheme.typography.bodyMedium)
            Field("Name for the booking", d.name, "name") { d = d.copy(name = it) }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Field("People", d.people, "people", Modifier.weight(1f), KeyboardType.Number) { d = d.copy(people = it.filter { c -> c.isDigit() }.take(3)) }
                Field("Time, like 7:30 pm", d.time, "time", Modifier.weight(1.6f)) { d = d.copy(time = it) }
            }
            Field("Day, like tomorrow or Friday", d.day, "day") { d = d.copy(day = it) }
            Field("Phone number", d.phone, "phone", type = KeyboardType.Phone) { d = d.copy(phone = it) }
            Field("Anything else, like a nut allergy", d.notes, "notes") { d = d.copy(notes = it) }
            Text(
                if (vm.hasKey) "The AI starts by saying that it is an automated assistant. It asks you before agreeing to another time, a price or a payment. The conversation is sent to Anthropic to work out the answers."
                else "Without an API key the AI can only introduce itself, ask for the booking and answer simple questions such as how many people, what time and what name. For real conversations, add a key under Menu, Add API key.",
                style = MaterialTheme.typography.bodySmall,
            )
        }
        Button(onClick = { vm.saveDetails(d) }, Modifier.fillMaxWidth().height(52.dp).testTag("saveDetails")) { Text("Save") }
    }
}

@Composable
private fun Field(label: String, value: String, tag: String, modifier: Modifier = Modifier.fillMaxWidth(), type: KeyboardType = KeyboardType.Text, onChange: (String) -> Unit) {
    OutlinedTextField(value, onChange, modifier.testTag("d_$tag"), label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = type))
}

@Composable
fun TrainingScreen(vm: CallViewModel) {
    val mic = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { if (it) vm.startTraining() }
    BackHandler { vm.closeTraining() }
    val done = vm.trainLines.isNotEmpty() && vm.trainStep == vm.trainLines.size
    Column(Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Teach it your voice", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
            TextButton(onClick = { vm.closeTraining() }) { Text("Close") }
        }
        if (vm.trainStep in vm.trainLines.indices) {
            Text("Sentence ${vm.trainStep + 1} of ${vm.trainLines.size}. Read this out:", style = MaterialTheme.typography.bodyLarge)
            Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.secondaryContainer, modifier = Modifier.fillMaxWidth()) {
                Text(vm.trainLines[vm.trainStep], Modifier.padding(20.dp).testTag("trainLine"), style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
            }
            LinearProgressIndicator({ vm.level }, Modifier.fillMaxWidth())
        } else {
            Text(
                if (done) "Done. The app now knows your voice." else if (vm.knowsMyVoice) "The app already knows your voice. You can teach it again if it mixes you up."
                else "Read four short sentences, so the app can tell you apart from the person on the phone. Hold the phone the way you do during a call on speaker.",
                style = MaterialTheme.typography.bodyLarge,
            )
            Text("It keeps a set of numbers that describe your voice, on this phone only. No recording is kept.", style = MaterialTheme.typography.bodySmall)
        }
        if (vm.info.isNotBlank()) Text(vm.info)
        if (vm.trainNote.isNotBlank()) Text(vm.trainNote, color = MaterialTheme.colorScheme.error)
        Spacer(Modifier.weight(1f))
        if (vm.knowsMyVoice && vm.trainStep !in vm.trainLines.indices) TextButton(onClick = { vm.forgetVoice() }) { Text("Forget my voice") }
        if (done) Button(onClick = { vm.closeTraining() }, Modifier.fillMaxWidth().height(52.dp)) { Text("Done") }
        else if (vm.trainStep !in vm.trainLines.indices) Button(onClick = { mic.launch(Manifest.permission.RECORD_AUDIO) }, Modifier.fillMaxWidth().height(52.dp).testTag("trainStart")) { Text("Start") }
    }
}
