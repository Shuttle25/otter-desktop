package app.ottermsg.desktop.ui.onboarding

import app.ottermsg.core.crypto.Bip39
import app.ottermsg.core.data.backup.RestoreError
import app.ottermsg.core.data.registration.RegistrationError
import app.ottermsg.desktop.res.Res
import app.ottermsg.desktop.res.*
import app.ottermsg.desktop.ui.onboarding.OnboardingStep.*
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OnboardingModelTest {
    private val reg = FakeRegistrar()
    private val rest = FakeRestorer()
    private val m = OnboardingModel(reg, rest)
    private val s get() = m.state.value

    private fun toProfile() { m.start(); m.onLink("  $TEST_LINK\n"); m.submitLink() }
    private fun toConfirm(username: String = "anna_1") {
        toProfile(); m.onDisplayName("Анна"); m.onUsername(username); m.submitProfile(); m.phraseWritten()
    }
    private fun answerConfirm(right: Boolean = true) = s.confirmPositions.forEachIndexed { i, pos ->
        m.onConfirmInput(i, if (right) " ${s.words[pos].uppercase()} " else "zzz")
    }

    @Test fun phraseIs24WordsAndThreeDistinctPositions() {
        assertEquals(24, s.words.size)
        assertTrue(s.words.all(Bip39::isWord))
        assertEquals(3, s.confirmPositions.toSet().size)
        assertEquals(s.confirmPositions.sorted(), s.confirmPositions)
    }

    @Test fun badLinkStays() {
        m.start(); m.onLink("https://example.com"); m.submitLink()
        assertEquals(INVITE, s.step); assertEquals(Res.string.onb_invite_invalid, s.linkError)
        m.onLink(OLD_LINK); assertNull(s.linkError); m.submitLink()
        assertEquals(Res.string.onb_err_invite_outdated, s.linkError)
    }

    @Test fun linkShowsInviterAndNetworkCode() {
        toProfile()
        assertEquals(PROFILE, s.step); assertEquals("Мама", s.inviterName); assertEquals(TEST_LINK, s.link)
        assertTrue(s.networkCode!!.matches(Regex("\\d{5} \\d{5} \\d{5}")))
    }

    @Test fun usernameValidation() {
        toProfile()
        m.onUsername("a!"); assertEquals("a", s.username)
        m.onDisplayName("Анна"); m.submitProfile()
        assertEquals(PROFILE, s.step); assertEquals(Res.string.onb_profile_username_rule, s.profileError)
        m.onUsername("Anna.Ivanova_99"); assertEquals("annaivanova_99", s.username); assertNull(s.profileError)
        m.onUsername("x".repeat(40)); assertEquals(32, s.username.length)
        m.onDisplayName("  "); m.submitProfile(); assertEquals(Res.string.onb_profile_name_required, s.profileError)
        m.onDisplayName("Анна"); m.onUsername("ann"); m.submitProfile(); assertEquals(PHRASE, s.step)
    }

    @Test fun happyPathRegistersWithTheShownPhraseAndEndsDone() = runTest {
        toConfirm()
        assertEquals(CONFIRM, s.step)
        answerConfirm(); m.submitConfirm()
        assertEquals(DONE, s.step); assertFalse(s.registering)
        val (link, name, user, seed) = reg.calls.single()
        assertEquals(TEST_LINK, link); assertEquals("Анна", name); assertEquals("anna_1", user)
        assertEquals(s.words, Bip39.toMnemonic(seed as ByteArray))
    }

    @Test fun wrongCheckWordsShowErrorAndDoNotRegister() = runTest {
        toConfirm(); answerConfirm(right = false); m.submitConfirm()
        assertEquals(CONFIRM, s.step); assertTrue(s.confirmError); assertTrue(reg.calls.isEmpty())
        m.onConfirmInput(0, "x"); assertFalse(s.confirmError)
    }

    @Test fun usernameTakenLeadsBackToTheProfileWithTheMessage() = runTest {
        reg.result = Result.failure(RegistrationError.UsernameTaken)
        toConfirm(); answerConfirm(); m.submitConfirm()
        assertEquals(REGISTERING, s.step); assertEquals(Res.string.onb_err_username_taken, s.registrationError)
        m.back()
        assertEquals(PROFILE, s.step); assertEquals(Res.string.onb_err_username_taken, s.profileError)
    }

    @Test fun networkErrorIsShownAndRetrySucceeds() = runTest {
        reg.result = Result.failure(RegistrationError.Network)
        toConfirm(); answerConfirm(); m.submitConfirm()
        assertEquals(Res.string.onb_err_network, s.registrationError)
        reg.result = Result.success(Unit); m.register()
        assertEquals(DONE, s.step); assertEquals(2, reg.calls.size)
    }

    @Test fun engineErrorsMapLikeThePhone() {
        assertEquals(Res.string.onb_err_invite_used, OnboardingModel.errorMessage(RegistrationError.InviteUsed))
        assertEquals(Res.string.onb_invite_invalid, OnboardingModel.errorMessage(RegistrationError.InviteUnknown))
        assertEquals(Res.string.onb_err_unknown, OnboardingModel.errorMessage(RegistrationError.Unknown("x")))
        assertEquals(Res.string.onb_err_unknown, OnboardingModel.errorMessage(IllegalStateException()))
        assertEquals(Res.string.onb_restore_err_network, OnboardingModel.restoreMessage(RestoreError.Network))
    }

    @Test fun inviteUsedLeadsBackToTheLink() = runTest {
        reg.result = Result.failure(RegistrationError.InviteUsed)
        toConfirm(); answerConfirm(); m.submitConfirm(); m.back()
        assertEquals(INVITE, s.step); assertEquals(Res.string.onb_err_invite_used, s.linkError)
    }

    @Test fun restoreWithPasswordSucceeds() = runTest {
        m.startRestore(); m.onLink(TEST_LINK); m.submitRestoreLink()
        assertEquals(RESTORE_METHOD, s.step)
        m.chooseMethod(words = false); assertEquals(RESTORE_PASSWORD, s.step)
        m.onRestoreUsername(" @Anna "); m.onRestorePassword("secret pw"); m.submitRestore()
        assertEquals(DONE, s.step); assertEquals("", s.restorePassword)
        assertEquals(listOf("password:anna:secret pw"), rest.calls)
    }

    @Test fun restoreWithPasswordFailureShowsTheMessage() = runTest {
        rest.result = Result.failure(RestoreError.WrongPassword)
        m.startRestore(); m.onLink(TEST_LINK); m.submitRestoreLink(); m.chooseMethod(false)
        m.onRestoreUsername("anna"); m.onRestorePassword("nope"); m.submitRestore()
        assertEquals(RESTORE_PASSWORD, s.step); assertEquals(Res.string.onb_restore_err_password, s.restoreError); assertFalse(s.restoring)
        m.onRestorePassword("again"); assertNull(s.restoreError)
    }

    @Test fun restoreWithWordsThenHistory() = runTest {
        val m = OnboardingModel(reg, rest, restore = true)
        assertEquals(RESTORE_LINK, m.state.value.step)
        m.onLink(TEST_LINK); m.submitRestoreLink(); m.chooseMethod(words = true)
        assertFalse(m.canRestoreWithWords())
        m.onWord(0, m.state.value.words.joinToString(" ").uppercase())
        assertTrue(m.canRestoreWithWords())
        m.submitRestore(); assertEquals(RESTORE_HISTORY, m.state.value.step)
        m.onRestorePassword("pw"); m.addHistory()
        assertEquals(DONE, m.state.value.step)
        assertEquals(listOf("words:24", "history:pw"), rest.calls)
    }

    @Test fun backWalksThePhonesWay() {
        toConfirm()
        m.back(); assertEquals(PHRASE, s.step); m.back(); assertEquals(PROFILE, s.step)
        m.back(); assertEquals(INVITE, s.step); m.back(); assertEquals(WELCOME, s.step)
        assertFalse(m.canGoBack(WELCOME)); assertTrue(m.canGoBack(INVITE))
    }
}
