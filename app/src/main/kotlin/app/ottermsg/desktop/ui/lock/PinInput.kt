package app.ottermsg.desktop.ui.lock

import app.ottermsg.core.data.security.AppLock
import app.ottermsg.core.data.security.PinResult
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.logging.Logger

/**
 * The digits typed on a PIN pad (D121: 4–8 ASCII digits). Kept in a char array that is wiped on [take] and [clear]; the
 * UI only ever sees [entered], never the digits.
 */
class PinInput(val minLength: Int = AppLock.PIN_LENGTH.first, val maxLength: Int = AppLock.PIN_LENGTH.last) {
    private val digits = CharArray(maxLength)
    private val _entered = MutableStateFlow(0)
    val entered: StateFlow<Int> = _entered
    val ready: Boolean get() = _entered.value >= minLength

    @Synchronized fun digit(c: Char) {
        val n = _entered.value
        if (c !in '0'..'9' || n >= maxLength) return
        digits[n] = c
        _entered.value = n + 1
    }

    @Synchronized fun erase() {
        val n = _entered.value
        if (n == 0) return
        digits[n - 1] = '\u0000'
        _entered.value = n - 1
    }

    /** The typed PIN (the caller wipes it); the pad is empty afterwards. */
    @Synchronized fun take(): CharArray {
        val pin = digits.copyOf(_entered.value)
        clear()
        return pin
    }

    @Synchronized fun clear() { digits.fill('\u0000'); _entered.value = 0 }
}

/**
 * A PIN check with the app lock's backoff (the phone's PinCheck): [check] is AppLock.tryPin on the lock screen and
 * AppLock.checkPin in Settings. Shows «Неверный PIN. Осталось попыток: N» ([PinResult.Wrong]) or a wait
 * ([PinResult.Wait], the pad is off until it ends). [check] runs on [io] (Argon2 ~ 16 MiB).
 */
class PinChecker(
    private val check: suspend (CharArray) -> PinResult,
    private val scope: CoroutineScope,
    private val io: CoroutineDispatcher,
    private val now: () -> Long = System::currentTimeMillis,
) {
    data class State(val busy: Boolean = false, val result: PinResult? = null) {
        val enabled: Boolean get() = !busy && result !is PinResult.Wait
    }

    val input = PinInput()
    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state
    private var waitJob: Job? = null

    /** Checks the typed PIN; [onOk] gets it (wiped right after [onOk] returns). */
    fun submit(onOk: (CharArray) -> Unit = {}) {
        val s = _state.value
        if (!s.enabled || !input.ready) return
        val pin = input.take()
        _state.value = s.copy(busy = true)
        scope.launch {
            val r = try { withContext(io) { check(pin) } } catch (e: Exception) {
                log.warning("PIN check failed: ${e.javaClass.simpleName}"); null
            }
            try {
                if (r == PinResult.Ok) { _state.value = State(); onOk(pin) } else show(r)
            } finally { pin.fill('\u0000') }
        }
    }

    /** A wait that began earlier (AppLock.currentWait): its countdown shows at once. */
    fun showWait(w: PinResult.Wait?) { if (w != null && _state.value.result == null && !_state.value.busy) show(w) }

    fun reset() { waitJob?.cancel(); input.clear(); _state.value = State() }

    private fun show(r: PinResult?) {
        waitJob?.cancel()
        _state.value = State(result = r)
        if (r is PinResult.Wait) waitJob = scope.launch {
            delay((r.untilMs - now()).coerceAtLeast(0))
            if (_state.value.result === r) _state.value = State()
        }
    }

    private companion object { val log: Logger = Logger.getLogger("PinChecker") }
}

/** m:ss, rounded up to the next second (the phone's waitText). */
fun waitText(ms: Long): String {
    val s = (ms.coerceAtLeast(0) + 999) / 1000
    return "%d:%02d".format(s / 60, s % 60)
}
