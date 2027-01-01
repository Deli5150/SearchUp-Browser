package app.mobilebrowser

import app.mobilebrowser.core.*
import kotlin.math.abs
import org.junit.Assert.*
import org.junit.Test

class CoreTest {
    @Test fun addresses() {
        assertEquals("https://example.com/a?b=c", asAddress("example.com/a?b=c"))
        assertEquals("https://example.com:8443", asAddress("example.com:8443"))
        assertEquals("http://192.168.1.1", asAddress("192.168.1.1"))
        assertEquals("http://localhost:3000/x", asAddress("localhost:3000/x"))
        assertEquals("https://münchen.de", asAddress(" münchen.de "))
        for (q in listOf("pizza", "what is example.com", "3.14", "me@example.com", "javascript:alert(1)", "node.js: intro", "")) assertNull(q, asAddress(q))
    }

    @Test fun kindsOfFile() {
        assertEquals(FileKind.Picture, fileKind("a.b.JPG")); assertEquals(FileKind.Video, fileKind("clip.webm")); assertEquals(FileKind.Pdf, fileKind("x.pdf"))
        assertEquals(FileKind.Archive, fileKind("x.tar.gz")); assertEquals(FileKind.Other, fileKind("noending")); assertEquals(FileKind.Other, fileKind(""))
    }

    @Test fun shortAddresses() {
        assertEquals("youtube.com", shortAddress("https://www.YouTube.com/"))
        assertEquals("youtube.com/Feed?a=B", shortAddress("http://youtube.com/Feed?a=B"))
        assertEquals("a.com?u=https://www.b.com", shortAddress("https://a.com?u=https://www.b.com/"))
    }

    @Test fun links() {
        assertEquals("https://a.com/p?id=1#x", cleanLink("https://a.com/p?utm_source=n&id=1&fbclid=z#x"))
        assertEquals("https://a.com/p", cleanLink("https://a.com/p?gclid=1"))
        assertEquals("https://a.com/#/r?utm_source=n", cleanLink("https://a.com/#/r?utm_source=n"))
        assertEquals("https://a.com/", toHttps("http://a.com/"))
        assertEquals("http://10.0.0.2/", toHttps("http://10.0.0.2/"))
        assertEquals("evil.com", hostOf("https://good.com@evil.com/"))
        assertEquals("bbc.co.uk", baseDomain("news.bbc.co.uk"))
    }

    @Test fun installing() {
        val at = "https://www.food.com/static/app.webmanifest"; val page = "https://www.food.com/app/today?x=1"
        val m = readManifest("""{"name":"Good Food Daily","short_name":"Food","start_url":"/app/?src=pwa","background_color":"#fa0","display":"fullscreen","orientation":"landscape-primary",
            "icons":[{"src":"s.png","sizes":"48x48"},{"src":"big.png","sizes":"512x512"},{"src":"m.png","sizes":"192x192","purpose":"maskable"},{"src":"a.png","sizes":"192x192"},{"src":"v.svg","sizes":"any"},{"src":"mono.png","sizes":"512x512","purpose":"monochrome"},7]}""", at, page)!!
        assertEquals(Site("Food", "https://www.food.com/app/?src=pwa", "/app/", 0xFFFFAA00.toInt(), true, "landscape"), m.site)
        assertEquals(listOf("m", "a", "big", "s"), m.art.map { it.url.substringAfterLast('/').removeSuffix(".png") })
        assertTrue(m.site.holds("https://food.com/app/x")); assertTrue(m.site.holds("https://www.food.com/app")); assertFalse(m.site.holds("https://www.food.com/other")); assertFalse(m.site.holds("https://food.com.evil.com/app/")); assertTrue(m.site.holds("about:blank"))
        // A site can't speak for another one, nor claim a scope its own start isn't in.
        val bad = readManifest("""{"start_url":"https://bank.com/","scope":"/other/"}""", at, page)!!.site
        assertEquals(page, bad.start); assertEquals("/app/", bad.scope)
        for (t in listOf("", "<html>", "[]", "7", "{\"icons\":7,\"name\":{}}")) readManifest(t, at, page).let { if (t.startsWith("{")) assertEquals("", it!!.site.name) else assertNull(t, it) }
        assertNotEquals(Site("a", "https://a.com/").id, Site("a", "https://b.com/").id)
        assertEquals("Good Food", shortName(null, "Pancakes | Good Food", "goodfood.co.uk")); assertEquals("BBC News", shortName("BBC News", "x", "bbc.co.uk"))
        assertEquals("BBC", shortName(null, "BBC - Home", "bbc.co.uk")); assertEquals("Example", shortName(null, "Hello there", "example.com")); assertEquals("Localhost", shortName(null, "", "localhost"))
    }

    @Test fun carrying() {
        val a = Node("a", "https://a.com"); val b = Node("b", "https://b.com"); val c = Node("c", "https://c.com"); val f = Node("f", children = listOf(b, c)); val z = Node("z", "https://z.com"); val e = Node("e")
        fun rows(l: List<Node>, open: Set<String>, d: Int = 0): List<Pair<Node, Int>> = l.flatMap { n -> listOf(n to d) + if (n.id in open) rows(n.children, open, d + 1) else emptyList() }
        fun text(l: List<Node>): String = l.joinToString("") { if (it.url != null) it.title else it.title + "(" + text(it.children) + ")" }
        /** Takes [n] to be the [to]th row, [aside] steps further in. */
        fun go(l: List<Node>, n: Node, to: Int, aside: Int = 0, open: Set<String> = setOf(f.id, e.id) - n.id): String {
            val r = rows(l, open); val me = r.first { it.first.id == n.id }; val at = (r - me).toMutableList().apply { add(to.coerceAtMost(size), me) }
            val x = landing(at, n.id, me.second + aside, open); return text(l.put(n, x.folder, x.after))
        }
        val l = listOf(a, f, z)
        assertEquals("f(bc)az", go(l, a, 3)); assertEquals("f(bca)z", go(l, a, 3, 1)); assertEquals("f(abc)z", go(l, a, 1)); assertEquals("f(bc)za", go(l, a, 9)); assertEquals("f(bc)za", go(l, a, 9, 5))
        assertEquals("zaf(bc)", go(l, z, 0)); assertEquals("af(b)cz", go(l, c, 3, -1)); assertEquals("af(cb)z", go(l, c, 2)); assertEquals("caf(b)z", go(l, c, 0)); assertEquals("azf(bc)", go(l, f, 2)); assertEquals("af(bc)z", go(l, a, 0, 4))
        assertEquals("e(a)", go(listOf(a, e), a, 1, 1)); assertEquals("e()a", go(listOf(a, e), a, 1))
        val g = Node("g", children = listOf(f, a)); val all = listOf(g, e, z); val dice = java.util.Random(4)
        repeat(3000) { val open = setOf(g.id, f.id, e.id).filter { dice.nextBoolean() }.toSet(); val r = rows(all, open); val n = r[dice.nextInt(r.size)].first; assertEquals(text(all).toList().sorted(), go(all, n, dice.nextInt(rows(all, open - n.id).size), dice.nextInt(7) - 3, open - n.id).toList().sorted()) }
    }

