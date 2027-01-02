package app.mobilebrowser

import app.mobilebrowser.web.ChromeBookmarkScreen
import org.junit.Assert.*
import org.junit.Test

class ChromeBookmarkScreenTest {
    @Test fun historyAndGenericListsAreRejected() {
        val history = setOf("action_bar", "search_box", "info_menu_id", "close_menu_id", "title", "more")
        assertFalse(ChromeBookmarkScreen.matches(true, false, history::contains))
        assertFalse(ChromeBookmarkScreen.matches(false, true, history::contains))
        assertFalse(ChromeBookmarkScreen.matches(false, false) { it == "bookmark_toolbar" })
    }

    @Test fun rootFoldersCompactRowsAndEmptyFoldersAreRecognized() {
        assertTrue(ChromeBookmarkScreen.matches(true, false) { it == "normal_options_submenu" })
        assertTrue(ChromeBookmarkScreen.matches(true, false) { it == "bookmark_toolbar" })
        assertTrue(ChromeBookmarkScreen.matches(true, false) { it == "child_count_text" || it == "title" })
        assertTrue(ChromeBookmarkScreen.matches(false, true) { it == "create_new_folder_menu_id" })
        assertEquals(0, ChromeBookmarkScreen.rowCount(null, true))
        assertEquals(0, ChromeBookmarkScreen.rowCount(1, true)) // Search header only.
        assertEquals(6, ChromeBookmarkScreen.rowCount(6, true)) // Left over from before the rows came in.
    }

    @Test fun waitingForACollectionIsNotAnEmptyImport() {
        assertNull(ChromeBookmarkScreen.rowCount(null, false))
        assertNull(ChromeBookmarkScreen.rowCount(-1, false))
        assertNull(ChromeBookmarkScreen.rowCount(0, false))
        assertEquals(5, ChromeBookmarkScreen.rowCount(5, false))
    }

    @Test fun theSiteBelowANameTellsWhoseAddressItIs() {
        assertTrue(ChromeBookmarkScreen.sameSite("example.org", "https://www.example.org/a?b=c"))
        assertTrue(ChromeBookmarkScreen.sameSite("example.org/a", "http://example.org:8080/a"))
        assertFalse(ChromeBookmarkScreen.sameSite("example.org", "https://notexample.org/"))
        assertFalse(ChromeBookmarkScreen.sameSite("example.org", "https://other.net/?u=example.org"))
        assertFalse(ChromeBookmarkScreen.sameSite(null, "https://example.org/"))
    }

    @Test fun rejectAStaleEditorButAllowWrappedTitles() {
        assertFalse(ChromeBookmarkScreen.sameTitle("A guide", "Another guide"))
        assertTrue(ChromeBookmarkScreen.sameTitle("A guide", "  A\n guide "))
    }
}
