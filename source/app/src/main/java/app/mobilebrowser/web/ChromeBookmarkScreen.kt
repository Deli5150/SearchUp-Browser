package app.mobilebrowser.web

/** Chrome History and Bookmarks both have a selectable list, action bar, search box and generic empty view. */
internal object ChromeBookmarkScreen {
    fun matches(hasList: Boolean, empty: Boolean, has: (String) -> Boolean): Boolean {
        if (!hasList && !empty) return false
        // The sort and new-folder actions are present even with no editable rows. Chrome can
        // hide actions on narrow displays, so also check its bookmark search row and folder UI.
        return has("create_new_folder_menu_id") || has("normal_options_submenu") ||
            has("bookmark_toolbar") || has("local_bookmark_image") ||
            has("shopping_filter_chip") || has("child_count_text") && has("title")
    }

    /** Loading and an inaccessible collection are different from Chrome explicitly showing an empty folder. */
    fun rowCount(reported: Int?, empty: Boolean): Int? = if (empty && (reported ?: 0) <= 1) 0 else reported?.takeIf { it > 0 }

    /** Whether the site Chrome shows below a bookmark is where [url] goes. */
    fun sameSite(shown: String?, url: String?): Boolean {
        fun host(s: String) = s.substringAfter("://").substringBefore('/').substringBefore('?').substringAfterLast('@').substringBefore(':').trim().lowercase().removePrefix("www.")
        return shown != null && url != null && host(shown).isNotEmpty() && host(shown) == host(url)
    }

    private val blank = Regex("\\s+")
    fun sameTitle(first: String, second: String) = first.replace(blank, " ").trim() == second.replace(blank, " ").trim()
}
