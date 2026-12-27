package com.example.callhelper

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.common.model.RemoteModelManager
import com.google.mlkit.nl.translate.TranslateRemoteModel
import java.util.Locale

/** [ml] is the translation code, [tag] what the phone's own speech and voice use. */
data class Lang(val name: String, val ml: String, val tag: String) {
    val locale: Locale get() = Locale.forLanguageTag(tag)
}

private val TAGS = mapOf(
    "en" to "en-GB", "de" to "de-DE", "es" to "es-ES", "fr" to "fr-FR", "it" to "it-IT", "pt" to "pt-PT", "pl" to "pl-PL", "tr" to "tr-TR",
    "nl" to "nl-NL", "ru" to "ru-RU", "uk" to "uk-UA", "cs" to "cs-CZ", "zh" to "zh-CN", "ja" to "ja-JP", "ko" to "ko-KR", "sv" to "sv-SE",
    "da" to "da-DK", "no" to "nb-NO", "fi" to "fi-FI", "el" to "el-GR", "hu" to "hu-HU", "ro" to "ro-RO", "hi" to "hi-IN", "he" to "he-IL",
    "vi" to "vi-VN", "th" to "th-TH", "id" to "id-ID", "tl" to "fil-PH",
)

/** Every language Google's on-phone translator has. */
val LANGUAGES: List<Lang> = ("af sq ar be bn bg ca zh hr cs da nl en eo et fi fr gl ka de el gu ht he hi hu is id ga it ja kn ko lv lt mk ms mt mr no fa " +
    "pl pt ro ru sk sl es sw sv tl ta te th tr uk ur vi cy").split(" ")
    .map { Lang(Locale(it).getDisplayLanguage(Locale.ENGLISH), it, TAGS[it] ?: it) }.sortedBy { it.name }

fun lang(code: String) = LANGUAGES.first { it.ml == code }
val ENGLISH = lang("en")
val GERMAN = lang("de")

/** Offline speech recognition for calls: model name and download size in MB. */
val SPEECH_MODELS: Map<String, Pair<String, Int>> = mapOf(
    "en" to ("vosk-model-small-en-us-0.15" to 40), "de" to ("vosk-model-small-de-0.15" to 45), "es" to ("vosk-model-small-es-0.42" to 39),
    "fr" to ("vosk-model-small-fr-0.22" to 41), "it" to ("vosk-model-small-it-0.22" to 48), "pt" to ("vosk-model-small-pt-0.3" to 31),
    "pl" to ("vosk-model-small-pl-0.22" to 50), "tr" to ("vosk-model-small-tr-0.3" to 35), "nl" to ("vosk-model-small-nl-0.22" to 39),
    "ru" to ("vosk-model-small-ru-0.22" to 45), "uk" to ("vosk-model-small-uk-v3-nano" to 73), "cs" to ("vosk-model-small-cs-0.4-rhasspy" to 44),
    "sv" to ("vosk-model-small-sv-rhasspy-0.15" to 289), "ca" to ("vosk-model-small-ca-0.4" to 42), "zh" to ("vosk-model-small-cn-0.22" to 42),
    "ja" to ("vosk-model-small-ja-0.22" to 48), "ko" to ("vosk-model-small-ko-0.22" to 82), "hi" to ("vosk-model-small-hi-0.22" to 42),
    "vi" to ("vosk-model-small-vn-0.4" to 32), "fa" to ("vosk-model-small-fa-0.42" to 53), "eo" to ("vosk-model-small-eo-0.42" to 42),
    "gu" to ("vosk-model-small-gu-0.42" to 100), "te" to ("vosk-model-small-te-0.42" to 58), "ka" to ("vosk-model-small-ka-0.42" to 45),
    "ar" to ("vosk-model-ar-mgb2-0.4" to 318),
)

/** Translation packs on this phone. English is built in. */
object Packs {
    private val manager get() = RemoteModelManager.getInstance()
    suspend fun downloaded(): Set<String> = manager.getDownloadedModels(TranslateRemoteModel::class.java).await().map { it.language }.toSet() + "en"
    suspend fun download(code: String) { manager.download(TranslateRemoteModel.Builder(code).build(), DownloadConditions.Builder().build()).await() }
    suspend fun delete(code: String) { manager.deleteDownloadedModel(TranslateRemoteModel.Builder(code).build()).await() }
}

@Composable
fun LanguagesScreen(vm: CallViewModel) {
    var search by remember { mutableStateOf("") }
    BackHandler { vm.closeLanguages() }
    LaunchedEffect(Unit) { vm.refreshPacks() }
    // Keep the order steady while this page is open, so rows do not jump when a download finishes.
    val first = remember { vm.packs }
    val list = remember(search, first) {
        LANGUAGES.filter { it.name.contains(search.trim(), ignoreCase = true) }.sortedBy { if (it.ml in first) 0 else 1 }
    }
    Column(Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(if (vm.pickingMine) "What do you speak?" else "What do they speak?", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
            TextButton(onClick = { vm.closeLanguages() }) { Text("Close") }
        }
        OutlinedTextField(search, { search = it }, Modifier.fillMaxWidth().testTag("langSearch"), singleLine = true, label = { Text("Search ${LANGUAGES.size} languages") })
        if (vm.packError.isNotBlank()) Text(vm.packError, color = MaterialTheme.colorScheme.error)
        LazyColumn(Modifier.weight(1f).fillMaxWidth().testTag("langList"), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            items(list, key = { it.ml }) { l -> LanguageRow(vm, l) }
        }
    }
}

@Composable
private fun LanguageRow(vm: CallViewModel, l: Lang) {
    val text = l.ml in vm.packs
    val model = SPEECH_MODELS[l.ml]
    val speech = l.ml in vm.speechPacks
    val progress = vm.packProgress[l.ml]
    val inUse = l == vm.mine || l == vm.theirs
    Surface(shape = RoundedCornerShape(12.dp), color = if (inUse) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f), modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(l.name, style = MaterialTheme.typography.titleMedium)
                Text(
                    progress ?: when {
                        text && (speech || model == null) -> if (model == null) "Downloaded. Text only: can't be heard during calls" else "Downloaded"
                        model == null -> "About 30 MB. Text only: can't be heard during calls"
                        text -> "Still needs speech for calls, ${model.second} MB"
                        else -> "About ${30 + model.second} MB"
                    },
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            if (progress != null) CircularProgressIndicator(Modifier.padding(8.dp).size(24.dp))
            else {
                if (!text || (model != null && !speech)) TextButton(onClick = { vm.downloadLanguage(l) }) { Text("Download") }
                else if (!inUse && l != ENGLISH) TextButton(onClick = { vm.deleteLanguage(l) }) { Text("Delete") }
                if (text) { if (inUse) Text("In use", Modifier.padding(horizontal = 12.dp), style = MaterialTheme.typography.labelLarge) else Button(onClick = { vm.useLanguage(l) }) { Text("Use") } }
            }
        }
    }
}
