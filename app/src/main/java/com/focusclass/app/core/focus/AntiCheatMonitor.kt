package com.focusclass.app.core.focus

import android.os.SystemClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

data class AntiCheatUiState(
    val isMonitoring: Boolean = false,
    val isCurrentlyAway: Boolean = false,
    val isPinningBroken: Boolean = false,
    val violationCount: Int = 0,
    val totalAwaySeconds: Int = 0
)

@Singleton
class AntiCheatMonitor @Inject constructor(
    private val focusLockManager: FocusLockManager
) {
    companion object {
        private const val HEARTBEAT_INTERVAL_MS = 15_000L
        private const val PIN_CHECK_INTERVAL_MS = 2_000L
        private const val DEFAULT_SUPPRESSION_MS = 3_000L
    }

    private val _state = MutableStateFlow(AntiCheatUiState())
    val state: StateFlow<AntiCheatUiState> = _state.asStateFlow()

    private var heartbeatJob: Job? = null
    private var pinCheckJob: Job? = null

    @Volatile
    private var suppressUntilElapsedMs: Long = 0L

    @Volatile
    private var violationStartedElapsedMs: Long? = null

    private var onViolationStartedCallback: (() -> Unit)? = null
    private var onViolationEndedCallback: ((awaySeconds: Int) -> Unit)? = null

    fun startMonitoring(
        scope: CoroutineScope,
        onHeartbeat: suspend () -> Unit,
        onViolationStarted: () -> Unit,
        onViolationEnded: (awaySeconds: Int) -> Unit
    ) {
        stopMonitoring()

        onViolationStartedCallback = onViolationStarted
        onViolationEndedCallback = onViolationEnded

        suppressFor(durationMs = 4_000L)

        _state.value = AntiCheatUiState(isMonitoring = true)

        heartbeatJob = scope.launch {
            while (isActive) {
                runCatching { onHeartbeat() }
                delay(HEARTBEAT_INTERVAL_MS)
            }
        }

        pinCheckJob = scope.launch {
            delay(4_500L)
            while (isActive) {
                val now = SystemClock.elapsedRealtime()
                if (now >= suppressUntilElapsedMs) {
                    val pinned = focusLockManager.isScreenPinned()
                    _state.update { it.copy(isPinningBroken = !pinned) }
                }
                delay(PIN_CHECK_INTERVAL_MS)
            }
        }
    }

    fun suppressFor(durationMs: Long = DEFAULT_SUPPRESSION_MS) {
        val target = SystemClock.elapsedRealtime() + durationMs
        if (target > suppressUntilElapsedMs) {
            suppressUntilElapsedMs = target
        }
    }

    fun onHostPaused() {
        if (!_state.value.isMonitoring) return
        if (SystemClock.elapsedRealtime() < suppressUntilElapsedMs) return
        triggerViolationStartIfNeeded()
    }

    fun onWindowFocusChanged(hasFocus: Boolean) {
        if (!_state.value.isMonitoring) return
        if (hasFocus) {
            resolveViolationIfNeeded()
        } else {
            if (SystemClock.elapsedRealtime() < suppressUntilElapsedMs) return
            triggerViolationStartIfNeeded()
        }
    }

    fun onHostResumed() {
        if (!_state.value.isMonitoring) return
        resolveViolationIfNeeded()
    }

    private fun triggerViolationStartIfNeeded() {
        if (violationStartedElapsedMs != null) return

        violationStartedElapsedMs = SystemClock.elapsedRealtime()
        _state.update {
            it.copy(
                isCurrentlyAway = true,
                violationCount = it.violationCount + 1
            )
        }
        onViolationStartedCallback?.invoke()
    }

    private fun resolveViolationIfNeeded() {
        val startedAt = violationStartedElapsedMs ?: return
        violationStartedElapsedMs = null

        val awaySeconds = ((SystemClock.elapsedRealtime() - startedAt) / 1_000L)
            .toInt()
            .coerceAtLeast(1)

        _state.update {
            it.copy(
                isCurrentlyAway = false,
                totalAwaySeconds = it.totalAwaySeconds + awaySeconds
            )
        }
        onViolationEndedCallback?.invoke(awaySeconds)
    }

    fun stopMonitoring() {
        heartbeatJob?.cancel()
        pinCheckJob?.cancel()
        heartbeatJob = null
        pinCheckJob = null
        violationStartedElapsedMs = null
        suppressUntilElapsedMs = 0L
        onViolationStartedCallback = null
        onViolationEndedCallback = null
        _state.value = AntiCheatUiState(isMonitoring = false)
    }
}
