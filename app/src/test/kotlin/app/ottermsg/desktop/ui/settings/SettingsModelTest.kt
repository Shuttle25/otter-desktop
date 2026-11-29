package app.ottermsg.desktop.ui.settings

import app.ottermsg.core.data.account.ProfileError
import app.ottermsg.core.data.backup.BackupManager
import app.ottermsg.core.data.backup.BackupState
import app.ottermsg.core.data.invite.NoInviteRightsException
import app.ottermsg.core.data.invite.NotConnectedException
import app.ottermsg.core.data.security.AppLock
import app.ottermsg.core.data.security.PinResult
import app.ottermsg.core.data.settings.Settings
import app.ottermsg.desktop.prefs.DesktopPrefs
import app.ottermsg.desktop.prefs.Language
import app.ottermsg.desktop.prefs.NotificationPreview
import app.ottermsg.desktop.res.Res
import app.ottermsg.desktop.res.*
import app.ottermsg.desktop.ui.main.AppWork
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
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

@OptIn(ExperimentalCoroutinesApi::class)
class SettingsModelTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun TestScope.model(deps: SettingsDeps, start: SettingsPage = SettingsPage.ROOT): SettingsModel {
        val io = UnconfinedTestDispatcher(testScheduler)
        val s: CoroutineScope = backgroundScope
        return SettingsModel(deps, s, AppWork(s), io, start = start)
    }

    private fun String.typeInto(p: app.ottermsg.desktop.ui.lock.PinInput) = forEach(p::digit)

    @Test fun pagesGoBackToTheRootAndTheRootLetsTheCallerClose() = runTest(UnconfinedTestDispatcher()) {
        val m = model(settingsDeps(TestLock()))
        assertFalse(m.back())
        m.open(SettingsPage.APPEARANCE)
        assertEquals(SettingsPage.APPEARANCE, m.page.value)
        assertTrue(m.back())
        assertEquals(SettingsPage.ROOT, m.page.value)
    }

    @Test fun themeGoesToTheEngineAndLanguageAndPreviewToTheDesktopPrefs() = runTest(UnconfinedTestDispatcher()) {
        val src = FakeSettingsSource()
        val file = tmp.newFile("ui.properties").also { it.delete() }
        val prefs = DesktopPrefs(file)
        val m = model(settingsDeps(TestLock(), src, prefs = prefs))
        m.setThemeMode(2); runCurrent()
        assertEquals(2, src.theme.value)
        assertEquals(2, m.themeMode.value)
        m.setThemeMode(7) // not a mode
        assertEquals(2, src.theme.value)
        m.setLanguage(Language.EN)
        m.setPreview(NotificationPreview.HIDDEN)
        val again = DesktopPrefs(file)
        assertEquals(Language.EN, again.language.value)
        assertEquals(NotificationPreview.HIDDEN, again.preview.value)
    }

    @Test fun appearanceShowsTheStoredThemeAfterAChangeAndAfterAReload() = runTest(UnconfinedTestDispatcher()) {
        val file = tmp.newFile("theme.properties").also { it.delete() }
        val m = model(settingsDeps(TestLock(), FakeSettingsSource(), prefs = DesktopPrefs(file)))
        assertEquals(0, m.themeMode.value)
        m.setThemeMode(2); runCurrent()
        assertEquals(2, m.themeMode.value)
        // a restart: the engine has not answered yet, the stored mode is what shows
        val src = FakeSettingsSource().also { it.themeMode = kotlinx.coroutines.flow.emptyFlow() }
        val again = model(settingsDeps(TestLock(), src, prefs = DesktopPrefs(file)))
        assertEquals(2, again.themeMode.value)
        // and once the engine answers with another mode that one shows
        val src2 = FakeSettingsSource().also { it.theme.value = 1 }
        assertEquals(1, model(settingsDeps(TestLock(), src2, prefs = DesktopPrefs(file))).themeMode.value)
    }

    @Test fun photosAutoIsAutomaticOrManualAndClearingRefreshesTheSize() = runTest(UnconfinedTestDispatcher()) {
        val src = FakeSettingsSource()
        val m = model(settingsDeps(TestLock(), src))
        assertTrue(m.photoAuto.value)
        src.auto.value = Settings.AUTO_ANY // a phone's backup
        assertTrue(m.photoAuto.value)
        m.setPhotoAuto(false); runCurrent()
        assertEquals(Settings.AUTO_MANUAL, src.auto.value)
        assertFalse(m.photoAuto.value)
        m.setPhotoAuto(true); runCurrent()
        assertEquals(Settings.AUTO_WIFI, src.auto.value)
        m.open(SettingsPage.PHOTOS); runCurrent()
        assertEquals(5_000L to 9_000L, m.sizes.value)
        m.clearCache(); runCurrent()
        assertEquals(1, src.cleared)
        assertEquals(0L to 9_000L, m.sizes.value)
    }

    @Test fun nameErrorsAndSave() = runTest(UnconfinedTestDispatcher()) {
        val src = FakeSettingsSource()
        val m = model(settingsDeps(TestLock(), src), SettingsPage.PROFILE)
        m.saveName("   "); runCurrent()
        assertEquals(ProfileError.Empty, m.nameError.value)
        m.saveName("x".repeat(65)); runCurrent()
        assertEquals(ProfileError.TooLong, m.nameError.value)
        m.saveName(" Anya "); runCurrent()
        assertNull(m.nameError.value)
        assertTrue(m.nameSaved.value)
        assertEquals("Anya", m.me.value?.displayName)
    }

    @Test fun inviteIsCreatedOnOpenWithItsErrors() = runTest(UnconfinedTestDispatcher()) {
        val src = FakeSettingsSource()
        val m = model(settingsDeps(TestLock(), src))
        m.open(SettingsPage.INVITE); runCurrent()
        assertEquals(InviteUi.Ready("otter://invite#abc", 42L), m.invite.value)
        src.invite = { throw NoInviteRightsException() }
        m.createInvite(); runCurrent()
        assertEquals(InviteUi.Failed(noRights = true), m.invite.value)
        src.invite = { throw NotConnectedException() }
        m.createInvite(); runCurrent()
        assertEquals(InviteUi.Failed(noRights = false), m.invite.value)
    }

    @Test fun networkAndAboutShowTheCodeAndNodes() = runTest(UnconfinedTestDispatcher()) {
        val m = model(settingsDeps(TestLock()))
        m.open(SettingsPage.ABOUT); runCurrent()
        assertEquals("12345 67890 12345", m.network.value?.code)
        assertEquals("x", m.network.value?.nodes?.single()?.label)
        assertEquals("abc1234", m.engineCommit)
        assertEquals(null, connectionSubtitle(app.ottermsg.core.network.ConnectionState.Offline))
    }

    @Test fun appLockTurnOnTwicePinThenChangeAndTurnOffWithThePin() = runTest(UnconfinedTestDispatcher()) {
        val t = TestLock()
        val m = model(settingsDeps(t), SettingsPage.APP_LOCK)
        val a = m.appLock.value!!
        a.turnOn()
        "1234".typeInto(a.entry); a.submitNew()
        assertEquals(AppLockSettingsModel.Step.REPEAT_PIN, a.ui.value.step)
        "1243".typeInto(a.entry); a.submitNew()
        assertEquals(AppLockSettingsModel.Step.NEW_PIN, a.ui.value.step) // mismatch: start over
        assertTrue(a.ui.value.mismatch)
        "1234".typeInto(a.entry); a.submitNew()
        "1234".typeInto(a.entry); a.submitNew(); runCurrent()
        assertEquals(AppLockSettingsModel.Step.MAIN, a.ui.value.step)
        assertTrue(t.lock.enabled.value)
        assertFalse(t.lock.locked.value)
        a.setTimeout(5 * 60_000L); runCurrent()
        assertEquals(5 * 60_000L, t.store.timeout)
        a.setTimeout(123) // not an option
        assertEquals(5 * 60_000L, t.store.timeout)

        a.startChange()
        "9999".typeInto(a.checker.input); a.submitCheck(); runCurrent()
        assertEquals(PinResult.Wrong(AppLock.FREE_TRIES - 1), a.checker.state.value.result)
        assertEquals(AppLockSettingsModel.Step.CHECK_FOR_CHANGE, a.ui.value.step)
        "1234".typeInto(a.checker.input); a.submitCheck(); runCurrent()
        assertEquals(AppLockSettingsModel.Step.CHANGE_NEW, a.ui.value.step)
        "567890".typeInto(a.entry); a.submitNew()
        "567890".typeInto(a.entry); a.submitNew(); runCurrent()
        assertEquals(Res.string.lock_changed, a.ui.value.message)
        assertEquals(PinResult.Ok, t.lock.checkPin("567890".toCharArray()))

        a.startDisable()
        assertTrue(m.back()) // Esc leaves the PIN step, not the page
        assertEquals(SettingsPage.APP_LOCK, m.page.value)
        assertEquals(AppLockSettingsModel.Step.MAIN, a.ui.value.step)
        a.startDisable()
        "567890".typeInto(a.checker.input); a.submitCheck(); runCurrent()
        assertFalse(t.lock.enabled.value)
    }

    @Test fun backupNeedsAStrongRepeatedPasswordAndMapsTheResults() = runTest(UnconfinedTestDispatcher()) {
        val b = FakeBackups()
        val m = model(settingsDeps(TestLock(), backups = b), SettingsPage.BACKUP)
        val bm = m.backup.value!!
        assertEquals(BackupState.Off, bm.state.value)
        bm.openForm()
        bm.onPw("short"); bm.onRepeat("short")
        assertFalse(BackupModel.canSubmit(bm.form.value))
        bm.onPw("aaaaaaaaaaaa"); bm.onRepeat("aaaaaaaaaaaa") // long enough, but weak
        assertFalse(BackupModel.canSubmit(bm.form.value))
        bm.onPw("violet otter rides north"); bm.onRepeat("violet otter rides nort")
        assertFalse(BackupModel.canSubmit(bm.form.value))
        bm.submit()
        assertTrue(b.passwords.isEmpty())
        bm.onRepeat("violet otter rides north")
        assertTrue(BackupModel.canSubmit(bm.form.value))
        bm.submit(); runCurrent()
        assertEquals(listOf("violet otter rides north"), b.passwords)
        assertFalse(bm.form.value.open)
        assertEquals(Res.string.backup_done, bm.message.value)
        assertTrue(bm.state.value is BackupState.On)

        b.result = BackupManager.ERR_OFFLINE
        bm.runNow(); runCurrent()
        assertEquals(Res.string.backup_offline, bm.message.value)
        b.result = BackupManager.ERR_QUOTA
        bm.runNow(); runCurrent()
        assertEquals(Res.string.backup_quota, bm.message.value)
        assertEquals(Res.string.backup_failed, BackupModel.messageFor(BackupManager.ERR_NETWORK))
        assertNull(BackupModel.errorText(BackupManager.OK))
        assertEquals(Res.string.backup_strength_weak, BackupModel.strengthLabel(2))
        assertEquals(Res.string.backup_strength_strong, BackupModel.strengthLabel(4))

        bm.openForm()
        assertTrue(m.back()) // Esc closes the form first
        assertFalse(bm.form.value.open)
        assertEquals(SettingsPage.BACKUP, m.page.value)
    }

    @Test fun recoveryPhraseNeedsThePinWhenTheLockIsOnAndGoesOnLeave() = runTest(UnconfinedTestDispatcher()) {
        val t = TestLock()
        t.lock.enable("2468".toCharArray(), biometric = false)
        val m = model(settingsDeps(t), SettingsPage.PHRASE)
        val p = m.phrase.value!!
        assertEquals(RecoveryPhraseModel.Ui.Pin, p.ui.value)
        p.show() // no confirmation shortcut while the lock is on
        assertEquals(RecoveryPhraseModel.Ui.Pin, p.ui.value)
        "1111".typeInto(p.checker.input); p.submitPin(); runCurrent()
        assertEquals(RecoveryPhraseModel.Ui.Pin, p.ui.value)
        assertEquals(PinResult.Wrong(AppLock.FREE_TRIES - 1), p.checker.state.value.result)
        "2468".typeInto(p.checker.input); p.submitPin(); runCurrent()
        val shown = p.ui.value as RecoveryPhraseModel.Ui.Shown
        assertEquals(24, shown.words.size)
        m.onHidden() // the window lost focus
        assertEquals(RecoveryPhraseModel.Ui.Pin, p.ui.value)
        "2468".typeInto(p.checker.input); p.submitPin(); runCurrent()
        assertTrue(p.ui.value is RecoveryPhraseModel.Ui.Shown)
        m.back()
        assertNull(m.phrase.value)
        assertEquals(RecoveryPhraseModel.Ui.Pin, p.ui.value) // the words are gone with the page
    }

    @Test fun recoveryPhraseWithoutTheLockAsksForAConfirmation() = runTest(UnconfinedTestDispatcher()) {
        val m = model(settingsDeps(TestLock()), SettingsPage.PHRASE)
        val p = m.phrase.value!!
        assertEquals(RecoveryPhraseModel.Ui.Confirm, p.ui.value)
        p.show(); runCurrent()
        assertEquals(24, (p.ui.value as RecoveryPhraseModel.Ui.Shown).words.size)
        m.close()
        assertEquals(RecoveryPhraseModel.Ui.Confirm, p.ui.value)
    }
}
