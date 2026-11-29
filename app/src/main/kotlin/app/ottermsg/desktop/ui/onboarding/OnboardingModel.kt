package app.ottermsg.desktop.ui.onboarding

import app.ottermsg.core.crypto.Bip39
import app.ottermsg.core.crypto.InviteLink
import app.ottermsg.core.crypto.NetworkCode
import app.ottermsg.core.data.backup.RestoreError
import app.ottermsg.core.data.backup.Restorer
import app.ottermsg.core.data.registration.Registrar
import app.ottermsg.core.data.registration.Registration
import app.ottermsg.core.data.registration.RegistrationError
import app.ottermsg.desktop.res.Res
import app.ottermsg.desktop.res.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.jetbrains.compose.resources.StringResource
import java.security.SecureRandom
import kotlin.random.asKotlinRandom

enum class OnboardingStep {
    WELCOME, INVITE, PROFILE, PHRASE, CONFIRM, REGISTERING, DONE,
    RESTORE_LINK, RESTORE_METHOD, RESTORE_PASSWORD, RESTORE_WORDS, RESTORING, RESTORE_HISTORY,
}

/** The phone's OnboardingUiState; messages are Compose string resources. */
data class OnboardingUiState(
    val step: OnboardingStep = OnboardingStep.WELCOME,
    val link: String = "", val linkError: StringResource? = null, val inviterName: String? = null,
    /** D139: the 15-digit code of the network the link leads to, checked with the inviter. */
    val networkCode: String? = null,
    val displayName: String = "", val username: String = "", val profileError: StringResource? = null,
    val words: List<String> = emptyList(), val confirmPositions: List<Int> = emptyList(),
    val confirmInputs: List<String> = listOf("", "", ""), val confirmError: Boolean = false,
    val registering: Boolean = false, val registrationError: StringResource? = null,
    val restoreUsername: String = "", val restorePassword: String = "",
    val restoreWords: List<String> = List(24) { "" },
    val restoreError: StringResource? = null, val restoring: Boolean = false, val restoreViaWords: Boolean = false,
)

/**
 * The join and restore flows: the phone's OnboardingViewModel (feature/onboarding) as a plain state holder. All protocol
 * work is the engine's ([Registrar], [Restorer], InviteLink/NetworkCode/Bip39); the UI calls the suspend actions from
 * its own scope. The seed lives only here: a restart begins with a new phrase, which is safe as nothing was registered.
 */