    @Test fun placing() {
        val a = Node("a", "https://a.com"); val c = Node("c", "https://c.com"); val f = Node("f", children = listOf(c)); val g = Node("g", children = listOf(f))
        val s = listOf(Space("One", "", 0, items = listOf(a, g)), Space("Two", "", 0))
        assertEquals(listOf("g") to listOf("a"), s.placed(listOf(a), s[1].id, null).let { x -> x[0].items.map { it.title } to x[1].items.map { it.title } })
        assertEquals(listOf(c, a), s.placed(listOf(a), s[0].id, f.id)[0].items.single().children.single().children)
        // A folder can't go inside itself, and nothing is lost when a space is gone.
        assertEquals(listOf("a", "g"), s.placed(listOf(g), s[0].id, f.id)[0].items.map { it.title }); assertEquals(s, s.placed(listOf(a), "gone", null))
        assertEquals(listOf(g), s[0].items.chosen(setOf(g.id, c.id))); assertEquals(listOf(c), s[0].items.chosen(setOf(c.id)))
        assertNull(parentOf(s[0].items, a.id)); assertEquals(g.id, parentOf(s[0].items, f.id)); assertEquals(f.id, parentOf(s[0].items, c.id)); assertNull(parentOf(s[0].items, "x"))
        val old = Saved(spaces = listOf(Space("Home", "home", 0xFF2E7D5B, items = listOf(a)))); assertEquals("Bookmarks" to listOf(a), old.renewed().spaces.single().let { it.name to it.items })
        assertEquals("Home", old.copy(spaces = old.spaces.map { it.copy(icon = "star") }).renewed().spaces.single().name)
    }

    @Test fun languages() { assertEquals("zh", langCode("zh-Hant-TW")); assertEquals("no", langCode("nb_NO")); assertEquals("", langCode("")) }

    @Test fun spreading() {
        val full = "A tower that carries a beacon is called a lighthouse."
        val parts = listOf("Als ", "Leuchtturm", " wird ein ", "Turm", " bezeichnet, der eine ", "Befeuerung", " trägt.")
        assertEquals(full, spread(full, parts, listOf(null, "lighthouse", null, "tower", null, "Firing", null)).joinToString(""))
        assertEquals(listOf("See the ", "red tower", " here."), spread("See the red tower here.", listOf("Siehe den ", "roten Turm", " hier."), listOf(null, "Red tower", null)))
        val r = java.util.Random(7); val w = listOf("a", "bb", "tower", "red", "x")
        repeat(3000) {
            val f = (0..r.nextInt(12)).joinToString(if (r.nextBoolean()) " " else "") { w[r.nextInt(5)] }
            val p = List(1 + r.nextInt(6)) { "z".repeat(r.nextInt(9)) }
            assertEquals(f, spread(f, p, p.map { if (r.nextBoolean()) w[r.nextInt(5)] else null }).joinToString(""))
        }
    }

    @Test fun filters() {
        val D = "$"
        val f = Filters().add("""! c
||ads.net^
||cdn.io^${D}third-party
||x.com/path^
@@||ok.ads.net^
||skip.com^${D}script
/banner/*/img^
-ad-300x
||news.com/sponsor${D}image,domain=news.com|~shop.news.com
||gone.com^
||gone.com^${D}badfilter
||must.com/a.js${D}important
@@||must.com^
||only.com^${D}removeparam=x
|https://start.com/x|
||pop.com^${D}popup
@@||free.com^${D}document""")
        fun no(u: String, page: String? = "news.com", k: Int = Kind.ANY) = assertFalse(u, f.blocks(u, page, k))
        fun yes(u: String, page: String? = "news.com", k: Int = Kind.ANY) = assertTrue(u, f.blocks(u, page, k))
        yes("https://a.ads.net/x"); no("https://ok.ads.net/x"); no("https://notads.net/"); no("https://a.com/?u=ads.net")
        yes("https://cdn.io/"); no("https://img.cdn.io/", "cdn.io")
        yes("https://x.com/path?1"); yes("https://m.x.com/path/a"); no("https://x.com/pathology"); no("https://x.com/")
        yes("https://skip.com/a", k = Kind.SCRIPT); no("https://skip.com/a", k = Kind.IMAGE)
        yes("https://z.com/banner/77/img?x"); no("https://z.com/banner/img"); yes("https://z.com/top-ad-300x250.png")
        yes("https://news.com/sponsor1", k = Kind.IMAGE); no("https://news.com/sponsor1", "shop.news.com", Kind.IMAGE); no("https://news.com/sponsor1", "b.com", Kind.IMAGE)
        no("https://gone.com/"); yes("https://must.com/a.js"); no("https://only.com/")
        yes("https://start.com/x"); no("https://start.com/x/y")
        yes("https://pop.com/", k = Kind.POPUP); no("https://pop.com/", k = Kind.FETCH)
        assertTrue(f.spares("https://free.com/a")); assertFalse(f.spares("https://news.com/"))
    }

    @Test fun hiding() {
        val f = Filters().add("##.ad\n##.a{}body\nnews.com##.promo\nnews.com#@#.ad\nnews.com##.x:has-text(Ad)\nnews.*##.star\n~quiet.com##.loud\nnews.com##+js(set, a.b, 'x, y')\n!#if env_firefox\n##.fox\n!#else\n##.chrome\n!#endif\n@@||plain.com^\u0024generichide")
        assertEquals(listOf(".ad", ".loud", ".chrome"), f.common)
        val d = f.dress("https://m.news.com/a")
        assertFalse(d.common); assertTrue(".promo" in d.css && ".star" in d.css && ".chrome" in d.css); assertFalse(".ad" in d.css)
        assertEquals(listOf(".x:has-text(Ad)"), d.steps)
        assertEquals("set", d.scripts.single().name); assertEquals(listOf("a.b", "x, y"), d.scripts.single().args)
        assertTrue(f.dress("https://other.com/").common); assertFalse(f.dress("https://plain.com/").common)
        assertFalse(".loud" in f.dress("https://quiet.com/").css)
    }

    @Test fun siteSearch() {
        val full = Prefs().given().shortcuts; assertEquals(listOf("Amazon", "eBay", "YouTube", "Google", "Google Images", "Wikipedia", "Reddit", "X", "GitHub", "Wolfram Alpha"), full.keys.toList())
        assertEquals(full.keys.toList(), listOf("az", "eb", "yt", "g", "gi", "w", "r", "x", "gh", "wa").map { siteSearchTrigger("$it  ", full)?.name }); assertEquals("Google Images", siteSearchTrigger("google images  ", full)?.name)
        // Those who had the first ones get the later ones too, also only once.
        assertEquals(listOf("Amazon") + moreShortcuts.keys, Prefs(shortcutsGiven = true, shortcuts = mapOf("Amazon" to "https://a/?q=%s")).given().shortcuts.keys.toList())
        val all = full - moreShortcuts.keys
        assertEquals("YouTube", siteSearchTrigger("yt  ", all)?.name)
        assertEquals("YouTube", siteSearchTrigger("youtube. ", all)?.name)
        assertNull(siteSearchTrigger("yt ", all)); assertNull(siteSearchTrigger("yt  ", all - "YouTube")); assertEquals("Wikipedia", siteSearchTrigger("w  ", all)?.name)
        // Handed out once: what was removed stays away, and what someone already had stays on top.
        assertEquals(emptyMap<String, String>(), Prefs(shortcutsGiven = true, moreShortcutsGiven = true).given().shortcuts)
        assertEquals(listOf("ebay", "Amazon", "YouTube"), Prefs(shortcuts = mapOf("ebay" to "https://e/?q=%s"), moreShortcutsGiven = true).given().shortcuts.keys.toList())
        // Something to type instead of the name: there from the start for some, chosen for others, and gone when emptied.
        val p = Prefs().given().withShortcut(Shortcut("BBC", "https://b/?q=%s"), "bc"); fun typed(x: Prefs, t: String) = siteSearchTrigger("$t  ", x.shortcuts, x.shortcutKeys)?.name
        assertEquals(listOf("BBC", "YouTube", "eBay", "Amazon", "YouTube", "BBC", null), listOf("bc", "yt", "eb", "az", "youtube", "BBC", "zz").map { typed(p, it) })
        val r = p.withShortcut(Shortcut("Tube", p.shortcuts["YouTube"]!!), "v", "YouTube"); assertEquals(listOf("Tube", null, "Tube"), listOf("v", "yt", "tube").map { typed(r, it) }); assertEquals(setOf("BBC", "Tube"), r.shortcutKeys.keys)
        val e = p.withShortcut(Shortcut("YouTube", p.shortcuts["YouTube"]!!), "", "YouTube"); assertNull(typed(e, "yt")); assertEquals("YouTube", typed(e, "youtube"))
        assertEquals("BBC", typed(p.withShortcut(Shortcut("BBC", "https://b/?q=%s"), "w", "BBC"), "w"))
        assertEquals("YouTube", keyTaken("YT", "BBC", p.shortcuts, p.shortcutKeys)); assertEquals("eBay", keyTaken("ebay", null, p.shortcuts, p.shortcutKeys)); assertNull(keyTaken("bc", "BBC", p.shortcuts, p.shortcutKeys)); assertNull(keyTaken("", null, p.shortcuts, p.shortcutKeys))
        val bbc = readShortcut(" BBC News  bbc.co.uk/search?q=%s&x=1 ")!!; assertEquals("BBC News", bbc.name); assertEquals("https://bbc.co.uk/search?q=%s&x=1", bbc.url)
        for (bad in listOf("", "bbc", "bbc https://bbc.co.uk", "https://bbc.co.uk/?q=%s", "a javascript:%s", "a https://%s.com/")) assertNull(bad, readShortcut(bad))
        assertEquals("BBC News", all.with(bbc).keys.first()); assertEquals(listOf("Amazon", "BBC News", "YouTube"), all.with(bbc, "eBay").keys.toList())
        assertEquals(listOf("AMAZON", "eBay", "YouTube"), all.with(Shortcut("AMAZON", "https://a/?q=%s")).keys.toList())
        assertEquals(listOf("eBay", "YouTube"), all.with(Shortcut("ebay", "https://a/?q=%s"), "Amazon").keys.map { if (it == "ebay") "eBay" else it })
        assertEquals("https://x.y/?q=a+b", fill(siteSearchTrigger("me  ", mapOf("me" to "https://x.y/?q=%s"))!!.url, "a b"))
    }

