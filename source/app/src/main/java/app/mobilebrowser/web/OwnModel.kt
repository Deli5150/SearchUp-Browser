package app.mobilebrowser.web

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.compose.runtime.*
import androidx.core.content.edit
import app.mobilebrowser.core.*
import kotlinx.coroutines.*
import kotlinx.serialization.json.Json
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Something the user can put right, in words for them. */
class Trouble(val why: String) : Exception(why)

/**
 * An AI service the user has their own key for. The key is locked with one that never leaves this phone's hardware.
 * It is in no backup and isn't synced, and it goes nowhere but to the service it belongs to.
 */
class OwnModel(app: Context) {
    private val kept = app.getSharedPreferences("own", Context.MODE_PRIVATE)
    var setup by mutableStateOf(kept.getString("setup", null)?.let { runCatching { Json.decodeFromString<OwnSetup>(it) }.getOrNull() }); private set
    /** Models that turned down the full request once. */
    private val bare = java.util.Collections.synchronizedSet(HashSet<String>())

    private fun lock(): SecretKey {
        val s = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (s.getKey("own-ai", null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder("own-ai", KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT).setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
        }.generateKey()
    }

    suspend fun save(s: OwnSetup, key: String) {
        withContext(Dispatchers.IO) {
            val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, lock()) }
            val shut = Base64.encodeToString(c.iv + c.doFinal(key.toByteArray()), Base64.NO_WRAP)
            kept.edit(commit = true) { putString("setup", Json.encodeToString(s)); putString("key", shut) }
        }
        setup = s
    }
    fun forget() { kept.edit { clear() }; setup = null }

    /** Null if there is none, or if the phone can no longer open it. */
    suspend fun key(): String? = withContext(Dispatchers.IO) { runCatching {
        val b = Base64.decode(kept.getString("key", null) ?: return@runCatching null, Base64.NO_WRAP)
        String(Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE, lock(), GCMParameterSpec(128, b, 0, 12)) }.doFinal(b, 12, b.size - 12))
    }.getOrNull() }

    suspend fun models(s: OwnSetup, key: String): List<String> = call(s, key, if (s.provider == CLAUDE) "/models?limit=1000" else "/models", null, false) { c -> ownModels(c.inputStream.use { it.readBytes().decodeToString() }) }

    /** Asks for one word, to see that key, model and address are right. */
    suspend fun check(s: OwnSetup, key: String) { ask("Answer with one word.", "Say hello.", s, key) { } }

    suspend fun ask(system: String, prompt: String, s: OwnSetup, key: String, sofar: suspend (String) -> Unit): String {
        val id = "${s.root} ${s.model}"
        suspend fun go(plain: Boolean) = call(s, key, if (s.provider == CLAUDE) "/messages" else "/chat/completions", ownRequest(s.provider, s.model, system, prompt, plain), plain) { c ->
            val out = StringBuilder(); var last = 0L
            c.inputStream.bufferedReader().use { r ->
                while (true) when (val bit = ownBit(s.provider, r.readLine() ?: break)) {
                    is Bit.Words -> {
                        out.append(bit.text); val now = System.nanoTime()
                        // Redrawing for every word would be wasted work.
                        if (now - last > 60_000_000) { last = now; val t = aloud(out.toString()); if (t.isNotEmpty()) withContext(Dispatchers.Main) { sofar(t) } }
                    }
                    Bit.Declined -> throw Trouble("${s.name} declined to read this page")
                    is Bit.Broken -> throw Trouble("${s.name} stopped" + if (bit.why.isEmpty()) "" else ": ${bit.why}")
                    Bit.End -> break
                    null -> {}
                }
            }
            aloud(out.toString()).trim()
        }
        val all = if (id in bare) go(true) else try { go(false) } catch (e: Refused) {
            // Not every model knows every setting, and there is no telling beforehand.
            if (e.code != 400 && e.code != 422) throw trouble(s, e)
            try { go(true).also { bare += id } } catch (e: Refused) { throw trouble(s, e) }
        }
        if (all.isBlank()) throw Trouble("${s.name} sent an empty answer")
        withContext(Dispatchers.Main) { sofar(all) }
        return all
    }

    private fun trouble(s: OwnSetup, e: Refused): Trouble = Trouble(when (e.code) {
        401 -> "${s.name} didn't accept the key"
        402 -> "Your ${s.name} account is out of credit"
        403 -> "${s.name} doesn't let this key use ${s.model.ifEmpty { "its models" }}"
        404 -> if (s.model.isEmpty()) "There's no AI service at that address" else "${s.name} has no model called ${s.model}"
        429 -> "${s.name} says you've reached your limit, or have no credit left"
        in 300..399 -> "${s.name} has moved to another address"
        in 500..599 -> "${s.name} is having trouble right now. Try again in a moment"
        else -> "${s.name} didn't accept that" + (ownProblem(e.body)?.let { ": $it" } ?: "")
    })

    private suspend fun <T> call(s: OwnSetup, key: String, path: String, body: String?, plain: Boolean, read: suspend (HttpURLConnection) -> T): T = withContext(Dispatchers.IO) {
        val c = URL(s.root + path).openConnection() as HttpURLConnection
        // Waiting for the network can't be interrupted, only cut off.
        val watch = launch { try { awaitCancellation() } finally { c.disconnect() } }
        try {
            // A key must not follow a redirect to somewhere else. Some models think for a while before the first word.
            c.connectTimeout = 15_000; c.readTimeout = 90_000; c.instanceFollowRedirects = false; c.useCaches = false
            if (s.provider == CLAUDE) {
                c.setRequestProperty("x-api-key", key); c.setRequestProperty("anthropic-version", "2026-10-21")
                if (body != null && !plain) c.setRequestProperty("anthropic-beta", "server-side-fallback-2026-07-01")
            } else if (key.isNotEmpty()) c.setRequestProperty("Authorization", "Bearer $key")
            c.setRequestProperty("User-Agent", "SearchUP")
            if (body != null) { val b = body.toByteArray(); c.doOutput = true; c.setRequestProperty("Content-Type", "application/json"); c.setFixedLengthStreamingMode(b.size); c.outputStream.use { it.write(b) } }
            val code = c.responseCode
            if (code !in 200..299) { val e = Refused(code, c.errorStream?.use { it.readBytes().decodeToString().take(4000) }.orEmpty()); throw if (body == null) trouble(s.copy(model = ""), e) else e }
            read(c)
        } catch (e: Exception) {
            ensureActive()
            throw when (e) { is Refused, is Trouble, is CancellationException -> e; is java.net.SocketTimeoutException -> Trouble("${s.name} took too long to answer"); is IOException -> Trouble("Couldn't reach ${s.name}"); else -> Trouble("${s.name} sent something unexpected") }
        } finally { watch.cancel() }
    }
}