class OnboardingModel(
    private val registration: Registrar,
    private val restorer: Restorer,
    /** Start in the restore flow (after the old data was moved aside, D153). */
    restore: Boolean = false,
    random: SecureRandom = SecureRandom(),
) {
    private val seed = ByteArray(32).also(random::nextBytes)
    private val _state = MutableStateFlow(OnboardingUiState(
        step = if (restore) OnboardingStep.RESTORE_LINK else OnboardingStep.WELCOME,
        words = Bip39.toMnemonic(seed),
        confirmPositions = (0 until 24).shuffled(random.asKotlinRandom()).take(3).sorted(),
    ))
    val state: StateFlow<OnboardingUiState> = _state

    fun start() = update { copy(step = OnboardingStep.INVITE, linkError = null) }
    fun onLink(text: String) = update { copy(link = text, linkError = null) }
    fun submitLink() {
        val b = runCatching { InviteLink.decode(_state.value.link.trim()) }.getOrNull()
        update {
            when {
                b == null -> copy(linkError = Res.string.onb_invite_invalid)
                !b.hasInvite() -> copy(linkError = Res.string.onb_err_invite_outdated) // made by 0.9.0 or older (D100)
                else -> copy(link = link.trim(), inviterName = b.inviterName.ifEmpty { null },
                    networkCode = NetworkCode.of(b.networkPub.toByteArray()), step = OnboardingStep.PROFILE)
            }
        }
    }
    fun onDisplayName(v: String) = update { copy(displayName = v.take(64), profileError = null) }
    /** As on the phone: lower-cased, anything but `[a-z0-9_]` dropped, at most 32. */
    fun onUsername(v: String) = update {
        copy(username = v.lowercase().filter { it in 'a'..'z' || it in '0'..'9' || it == '_' }.take(32), profileError = null)
    }
    fun submitProfile() = update {
        when {
            displayName.isBlank() -> copy(profileError = Res.string.onb_profile_name_required)
            !Registration.USERNAME.matches(username) -> copy(profileError = Res.string.onb_profile_username_rule)
            else -> copy(step = OnboardingStep.PHRASE)
        }
    }
    fun phraseWritten() = update { copy(step = OnboardingStep.CONFIRM) }
    fun onConfirmInput(i: Int, v: String) =
        update { copy(confirmInputs = confirmInputs.toMutableList().also { it[i] = v.trim().lowercase() }, confirmError = false) }

    suspend fun submitConfirm() {
        val s = _state.value
        val ok = s.confirmPositions.indices.all { s.confirmInputs[it] == s.words[s.confirmPositions[it]] }
        if (!ok) { update { copy(confirmError = true) }; return }
        register()
    }

    suspend fun register() {
        val s = _state.value
        if (s.registering) return
        update { copy(step = OnboardingStep.REGISTERING, registering = true, registrationError = null) }
        val r = registration.register(s.link, s.displayName.trim(), s.username, seed)
        update {
            r.fold(onSuccess = { copy(registering = false, step = OnboardingStep.DONE) },
                onFailure = { copy(registering = false, registrationError = errorMessage(it)) })
        }
    }

    // ---- restore (D54/D55) ----
    fun startRestore() = update { copy(step = OnboardingStep.RESTORE_LINK, linkError = null) }
    fun submitRestoreLink() {
        val ok = runCatching { InviteLink.decode(_state.value.link.trim()) }.isSuccess
        update { if (!ok) copy(linkError = Res.string.onb_invite_invalid) else copy(link = link.trim(), step = OnboardingStep.RESTORE_METHOD) }
    }
    fun chooseMethod(words: Boolean) = update {
        copy(restoreViaWords = words, restoreError = null, step = if (words) OnboardingStep.RESTORE_WORDS else OnboardingStep.RESTORE_PASSWORD)
    }
    fun onRestoreUsername(v: String) = update { copy(restoreUsername = v.trim().removePrefix("@").lowercase().take(32), restoreError = null) }
    fun onRestorePassword(v: String) = update { copy(restorePassword = v, restoreError = null) }
    /** A whole phrase pasted into the first field fills all 24. */
    fun onWord(i: Int, v: String) = update {
        val parts = v.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        val ws = if (i == 0 && parts.size >= 12) List(24) { parts.getOrElse(it) { "" }.lowercase() }
            else restoreWords.toMutableList().also { it[i] = v.trim().lowercase() }
        copy(restoreWords = ws, restoreError = null)
    }
    fun canRestoreWithWords(): Boolean = _state.value.restoreWords.all { Bip39.isWord(it) }

    suspend fun submitRestore() {
        val s = _state.value
        if (s.restoring) return
        update { copy(step = OnboardingStep.RESTORING, restoring = true, restoreError = null) }
        val r = if (s.restoreViaWords) restorer.withWords(s.link, s.restoreWords)
            else restorer.withPassword(s.link, s.restoreUsername, s.restorePassword)
        update {
            r.fold(
                onSuccess = { copy(restoring = false, restorePassword = "",
                    step = if (s.restoreViaWords) OnboardingStep.RESTORE_HISTORY else OnboardingStep.DONE) },
                onFailure = { copy(restoring = false, restoreError = restoreMessage(it),
                    step = if (s.restoreViaWords) OnboardingStep.RESTORE_WORDS else OnboardingStep.RESTORE_PASSWORD) },
            )
        }
    }

    suspend fun addHistory() {
        val s = _state.value
        if (s.restoring || s.restorePassword.isEmpty()) return
        update { copy(restoring = true, restoreError = null) }
        val r = restorer.addHistory(s.restorePassword)
        update {
            r.fold(onSuccess = { copy(restoring = false, restorePassword = "", step = OnboardingStep.DONE) },
                onFailure = { copy(restoring = false, restoreError = restoreMessage(it)) })
        }
    }
    fun skipHistory() = update { copy(restorePassword = "", step = OnboardingStep.DONE) }

    /** Where Back leads from each step (the phone's back()); steps without a way back stay put. */
    fun back() = update {
        when (step) {
            OnboardingStep.RESTORE_LINK -> copy(step = OnboardingStep.WELCOME, linkError = null)
            OnboardingStep.RESTORE_METHOD -> copy(step = OnboardingStep.RESTORE_LINK)
            OnboardingStep.RESTORE_PASSWORD, OnboardingStep.RESTORE_WORDS -> copy(step = OnboardingStep.RESTORE_METHOD, restoreError = null)
            OnboardingStep.INVITE -> copy(step = OnboardingStep.WELCOME, linkError = null)
            OnboardingStep.PROFILE -> copy(step = OnboardingStep.INVITE)
            OnboardingStep.PHRASE -> copy(step = OnboardingStep.PROFILE)
            OnboardingStep.CONFIRM -> copy(step = OnboardingStep.PHRASE)
            OnboardingStep.REGISTERING -> when {
                registering -> this
                registrationError in PROFILE_ERRORS -> copy(step = OnboardingStep.PROFILE, profileError = registrationError)
                registrationError in INVITE_ERRORS -> copy(step = OnboardingStep.INVITE, linkError = registrationError)
                else -> copy(step = OnboardingStep.CONFIRM)
            }
            else -> this
        }
    }

    /** Back is offered on this step. */
    fun canGoBack(step: OnboardingStep): Boolean = step !in NO_BACK

    private inline fun update(f: OnboardingUiState.() -> OnboardingUiState) { _state.value = _state.value.f() }

    companion object {
        private val NO_BACK = setOf(OnboardingStep.WELCOME, OnboardingStep.DONE, OnboardingStep.RESTORING, OnboardingStep.RESTORE_HISTORY)
        private val PROFILE_ERRORS = setOf(Res.string.onb_err_username_taken, Res.string.onb_profile_username_rule,
            Res.string.onb_profile_name_required)
        private val INVITE_ERRORS = setOf(Res.string.onb_invite_invalid, Res.string.onb_err_invite_used,
            Res.string.onb_err_invite_expired, Res.string.onb_err_invite_outdated)

        fun restoreMessage(t: Throwable): StringResource = when (t) {
            RestoreError.WrongPassword -> Res.string.onb_restore_err_password
            RestoreError.TooManyAttempts -> Res.string.onb_restore_err_many
            RestoreError.NotReplicated -> Res.string.onb_restore_err_replicating
            RestoreError.BadWords -> Res.string.onb_restore_err_words
            RestoreError.UnknownAccount -> Res.string.onb_restore_err_unknown
            RestoreError.Corrupt -> Res.string.onb_restore_err_corrupt
            RestoreError.BadLink -> Res.string.onb_invite_invalid
            RestoreError.Network -> Res.string.onb_restore_err_network
            else -> Res.string.onb_err_unknown
        }

        fun errorMessage(t: Throwable): StringResource = when (t) {
            RegistrationError.UsernameTaken -> Res.string.onb_err_username_taken
            RegistrationError.BadUsername -> Res.string.onb_profile_username_rule
            RegistrationError.BadDisplayName -> Res.string.onb_profile_name_required
            RegistrationError.InviteUsed -> Res.string.onb_err_invite_used
            RegistrationError.InviteExpired -> Res.string.onb_err_invite_expired
            RegistrationError.InviteOutdated -> Res.string.onb_err_invite_outdated
            RegistrationError.InviteUnknown, RegistrationError.BadLink -> Res.string.onb_invite_invalid
            RegistrationError.Network -> Res.string.onb_err_network
            else -> Res.string.onb_err_unknown
        }
    }
}
