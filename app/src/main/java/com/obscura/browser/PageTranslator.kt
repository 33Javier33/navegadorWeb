package com.obscura.browser

import android.content.Context
import android.os.Handler
import android.os.Looper
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.nl.languageid.LanguageIdentification
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.Translator
import com.google.mlkit.nl.translate.TranslatorOptions
import org.json.JSONArray
import org.json.JSONObject

/**
 * Translates pages into Spanish on the device: page text is never sent to a server. The first
 * page in each language downloads its translation model.
 */
class PageTranslator(private val context: Context) {

    private val handler = Handler(Looper.getMainLooper())
    private val translators = mutableMapOf<String, Translator>()
    private val script: String by lazy {
        context.assets.open("translate/translate.js").bufferedReader().use { it.readText() }
    }

    /** Reports the page language, or null when it is unknown or cannot be translated. */
    fun detect(tab: BrowserTab, onResult: (String?) -> Unit) {
        val page = tab.pageNumber
        tab.webView.evaluateJavascript("$script\n__pulsoTranslate.sample()") { json ->
            val sample = runCatching { JSONObject(json) }.getOrNull()
            if (sample == null || tab.pageNumber != page) return@evaluateJavascript
            val declared = supported(sample.optString("lang"))
            val text = sample.optString("text")
            if (text.isBlank()) {
                onResult(declared)
                return@evaluateJavascript
            }
            val identifier = LanguageIdentification.getClient()
            identifier.identifyLanguage(text).addOnCompleteListener { task ->
                identifier.close()
                val found = if (task.isSuccessful) supported(task.result) else null
                if (tab.pageNumber == page) onResult(found ?: declared)
            }
        }
    }

    fun start(tab: BrowserTab, language: String, onError: () -> Unit) {
        // Solo sigue la última traducción iniciada en la pestaña.
        val run = Run(tab, tab.pageNumber, ++tab.translationRun)
        val translator = translators.getOrPut(language) {
            Translation.getClient(
                TranslatorOptions.Builder()
                    .setSourceLanguage(language)
                    .setTargetLanguage(TARGET)
                    .build()
            )
        }
        translator.downloadModelIfNeeded(DownloadConditions.Builder().build())
            .addOnSuccessListener { translateNext(run, translator) }
            .addOnFailureListener { if (run.isCurrent) onError() }
    }

    fun restore(tab: BrowserTab) {
        tab.webView.evaluateJavascript("window.__pulsoTranslate && __pulsoTranslate.restore()", null)
    }

    fun close() {
        handler.removeCallbacksAndMessages(null)
        translators.values.forEach { it.close() }
        translators.clear()
    }

    private class Run(val tab: BrowserTab, private val page: Int, private val number: Int) {
        val isCurrent: Boolean
            get() = tab.translating && tab.pageNumber == page && tab.translationRun == number
    }

    private fun translateNext(run: Run, translator: Translator) {
        if (!run.isCurrent) return
        val tab = run.tab
        tab.webView.evaluateJavascript("$script\n__pulsoTranslate.collect($BATCH)") { json ->
            if (!run.isCurrent) return@evaluateJavascript
            val texts = parse(json)
            if (texts.isEmpty()) {
                // La página puede añadir texto después, por ejemplo al desplazarse.
                handler.postDelayed({ translateNext(run, translator) }, POLL_MS)
                return@evaluateJavascript
            }
            val tasks = texts.map { (_, text) -> translator.translate(text) }
            Tasks.whenAllComplete(tasks).addOnCompleteListener {
                if (!run.isCurrent) return@addOnCompleteListener
                val results = JSONArray()
                texts.forEachIndexed { index, (id, _) ->
                    val task = tasks[index]
                    results.put(
                        JSONArray().put(id)
                            .put(if (task.isSuccessful) task.result else JSONObject.NULL)
                    )
                }
                tab.webView.evaluateJavascript("__pulsoTranslate.apply($results)") {
                    translateNext(run, translator)
                }
            }
        }
    }

    private fun parse(json: String?): List<Pair<Int, String>> = runCatching {
        val array = JSONArray(json)
        (0 until array.length()).map { i ->
            val item = array.getJSONArray(i)
            item.getInt(0) to item.getString(1)
        }
    }.getOrDefault(emptyList())

    private fun supported(tag: String?): String? =
        tag?.substringBefore('-')?.substringBefore('_')?.lowercase()
            ?.let { TranslateLanguage.fromLanguageTag(it) }

    companion object {
        const val TARGET = TranslateLanguage.SPANISH
        private const val BATCH = 40
        private const val POLL_MS = 1500L
    }
}
