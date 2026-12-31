package app.mobilebrowser.web

import android.content.Context
import android.hardware.input.InputManager
import android.os.*
import android.view.*
import androidx.compose.runtime.*
import kotlin.math.abs

/** Game controllers: whether one is connected, and whether it is being used. [browsing] is whether it works the browser rather than the page. */
class Pads(app: Context, private val browsing: () -> Boolean) : InputManager.InputDeviceListener {
    private val manager = app.getSystemService(InputManager::class.java); private val main = Handler(Looper.getMainLooper())
    /** The name of the one connected, or null. */
    var name by mutableStateOf<String?>(null); private set
    /** The buttons have been asked back for a moment, although there is one. */
    var peek by mutableStateOf(false)
    private var since = 0L
    private var ids = emptySet<Int>()
    /** Goes up while a controller browses, about once a second. */
    var beat by mutableLongStateOf(0L); private set
    fun has(id: Int) = id in ids
    /** Used in the last few minutes. Without touches the screen would go dark in the middle of a game. */
    var active by mutableStateOf(false); private set
    private val rest = Runnable { active = false }

    init { manager.registerInputDeviceListener(this, main); look() }
    private fun look() { val all = InputDevice.getDeviceIds().toList().mapNotNull { id -> InputDevice.getDevice(id)?.takeIf(::isPad) }; ids = all.map { it.id }.toSet(); name = all.firstOrNull()?.name?.ifBlank { "Controller" }; if (name == null) peek = false }
    override fun onInputDeviceAdded(id: Int) = look()
    override fun onInputDeviceRemoved(id: Int) = look()
    override fun onInputDeviceChanged(id: Int) = look()

    /** Some phones pass off their fingerprint reader or their side keys as a controller. Those have no stick. */
    private fun isPad(d: InputDevice) = !d.isVirtual && d.supportsSource(InputDevice.SOURCE_GAMEPAD) && d.supportsSource(InputDevice.SOURCE_JOYSTICK) &&
        d.getMotionRange(MotionEvent.AXIS_X, InputDevice.SOURCE_JOYSTICK) != null && d.hasKeys(KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_BUTTON_B).all { it }

    fun show() { since = SystemClock.uptimeMillis(); peek = true }
    fun heard(e: KeyEvent) { if (e.isFromSource(InputDevice.SOURCE_GAMEPAD) && KeyEvent.isGamepadButton(e.keyCode)) used() }
    /** A stick is never quite still. */
    fun heard(e: MotionEvent) { if (e.isFromSource(InputDevice.SOURCE_JOYSTICK) && intArrayOf(MotionEvent.AXIS_X, MotionEvent.AXIS_Y, MotionEvent.AXIS_Z, MotionEvent.AXIS_RZ).any { abs(e.getAxisValue(it)) > 0.5f }) used() }
    /** The pointer is on the move. A stick that is held still sends nothing by itself. */
    fun busy() { val t = SystemClock.uptimeMillis(); if (t - beat > 1000) beat = t }
    private var told = 0L
    private fun used() {
        val t = SystemClock.uptimeMillis()
        // Back to the game. A thumb may still have been on the stick when the buttons were asked for.
        if (peek && t - since > 1500 && !browsing()) peek = false
        if (t - told < 1000 && active) return
        told = t; active = true; main.removeCallbacks(rest); main.postDelayed(rest, 5 * 60_000L)
    }
}
