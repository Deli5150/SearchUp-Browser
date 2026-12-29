package app.mobilebrowser.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** A published version of the app, as described by `update.json`. [files] has one download per processor type. */
@Serializable
data class Release(val code: Long, val name: String, val minSdk: Int = 0, val notes: String = "", val beta: Boolean = false, val files: Map<String, ReleaseFile>)

@Serializable
data class ReleaseFile(val url: String, val size: Long, val sha256: String)

private val lenient = Json { ignoreUnknownKeys = true }

/** Null for anything that isn't a complete description with secure addresses. */
fun readRelease(text: String): Release? = runCatching { lenient.decodeFromString<Release>(text) }.getOrNull()
    ?.takeIf { r -> r.code > 0 && r.name.isNotBlank() && r.files.isNotEmpty() && r.files.values.all { it.url.startsWith("https://") && it.size > 0 && it.sha256.length == 64 } }
