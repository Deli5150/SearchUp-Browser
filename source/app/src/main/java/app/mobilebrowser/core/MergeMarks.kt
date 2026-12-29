package app.mobilebrowser.core

/** Bookmarks laid out flat: what each thing is, what it is in, and what is in it from top to bottom. */
private class Flat(l: List<Space>) {
    val spaces = LinkedHashMap<String, Space>(); val nodes = LinkedHashMap<String, Node>(); val up = HashMap<String, String>(); val kids = HashMap<String, MutableList<String>>()
    init { for (s in l) if (spaces.putIfAbsent(s.id, s.copy(items = emptyList())) == null) lay(s.id, s.items) }
    private fun lay(p: String, l: List<Node>) { for (n in l) if (n.id !in nodes) { put(n, p); lay(n.id, n.children) } }
    fun put(n: Node, p: String) { nodes[n.id] = n.copy(children = emptyList()); up[n.id] = p; kids.getOrPut(p) { mutableListOf() } += n.id }
    fun within(p: String) = kids[p].orEmpty()
    private fun of(p: String): List<Node> = within(p).map { nodes.getValue(it).copy(children = of(it)) }
    fun tree(): List<Space> = spaces.values.map { it.copy(items = of(it.id)) }
}

/** The first time two phones meet: everything of both, with what is plainly the same thing only once. */
private fun meet(mine: List<Space>, theirs: List<Space>): List<Space> {
    val t = Flat(theirs); val m = Flat(mine); val same = HashMap<String, String>()
    for (s in m.spaces.values) {
        val twin = t.spaces[s.id] ?: t.spaces.values.firstOrNull { it.name.equals(s.name, true) && it.locked == s.locked }
        // The empty space every phone starts with is nobody's.
        if (twin == null && m.within(s.id).isEmpty() && s.icon == "bookmark" && s.color == 0L && !s.locked) continue
        if (twin == null) t.spaces[s.id] = s
        same[s.id] = twin?.id ?: s.id
    }
    // Folders come before what is in them.
    for ((id, n) in m.nodes) {
        val p = same[m.up[id]] ?: continue
        val twin = if (id in t.nodes) id else t.within(p).firstOrNull { k -> t.nodes.getValue(k).let { if (n.url != null) it.url == n.url else it.url == null && it.title == n.title } }
        if (twin == null) t.put(n, p); same[id] = twin ?: id
    }
    return t.tree()
}

/**
 * Brings the bookmarks of two phones together, [base] being what they last agreed on. A bookmark can be renamed on one and moved on
 * the other. What was deleted on one but changed on the other stays, along with whatever it is in.
 */
fun mergeSpaces(base: List<Space>?, mine: List<Space>, theirs: List<Space>): List<Space> {
    if (mine == theirs || mine == base) return theirs
    if (theirs == base) return mine
    if (base == null) return meet(mine, theirs)
    val b = Flat(base); val m = Flat(mine); val t = Flat(theirs)
    val spaces = LinkedHashMap<String, Space>(); val nodes = LinkedHashMap<String, Node>(); val up = HashMap<String, String>()
    for (id in t.spaces.keys + m.spaces.keys) pick(b.spaces[id], m.spaces[id], t.spaces[id], false)?.let { spaces[id] = it }
    for (id in t.nodes.keys + m.nodes.keys) {
        val x = b.nodes[id]; val y = m.nodes[id]; val z = t.nodes[id]
        if (y != null && z != null) { nodes[id] = pick(x, y, z, false)!!; up[id] = pick(b.up[id], m.up[id], t.up[id], false)!! }
        else { val f = if (y != null) m else t; if (x == null || f.nodes[id] != x || f.up[id] != b.up[id]) { nodes[id] = f.nodes.getValue(id); up[id] = f.up.getValue(id) } }
    }
    for (id in nodes.keys.toList()) {
        var p = up.getValue(id)
        while (p !in spaces && p !in nodes) {
            val f = listOf(m, t, b).first { p in it.spaces || p in it.nodes }
            f.spaces[p]?.let { spaces[p] = it } ?: run { nodes[p] = f.nodes.getValue(p); up[p] = f.up.getValue(p); p = up.getValue(p) }
        }
    }
    // Two folders, each put inside the other.
    for (id in nodes.keys) { val seen = hashSetOf(id); var p = up.getValue(id); while (p in nodes) { if (p == id) up[id] = spaces.keys.first(); if (!seen.add(p)) break; p = up.getValue(p) } }

    val out = Flat(emptyList()); val inside = nodes.keys.groupBy { up.getValue(it) }
    fun order(all: Collection<String>, x: List<String>, y: List<String>, z: List<String>): List<String> {
        val l = (if (y == x) z else y).toMutableList(); val rest = if (y == x) y else z
        rest.forEachIndexed { i, k -> if (k !in l) l.add(if (i == 0) 0 else l.indexOf(rest[i - 1]) + 1, k) }
        val here = all.toSet(); return (l + all).filter { it in here }.distinct()
    }
    for (id in order(spaces.keys, b.spaces.keys.toList(), m.spaces.keys.toList(), t.spaces.keys.toList())) out.spaces[id] = spaces.getValue(id)
    for ((p, l) in inside) for (id in order(l, b.within(p), m.within(p), t.within(p))) out.put(nodes.getValue(id), p)
    return out.tree().ifEmpty { theirs }
}
