package com.example.callhelper

import android.content.Context
import android.util.AtomicFile
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.DateFormat
import java.util.Date

/** One conversation. [id] is the time it started. */
data class Talk(
    val id: Long, val name: String, val number: String, val scenario: String,
    val mine: String, val theirs: String, val lines: List<Bubble>,
) {
    val title get() = name.ifBlank { number.ifBlank { scenario } }
    val whenText: String get() = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(id))
}

/** Saved talks: text only, in the app's private storage. Not backed up and not sent anywhere. */
class HistoryStore(context: Context) {
    private val file = AtomicFile(File(context.filesDir, "talks.json"))

    fun load(): List<Talk> = try {
        val arr = JSONArray(String(file.readFully()))
        List(arr.length()) { i ->
            val o = arr.getJSONObject(i); val l = o.getJSONArray("lines")
            Talk(
                o.getLong("id"), o.optString("name"), o.optString("number"), o.optString("scenario"), o.optString("mine"), o.optString("theirs"),
                List(l.length()) { n -> l.getJSONObject(n).let { Bubble(it.getBoolean("me"), it.getString("said"), it.getString("means"), o.optString("theirs"), it.optBoolean("ai")) } },
            )
        }
    } catch (e: Exception) { emptyList() }

    fun save(talks: List<Talk>) {
        val arr = JSONArray()
        talks.forEach { t ->
            val lines = JSONArray()
            t.lines.forEach { lines.put(JSONObject().put("me", it.mine).put("said", it.original).put("means", it.translated).put("ai", it.ai)) }
            arr.put(JSONObject().put("id", t.id).put("name", t.name).put("number", t.number).put("scenario", t.scenario).put("mine", t.mine).put("theirs", t.theirs).put("lines", lines))
        }
        val out = file.startWrite()
        try { out.write(arr.toString().toByteArray()); file.finishWrite(out) } catch (e: Exception) { file.failWrite(out) }
    }
}

@Composable
fun HistoryScreen(vm: CallViewModel) {
    var openId by remember { mutableStateOf<Long?>(null) }
    var confirm by remember { mutableStateOf<(() -> Unit)?>(null) }
    val talk = vm.talks.firstOrNull { it.id == openId }
    BackHandler { if (talk != null) openId = null else vm.historyOpen = false }

    Column(Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(talk?.title ?: "Previous talks", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            TextButton(onClick = { if (talk != null) openId = null else vm.historyOpen = false }) { Text(if (talk != null) "Back" else "Close") }
        }
        if (talk == null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Save new talks (text only, on this phone)", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                Switch(vm.keepHistory, { vm.setKeepHistory(it) })
            }
            LazyColumn(Modifier.weight(1f).fillMaxWidth().testTag("talks"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (vm.talks.isEmpty()) item { Text("Nothing here yet. Your next talk will show up here.", style = MaterialTheme.typography.bodyMedium) }
                items(vm.talks, key = { it.id }) { t ->
                    Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.secondaryContainer, modifier = Modifier.fillMaxWidth().clickable { openId = t.id }) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(t.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(listOf(t.whenText, t.scenario.takeIf { it != t.title }, t.theirs).filterNotNull().joinToString(" · "), style = MaterialTheme.typography.bodySmall)
                            t.lines.lastOrNull()?.let {
                                Text((if (it.mine) "You: ${it.original}" else "Them: ${it.translated}"), style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
            if (vm.talks.isNotEmpty()) TextButton(onClick = { confirm = { vm.deleteAllTalks() } }) { Text("Delete all") }
        } else {
            Text(listOf(talk.whenText, talk.number.takeIf { it.isNotBlank() && it != talk.title }).filterNotNull().joinToString(" · "), style = MaterialTheme.typography.bodyMedium)
            LazyColumn(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                items(talk.lines) { BubbleView(it, vm.sounds && talk.mine == ENGLISH.name, null) }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = { val id = talk.id; confirm = { openId = null; vm.deleteTalk(id) } }) { Text("Delete") }
                Spacer(Modifier.weight(1f))
                if (talk.number.isNotBlank()) Button(
                    onClick = { vm.callAgain(talk) }, colors = ButtonDefaults.buttonColors(containerColor = CallGreen, contentColor = Color.White),
                ) { Text("Call again") }
            }
        }
    }
    confirm?.let { act ->
        AlertDialog(
            onDismissRequest = { confirm = null },
            title = { Text(if (talk != null) "Delete this talk?" else "Delete all talks?") },
            text = { Text("This cannot be undone.") },
            confirmButton = { TextButton(onClick = { confirm = null; act() }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text("Keep") } },
        )
    }
}
