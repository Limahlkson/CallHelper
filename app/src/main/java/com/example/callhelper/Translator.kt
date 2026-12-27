package com.example.callhelper

import com.google.android.gms.tasks.Task
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.Translator
import com.google.mlkit.nl.translate.TranslatorOptions
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

suspend fun <T> Task<T>.await(): T = suspendCancellableCoroutine { c ->
    addOnSuccessListener { c.resume(it) }
    addOnFailureListener { c.resumeWithException(it) }
}

/** On-device translation (ML Kit). Each language pack is ~30 MB, downloaded once, then works offline. */
class OfflineTranslator {
    private val clients = mutableMapOf<String, Translator>()

    suspend fun translate(text: String, from: Lang, to: Lang): String {
        if (from.ml == to.ml || text.isBlank()) return text
        val key = "${from.ml}>${to.ml}"
        val client = clients.getOrPut(key) {
            Translation.getClient(
                TranslatorOptions.Builder()
                    .setSourceLanguage(from.ml)
                    .setTargetLanguage(to.ml)
                    .build()
            )
        }
        // A download can hang without ever failing: give up after a while, so the user can try again.
        withTimeoutOrNull(120_000) { client.downloadModelIfNeeded(DownloadConditions.Builder().build()).await(); true }
            ?: throw IOException("the language pack download took too long")
        return client.translate(text).await()
    }

    fun close() = clients.values.forEach { it.close() }
}
