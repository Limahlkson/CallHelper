package com.example.callhelper

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.provider.ContactsContract.Data
import android.telephony.PhoneNumberUtils
import android.telephony.TelephonyManager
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class PhoneEntry(val name: String, val number: String, val onWhatsApp: Boolean)

/** Reads the phone book when it is opened. Nothing from it is stored or sent. */
object PhoneBook {
    fun load(ctx: Context): List<PhoneEntry> {
        val wa = WhatsApp.rows(ctx).map { it.digits }
        val out = LinkedHashMap<String, PhoneEntry>()
        ctx.contentResolver.query(Phone.CONTENT_URI, arrayOf(Phone.DISPLAY_NAME, Phone.NUMBER), null, null, "${Phone.DISPLAY_NAME} COLLATE LOCALIZED ASC")?.use { c ->
            while (c.moveToNext()) {
                val name = c.getString(0) ?: continue
                val number = PhoneNumbers.clean(c.getString(1) ?: continue)
                if (number.count { it.isDigit() } < 3) continue
                out.putIfAbsent("$name|${PhoneNumbers.tail(number)}", PhoneEntry(name, number, wa.any { PhoneNumbers.same(it, number) }))
            }
        }
        return out.values.toList()
    }
}

object WhatsApp {
    /** WhatsApp adds a "voice call" entry to each phone book contact that uses it; opening it starts the call. */
    private val kinds = mapOf(
        "vnd.android.cursor.item/vnd.com.whatsapp.voip.call" to "com.whatsapp",
        "vnd.android.cursor.item/vnd.com.whatsapp.w4b.voip.call" to "com.whatsapp.w4b",
    )
    class Row(val id: Long, val digits: String, val kind: String)

    fun installed(ctx: Context) = kinds.values.any { runCatching { ctx.packageManager.getPackageInfo(it, 0) }.isSuccess }

    fun rows(ctx: Context): List<Row> = buildList {
        ctx.contentResolver.query(Data.CONTENT_URI, arrayOf(Data._ID, Data.DATA1, Data.MIMETYPE), "${Data.MIMETYPE} IN (?,?)", kinds.keys.toTypedArray(), null)?.use { c ->
            while (c.moveToNext()) add(Row(c.getLong(0), (c.getString(1) ?: "").substringBefore('@').filter { it.isDigit() }, c.getString(2)))
        }
    }

    fun callIntent(ctx: Context, number: String): Intent? = rows(ctx).firstOrNull { PhoneNumbers.same(it.digits, number) }?.let {
        Intent(Intent.ACTION_VIEW).setDataAndType(Uri.parse("content://com.android.contacts/data/${it.id}"), it.kind).setPackage(kinds.getValue(it.kind))
    }

    /** For numbers that are not in the phone book: opens the WhatsApp chat, where the user taps the phone icon. */
    fun chatIntent(ctx: Context, number: String): Intent? {
        val tm = ctx.getSystemService(TelephonyManager::class.java)
        val country = listOf(tm.networkCountryIso, tm.simCountryIso).firstOrNull { !it.isNullOrBlank() } ?: "de"
        val full = (if (number.startsWith("+")) number else PhoneNumberUtils.formatNumberToE164(number, country.uppercase())) ?: return null
        return Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/${full.filter { it.isDigit() }}"))
    }
}

@Composable
fun ContactsScreen(vm: CallViewModel) {
    val ctx = LocalContext.current
    var search by remember { mutableStateOf("") }
    var all by remember { mutableStateOf<List<PhoneEntry>?>(null) }
    LaunchedEffect(Unit) { all = withContext(Dispatchers.IO) { runCatching { PhoneBook.load(ctx) }.getOrDefault(emptyList()) } }
    val shown = remember(all, search) {
        val q = search.trim(); val digits = q.filter { it.isDigit() }
        all.orEmpty().filter { it.name.contains(q, ignoreCase = true) || (digits.length >= 3 && digits in it.number) }
    }
    BackHandler { vm.contactsOpen = false }
    Column(Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Contacts", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
            TextButton(onClick = { vm.contactsOpen = false }) { Text("Close") }
        }
        OutlinedTextField(search, { search = it }, Modifier.fillMaxWidth().testTag("contactSearch"), singleLine = true, label = { Text("Search name or number") })
        if (all == null) LinearProgressIndicator(Modifier.fillMaxWidth())
        else if (shown.isEmpty()) Text(if (all!!.isEmpty()) "No contacts with a phone number on this phone." else "No match.")
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            items(shown) { e ->
                Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.secondaryContainer, modifier = Modifier.fillMaxWidth().clickable { vm.pickContact(e) }) {
                    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(e.name, style = MaterialTheme.typography.titleMedium)
                            Text(e.number, style = MaterialTheme.typography.bodyMedium)
                        }
                        if (e.onWhatsApp) Text("WhatsApp", style = MaterialTheme.typography.labelLarge, color = CallGreen)
                    }
                }
            }
        }
    }
}
