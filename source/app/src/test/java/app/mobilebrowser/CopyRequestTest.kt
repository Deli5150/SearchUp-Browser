package app.mobilebrowser

import app.mobilebrowser.web.CopyRequest
import app.mobilebrowser.web.CopyRequest.State
import org.junit.Assert.*
import org.junit.Test

class CopyRequestTest {
    @Test fun enablingTheSettingDoesNotConsumeARequest() {
        val r = CopyRequest(100)
        assertEquals(State.WAITING, r.status(1_000, true))
        assertEquals(State.WAITING, r.status(10_000, true))
        assertTrue(r.start(12_000))
        r.cancel() // sheet dismissal after acknowledgement
        assertEquals(State.STARTED, r.status(90_000, false))
        assertFalse(r.start(90_000))
    }

    @Test fun alreadyConnectedStartsImmediately() {
        val r = CopyRequest(100)
        assertTrue(r.start(100))
        assertFalse(r.start(101))
    }

    @Test fun timeoutCannotSlideForwardOrStartLate() {
        val r = CopyRequest(100)
        r.status(500, true)
        assertEquals(State.WAITING, r.status(15_499, true))
        assertFalse(r.start(15_500))
        assertEquals(State.EXPIRED, r.status(15_501, true))
        assertFalse(CopyRequest(500).start(600_500))
    }

    @Test fun abandonedRequestsNeverStart() {
        val r = CopyRequest(100)
        r.cancel()
        assertFalse(r.start(101))
        assertEquals(State.CANCELLED, r.status(102, true))
    }
}
