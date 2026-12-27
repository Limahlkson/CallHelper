package com.example.callhelper

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

val PHONE_PERMISSIONS = arrayOf(Manifest.permission.CALL_PHONE, Manifest.permission.ANSWER_PHONE_CALLS)

fun Context.allowed(vararg permissions: String) =
    permissions.all { checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }

/** Opens the first of [intents] that exists. From a screen it stays in our own task, so Back returns here
 *  and Settings never shows the page it was left on last time. */
fun Context.openFirst(vararg intents: Intent): Boolean = intents.any { i ->
    runCatching { startActivity(if (this is Activity) i else i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess
}

private fun Context.appInfo() = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null))

private fun Context.openAccessibility() {
    CallEarService.returnWhenOn = true
    // Asks Settings to highlight our entry; harmless where it is not supported.
    val me = ComponentName(this, CallEarService::class.java).flattenToString()
    openFirst(
        Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
            .putExtra(":settings:fragment_args_key", me)
            .putExtra(":settings:show_fragment_args", Bundle().apply { putString(":settings:fragment_args_key", me) }),
        Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS),
    )
}

private class Step(val title: String, val done: Boolean, val optional: Boolean = false, val body: @Composable () -> Unit)

@SuppressLint("BatteryLife") // not a Play Store app
@Composable
fun SetupScreen(vm: CallViewModel) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    // Settings are changed outside the app, so look again every second while this is open.
    var tick by remember { mutableStateOf(0) }
    LaunchedEffect(Unit) { while (true) { delay(1000); tick++ } }
    var denied by remember { mutableStateOf("") }
    val askMic = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { denied = if (it) "" else "mic"; tick++ }
    val askPhone = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { r ->
        denied = if (r.values.all { it }) "" else "phone"; tick++
    }
    var opened by remember { mutableStateOf<String?>(null) }
    BackHandler { vm.finishSetup() }

    val steps = remember(tick, denied, vm.mine, vm.theirs, vm.preparing, vm.info, vm.micTesting, vm.micHeard, vm.level, vm.phonePrepDone, vm.triedAccessibility, vm.knowsMyVoice, CallEarService.on) {
        val speech = vm.ear.ready(vm.mine) && vm.ear.ready(vm.theirs)
        val missing = listOf(vm.mine, vm.theirs).filterNot { vm.ear.ready(it) }
        val battery = ctx.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(ctx.packageName)
        listOfNotNull(
            Step("Languages and downloads", vm.translationReady && speech) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    LangPicker(vm, true, Modifier.weight(1f))
                    LangPicker(vm, false, Modifier.weight(1f))
                }
                Text(if (vm.translationReady) "Translation: ready" else if (vm.preparing) "Translation: downloading…" else "Translation: not downloaded")
                Text(if (speech) "Speech: ready" else vm.info.ifBlank { "${missing.joinToString(" and ") { it.name }} speech: not downloaded (${missing.sumOf { SPEECH_MODELS.getValue(it.ml).second }} MB)" })
                if (!vm.ear.hasModel(vm.theirs)) Text("${vm.theirs.name} can be translated, but not heard during calls.", color = MaterialTheme.colorScheme.error)
                if (vm.preparing || (!speech && vm.info.isNotBlank())) LinearProgressIndicator(Modifier.fillMaxWidth())
                else if (!speech || !vm.translationReady) Button(onClick = {
                    if (!vm.translationReady) vm.retry()
                    scope.launch { vm.prepareSpeech() }
                }) { Text("Download") }
            },
            Step("Microphone", ctx.allowed(Manifest.permission.RECORD_AUDIO)) {
                Text("So the app can hear the other person. No audio is saved.")
                if (denied == "mic") Text("It was refused. Open App info, then Permissions, and allow the microphone.")
                Button(onClick = { if (denied == "mic") ctx.openFirst(ctx.appInfo()) else askMic.launch(Manifest.permission.RECORD_AUDIO) }) {
                    Text(if (denied == "mic") "Open App info" else "Allow microphone")
                }
            },
            Step("Phone calls", ctx.allowed(*PHONE_PERMISSIONS)) {
                Text("So you can dial and hang up from inside the app.")
                if (denied == "phone") Text("It was refused. Open App info, then Permissions, and allow Phone.")
                Button(onClick = { if (denied == "phone") ctx.openFirst(ctx.appInfo()) else askPhone.launch(PHONE_PERMISSIONS) }) {
                    Text(if (denied == "phone") "Open App info" else "Allow phone calls")
                }
            },
            Step("Hear calls on this phone", CallEarService.on) {
                if (CallEarService.on) Text("Switched on. If it ever turns itself off, come back here.")
                else if (!vm.triedAccessibility || Build.VERSION.SDK_INT < 33) {
                    Text("Open Accessibility, tap Call Helper (it may be under Downloaded apps) and switch it on. You will come straight back here.")
                    if (Build.VERSION.SDK_INT >= 33) Text("If Android says Restricted setting, that is expected. Come back here and the next part appears.")
                    Text("Android then warns about full control. It shows the same warning for every app of this kind. Call Helper is built so it cannot read your screen.")
                    Text("Do this before a call. Newer Android versions refuse it during one.")
                    Button(onClick = { ctx.openAccessibility(); vm.triedAccessibility = true }) { Text("Open Accessibility") }
                } else {
                    // Android does not tell an app that it is restricted, so offer the way out whenever it is still off.
                    Text("Still off. If Android said Restricted setting, unblock it first:")
                    Text("1. Open App info, tap the three dots at the top right and choose Allow restricted settings.")
                    Button(onClick = { ctx.openFirst(ctx.appInfo()) }) { Text("Open App info") }
                    Text("2. Open Accessibility again, tap Call Helper and switch it on.")
                    Button(onClick = { ctx.openAccessibility() }) { Text("Open Accessibility") }
                    Text("No three dots? They only appear after Android has refused once in step 2.", style = MaterialTheme.typography.bodySmall)
                }
            },
            Step("Teach it your voice", vm.knowsMyVoice, optional = true) {
                Text(if (vm.knowsMyVoice) "It knows your voice." else "Read four short sentences, so it can tell you apart from the other person without any buttons.")
                Button(onClick = { vm.openTraining() }, enabled = speech && ctx.allowed(Manifest.permission.RECORD_AUDIO)) { Text(if (vm.knowsMyVoice) "Teach it again" else "Start") }
            },
            Step("${vm.theirs.name} voice", vm.hasVoice(), optional = true) {
                if (vm.hasVoice()) {
                    Text("The app can speak ${vm.theirs.name} for you.")
                    OutlinedButton(onClick = { vm.testVoice() }) { Text("Play a test") }
                } else {
                    Text("No ${vm.theirs.name} voice found. Without it, the app shows the sentence for you to read out.")
                    Button(onClick = { ctx.openFirst(Intent("com.android.settings.TTS_SETTINGS"), Intent(Settings.ACTION_SETTINGS)) }) { Text("Open voice settings") }
                }
            },
            Step("Keep it running", battery, optional = true) {
                Text("Stops the phone from closing the app in the middle of a call.")
                if (!battery) Button(onClick = {
                    ctx.openFirst(
                        Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.fromParts("package", ctx.packageName, null)),
                        Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS),
                    )
                }) { Text("Allow") }
            },
            if (!vm.isVivo) null else Step("iQOO and vivo settings", vm.phonePrepDone, optional = true) {
                Text("These phones have two extra switches. The app cannot check them, so tick this off yourself.")
                Text("1. Autostart: switch on Call Helper, so the phone does not turn off Accessibility.")
                OutlinedButton(onClick = {
                    ctx.openFirst(
                        Intent().setClassName("com.vivo.permissionmanager", "com.vivo.permissionmanager.activity.BgStartUpManagerActivity"),
                        Intent().setClassName("com.iqoo.secure", "com.iqoo.secure.ui.phoneoptimize.BgStartUpManager"),
                        ctx.appInfo(),
                    )
                }) { Text("Open Autostart") }
                Text("2. In App info, under Permissions, allow background pop-ups if it is listed. That lets the app come back to the front when a call starts.")
                OutlinedButton(onClick = { ctx.openFirst(ctx.appInfo()) }) { Text("Open App info") }
                Button(onClick = { vm.markPhonePrepDone() }) { Text("I have done this") }
            },
            Step("Microphone test", vm.micHeard, optional = true) {
                Text(if (vm.micHeard) "It heard you." else if (vm.micTesting) "Say something now…" else "Tap Test and say something. The bar should move.")
                if (vm.micTesting) LinearProgressIndicator({ vm.level }, Modifier.fillMaxWidth())
                else Button(onClick = { vm.testMic() }, enabled = vm.ear.isDownloaded(vm.theirs) && ctx.allowed(Manifest.permission.RECORD_AUDIO)) { Text("Test") }
            },
        )
    }
    val needed = steps.filter { !it.optional }
    val allDone = needed.all { it.done }
    val open = opened ?: steps.firstOrNull { !it.done && !it.optional }?.title ?: steps.firstOrNull { !it.done }?.title

    Column(Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Setup", style = MaterialTheme.typography.headlineSmall)
        Text(
            if (allDone) "Everything it needs is ready. The rest is optional." else "${needed.count { it.done }} of ${needed.size} needed steps done.",
            Modifier.testTag("setupProgress"),
        )
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            steps.forEachIndexed { i, s ->
                StepCard(i + 1, s, s.title == open) { opened = if (opened == s.title) null else s.title }
            }
        }
        LaunchedEffect(steps.count { it.done }) { opened = null } // something was finished: move on to the next one
        Button(onClick = { vm.finishSetup() }, Modifier.fillMaxWidth().height(52.dp).testTag("setupFinish")) {
            Text(if (allDone) "Start using Call Helper" else "Skip for now")
        }
    }
}

@Composable
private fun StepCard(number: Int, s: Step, open: Boolean, onTap: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth(),
        color = if (open) scheme.secondaryContainer else scheme.surfaceVariant.copy(alpha = 0.5f),
    ) {
        Column {
            Row(Modifier.fillMaxWidth().clickable(onClick = onTap).padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Surface(shape = CircleShape, color = if (s.done) scheme.primary else scheme.surface, modifier = Modifier.size(28.dp)) {
                    Box(contentAlignment = Alignment.Center) { Text(if (s.done) "✓" else "$number", style = MaterialTheme.typography.labelLarge) }
                }
                Text(s.title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                Text(if (s.done) "Done" else if (s.optional) "Optional" else "Needed", style = MaterialTheme.typography.labelMedium)
            }
            if (open) Column(Modifier.padding(start = 12.dp, end = 12.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { s.body() }
        }
    }
}
