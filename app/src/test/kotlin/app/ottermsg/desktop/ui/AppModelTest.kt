package app.ottermsg.desktop.ui

import app.ottermsg.desktop.di.DesktopComponent
import app.ottermsg.desktop.engine.EngineHost.Boot
import app.ottermsg.desktop.res.Res
import app.ottermsg.desktop.res.*
import app.ottermsg.desktop.ui.onboarding.FakeRegistrar
import app.ottermsg.desktop.ui.onboarding.FakeRestorer
import app.ottermsg.desktop.ui.onboarding.OnboardingModel
import app.ottermsg.desktop.ui.onboarding.OnboardingStep
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.reflect.Proxy

@OptIn(ExperimentalCoroutinesApi::class)
class AppModelTest {
    /** A component nobody calls into: the model hands it on, the lambdas below stand in for the engine. */
    private val component = Proxy.newProxyInstance(javaClass.classLoader, arrayOf(DesktopComponent::class.java)) { proxy, m, args ->
        when (m.name) {
            "equals" -> proxy === args!![0]
            "hashCode" -> System.identityHashCode(proxy)
            "toString" -> "FakeComponent"
            else -> error("unexpected call ${m.name}")
        }
    } as DesktopComponent

    private class FakeEngine(vararg boots: Boot) : Engine {
        val queue = ArrayDeque(boots.toList())
        val log = mutableListOf<String>()
        var unlockOk = true
        var setFails = false
        var moveFails = false
        var moveUndoFails = false
        override fun boot(): Boot = queue.removeFirst().also { log += "boot" }
        override fun start() { log += "start" }
        override fun setStartPassword(pw: CharArray) { if (setFails) throw IllegalStateException("x"); log += "set:${String(pw)}" }
        override fun unlockWithStartPassword(pw: CharArray): Boolean { log += "unlock:${String(pw)}"; return unlockOk }
        override fun moveDataAside() {
            if (moveUndoFails) throw app.ottermsg.desktop.engine.LostData.PartlyMovedException(java.io.File("lost-x"), java.io.IOException("x"))
            if (moveFails) throw java.io.IOException("x"); log += "aside"
        }
        override fun stop() { log += "stop" }
    }

    private var username: String? = null
    private val restoreFlags = mutableListOf<Boolean>()

    private fun TestScope.model(e: Engine): AppModel {
        val d = UnconfinedTestDispatcher(testScheduler)
        return AppModel(e, CoroutineScope(backgroundScope.coroutineContext + d), d, usernameOf = { username }) { _, restore ->
            restoreFlags += restore; OnboardingModel(FakeRegistrar(), FakeRestorer(), restore)
        }
    }

    @Test fun readyWithAccountIsMainAndStarted() = runTest {
        username = "anna"
        val e = FakeEngine(Boot.Ready(component))
        val m = model(e); m.boot()
        val s = m.state.value as AppState.Main
        assertSame(component, s.component); assertEquals("anna", s.username)
        assertEquals(listOf("boot", "start"), e.log)
    }

    @Test fun readyWithoutAccountIsOnboardingThenMainWhenDone() = runTest {
        val e = FakeEngine(Boot.Ready(component))
        val m = model(e); m.boot()
        val ob = m.state.value as AppState.Onboarding
        assertEquals(OnboardingStep.WELCOME, ob.model.state.value.step)
        assertEquals(listOf(false), restoreFlags)
        username = "anna"
        ob.model.skipHistory() // any way to DONE
        assertEquals(AppState.Main(component, "anna"), m.state.value)
    }

    @Test fun eachBootOutcome() = runTest {
        for ((boot, expected) in listOf(
            Boot.NeedsStartPassword(firstTime = true) to AppState.StartPassword(true),
            Boot.NeedsStartPassword(firstTime = false) to AppState.StartPassword(false),
            Boot.KeyStoreLost to AppState.KeyStoreLost(),
            Boot.KeyStoreUnavailable to AppState.KeyStoreUnavailable(),
            Boot.WrongDatabaseKey to AppState.WrongKey(),
        )) {
            val m = model(FakeEngine(boot)); m.boot()
            assertEquals(expected, m.state.value)
        }
    }

    @Test fun firstStartPasswordIsCheckedThenSetThenBooted() = runTest {
        username = "anna"
        val e = FakeEngine(Boot.NeedsStartPassword(true), Boot.Ready(component))
        val m = model(e); m.boot()
        m.submitStartPassword("short".toCharArray(), "short".toCharArray())
        assertEquals(Res.string.key_password_short, (m.state.value as AppState.StartPassword).error)
        m.submitStartPassword("0123456789".toCharArray(), "0123456789x".toCharArray())
        assertEquals(Res.string.key_password_mismatch, (m.state.value as AppState.StartPassword).error)
        m.submitStartPassword("0123456789".toCharArray(), "0123456789".toCharArray())
        assertTrue(m.state.value is AppState.Main)
        assertEquals(listOf("boot", "set:0123456789", "boot", "start"), e.log)
    }

