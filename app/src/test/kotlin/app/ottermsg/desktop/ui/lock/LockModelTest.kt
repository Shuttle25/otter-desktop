package app.ottermsg.desktop.ui.lock

import app.ottermsg.core.data.security.AppLock
import app.ottermsg.core.data.security.PinResult
import app.ottermsg.desktop.platform.NativeDialogs
import app.ottermsg.desktop.ui.settings.TestLock
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class LockModelTest {
    private fun PinInput.type(s: String) = s.forEach(::digit)

    @Test fun pinInputKeepsFourToEightDigitsAndWipesOnTake() {
        val p = PinInput()
        p.type("12a3")
        assertEquals(3, p.entered.value)
        assertFalse(p.ready)
        p.type("456789")
        assertEquals(8, p.entered.value) // never more than 8
        p.erase()
        assertEquals(7, p.entered.value)
        assertEquals("1234567", String(p.take()))
        assertEquals(0, p.entered.value)
    }

    @Test fun locksAtStartWhenOnAndUnlocksWithTheRightPin() = runTest(UnconfinedTestDispatcher()) {
        val t = TestLock()
        t.lock.enable("2468".toCharArray(), biometric = false)
        val fresh = TestLock().also { it.store.hash = t.store.hash } // a new run of the app
        var hooks = 0
        val m = LockModel(fresh.lock, backgroundScope, io = UnconfinedTestDispatcher(testScheduler), onLocked = { hooks++ }, now = { fresh.now })
        runCurrent()
        assertTrue(m.initialized.value)
        assertTrue(m.locked.value)
        assertEquals(1, hooks) // drop the decoded pictures and open files
        m.checker.input.type("1111"); m.submit(); runCurrent()
        assertEquals(PinResult.Wrong(AppLock.FREE_TRIES - 1), m.checker.state.value.result)
        assertTrue(m.locked.value)
        m.checker.input.type("2468"); m.submit(); runCurrent()
        assertFalse(m.locked.value)
        assertNull(m.checker.state.value.result)
    }

    @Test fun fiveWrongPinsWaitThenThePadComesBack() = runTest(UnconfinedTestDispatcher()) {
        val t = TestLock()
        t.lock.enable("2468".toCharArray(), biometric = false)
        t.lock.lockNow()
        val m = LockModel(t.lock, backgroundScope, io = UnconfinedTestDispatcher(testScheduler), now = { t.now })
        runCurrent()
        repeat(AppLock.FREE_TRIES) { m.checker.input.type("0000"); m.submit(); runCurrent() }
        val r = m.checker.state.value.result
        assertTrue(r is PinResult.Wait)
        assertFalse(m.checker.state.value.enabled)
        m.submit(); runCurrent() // ignored during the wait (the pad and the keyboard are off)
        assertTrue(m.locked.value)
        t.now += AppLock.BASE_WAIT_MS
        advanceTimeBy(AppLock.BASE_WAIT_MS + 1); runCurrent()
        assertTrue(m.checker.state.value.enabled)
        m.checker.input.type("2468"); m.submit(); runCurrent()
        assertFalse(m.locked.value)
    }

    @Test fun timeoutCountsFromTheWindowLosingFocus() = runTest(UnconfinedTestDispatcher()) {
        val t = TestLock()
        t.lock.init() // this run's start, before the PIN was set
        t.lock.enable("2468".toCharArray(), biometric = false)
        t.lock.setTimeoutMs(60_000)
        var hooks = 0
        val m = LockModel(t.lock, backgroundScope, io = UnconfinedTestDispatcher(testScheduler), onLocked = { hooks++ }, now = { t.now })
        runCurrent()
        assertFalse(m.locked.value)
        m.setVisible(false); t.now += 30_000; m.setVisible(true)
        assertFalse(m.locked.value)
        m.setVisible(false); t.now += 61_000; m.setVisible(true)
        runCurrent()
        assertTrue(m.locked.value)
        assertEquals(1, hooks)
    }

    @Test fun immediatelyLocksOnLosingFocusAndLockNowNeedsThePinSet() = runTest(UnconfinedTestDispatcher()) {
        val t = TestLock()
        val m = LockModel(t.lock, backgroundScope, io = UnconfinedTestDispatcher(testScheduler), now = { t.now })
        runCurrent()
        m.lockNow()
        assertFalse(m.locked.value) // off: Ctrl+L does nothing
        t.lock.enable("2468".toCharArray(), biometric = false)
        t.lock.setTimeoutMs(0)
        m.setVisible(false)
        assertTrue(m.locked.value)
    }

    @Test fun theTestOverrideLocksAfterItsTimeAway() = runTest(UnconfinedTestDispatcher()) {
        val t = TestLock()
        t.lock.init()
        t.lock.enable("2468".toCharArray(), biometric = false)
        t.lock.setTimeoutMs(30 * 60_000L)
        val m = LockModel(t.lock, backgroundScope, io = UnconfinedTestDispatcher(testScheduler), now = { t.now }, lockAfterMs = 5_000)
        runCurrent()
        m.setVisible(false)
        advanceTimeBy(4_000); runCurrent()
        assertFalse(m.locked.value)
        advanceTimeBy(1_001); runCurrent()
        assertTrue(m.locked.value)
        assertEquals(5_000L, LockModel.testTimeout { if (it == "otter.lockTimeoutMs") "5000" else null })
        assertNull(LockModel.testTimeout { null })
    }

    @Test fun aNativeDialogOpenLongerThanTheTimeoutLocksWhenItCloses() = runTest(UnconfinedTestDispatcher()) {
        val t = TestLock()
        t.lock.init()
        t.lock.enable("2468".toCharArray(), biometric = false)
        t.lock.setTimeoutMs(5 * 60_000L)
        val m = LockModel(t.lock, backgroundScope, io = UnconfinedTestDispatcher(testScheduler), now = { t.now })
        runCurrent()
        try {
            NativeDialogs.showing { t.now += 4 * 60_000L }
            assertFalse(m.locked.value)
            NativeDialogs.showing { NativeDialogs.showing { t.now += 1_000 }; t.now += 5 * 60_000L } // nested: from the first
            assertTrue(m.locked.value)
            t.lock.tryPin("2468".toCharArray())
            t.lock.setTimeoutMs(0) // «Сразу»: a dialog is the app in use; only one left open for a minute locks
            NativeDialogs.showing { t.now += 10_000 }
            assertFalse(m.locked.value)
            NativeDialogs.showing { t.now += 60_000 }
            assertTrue(m.locked.value)
        } finally { m.close() }
        t.lock.tryPin("2468".toCharArray())
        NativeDialogs.showing { t.now += 60 * 60_000L }
        assertFalse(m.locked.value) // closed: no longer listening
    }

    @Test fun waitText() {
        assertEquals("0:30", waitText(29_001))
        assertEquals("1:00", waitText(60_000))
        assertEquals("0:00", waitText(-5))
    }
}
