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

/** What GitHub has at its top level that isn't someone's account. */
private val notOwners = ("about account advisories apps blog codespaces collections contact copilot customer-stories dashboard discussions edu education enterprise enterprises events explore features git-guides github-copilot home " +
    "issues join login logout marketplace mcp mobile models new nonprofit notifications open-source organizations orgs partners premium-support pricing pulls readme resources search security session sessions settings signup site sitemap " +
    "solutions spark sponsors stars team topics trending users watching why-github").split(' ').toSet()

/** The GitHub repository, as owner/name, that [url] is a page of. Null on every other page. */
fun githubRepo(url: String): String? {
    val u = runCatching { URI(url.substringBefore('?').substringBefore('#')) }.getOrNull() ?: return null
    if (u.scheme != "https" && u.scheme != "http" || u.host?.lowercase()?.removePrefix("www.") != "github.com") return null
    val (owner, name) = u.path.orEmpty().trim('/').split('/').takeIf { it.size >= 2 } ?: return null; val repo = name.removeSuffix(".git")
    return if (owner.lowercase() !in notOwners && Regex("[A-Za-z0-9](-?[A-Za-z0-9]){0,38}(_[a-z0-9]+)?").matches(owner) && Regex("[\\w.-]{1,100}").matches(repo) && repo.any { it != '.' }) "$owner/$repo" else null
}

/** A summary as Delta Notes takes it: parts with an empty line between them, headings after ##, loose sentences as a list. */
fun summaryText(parts: List<Part>): String = parts.joinToString("\n\n") { p ->
    val text = p.text.trim().replace(Regex("\\s*\\n\\s*"), " ")
    if (p.head != null) "## ${p.head}\n\n$text" else if (p.lead) text else "- $text"
}