    @Test fun wrongUnlockShowsErrorRightOneBoots() = runTest {
        username = "anna"
        val e = FakeEngine(Boot.NeedsStartPassword(false), Boot.Ready(component))
        val m = model(e); m.boot()
        e.unlockOk = false
        val pw = "wrong".toCharArray()
        m.submitStartPassword(pw)
        assertEquals(AppState.StartPassword(false, error = Res.string.key_password_wrong), m.state.value)
        assertTrue("the password is wiped", pw.all { it == '\u0000' })
        e.unlockOk = true
        m.submitStartPassword("right".toCharArray())
        assertTrue(m.state.value is AppState.Main)
    }

    @Test fun unavailableRetries() = runTest {
        username = "anna"
        val m = model(FakeEngine(Boot.KeyStoreUnavailable, Boot.KeyStoreUnavailable, Boot.Ready(component))); m.boot()
        m.retry(); assertEquals(AppState.KeyStoreUnavailable(), m.state.value)
        m.retry(); assertTrue(m.state.value is AppState.Main)
    }

    @Test fun lostMovesDataAsideAndOpensTheRestoreFlow() = runTest {
        val e = FakeEngine(Boot.KeyStoreLost, Boot.Ready(component))
        val m = model(e); m.boot()
        m.restoreFromBackup()
        val ob = m.state.value as AppState.Onboarding
        assertEquals(OnboardingStep.RESTORE_LINK, ob.model.state.value.step)
        assertEquals(listOf("boot", "aside", "boot", "start"), e.log)
    }

    @Test fun wrongKeyCanAlsoRestore() = runTest {
        val e = FakeEngine(Boot.WrongDatabaseKey, Boot.NeedsStartPassword(true))
        val m = model(e); m.boot()
        m.restoreFromBackup()
        assertEquals(AppState.StartPassword(true), m.state.value)
        assertEquals(listOf("boot", "aside", "boot"), e.log)
    }

    @Test fun aFailedMoveIsShownAndCanBeRetried() = runTest {
        val e = FakeEngine(Boot.KeyStoreLost, Boot.Ready(component))
        val m = model(e); m.boot()
        e.moveFails = true
        m.restoreFromBackup()
        assertEquals(AppState.KeyStoreLost(error = Res.string.key_move_failed), m.state.value)
        e.moveFails = false
        m.restoreFromBackup()
        assertTrue(m.state.value is AppState.Onboarding)
    }

    @Test fun aMoveThatCouldNotBeUndoneSaysSomeFilesMovedAside() = runTest {
        val e = FakeEngine(Boot.KeyStoreLost).apply { moveUndoFails = true }
        val m = model(e); m.boot(); m.restoreFromBackup()
        assertEquals(AppState.KeyStoreLost(error = Res.string.key_move_partial), m.state.value)
    }

    @Test fun aFailedMoveOnWrongKeyToo() = runTest {
        val e = FakeEngine(Boot.WrongDatabaseKey).apply { moveFails = true }
        val m = model(e); m.boot(); m.restoreFromBackup()
        assertEquals(AppState.WrongKey(error = Res.string.key_move_failed), m.state.value)
    }

    @Test fun settingTheStartPasswordFailingIsNotAWrongPassword() = runTest {
        val e = FakeEngine(Boot.NeedsStartPassword(true)).apply { setFails = true }
        val m = model(e); m.boot()
        m.submitStartPassword("0123456789".toCharArray(), "0123456789".toCharArray())
        assertEquals(AppState.StartPassword(true, error = Res.string.key_error_generic), m.state.value)
    }

    @Test fun forgottenStartPasswordMovesDataAsideThenRestores() = runTest {
        val e = FakeEngine(Boot.NeedsStartPassword(false), Boot.NeedsStartPassword(true), Boot.Ready(component))
        val m = model(e); m.boot()
        m.restoreFromBackup()
        assertEquals(AppState.StartPassword(true), m.state.value)
        m.submitStartPassword("0123456789".toCharArray(), "0123456789".toCharArray())
        val ob = m.state.value as AppState.Onboarding
        assertEquals(OnboardingStep.RESTORE_LINK, ob.model.state.value.step)
        assertEquals(listOf("boot", "aside", "boot", "set:0123456789", "boot", "start"), e.log)
    }

    @Test fun firstRunCannotMoveDataAside() = runTest {
        val e = FakeEngine(Boot.NeedsStartPassword(true))
        val m = model(e); m.boot(); m.restoreFromBackup()
        assertEquals(AppState.StartPassword(true), m.state.value); assertEquals(listOf("boot"), e.log)
    }
}
