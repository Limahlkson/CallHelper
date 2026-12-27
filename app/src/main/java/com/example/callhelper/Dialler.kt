package com.example.callhelper

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

val CallGreen = Color(0xFF1B7F3B)

@Composable
fun DialScreen(vm: CallViewModel) {
    val ctx = LocalContext.current
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { r ->
        if (r.values.all { it }) vm.placeCall() else vm.dialNote = "Allow Phone so the app can dial. You can do that in Menu, Setup helper."
    }
    val askContacts = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) vm.contactsOpen = true else vm.dialNote = "Allow Contacts to pick from your phone book. You can do that in the phone's settings for Call Helper."
    }
    BackHandler { vm.dialOpen = false }

    Column(Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("New call", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
            TextButton(onClick = {
                if (ctx.allowed(android.Manifest.permission.READ_CONTACTS)) vm.contactsOpen = true else askContacts.launch(android.Manifest.permission.READ_CONTACTS)
            }) { Text("Contacts") }
            TextButton(onClick = { vm.dialOpen = false }) { Text("Close") }
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                SCENARIOS.forEachIndexed { i, s ->
                    FilterChip(selected = vm.scenarioIndex == i, onClick = { vm.pickScenario(i) }, label = { Text(s.title) })
                }
            }
            ModeRow(vm)
            Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.secondaryContainer) {
                Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            vm.mapsQuery, { vm.mapsQuery = it }, Modifier.weight(1f).testTag("mapsQuery"), singleLine = true,
                            label = { Text("Find a business") }, placeholder = { Text(vm.scenario.mapsSearch) },
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(onSearch = { vm.openMaps(ctx) }),
                        )
                        Button(onClick = { vm.openMaps(ctx) }) { Text("Maps") }
                    }
                    Text("In Google Maps, tap Call and turn on speaker: Call Helper opens by itself. Or copy the number and come back: it fills in here.", style = MaterialTheme.typography.bodySmall)
                }
            }
            if (vm.dialNote.isNotBlank()) Text(vm.dialNote, Modifier.testTag("dialNote"), style = MaterialTheme.typography.bodyMedium)
            if (!CallEarService.on) Row(verticalAlignment = Alignment.CenterVertically) {
                Text("The app cannot hear calls yet.", Modifier.weight(1f), color = MaterialTheme.colorScheme.error)
                TextButton(onClick = { vm.dialOpen = false; vm.askSetup = true }) { Text("Finish setup") }
            }

            if (vm.placeName.isNotBlank()) Text(vm.placeName, Modifier.fillMaxWidth(), textAlign = TextAlign.Center, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { vm.pasteNumber() }) { Text("Paste") }
                Text(
                    vm.number.ifBlank { "Number" }, Modifier.weight(1f).testTag("number"), textAlign = TextAlign.Center, maxLines = 1,
                    style = MaterialTheme.typography.headlineSmall,
                    color = if (vm.number.isBlank()) MaterialTheme.colorScheme.outline else MaterialTheme.colorScheme.onSurface,
                )
                TextButton(onClick = { vm.number = vm.number.dropLast(1); if (vm.number.isEmpty()) vm.placeName = "" }, enabled = vm.number.isNotEmpty()) { Text("Delete") }
            }
            listOf("123", "456", "789", "+0").forEach { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    row.forEach { k ->
                        FilledTonalButton(
                            onClick = { if (k != '+' || vm.number.isEmpty()) vm.number += k },
                            Modifier.weight(if (k == '0') 2f else 1f).height(52.dp).testTag("key$k"), shape = RoundedCornerShape(12.dp),
                        ) { Text(k.toString(), style = MaterialTheme.typography.titleLarge) }
                    }
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = { if (ctx.allowed(*PHONE_PERMISSIONS)) vm.placeCall() else ask.launch(PHONE_PERMISSIONS) },
                enabled = vm.number.length >= 3, colors = ButtonDefaults.buttonColors(containerColor = CallGreen, contentColor = Color.White),
                modifier = Modifier.weight(1.4f).height(56.dp).testTag("call"),
            ) { Text("Call with speaker on", textAlign = TextAlign.Center) }
            if (vm.whatsApp) OutlinedButton(
                onClick = { vm.whatsAppCall(ctx) }, enabled = vm.number.length >= 6,
                modifier = Modifier.weight(1f).height(56.dp).testTag("whatsapp"),
            ) { Text("WhatsApp") }
        }
        if (vm.whatsApp) Text("On WhatsApp, turn on speaker once it rings: Call Helper then opens by itself.", style = MaterialTheme.typography.bodySmall)
    }
}
