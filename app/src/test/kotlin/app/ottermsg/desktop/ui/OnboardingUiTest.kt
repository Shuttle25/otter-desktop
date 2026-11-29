package app.ottermsg.desktop.ui

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.runComposeUiTest
import app.ottermsg.desktop.res.Res
import app.ottermsg.desktop.res.key_move_failed
import app.ottermsg.desktop.ui.keystate.KeyStoreLostScreen
import app.ottermsg.desktop.ui.keystate.StartPasswordScreen
import app.ottermsg.desktop.ui.onboarding.FakeRegistrar
import app.ottermsg.desktop.ui.onboarding.FakeRestorer
import app.ottermsg.desktop.ui.onboarding.OnboardingModel
import app.ottermsg.desktop.ui.onboarding.OnboardingRoute
import app.ottermsg.desktop.ui.onboarding.OnboardingStep
import app.ottermsg.desktop.ui.onboarding.TEST_LINK
import app.ottermsg.desktop.ui.theme.OtterTheme
import app.ottermsg.desktop.ui.theme.ThemeMode
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import java.util.Locale

@OptIn(ExperimentalTestApi::class)
class OnboardingUiTest {
    private val saved = Locale.getDefault()
    @Before fun english() = Locale.setDefault(Locale.ENGLISH)
    @After fun restore() = Locale.setDefault(saved)

    @Test fun joinPasteLinkThenUsernameRuleThenSignUp() = runComposeUiTest {
        val reg = FakeRegistrar()
        val model = OnboardingModel(reg, FakeRestorer())
        setContent { OtterTheme(ThemeMode.LIGHT) { OnboardingRoute(model) } }

        onNodeWithTag("otter_illustration").assertIsDisplayed()
        onNodeWithText("Join with an invite").performClick()
        onNodeWithText("Continue").assertIsNotEnabled()
        onNodeWithTag("invite_link").performTextInput(TEST_LINK)
        onNodeWithText("Continue").assertIsEnabled().performClick()

        onNodeWithText("What should we call you").assertIsDisplayed()
        onNodeWithText("Invited by Мама").assertIsDisplayed()
        onNodeWithText("Check it with the person who invited you").assertIsDisplayed()
        onNodeWithTag("display_name").performTextInput("Anna")
        onNodeWithTag("username").performTextInput("a!")
        onNodeWithText("Continue").performClick()
        onNodeWithText("Username: 3–32 characters, Latin letters, digits and _").assertIsDisplayed()

        onNodeWithTag("username").performTextInput("nna")
        onNodeWithText("Continue").performClick()
        onNodeWithText("Recovery phrase").assertIsDisplayed()
        val s = model.state.value
        onNodeWithTag("word_23").assertIsDisplayed()
        onNodeWithText("I have written it down").performClick()

        onNodeWithText("Done").assertIsNotEnabled()
        s.confirmPositions.forEachIndexed { i, pos -> onNodeWithTag("confirm_$i").performTextInput(s.words[pos]) }
        onNodeWithText("Done").performClick()
        waitUntil(timeoutMillis = 5_000) { model.state.value.step == OnboardingStep.DONE }
        assertEquals("anna", reg.calls.single()[2])
    }

    @Test fun keyStoreLostOffersRestore() = runComposeUiTest {
        var clicked = 0
        setContent { OtterTheme(ThemeMode.DARK) { KeyStoreLostScreen(busy = false, wrongKey = false, onRestore = { clicked++ }, error = Res.string.key_move_failed) } }
        onNodeWithText("The key is gone").assertIsDisplayed()
        onNodeWithText("Restore from backup").performClick()
        assertEquals(1, clicked)
        onNodeWithText("Could not move the old data aside. Nothing was changed.").assertIsDisplayed()
    }

    @Test fun unlockScreenOffersRestoreAfterAConfirmation() = runComposeUiTest {
        var forgot = 0
        var submitted: String? = null
        setContent {
            OtterTheme(ThemeMode.LIGHT) {
                StartPasswordScreen(AppState.StartPassword(firstTime = false), { pw, _ -> submitted = String(pw) }, {}, { forgot++ })
            }
        }
        onNodeWithTag("start_password").performTextInput("secret-pw")
        onNodeWithText("Unlock").performClick()
        assertEquals("secret-pw", submitted)
        onNodeWithText("Unlock").assertIsNotEnabled() // the field was cleared
        onNodeWithText("Restore from backup").performClick()
        assertEquals(0, forgot)
        onNodeWithText("Move aside and restore").performClick()
        assertEquals(1, forgot)
    }

    @Test fun lostDataLeadsToTheRestoreLinkScreen() = runComposeUiTest {
        val model = OnboardingModel(FakeRegistrar(), FakeRestorer(), restore = true)
        setContent { OtterTheme(ThemeMode.LIGHT) { OnboardingRoute(model) } }
        onNodeWithText("Link to your network").assertIsDisplayed()
        onNodeWithTag("invite_link").performTextInput("nonsense")
        onNodeWithText("Continue").performClick()
        onNodeWithText("This invite was not recognised. Check the link or ask for a new one.").assertIsDisplayed()
    }

}
