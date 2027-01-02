package app.mobilebrowser

import app.mobilebrowser.core.*
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipException
import java.util.zip.ZipOutputStream
import org.junit.Assert.*
import org.junit.Test

class BookmarkImportTest {
    private fun html(vararg names: String) = "<!DOCTYPE NETSCAPE-Bookmark-file-1><DL><p>" +
        names.joinToString("") { "<DT><A HREF=\"https://example.org/$it\">$it</A>" } + "</DL><p>"

    private fun zip(vararg entries: Pair<String, String>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { z ->
            for ((name, contents) in entries) {
                z.putNextEntry(ZipEntry(name))
                z.write(contents.toByteArray())
                z.closeEntry()
            }
        }
        return out.toByteArray()
    }

    @Test fun localizedBookmarksBeatLongerReadingListInEitherOrder() {
        val bookmarks = "Takeout/Chrome/Lesezeichen.html" to html("saved")
        val reading = "Takeout/Chrome/Leseliste.html" to html("one", "two")
        for (bytes in listOf(zip(bookmarks, reading), zip(reading, bookmarks))) {
            val found = findBookmarks(bytes.inputStream())
            assertTrue(found.zip)
            assertEquals("saved", found.marks.single().title)
        }
    }

    @Test fun noBookmarksDoesNotImportReadingListOrArchiveIndex() {
        val bytes = zip("Takeout/Chrome/Reading List.html" to html("one", "two"),
            "Takeout/archive_browser.html" to html("index"), "Takeout/Mail/Bookmarks.html" to html("other"))
        assertTrue(findBookmarks(bytes.inputStream()).marks.isEmpty())
        assertTrue(findBookmarks(zip().inputStream()).marks.isEmpty())
        assertTrue(findBookmarks(zip("Bookmarks.html" to html(), "other.html" to html("one")).inputStream()).marks.isEmpty())
    }

    @Test fun unfamiliarEntriesNeedAnExplicitChoice() {
        val first = "Takeout/Chrome/Lista A.htm"
        val second = "Takeout/Chrome/Lista B.HTML"
        val bytes = zip(first to html("first", "second"), second to html("chosen"), "Takeout/Chrome/Reading List.html" to html("other"))
        val choice = assertThrows(BookmarkChoice::class.java) { findBookmarks(bytes.inputStream()) }
        assertEquals(listOf(first, second), choice.entries)
        assertEquals("chosen", findBookmarks(bytes.inputStream(), second).marks.single().title)
        assertThrows(ZipException::class.java) { findBookmarks(bytes.inputStream(), "missing.html") }
    }

    @Test fun sameFileNameInDifferentFoldersRequiresFullPath() {
        val a = "one/Bookmarks.html"
        val b = "two/Bookmarks.html"
        val bytes = zip(a to html("one"), b to html("two"))
        val choice = assertThrows(BookmarkChoice::class.java) { findBookmarks(bytes.inputStream()) }
        assertEquals(listOf(a, b), choice.entries)
        assertEquals("two", findBookmarks(bytes.inputStream(), b).marks.single().title)
    }

    @Test fun sizeLimitAppliesToBytesAndNeverTruncates() {
        val s = "a".repeat(8191) + "é"
        assertEquals(s, s.byteInputStream().readBookmarkHtml(8193))
        assertThrows(BookmarkTooLarge::class.java) { s.byteInputStream().readBookmarkHtml(8192) }
    }

    @Test fun damagedArchiveReportsAnError() {
        val bytes = zip("Bookmarks.html" to html("one"))
        for (size in listOf(4, 50)) {
            assertThrows(ZipException::class.java) { findBookmarks(bytes.copyOf(size).inputStream()) }
        }
    }

    @Test fun nestedEmptyFoldersAreNotReportedAsImported() {
        val empty = "<DL><H3>Outer</H3><DL><H3>Inner</H3><DL><A HREF='chrome://flags'>Flags</A></DL></DL></DL>"
        val result = findBookmarks(empty.byteInputStream())
        assertFalse(result.hasBookmarks())
        assertEquals(1, result.left)
        assertTrue(findBookmarks(empty.replace("chrome://flags", "https://example.org").byteInputStream()).hasBookmarks())
    }
}
