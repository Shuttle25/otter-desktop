package app.ottermsg.desktop.ui.settings

import app.ottermsg.core.data.security.AppLock
import app.ottermsg.core.data.Clock
import app.ottermsg.core.data.security.PinResult
import app.ottermsg.desktop.files.OpenFiles
import app.ottermsg.desktop.files.OpenFolder
import app.ottermsg.desktop.prefs.DesktopPrefs
import app.ottermsg.desktop.res.Res
import app.ottermsg.desktop.res.*
import app.ottermsg.desktop.ui.SettingsMemory
import app.ottermsg.desktop.ui.main.AppWork
import app.ottermsg.desktop.ui.main.ConversationMedia
import app.ottermsg.desktop.ui.main.dropOnLock
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermissions

@OptIn(ExperimentalCoroutinesApi::class)
class ReviewFixesTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun hidingWhileTheSeedLoadsNeverShowsTheWords() = runTest(UnconfinedTestDispatcher()) {
        val gate = CompletableDeferred<Unit>()
        val io = UnconfinedTestDispatcher(testScheduler)
        val p = RecoveryPhraseModel({ gate.await(); SEED.copyOf() }, TestLock().lock, backgroundScope, io)
        p.show(); runCurrent()
        assertEquals(RecoveryPhraseModel.Ui.Confirm, p.ui.value) // still loading
        p.hide()
        gate.complete(Unit); runCurrent()
        assertEquals(RecoveryPhraseModel.Ui.Confirm, p.ui.value)
        p.show(); runCurrent()
        assertTrue(p.ui.value is RecoveryPhraseModel.Ui.Shown)
    }

    @Test fun hidingWhileThePinIsCheckedNeverShowsTheWords() = runTest(UnconfinedTestDispatcher()) {
        val t = TestLock()
        t.lock.enable("1234".toCharArray(), biometric = false)
        val io = kotlinx.coroutines.test.StandardTestDispatcher(testScheduler) // the PIN check waits for runCurrent
        val p = RecoveryPhraseModel({ SEED.copyOf() }, t.lock, backgroundScope, io)
        assertEquals(RecoveryPhraseModel.Ui.Pin, p.ui.value)
        "1234".forEach(p.checker.input::digit); p.submitPin()
        p.hide() // focus lost while the check runs
        runCurrent(); runCurrent()
        assertEquals(RecoveryPhraseModel.Ui.Pin, p.ui.value)
        "1234".forEach(p.checker.input::digit); p.submitPin()
        runCurrent(); runCurrent()
        assertTrue(p.ui.value is RecoveryPhraseModel.Ui.Shown)
    }

    @Test fun lockWritesThatFailShowAMessageAndChangeResultsAreNamed() = runTest(UnconfinedTestDispatcher()) {
        val store = object : FakeLockStore() { override suspend fun setPinHash(v: ByteArray?) = throw IllegalStateException("disk") }
        val lock = AppLock(store, Clock { 0L }, PlainHasher)
        val io = UnconfinedTestDispatcher(testScheduler)
        val a = AppLockSettingsModel(lock, backgroundScope, io, AppWork(backgroundScope))
        a.turnOn()
        "1234".forEach(a.entry::digit); a.submitNew()
        "1234".forEach(a.entry::digit); a.submitNew(); runCurrent()
        assertFalse(lock.enabled.value)
        assertEquals(Res.string.lock_save_failed, a.ui.value.message)
        assertEquals(Res.string.lock_changed, AppLockSettingsModel.changeMessage(PinResult.Ok))
        assertEquals(Res.string.lock_change_refused, AppLockSettingsModel.changeMessage(PinResult.Wrong(3)))
        assertEquals(Res.string.lock_change_refused, AppLockSettingsModel.changeMessage(PinResult.Wait(5)))
        assertEquals(Res.string.lock_save_failed, AppLockSettingsModel.changeMessage(null))
    }

    @Test fun onLockTheDecodedPicturesOpenFilesAndSettingsPageGo() {
        var cleared = 0
        val media = object : ConversationMedia { override fun clearDecoded() { cleared++ } }
        val memory = SettingsMemory().apply { page = SettingsPage.PHRASE }
        val dir = tmp.newFolder("open")
        File(dir, "abc").mkdirs(); File(dir, "abc/secret.pdf").writeText("plain")
        val saved = OpenFiles.folder
        try {
            OpenFiles.folder = OpenFolder(dir, source = { null })
            dropOnLock(media, memory)
        } finally { OpenFiles.folder = saved }
        assertEquals(1, cleared)
        assertNull(memory.page)
        assertTrue(dir.listFiles().isNullOrEmpty())
    }

    @Test fun garbagePrefsReadAsDefaultsAndTheFileIsOwnerOnly() {
        val dir = tmp.newFolder()
        val f = File(dir, "ui.properties")
        f.writeBytes(ByteArray(4096) { (it * 37 % 256).toByte() })
        val p = DesktopPrefs.at(dir)
        assertEquals(app.ottermsg.desktop.prefs.Language.SYSTEM, p.language.value)
        p.setLanguage(app.ottermsg.desktop.prefs.Language.RU)
        assertEquals(app.ottermsg.desktop.prefs.Language.RU, DesktopPrefs.at(dir).language.value)
        if (f.toPath().fileSystem.supportedFileAttributeViews().contains("posix"))
            assertEquals("rw-------", PosixFilePermissions.toString(Files.getPosixFilePermissions(f.toPath())))
    }
}
