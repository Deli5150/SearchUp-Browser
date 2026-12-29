package app.mobilebrowser.web

import android.content.Context
import android.view.textclassifier.TextClassificationManager
import android.view.textclassifier.TextLanguage
import app.mobilebrowser.core.langCode
import com.google.android.gms.tasks.Task
import com.google.mlkit.common.MlKit
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.common.model.RemoteModelManager
import com.google.mlkit.nl.translate.*
import kotlinx.coroutines.*
import java.util.Locale
import kotlin.coroutines.*

/** Google's on-device translation. The library is only started the first time someone translates or manages languages. */
class Translator(private val app: Context) {
    private var started = false
    /** Shared with everything else that uses Google's library. */
    fun start() { if (!started) { started = true; MlKit.initialize(app) } }
    private var client: com.google.mlkit.nl.translate.Translator? = null
    private var pair = ""

    val languages: List<String> by lazy { TranslateLanguage.getAllLanguages().sortedBy(::nameOf) }
    fun supported(lang: String) = lang in languages
    fun nameOf(lang: String): String = Locale.forLanguageTag(lang).getDisplayLanguage(Locale.getDefault()).replaceFirstChar { it.uppercase() }

    /** Android's own detector reads the text itself; the page's label is the fallback, since many sites mislabel. */
    suspend fun detect(text: String, label: String): String? = withContext(Dispatchers.Default) {
        val r = runCatching { app.getSystemService(TextClassificationManager::class.java).textClassifier.detectLanguage(TextLanguage.Request.Builder(text).build()) }.getOrNull()
        val top = r?.takeIf { it.localeHypothesisCount > 0 }?.getLocale(0)
        val sure = top != null && r.getConfidenceScore(top) > 0.7f
        (if (sure) langCode(top.toLanguageTag()) else label).takeIf(::supported)
    }

    private fun model(l: String) = TranslateRemoteModel.Builder(l).build()
    suspend fun downloaded(): Set<String> { start(); return RemoteModelManager.getInstance().getDownloadedModels(TranslateRemoteModel::class.java).await().map { it.language }.toSet() }
    /** English is built in, and every other pair goes through it. */
    suspend fun missing(from: String, to: String) = (setOf(from, to) - "en" - downloaded()).toList()
    suspend fun download(l: String) { start(); RemoteModelManager.getInstance().download(model(l), DownloadConditions.Builder().build()).await() }
    suspend fun delete(l: String) { start(); RemoteModelManager.getInstance().deleteDownloadedModel(model(l)).await() }

    suspend fun translate(from: String, to: String, text: String): String {
        start()
        if (pair != "$from>$to") {
            client?.close()
            client = Translation.getClient(TranslatorOptions.Builder().setSourceLanguage(from).setTargetLanguage(to).build()); pair = "$from>$to"
        }
        return client!!.translate(text).await()
    }
}

private suspend fun <T> Task<T>.await(): T = suspendCancellableCoroutine { k ->
    addOnCompleteListener { t -> if (k.isActive) { val e = t.exception; if (e != null) k.resumeWithException(e) else if (t.isCanceled) k.cancel() else k.resume(t.result) } }
}

/** The words in a picture, in the Latin alphabet. Done on the phone, by a part of Google Play services that is fetched the first time. */
suspend fun readWords(c: Context, b: android.graphics.Bitmap): String {
    val r = com.google.mlkit.vision.text.TextRecognition.getClient(com.google.mlkit.vision.text.latin.TextRecognizerOptions.DEFAULT_OPTIONS)
    try {
        val get = com.google.android.gms.common.moduleinstall.ModuleInstall.getClient(c)
        if (!get.areModulesAvailable(r).await().areModulesAvailable()) withTimeout(90_000) {
            val ready = CompletableDeferred<Unit>()
            val watch = object : com.google.android.gms.common.moduleinstall.InstallStatusListener { override fun onInstallStatusUpdated(u: com.google.android.gms.common.moduleinstall.ModuleInstallStatusUpdate) { when (u.installState) {
                com.google.android.gms.common.moduleinstall.ModuleInstallStatusUpdate.InstallState.STATE_COMPLETED -> ready.complete(Unit)
                com.google.android.gms.common.moduleinstall.ModuleInstallStatusUpdate.InstallState.STATE_FAILED, com.google.android.gms.common.moduleinstall.ModuleInstallStatusUpdate.InstallState.STATE_CANCELED -> ready.completeExceptionally(IllegalStateException("not installed"))
            } } }
            val a = get.installModules(com.google.android.gms.common.moduleinstall.ModuleInstallRequest.newBuilder().addApi(r).setListener(watch).build()).await()
            if (!a.areModulesAlreadyInstalled()) ready.await()
            get.unregisterListener(watch)
        }
        return r.process(com.google.mlkit.vision.common.InputImage.fromBitmap(b, 0)).await().textBlocks.joinToString("\n\n") { it.text }
    } finally { r.close() }
}