    @Test fun bookmarks() {
        val b = parseBookmarks("""<DL><p><DT><H3 ADD_DATE="1">Food</H3><DL><p><DT><A HREF="https://a.com/?x=1&amp;y=2" ICON="z">A &amp; B</A></DL><p><DT><A HREF="https://c.com">C</A><DT><A HREF="javascript:x">J</A></DL>""")
        assertEquals(listOf("Food", "C"), b.map { it.title })
        assertEquals("https://a.com/?x=1&y=2", b[0].children.single().url)
        assertEquals("A & B", b[0].children.single().title)
        assertEquals(1, b.without(b[0].children[0].id).flat().size)
    }

    @Test fun points() {
        val t = (1..20).joinToString(" ") { "Sentence number $it talks about browsers, engines and topic$it in moderate detail." }
        assertTrue(keyPoints(t, 3).size in 1..3)
        assertTrue(keyPoints(t, 3).all { it in t })
    }

    @Test fun summaryAnswers() {
        val p = summaryParts("A tower that\nguides ships.\n\n# **History:**\nBuilt on hills.\n- Later on piers.\n## Light\nUses a lens.")
        assertEquals(listOf(Part(null, "A tower that guides ships.", true), Part("History", "Built on hills. Later on piers."), Part("Light", "Uses a lens.")), p)
        // Half an answer, cut off in the middle of a heading.
        assertEquals(1, summaryParts("Opening line.\n# Hi").size)
        val page = "Lighthouses stand on dangerous coasts.\nThe lens concentrates the light into a narrow beam. Keepers trimmed the wicks every night."
        assertEquals("The lens concentrates the light into a narrow beam.", sourceOf("A lens concentrates light into one beam", page))
        assertNull(sourceOf("Bananas ripen quickly", page))
    }

    @Test fun releases() {
        val sum = "a".repeat(64)
        fun feed(url: String, size: Int = 5) = """{"code":10,"name":"0.10","later":1,"files":{"arm64-v8a":{"url":"$url","size":$size,"sha256":"$sum"}}}"""
        assertEquals("0.10", readRelease(feed("https://a.b/c.apk"))!!.name)
        assertFalse(readRelease(feed("https://a.b/c.apk"))!!.beta); assertTrue(readRelease(feed("https://a.b/c.apk").replace("\"later\":1", "\"beta\":true"))!!.beta)
        assertNull(readRelease(feed("http://a.b/c.apk"))); assertNull(readRelease(feed("https://a.b/c.apk", 0)))
        assertNull(readRelease("""{"code":10,"name":"x","files":{}}""")); assertNull(readRelease("<html>Not found</html>"))
    }

    @Test fun wire() {
        // The same codes are read back by extension/link.js.
        assertEquals("000N40000003", Wire.code(listOf(192, 168, 5, 72), 3)); assertNull(Wire.code(listOf(8, 8, 8, 8)))
        assertEquals(12, Wire.code(listOf(172, 20, 10, 2))!!.length)
        val proof = Wire.stretch("000N40000003"); val a = Wire.keys(); val b = Wire.keys()
        val k = Wire.agree(a.private, b.public.encoded, proof)
        assertArrayEquals(k, Wire.agree(b.private, a.public.encoded, proof))
        assertFalse(k.contentEquals(Wire.agree(b.private, a.public.encoded, Wire.stretch("000N40000004"))))
        val box = Wire.seal(k, "héllo", "up"); assertEquals("héllo", Wire.open(k, box, "up")); assertNull(Wire.open(k, box, "down|1")); assertNull(Wire.open(proof, box, "up"))
    }

    @Test fun syncing() {
        val base = Shared(pins = listOf(Pin("https://a/", "A", id = "a"), Pin("https://b/", "B", id = "b")))
        fun meet(b: Shared?, mine: Shared, theirs: Shared) = readShared(merge(b, mine, theirs.write()), mine.prefs)
        // Different changes on two phones are both kept, and removed stays removed.
        val x = base.copy(prefs = base.prefs.copy(tabStyle = 1, shortcuts = mapOf("Mine" to "https://x/%s") + (base.prefs.shortcuts - "eBay"), beta = true), pins = base.pins.drop(1) + Pin("https://x/", "Mine", id = "x"))
        val y = base.copy(prefs = base.prefs.copy(engine = "google", shortcuts = mapOf("Y" to "https://y/%s") + base.prefs.shortcuts, sites = base.prefs.sites.copy(zoom = 120)), pins = base.pins + Pin("https://y/", "Y", id = "y"), rules = mapOf("y" to SiteRule(js = false)))
        val m = meet(base, x, y)
        assertEquals(1, m.prefs.tabStyle); assertEquals("google", m.prefs.engine); assertEquals(120, m.prefs.sites.zoom); assertEquals(true, m.prefs.beta)
        assertEquals(listOf("Mine", "Y", "Amazon", "YouTube") + moreShortcuts.keys, m.prefs.shortcuts.keys.toList()); assertEquals(listOf("b", "y", "x"), m.pins.map { it.id }); assertEquals(y.rules, m.rules)
        val k1 = base.copy(prefs = base.prefs.copy(shortcutKeys = mapOf("eBay" to "e"))); val k2 = base.copy(prefs = base.prefs.copy(shortcutKeys = mapOf("Amazon" to "a"))); assertEquals(mapOf("eBay" to "e", "Amazon" to "a"), meet(base, k1, k2).prefs.shortcutKeys)
        // The other phone then ends up with the same, apart from what is its own.
        assertEquals(m.copy(prefs = m.prefs.copy(beta = false)), meet(y, y, m)); assertNull(x.write()["prefs"]!!.let { it as kotlinx.serialization.json.JsonObject }["beta"])
        // Both changed the same thing: later wins; but a phone that joins takes what is saved, and adds its own.
        assertEquals(1, meet(base, x, base.copy(prefs = base.prefs.copy(tabStyle = 2))).prefs.tabStyle)
        val joined = meet(null, Shared(Prefs().given().copy(tabStyle = 1, swipeNav = true), listOf(Pin("https://b/", "Mine"), Pin("https://n/", "New"))), base.copy(prefs = base.prefs.copy(tabStyle = 2)))
        assertEquals(2, joined.prefs.tabStyle); assertEquals(true, joined.prefs.swipeNav); assertEquals(listOf("A", "B", "New"), joined.pins.map { it.title })
        assertEquals(base.pins, meet(null, Shared(), base).pins)
        // A setting only a newer version knows survives an older one, and one the other has never heard of isn't lost.
        val newer = parseShared("""{"prefs":{"tabStyle":2,"later":7},"pins":[],"more":1}""")!!; val o = merge(base, x, newer)
        assertEquals("7", (o["prefs"] as kotlinx.serialization.json.JsonObject)["later"].toString()); assertEquals("1", o["more"].toString())
        assertEquals("google", readShared(merge(y, y, newer), y.prefs).prefs.engine)
    }

