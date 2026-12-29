package app.mobilebrowser.web

import kotlinx.serialization.json.*
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** Google said no. [code] is the HTTP status. */
class Refused(val code: Int, val body: String) : IOException("HTTP $code")

/** One file in the part of someone's Google Drive that only this app can see. Every call waits for the network. */
class Drive(private val root: String, private val token: String) {
    fun email(): String? = runCatching { ask("GET", "/drive/v3/about?fields=user(emailAddress)")["user"]!!.jsonObject["emailAddress"]!!.jsonPrimitive.content }.getOrNull()

    /** The oldest, should two phones ever have made one at the same moment. */
    fun find(): String? = ask("GET", "/drive/v3/files?spaces=appDataFolder&orderBy=createdTime&pageSize=1&fields=files(id)&q=" + URLEncoder.encode("name='$NAME'", "UTF-8"))["files"]?.jsonArray?.firstOrNull()?.jsonObject?.get("id")?.jsonPrimitive?.content

    fun read(id: String): String = call("GET", "/drive/v3/files/$id?alt=media")

    fun write(id: String?, text: String) {
        if (id != null) { call("PATCH", "/upload/drive/v3/files/$id?uploadType=media", "application/json; charset=UTF-8", text); return }
        val cut = "searchup-" + java.util.UUID.randomUUID()
        val about = """{"name":"$NAME","parents":["appDataFolder"]}"""
        call("POST", "/upload/drive/v3/files?uploadType=multipart&fields=id", "multipart/related; boundary=$cut",
            listOf(about, text).joinToString("") { "--$cut\r\nContent-Type: application/json; charset=UTF-8\r\n\r\n$it\r\n" } + "--$cut--\r\n")
    }

    fun delete() { while (true) call("DELETE", "/drive/v3/files/${find() ?: return}") }

    private fun ask(how: String, path: String) = Json.parseToJsonElement(call(how, path)).jsonObject

    private fun call(how: String, path: String, type: String? = null, body: String? = null): String {
        val c = URL(root + path).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 15_000; c.readTimeout = 20_000; c.instanceFollowRedirects = false
            // Java's own connection has no PATCH; Google takes it this way as well.
            if (how == "PATCH") { c.requestMethod = "POST"; c.setRequestProperty("X-HTTP-Method-Override", "PATCH") } else c.requestMethod = how
            c.setRequestProperty("Authorization", "Bearer $token")
            if (body != null) { val b = body.toByteArray(); c.doOutput = true; c.setRequestProperty("Content-Type", type); c.setFixedLengthStreamingMode(b.size); c.outputStream.use { it.write(b) } }
            val code = c.responseCode
            if (code !in 200..299) throw Refused(code, c.errorStream?.use { it.readBytes().decodeToString().take(2000) }.orEmpty())
            return c.inputStream?.use { it.readBytes().decodeToString() }.orEmpty()
        } finally { c.disconnect() }
    }

    companion object { private const val NAME = "searchup-settings.json" }
}
