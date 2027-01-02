package app.mobilebrowser.web

/**
 * One explicit request, shared between the sheet and the service on the main thread.
 * Times are elapsedRealtime milliseconds. Enabling the setting starts a shorter wait
 * for Android to bind the service. Only a connected service can acknowledge a start.
 */
internal class CopyRequest(now: Long) {
    enum class State { WAITING, STARTED, EXPIRED, CANCELLED }

    private var deadline = now + 10 * 60_000L
    private var state = State.WAITING

    fun status(now: Long, enabled: Boolean): State {
        if (state == State.WAITING) {
            if (enabled) deadline = minOf(deadline, now + 15_000L)
            if (now >= deadline) state = State.EXPIRED
        }
        return state
    }

    fun start(now: Long): Boolean {
        if (status(now, true) != State.WAITING) return false
        state = State.STARTED
        return true
    }

    fun cancel() {
        if (state == State.WAITING) state = State.CANCELLED
    }
}