    /** Talks to a small stand-in for Google Drive. */
    @Test fun mergingBookmarks() {
        fun l(n: String, vararg c: Node) = Node(n, if (n[0].isLowerCase()) "https://$n/" else null, c.toList(), n)
        fun sp(n: String, vararg c: Node) = Space(n, "star", 1, items = c.toList(), id = n)
        fun show(x: List<Space>): String { fun f(k: List<Node>): String = k.joinToString(" ") { it.title + if (it.url == null) "(${f(it.children)})" else "" }
            return x.joinToString(" | ") { it.name + ": " + f(it.items) } }
        fun every(k: List<Node>): List<Node> = k.flatMap { listOf(it) + every(it.children) }
        fun go(b: List<Space>?, m: List<Space>, t: List<Space>): String { val a = mergeSpaces(b, m, t); val ids = a.flatMap { every(it.items) }.map { it.id }; assertEquals(ids.toSet().size, ids.size); assertEquals(a, mergeSpaces(a, a, a)); return show(a) }
        val b = listOf(sp("One", l("a"), l("F", l("b"), l("c"))), sp("Two", l("d")))
        // Both added, one deleted and moved.
        assertEquals("One: a F(c x) y | Two: d b", go(b, listOf(sp("One", l("a"), l("F", l("c"), l("x"))), sp("Two", l("d"), l("b"))), listOf(sp("One", l("a"), l("F", l("b"), l("c")), l("y")), sp("Two", l("d")))))
        assertEquals("One: a F(b) | Two: ", go(b, listOf(sp("One", l("a"), l("F", l("b"), l("c"))), sp("Two")), listOf(sp("One", l("a"), l("F", l("b"))), sp("Two", l("d")))))
        // Renamed on one, moved on the other.
        assertEquals("One: F(b c) | Two: d A", go(b, listOf(sp("One", l("a").copy(title = "A"), l("F", l("b"), l("c"))), sp("Two", l("d"))), listOf(sp("One", l("F", l("b"), l("c"))), sp("Two", l("d"), l("a")))))
        // Something new in a folder or space the other deleted keeps it.
        assertEquals("One: a F(n) | Two: d", go(b, listOf(sp("One", l("a")), sp("Two", l("d"))), listOf(sp("One", l("a"), l("F", l("b"), l("c"), l("n"))), sp("Two", l("d")))))
        assertEquals("One: a F(b c) | Two: n", go(b, listOf(b[0]), listOf(b[0], sp("Two", l("d"), l("n")))))
        assertEquals("One: a F(b c)", go(b, listOf(b[0]), b)); assertEquals("One: a F(b c) | Two: d | Three: ", go(b, b + sp("Three"), listOf(b[0].copy(items = b[0].items), b[1])))
        // Folders put into each other: nothing is lost and nothing goes round in circles.
        val g = listOf(sp("One", l("F", l("a")), l("G", l("b"))))
        val r = mergeSpaces(g, listOf(sp("One", l("G", l("b"), l("F", l("a"))))), listOf(sp("One", l("F", l("a"), l("G", l("b"))))))
        assertEquals(setOf("a", "b"), r.flatMap { it.items.flat() }.map { it.title }.toSet())
        // First time: together, each thing once, and no empty space left over from the new phone.
        assertEquals(show(b), go(null, listOf(Space("Bookmarks", "bookmark", 0)), b))
        assertEquals("One: a F(b c e) | Two: d | Mine: z", go(null, listOf(Space("one", "", 0, items = listOf(Node("Again", "https://a/"), Node("F", children = listOf(Node("e", "https://e/"))))), sp("Mine", l("z"))), b))
        assertEquals(show(b), go(null, b, listOf(b[0].copy(items = b[0].items.reversed()), b[1])).replace("One: F(b c) a", "One: a F(b c)"))
        // What was synced before bookmarks were, and a file written by a version that didn't know them.
        val was = parseShared("""{"prefs":{},"pins":[],"rules":{}}""")!!; val here = Shared(spaces = b)
        val up = merge(readShared(was.toString()), here, was); assertEquals(b, readShared(up, here.prefs).spaces)
        val other = merge(readShared(was.toString()), Shared(spaces = listOf(Space("Bookmarks", "bookmark", 0))), up); assertEquals(b, readShared(other, here.prefs).spaces); assertEquals(up, other)
        // Any two ways of changing the same thing come out the same length of time later: many random edits, never a loss of ids or a crash.
        val dice = java.util.Random(7)
        fun edit(x: List<Space>, tag: String): List<Space> { var o = x; repeat(1 + dice.nextInt(5)) { k ->
            val all = o.flatMap { every(it.items) }; val s = o[dice.nextInt(o.size)]; val dirs = every(s.items).filter { it.url == null }; val dir = dirs.randomOrNull(kotlin.random.Random(dice.nextInt()))?.id
            o = when (dice.nextInt(6)) { 0, 1 -> o.placed(listOf(if (dice.nextInt(3) == 0) Node("D", id = "$tag$k") else Node("n", "https://n/", id = "$tag$k")), s.id, dir); 2 -> if (all.isEmpty()) o else o.placed(listOf(all[dice.nextInt(all.size)]), s.id, dir); 3 -> if (all.isEmpty()) o else all[dice.nextInt(all.size)].id.let { i -> o.map { it.copy(items = it.items.without(i)) } }; 4 -> o + Space("S", "", 0, id = "$tag-s$k"); else -> if (o.size > 1) o.filter { it.id != s.id } else o }
        }; return o }
        var agreed = b; repeat(3000) { i -> val x = edit(agreed, "x$i-"); val y = edit(agreed, "y$i-"); go(agreed, x, y); val z = mergeSpaces(agreed, x, y); assertTrue(z.isNotEmpty())
            fun ids(s: List<Space>) = s.flatMap { every(it.items) }.map { it.id }.toSet()
            assertTrue(ids(z).containsAll((ids(x) - ids(agreed)) + (ids(y) - ids(agreed)) + (ids(x) intersect ids(y)))); agreed = if (i % 40 == 0) b else z }
    }

