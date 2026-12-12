package com.focusclass.app.core.focus

import android.os.SystemClock
import com.focusclass.app.data.local.ActiveLocalSession
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.isActive
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

data class StudyTimerState(
    val remainingMs: Long = 0L,
    val formattedTime: String = "00:00",
    val progress: Float = 0f,
    val isExpired: Boolean = false,
    val rebootDetected: Boolean = false
)

@Singleton
class SessionTimerEngine @Inject constructor() {

    fun computeRemainingMs(
        session: ActiveLocalSession,
        currentBootCount: Int
    ): Pair<Long, Boolean> {
        val rebooted = session.savedBootCount != -1 &&
            currentBootCount != -1 &&
            session.savedBootCount != currentBootCount

        val remaining = if (!rebooted) {
            (session.localUnlockElapsedMs - SystemClock.elapsedRealtime()).coerceAtLeast(0L)
        } else {
            (session.serverEndsAtEpochMs - System.currentTimeMillis()).coerceAtLeast(0L)
        }

        return remaining to rebooted
    }

    fun observeTimer(
        session: ActiveLocalSession,
        bootCountProvider: () -> Int
    ): Flow<StudyTimerState> = flow {
        val totalMs = session.durationTotalMs.coerceAtLeast(1_000L)

        while (currentCoroutineContext().isActive) {
            val (remainingMs, rebooted) = computeRemainingMs(session, bootCountProvider())
            val elapsedFraction = (1f - (remainingMs.toFloat() / totalMs.toFloat())).coerceIn(0f, 1f)
            val isExpired = remainingMs <= 0L

            emit(
                StudyTimerState(
                    remainingMs = remainingMs,
                    formattedTime = formatDuration(remainingMs),
                    progress = elapsedFraction,
                    isExpired = isExpired,
                    rebootDetected = rebooted
                )
            )

            if (isExpired) break
            delay(1_000L)
        }
    }

    fun formatDuration(millis: Long): String {
        val totalSeconds = (millis / 1_000L).coerceAtLeast(0L)
        val hours = totalSeconds / 3600
        val minutes = (totalSeconds % 3600) / 60
        val seconds = totalSeconds % 60

        return if (hours > 0) {
            String.format(Locale.US, "%02d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format(Locale.US, "%02d:%02d", minutes, seconds)
        }
    }
}
