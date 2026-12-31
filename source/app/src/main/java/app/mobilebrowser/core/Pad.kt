package app.mobilebrowser.core

import kotlin.math.hypot

/** A button of a game controller, and what it does while browsing unless someone chose otherwise. */
class PadButton(val id: String, val name: String, val first: String)

/** Named after the Xbox layout, which is how Android reports them whatever is printed on the controller. */
val padButtons = listOf(
    PadButton("a", "A", "click"), PadButton("b", "B", "back"), PadButton("x", "X", "search"), PadButton("y", "Y", "bookmarks"),
    PadButton("r2", "R2", "click"), PadButton("l2", "L2", "menu"), PadButton("r1", "R1", "next"), PadButton("l1", "L1", "prev"),
    PadButton("up", "D-Pad Up", "play"), PadButton("down", "D-Pad Down", "full"), PadButton("left", "D-Pad Left", "rewind"), PadButton("right", "D-Pad Right", "skip"),
    PadButton("start", "Start", ""), PadButton("select", "Select", ""), PadButton("l3", "Left Stick Press", ""), PadButton("r3", "Right Stick Press", ""),
)

val padActions = listOf(
    "click" to "Left Click", "menu" to "Right Click", "back" to "Back", "forward" to "Forward", "reload" to "Reload", "search" to "Search Box", "bookmarks" to "Bookmarks", "tabs" to "Tabs",
    "prev" to "Previous Tab", "next" to "Next Tab", "play" to "Play or Pause", "rewind" to "Back 10 Seconds", "skip" to "Forward 10 Seconds", "full" to "Full Screen Video",
    "mute" to "Mute", "louder" to "Volume Up", "quieter" to "Volume Down", "mode" to "Switch to Gamepad", "" to "Nothing",
)
val padSticks = listOf("mouse" to "Mouse", "scroll" to "Scroll", "" to "Nothing")
val padSpeeds = listOf(0 to "Slow", 1 to "Normal", 2 to "Fast", 3 to "Very Fast")

/** What the button [id] does. A choice this version doesn't know, from a phone with a newer one, counts as none. */
fun Prefs.padDoes(id: String): String = padKeys[id]?.takeIf { a -> padActions.any { it.first == a } } ?: padButtons.firstOrNull { it.id == id }?.first.orEmpty()
/** Only what differs from the start is written down. */
fun Prefs.withPad(id: String, action: String) = copy(padKeys = if (padButtons.firstOrNull { it.id == id }?.first == action) padKeys - id else padKeys + (id to action))

/** Where a stick is pushed, without the wobble around its middle, and gentler near it so that small links can be hit. */
fun stick(x: Float, y: Float): Pair<Float, Float> {
    val far = hypot(x, y); if (!(far > DEAD)) return 0f to 0f
    val k = ((far - DEAD) / (1 - DEAD)).coerceAtMost(1f).let { it * it } / far
    return x * k to y * k
}
private const val DEAD = 0.16f

/** Dp per second with a stick pushed all the way. */
fun pointerSpeed(level: Int) = floatArrayOf(480f, 850f, 1300f, 1900f)[level.coerceIn(0, 3)]
fun scrollSpeed(level: Int) = floatArrayOf(600f, 1200f, 2000f, 3200f)[level.coerceIn(0, 3)]