    @Test fun drive() {
        val files = linkedMapOf<String, String>(); val seen = mutableListOf<String>()
        val server = com.sun.net.httpserver.HttpServer.create(java.net.InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { e ->
            val how = e.requestHeaders.getFirst("X-HTTP-Method-Override") ?: e.requestMethod; val p = e.requestURI.path; val body = e.requestBody.readBytes().decodeToString(); seen += "$how $p"
            val id = p.substringAfter("/files/", "")
            val (code, out) = when {
                e.requestHeaders.getFirst("Authorization") != "Bearer good" -> 401 to "{}"
                p.endsWith("/about") -> 200 to """{"user":{"emailAddress":"me@example.com"}}"""
                how == "POST" -> { files["n${files.size}"] = body.split("\r\n\r\n")[2].substringBefore("\r\n--"); 200 to "{}" }
                how == "PATCH" -> { files[id] = body; 200 to "{}" }
                how == "DELETE" -> { files.remove(id); 204 to "" }
                id.isNotEmpty() -> 200 to files.getValue(id)
                else -> 200 to files.keys.take(1).joinToString(prefix = """{"files":[""", postfix = "]}") { """{"id":"$it"}""" }
            }
            val b = out.toByteArray(); e.sendResponseHeaders(code, if (b.isEmpty()) -1 else b.size.toLong()); if (b.isNotEmpty()) e.responseBody.write(b); e.close()
        }
        server.start()
        try {
            val d = app.mobilebrowser.web.Drive("http://127.0.0.1:${server.address.port}", "good")
            assertEquals("me@example.com", d.email()); assertNull(d.find())
            d.write(null, """{"a":"\u00e9"}"""); val id = d.find()!!; assertEquals("""{"a":"\u00e9"}""", d.read(id))
            d.write(id, "{}"); assertEquals("{}", d.read(id)); assertEquals(1, files.size); d.delete(); assertNull(d.find())
            assertEquals(401, runCatching { app.mobilebrowser.web.Drive("http://127.0.0.1:${server.address.port}", "old").find() }.exceptionOrNull().let { (it as app.mobilebrowser.web.Refused).code })
        } finally { server.stop(0) }
    }

    @Test fun siteColors() {
        assertEquals(0xFFFF9900.toInt(), brandColor("amazon.co.uk")); assertEquals(0xFFFF0000.toInt(), brandColor("youtube.com")); assertNull(brandColor("example.com")); assertNull(brandColor(null))
        val white = -1; val red = 0xFFE01020.toInt(); val redder = 0xFFE02010.toInt(); val black = 0xFF101010.toInt()
        // Reds on either side of the color circle's start are one red.
        assertEquals(0xFFE01818.toInt(), mainColor(IntArray(100) { if (it < 60) white else if (it % 2 == 0) red else redder }))
        assertEquals(black, mainColor(IntArray(100) { if (it < 50) white else black })); assertNull(mainColor(IntArray(100) { white })); assertNull(mainColor(IntArray(100)))
        assertEquals(red, mainColor(IntArray(100) { if (it < 70) black else red }))
        assertEquals(true, whiteOn(0xFFFF0000.toInt())); assertEquals(false, whiteOn(0xFFFF9900.toInt())); assertEquals(true, whiteOn(black))
        val html = """<link rel="stylesheet" href="a.css"><link rel="icon" href="/s.svg"><link rel='shortcut icon' href='/16.png' sizes=16x16><LINK href="//cdn.x.com/144.png?a=1&amp;b=2" rel="icon" sizes="144x144"><link rel="icon" sizes="512x512" href="/512.png">"""
        assertEquals(listOf("https://cdn.x.com/144.png?a=1&b=2", "https://x.com/512.png", "https://x.com/apple-touch-icon.png", "https://x.com/favicon.ico"), iconAddresses("https://x.com/", html))
        assertEquals(listOf("https://x.com/apple-touch-icon.png", "https://x.com/favicon.ico"), iconAddresses("https://x.com/", ""))
    }

    @Test fun layingOutTabs() {
        // From an older version, without a time: they keep the order they had.
        val old = listOf(Tab("a"), Tab("b"), Tab("c")).numbered(); val all = old + Tab("d", made = 1_800_000_000_000)
        val used = listOf(all[1], all[3], all[2], all[0])
        for (grid in listOf(1, 2)) assertEquals(listOf("a", "b", "c", "d"), used.laid(grid).map { it.id })
        for (cards in listOf(0, 3)) assertEquals(listOf("b", "d", "c", "a"), used.laid(cards).map { it.id })
        assertEquals(all, all.numbered())
    }

    @Test fun miniPlayerButtonIsOnForThoseWhoChoseBeforeItCame() {
        val old = Prefs(smart = setOf("reader"))
        assertEquals(setOf("reader", "mini") + kinButtons, old.buttons)
        assertEquals(setOf("reader") + kinButtons, old.withButton("mini", false).buttons)
        assertEquals(setOf("mini") + kinButtons, old.withButton("reader", false).buttons)
    }

    /** Lists read side by side have to come out the same as one after the other. */
    @Test fun joinedLists() {
        val a = "||ads.com^\n/banner/*\n||third.com^\u0024third-party\n##.ad\nnews.com##.promo\n@@||plain.com^\u0024generichide"
        val b = "@@/banner/good\n||more.com/ad.js\nnews.com##.x\nnews.com#@#.ad\n||wrong.com/x.js"; val c = "||wrong.com/x.js\u0024badfilter"
        val f = listOf(a, b, c).map { Filters().add(it) }.reduce { x, y -> x.join(y) }
        assertTrue(f.blocks("https://ads.com/x", "news.com")); assertTrue(f.blocks("https://cdn.com/banner/1.png", "news.com")); assertTrue(f.blocks("https://more.com/ad.js", "news.com")); assertTrue(f.blocks("https://third.com/x", "news.com"))
        assertFalse(f.blocks("https://cdn.com/banner/good", "news.com")); assertFalse(f.blocks("https://third.com/x", "third.com")); assertFalse(f.blocks("https://wrong.com/x.js", "news.com"))
        val d = f.dress("https://news.com/"); assertEquals(setOf(".promo", ".x"), d.css.toSet() - ".ad"); assertFalse(".ad" in d.css)
        assertFalse(f.dress("https://plain.com/").common)
    }

    @Test fun redditPosts() {
        val post = "https://www.reddit.com/r/pics/comments/1abc2d/a_title/"
        for (h in listOf("www.", "", "old.", "sh.", "m.")) assertEquals(post, redditPost("https://${h}reddit.com/r/pics/comments/1abc2d/a_title/?utm_source=x#top"))
        for (p in listOf("/comments/1abc2d", "/r/pics/comments/1abc2d/a_title/kx9/", "/r/pics/comments/1abc2d/comment/kx9/", "/user/some-one/comments/1abc2d/x/", "/gallery/1abc2d", "/r/pics/s/AbC123")) assertEquals("https://www.reddit.com$p", redditPost("https://www.reddit.com$p"))
        assertEquals("https://redd.it/1abc2d", redditPost("https://redd.it/1abc2d"))
        for (u in listOf("https://www.reddit.com/", "https://www.reddit.com/r/pics/", "https://www.reddit.com/user/x/comments/", "https://www.reddit.com/search/?q=/comments/1", "https://notreddit.com/comments/1abc2d", "https://i.redd.it/a.jpg", "about:blank", "intent://x")) assertNull(u, redditPost(u))
    }

    @Test fun summariesToKeep() {
        assertEquals("What it is.\n\n## Food\n\nThey eat.", summaryText(listOf(Part(null, "What it is.", true), Part("Food", "They\n eat."))))
        assertEquals("One.\n\n- Two.\n\n- Three.", summaryText(listOf(Part(null, "One.", true), Part(null, "Two."), Part(null, "Three."))))
        val p = Prefs(); assertTrue("notes" in p.buttons); assertFalse("notes" in p.withButton("notes", false).buttons); assertEquals(p, p.withButton("notes", false).withButton("notes", true))
    }

    @Test fun askingAPage() {
        val page = "Lighthouses stand on dangerous coasts.\nThe first tower was built in 1759 by John Smeaton. It cost forty thousand pounds.\nKeepers trimmed the wicks every night. Their children went to school by boat."
        assertEquals("The first tower was built in 1759 by John Smeaton.", quotesFor("When was the tower built?", page).first())
        assertEquals(listOf("Keepers trimmed the wicks every night."), quotesFor("What did the keeper do at night?", page))
        assertTrue(quotesFor("Who is the president?", page).isEmpty()); assertTrue(quotesFor("why?", page).isEmpty()); assertTrue(quotesFor("tower", "").isEmpty())
        assertEquals(listOf("灯台は海岸にあります。"), quotesFor("海岸はどこ", "灯台は海岸にあります。猫が好きです。毎日ご飯を食べます。", 1))
        // A long page is cut down to what matters, in its own order, and never past the room there is.
        val long = "Opening words about boats.\n" + (1..400).joinToString("\n") { "Filler line number $it talks about weather and wind." } + "\nSmeaton used granite blocks.\n" + (1..400).joinToString("\n") { "More filler $it about gulls." }
        val got = passagesFor("What did Smeaton use?", long, 2000)
        assertTrue(got.length <= 2000); assertTrue(got.startsWith("Opening words")); assertTrue("granite" in got); assertEquals(page, passagesFor("x", page, 2000))
        assertTrue(passagesFor("Smeaton", "a".repeat(9000), 2000).length in 700..2000)
    }

    @Test fun sideTabsStayOnThePhone() {
        val here = Prefs(sideTabs = false); val sent = Shared(Prefs(sideTabs = true)).write()
        assertFalse("sideTabs" in sent.toString()); assertEquals(false, readShared(sent, here).prefs.sideTabs)
    }

    @Test fun bareLogos() {
        val n = 24; val w = -1; val red = 0xFFE01010.toInt(); val black = 0xFF101010.toInt(); val blue = 0xFF1040E0.toInt()
        fun make(back: Int, sign: Int, round: Boolean = false) = IntArray(n * n) { i -> val x = i % n - 11.5; val y = i / n - 11.5; if (maxOf(abs(x), abs(y)) < 5) sign else if (round && x * x + y * y > 132) 0 else back }
        val mid = 12 * n + 12
        // White around it goes, also when that is a disc or not quite white, and the sign stays as it was.
        for (x in listOf(make(w, red), make(w, red, true), make(0xFFEEEEEE.toInt(), red))) { val o = bareLogo(x, n); assertEquals(0, o[0] ushr 24); assertEquals(0, o[2 * n + 12] ushr 24); assertEquals(red, o[mid]) }
        // It keeps its colors, and is known to need a line where they would be lost.
        val dark = bareLogo(make(w, black), n); assertEquals(black, dark[mid]); assertTrue(melts(dark, n, black)); assertFalse(melts(dark, n, red))
        // One with its own background is left alone, and gives the bubble its color.
        val tile = make(red, w); assertTrue(tile.contentEquals(bareLogo(tile, n))); assertFalse(melts(tile, n, red)); assertEquals(red, tileColor(tile, n)); assertNull(tileColor(make(w, red), n)); assertNull(tileColor(make(0, red), n))
        // The line goes around the shape and leaves the logo as it was.
        val o = outlined(IntArray(16) { blue }, 4, 4, 2); assertEquals(100, o.size); assertEquals(blue, o[5 * 10 + 5]); assertEquals(w, o[5 * 10 + 1]); assertEquals(0, o[0])
        // A white sign on nothing at all is the logo itself.
        assertEquals(w, bareLogo(make(0, w), n)[mid])
    }

    @Test fun humanChecksAreLeftAlone() {
        val list = Filters().add("||awswaf.com^*/report\n||awswaf.com^*/telemetry\n||ads.com^")
        val u = "https://a1.b2.us-east-1.token.awswaf.com/a1/c3/report"
        assertTrue(list.blocks(u, "www.imdb.com"))
        val f = list.join(Filters().add(HUMAN))
        assertFalse(f.blocks(u, "www.imdb.com")); assertTrue(f.blocks("https://ads.com/x.js", "www.imdb.com"))
    }

    @Test fun filesAreAskedForLikeOtherBrowsersDo() {
        assertEquals("https://www.shop.com/", refererFor("https://www.shop.com/item?id=4#top", "https://cdn.shop.com/a.jpg"))
        assertEquals("https://www.shop.com/item?id=4", refererFor("https://www.shop.com/item?id=4#top", "https://www.shop.com/a.jpg"))
        assertNull(refererFor("https://shop.com/", "http://shop.com/a.jpg")); assertNull(refererFor("data:image/png;base64,AA", "https://a.com/b")); assertNull(refererFor(null, "https://a.com/b"))
    }

    @Test fun picturesWrittenOutInThePage() {
        assertArrayEquals(byteArrayOf(1, 2, 3), dataUrl("data:image/png;base64,AQID")!!.second); assertArrayEquals(byteArrayOf(-1), dataUrl("data:image/png;base64,%2Fw%3D%3D")!!.second)
        assertEquals("image/svg+xml" to "<svg a='\u00e9'/>", dataUrl("data:image/svg+xml;charset=utf-8,%3Csvg a='\u00e9'/%3E")!!.let { it.first to it.second.decodeToString() })
        assertEquals("text/plain", dataUrl("data:,hi")!!.first); assertNull(dataUrl("https://a.com")); assertNull(dataUrl("data:nothing"))
    }

    @Test fun fileNames() {
        assertEquals("r\u00e9sum\u00e9 1.pdf", dispositionName("attachment; filename=\"x.pdf\"; filename*=UTF-8''r%C3%A9sum%C3%A9%201.pdf")); assertEquals("a \"b\".mp4", dispositionName("attachment; filename=\"a \\\"b\\\".mp4\"")); assertEquals("a.gif", dispositionName("inline;filename=a.gif")); assertNull(dispositionName("inline"))
        assertEquals("a_b_c.jpg", safeName("a/b:c.jpg")); assertEquals("download", safeName("...")); val long = safeName("\uD83D\uDE00".repeat(90) + ".mp4"); assertTrue(long.endsWith(".mp4") && long.toByteArray().size <= 140 && '?' !in String(long.toByteArray()))
        assertTrue(isPieced("https://v.com/x/Master.M3U8?t=1")); assertFalse(isPieced("https://v.com/x.mp4?a=.m3u8"))
    }

    @Test fun tabsMovedByHand() {
        val l = listOf(Tab("a"), Tab("b"), Tab("c"), Tab("d")).numbered(); val moved = l.arranged(listOf("d", "a", "b", "c"))
        assertEquals(listOf("d", "a", "b", "c"), moved.laid(1).map { it.id }); assertEquals(l.map { it.id }, moved.laid(3).map { it.id })
        assertEquals("e", (moved + Tab("e", made = 1_800_000_000_000)).laid(1).last().id)
        // One that was closed meanwhile, or came along, changes nothing for the rest.
        assertEquals(listOf("c", "a", "b"), l.take(3).arranged(listOf("c", "gone", "a", "b")).laid(2).map { it.id })
    }

    @Test fun smallModelsTidied() {
        assertEquals("Rice is boiled. Then it is dressed.", tidied("1. Rice is **boiled**.\n\n2. Then it is dressed."))
        assertEquals("1492 was the year.", tidied("1492 was the year."))
        assertEquals("One sentence is whole.", whole("One sentence is whole. The next one was cut in the"))
        assertEquals("Yeast strength", headOf("**Heading: yeast strength.**\nmore"))
        assertNull(headOf("This is far too long to be of any use as a heading over two sentences"))
        assertTrue(repeats("Sourdough is a leavening agent made from yeast.", "This page describes sourdough, a leavening agent made from yeast and bacteria."))
        assertFalse(repeats("The Gold Rush carried it to Alaska.", "This page describes sourdough, a leavening agent made from yeast."))
        assertTrue(garbled("!!!!!!!!!!!!!!!!")); assertTrue(garbled("the the the the the the the the the the the the the the the ")); assertFalse(garbled("Schloss Neuschwanstein ist ein Schloss in Bayern.")); assertFalse(garbled("寿司は酢飯と魚介類を合わせた和食です。"))
    }
    @Test fun pageCutIntoPieces() {
        val page = (1..900).joinToString("\n") { "This is sentence number $it of the page." }
        val p = piecesOf(page, 3, 2600)
        assertEquals(3, p.size); assertTrue(p.all { it.length in 1500..2600 && it.startsWith("This is") && it.endsWith("page.") })
        assertTrue(page.indexOf(p[2]) > page.length / 2)
        assertEquals(listOf("Short."), piecesOf(" Short. ", 3, 2600)); assertEquals(emptyList<String>(), piecesOf("  ", 3, 2600))
        val two = piecesOf("Word and more. ".repeat(220), 3, 2600); assertEquals(2, two.size); assertTrue(two.sumOf { it.length } > 3100)
        assertEquals(3, piecesOf("寿司".repeat(9000), 3, 1400).size); assertTrue(dense("寿司は酢飯と魚介類")); assertFalse(dense("sushi"))
    }
    @Test fun modelStaysOnThisPhone() {
        assertFalse("model" in Shared(Prefs(model = "qwen35-2b")).write().getValue("prefs").toString())
        assertEquals("quotes", readShared(Shared(Prefs(model = "qwen35-2b")).write(), Prefs(model = "quotes")).prefs.model)
        assertTrue(offlineModels.all { it.sha.length == 64 && it.url.startsWith("https://") && "/main/" !in it.url })
    }
    @Test fun ownAddressesRead() {
        assertEquals("https://api.example.com/v1", ownAddress(" api.example.com/ "))
        assertEquals("https://api.example.com/v2", ownAddress("https://api.example.com/v2/chat/completions"))
        assertEquals("http://192.168.1.20:11434/v1", ownAddress("192.168.1.20:11434"))
        assertEquals("http://localhost:1234/v1", ownAddress("http://localhost:1234/v1/"))
        // A key would cross the internet in the open.
        for (x in listOf("http://api.example.com/v1", "http://192.168.1.20.example.com", "http://172.32.0.1", "http://10.0.0.1@example.com/v1", "ftp://example.com", "", "not an address")) assertNull(x, ownAddress(x))
    }
    @Test fun ownRepliesRead() {
        assertEquals(Bit.Words("Hel"), ownBit(CLAUDE, """data: {"type":"content_block_delta","index":0,"delta":{"type":"text_delta","text":"Hel"}}"""))
        assertNull(ownBit(CLAUDE, """data: {"type":"content_block_delta","index":0,"delta":{"type":"thinking_delta","thinking":"hm"}}"""))
        assertNull(ownBit(CLAUDE, "event: message_stop")); assertEquals(Bit.End, ownBit(CLAUDE, """data: {"type":"message_stop"}"""))
        assertEquals(Bit.Declined, ownBit(CLAUDE, """data: {"type":"message_delta","delta":{"stop_reason":"refusal"}}"""))
        assertEquals(Bit.Broken("Overloaded"), ownBit(CLAUDE, """data: {"type":"error","error":{"type":"overloaded_error","message":"Overloaded"}}"""))
        assertEquals(Bit.Words("Hi"), ownBit("kimi", """data: {"choices":[{"delta":{"content":"Hi"},"finish_reason":null}]}"""))
        assertNull(ownBit("kimi", """data: {"choices":[{"delta":{"reasoning_content":"hm","content":null}}]}""")); assertNull(ownBit("openai", """data: {"choices":[],"usage":{}}""")); assertEquals(Bit.End, ownBit("openai", "data: [DONE]"))
        assertEquals("", aloud("<thi")); assertEquals("", aloud("<think>so")); assertEquals("Yes.", aloud("<think>so</think>\n\nYes.")); assertEquals("Plain", aloud("Plain"))
        assertEquals(listOf("gpt-b", "gpt-a"), ownModels("""{"data":[{"id":"gpt-a","created":1},{"id":"text-embedding-3","created":3},{"id":"gpt-b","created":2}]}"""))
        assertEquals(listOf("gemini-helium"), ownModels("""{"data":[{"id":"models/gemini-helium"}]}"""))
        assertEquals("Bad model", ownProblem("""[{"error":{"message":"Bad  model"}}]""")); assertNull(ownProblem("<html>"))
    }
    @Test fun ownRequestsWritten() {
        val full = ownRequest(CLAUDE, "claude-opus-5-6", "s", "p", false); val plain = ownRequest(CLAUDE, "claude-haiku-4-5", "s", "p", true)
        assertTrue("\"effort\":\"low\"" in full && "\"fallbacks\":\"default\"" in full && "temperature" !in full); assertFalse("effort" in plain || "fallbacks" in plain); assertTrue("max_tokens" in plain)
        assertTrue("reasoning_effort" in ownRequest("kimi", "m", "s", "p", false)); assertFalse("reasoning_effort" in ownRequest("other", "m", "s", "p", true))
        assertTrue(ownProviders.all { it.base.isEmpty() || it.base.startsWith("https://") })
    }
    @Test fun playTroubleNamed() {
        assertEquals("This device has no Google Play services", playTrouble(1, null, false))
        assertTrue("turned off" in playTrouble(3, "26.1", true)); assertEquals("Turn On", playRemedy(3, "26.1")); assertEquals("Update", playRemedy(2, "20.1"))
        assertTrue("Play Store" in playTrouble(9, "26.1", false)); assertTrue("recognizes" in playTrouble(9, "26.1", true)); assertNull(playRemedy(9, "26.1"))
        // Play services that is there is never called missing.
        for (c in 0..30) assertFalse("has no" in playTrouble(c, "26.1", true))
        assertEquals("Google Play services isn't answering (code 16, version 26.32.37)", playTrouble(16, "26.32.37 (260400-975129007)", true))
    }
    @Test fun padButtonsChosen() {
        val p = Prefs(); assertEquals("click", p.padDoes("r2")); assertEquals("menu", p.padDoes("l2")); assertEquals("back", p.padDoes("b")); assertEquals("search", p.padDoes("x")); assertEquals("bookmarks", p.padDoes("y"))
        val q = p.withPad("b", "tabs"); assertEquals("tabs", q.padDoes("b")); assertEquals("back", q.withPad("b", "back").padDoes("b")); assertTrue(q.withPad("b", "back").padKeys.isEmpty())
        assertEquals("", p.withPad("a", "").padDoes("a")); assertEquals("back", p.copy(padKeys = mapOf("b" to "from the future")).padDoes("b"))
        assertTrue(padButtons.all { k -> padActions.any { it.first == k.first } }); assertEquals(padButtons.size, padButtons.map { it.id }.toSet().size)
    }
    @Test fun sticksRestInTheMiddle() {
        assertEquals(0f to 0f, stick(0.1f, -0.1f)); val (x, y) = stick(1f, 0f); assertEquals(1f, x, 0.001f); assertEquals(0f, y, 0f)
        assertTrue(stick(0.5f, 0f).first in 0.05f..0.4f); val (u, v) = stick(1f, 1f); assertTrue(kotlin.math.hypot(u, v) <= 1.001f)
    }
    @Test fun padModeStaysOnItsDevice() {
        val here = Prefs(padBrowse = false, padTagAt = 0.2f); val sent = Shared(Prefs(padKeys = mapOf("a" to "tabs"))).write()
        val got = readShared(sent, here).prefs; assertFalse(got.padBrowse); assertEquals(0.2f, got.padTagAt); assertEquals("tabs", got.padDoes("a"))
    }

    @Test fun chromeBookmarksFromZip() {
        fun list(vararg u: String) = "<!DOCTYPE NETSCAPE-Bookmark-file-1><DL><p><DT><H3>Mobile bookmarks</H3><DL><p>" + u.joinToString("") { "<DT><A HREF=\"$it\">$it</A>" } + "</DL><p></DL><p>"
        fun zip(vararg f: Pair<String, String>) = java.io.ByteArrayOutputStream().also { o -> java.util.zip.ZipOutputStream(o).use { z -> for ((n, t) in f) { z.putNextEntry(java.util.zip.ZipEntry(n)); z.write(t.toByteArray()); z.closeEntry() } } }.toByteArray().inputStream()
        val a = findBookmarks(zip("Takeout/Chrome/History.json" to "{}", "Takeout/Chrome/Reading List.html" to list("https://r.com", "https://s.com", "https://t.com"), "Takeout/Chrome/Bookmarks.html" to list("https://a.com", "https://b.com"), "Takeout/archive_browser.html" to "<a href='x'>x</a>"))
        assertTrue(a.zip); assertEquals(listOf("https://a.com", "https://b.com"), a.marks.flat().map { it.url }); assertEquals("Mobile bookmarks", a.marks.single().title)
        assertEquals(2, findBookmarks(zip("Takeout/Chrome/Lesezeichen.html" to list("https://a.com", "https://b.com"), "Takeout/Chrome/Leseliste.html" to list("https://r.com"))).marks.flat().size)
        val plain = findBookmarks(list("https://a.com").byteInputStream()); assertFalse(plain.zip); assertEquals(1, plain.marks.flat().size)
        assertTrue(findBookmarks(zip("a.json" to "{}")).marks.isEmpty()); assertTrue(findBookmarks("".byteInputStream()).marks.isEmpty())
    }

    private fun shape(l: List<Node>): List<Any> = l.map { if (it.url != null) it.title to it.url else it.title to shape(it.children) }

    @Test fun importingAgainAddsOnlyWhatIsNew() {
        fun m(t: String) = Node(t, "https://$t.com")
        fun f(t: String, vararg n: Node) = Node(t, children = n.toList())
        val one = listOf(f("Bar", m("a"), f("In", m("b")), m("z")))
        assertEquals(one, one.joined(listOf(f("Bar", m("a"), f("In", m("b")), m("z")))))
        // New ones land where they are in the file, and a page that is elsewhere already still goes in its folder.
        val two = listOf(f("New", m("n")), f("Bar", m("a"), m("x"), f("In", m("b"), m("a")), f("Empty"), m("z")))
        assertEquals(shape(two), shape(one.joined(two)))
        // What is someone's own stays, above things from a file that has nothing in common with it.
        assertEquals(listOf("own", "a", "b"), listOf(m("own")).joined(listOf(m("a"), m("b"))).map { it.title })
        // Two folders of one name are two folders, each with its own.
        val twins = listOf(f("Same", m("a")), f("Same", m("b"))); assertEquals(shape(twins), shape(emptyList<Node>().joined(twins))); assertEquals(shape(twins), shape(twins.joined(twins.map { it.copy(id = it.id + "x") })))
    }

    @Test fun importKeepsEveryBookmarkInItsPlace() {
        fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;").replace("'", "&#39;")
        val names = listOf("Plain", "A & B", "1 < 2 > 0", "\"Quoted\" 'it'", "Caf\u00e9 \uD83C\uDF55", "&amp; itself", "</A> or <DL>", "Plain")
        for (seed in 1..300) {
            val r = java.util.Random(seed.toLong())
            fun tree(d: Int): List<Node> = List(r.nextInt(if (d == 0) 6 else 5)) { val t = names[r.nextInt(names.size)]; if (d < 5 && r.nextInt(3) == 0) Node(t, children = tree(d + 1)) else Node(t, "https://s${r.nextInt(6)}.com/?a=1&b=${r.nextInt(3)}") }
            fun html(l: List<Node>, ind: String): String = l.joinToString("") { if (it.url != null) "$ind<DT><A HREF=\"${esc(it.url!!)}\" ADD_DATE=\"1\" ICON_URI=\"https://x.com/a>b.png\">${esc(it.title)}</A>\r\n" else "$ind<DT><H3 ADD_DATE=\"0\" LAST_MODIFIED=\"1\">${esc(it.title)}</H3>\r\n$ind<DL><p>\r\n${html(it.children, "$ind    ")}$ind</DL><p>\r\n" }
            val t = tree(0); val file = "<!DOCTYPE NETSCAPE-Bookmark-file-1>\n<!-- This is an automatically generated file.\nDO NOT EDIT! <DL> -->\n<TITLE>Bookmarks</TITLE>\n<H1>Bookmarks</H1>\n<DL><p>\n${html(t, "    ")}</DL><p>\n"
            assertEquals("seed $seed", shape(t), shape(parseBookmarks(file)))
            val got = parseBookmarks(file); val once = emptyList<Node>().joined(got); assertEquals(shape(t), shape(once)); assertEquals(once, once.joined(parseBookmarks(file)))
            // Taking any part away and importing again brings it back to where it was, as long as things can be told apart.
            var k = 0; fun own(l: List<Node>): List<Node> = l.map { n -> k++; if (n.url != null) Node("n$k", "https://s$k.com") else Node("n$k", children = own(n.children)) }
            val u = own(t); val ids = ArrayList<String>(); fun walk(l: List<Node>) { for (n in l) { ids += n.id; walk(n.children) } }; walk(u)
            for (id in ids) { val less = u.without(id); if (less.isNotEmpty()) assertEquals(shape(u), shape(less.joined(parseBookmarks("<DL><p>${html(u, "")}</DL>")))) }
        }
    }

    @Test fun googlesChromeFile() {
        val f = findBookmarks("""<!DOCTYPE NETSCAPE-Bookmark-file-1>
<!-- This is an automatically generated file.
It will be read and overwritten.
DO NOT EDIT! -->
<META HTTP-EQUIV="Content-Type" CONTENT="text/html; charset=UTF-8">
<TITLE>Bookmarks</TITLE>
<H1>Bookmarks</H1>
<DL><p>
    <DT><H3 ADD_DATE="0" LAST_MODIFIED="1">Bookmark Bar</H3>
    <DL><p>
    </DL><p>
    <DT><H3 ADD_DATE="0" LAST_MODIFIED="1">Synced Bookmarks</H3>
    <DL><p>
        <DT><H3 ADD_DATE="1" LAST_MODIFIED="2">Games</H3>
        <DL><p>
            <DT><A HREF="https://a.com/" ADD_DATE="1" LAST_MODIFIED="2" ICON_URI="https://a.com/i.png">A</A>
            <DT><A HREF="chrome://flags/" ADD_DATE="1">Flags</A>
        </DL><p>
        <DT><A HREF="https://b.com/" ADD_DATE="1">B</A>
    </DL><p>
</DL><p>""".byteInputStream())
        assertEquals(1, f.left); assertEquals("[(Synced Bookmarks, [(Games, [(A, https://a.com/)]), (B, https://b.com/)])]", shape(f.marks).toString()); assertEquals("Mobile bookmarks", f.marks.namedAsChrome()[0].title)
    }

    @Test fun githubRepositories() {
        for (u in listOf("https://github.com/Deli5150/GitStore", "https://github.com/Deli5150/GitStore/", "https://www.github.com/Deli5150/GitStore/releases/tag/v1?x=1#y", "http://github.com/Deli5150/GitStore.git", "https://github.com/Deli5150/GitStore/blob/main/a%20b.kt")) assertEquals(u, "Deli5150/GitStore", githubRepo(u))
        assertEquals("a-b/c.d_e-f", githubRepo("https://github.com/a-b/c.d_e-f"))
        for (u in listOf("https://github.com/", "https://github.com/Deli5150", "https://github.com/settings/profile", "https://github.com/topics/android", "https://github.com/orgs/google/repositories", "https://gist.github.com/a/b", "https://github.com.evil.com/a/b", "https://evil.com/github.com/a/b", "https://docs.github.com/en/rest", "https://github.com/a/..", "https://github.com/search/advanced", "about:blank")) assertNull(u, githubRepo(u))
    }
}
