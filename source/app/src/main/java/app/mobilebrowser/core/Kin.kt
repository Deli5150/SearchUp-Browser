package app.mobilebrowser.core

import java.net.URI

private val post = Regex("""^/((r/\w+/|u/[\w-]+/|user/[\w-]+/)?comments/\w+|gallery/\w+|r/\w+/s/\w+)(/.*)?$""", RegexOption.IGNORE_CASE)

/** The plain address of the Reddit post, or of the comment in it, that [url] shows. Null on every other page. */
fun redditPost(url: String): String? {
    val u = runCatching { URI(url.substringBefore('?').substringBefore('#')) }.getOrNull() ?: return null
    if (u.scheme != "https" && u.scheme != "http") return null
    val host = u.host?.lowercase() ?: return null; val path = u.path.orEmpty()
    if (host == "redd.it") return if (Regex("/\\w+/?").matches(path)) "https://redd.it$path" else null
    if (host != "reddit.com" && !host.endsWith(".reddit.com") || !post.matches(path)) return null
    // Reddit has many names for the same page; the app is only sure to know this one.
    return "https://www.reddit.com$path"
}

/** A summary as Delta Notes takes it: parts with an empty line between them, headings after ##, loose sentences as a list. */
fun summaryText(parts: List<Part>): String = parts.joinToString("\n\n") { p ->
    val text = p.text.trim().replace(Regex("\\s*\\n\\s*"), " ")
    if (p.head != null) "## ${p.head}\n\n$text" else if (p.lead) text else "- $text"
}
