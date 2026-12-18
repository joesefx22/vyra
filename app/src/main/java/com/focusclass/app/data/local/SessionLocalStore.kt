package com.focusclass.app.data.local

import android.content.Context
import android.os.SystemClock
import android.provider.Settings
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import com.focusclass.app.core.utils.CryptoUtils
import com.focusclass.app.core.utils.FocusPayload
import com.focusclass.app.data.model.JoinSessionPayload
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

data class ActiveLocalSession(
    val sessionId: String,
    val title: String,
    val teacherName: String,
    val pdfUrl: String?,
    val durationTotalMs: Long,
    val serverEndsAtEpochMs: Long,
    val localUnlockElapsedMs: Long,
    val savedBootCount: Int,
    val teacherCardHash: String?,
    val unlockTokenHash: String,
    val previousDndFilter: Int
)

sealed interface OfflineUnlockCheck {
    data class Allowed(val method: String) : OfflineUnlockCheck
    data class Denied(val reason: String) : OfflineUnlockCheck
}

@Singleton
class SessionLocalStore @Inject constructor(
    @ApplicationContext private val context: Context,
    private val dataStore: DataStore<Preferences>
) {
    private object Keys {
        val SESSION_ID = stringPreferencesKey("active_session_id")
        val TITLE = stringPreferencesKey("active_session_title")
        val TEACHER_NAME = stringPreferencesKey("active_teacher_name")
        val PDF_URL = stringPreferencesKey("active_pdf_url")
        val DURATION_TOTAL_MS = longPreferencesKey("active_duration_total_ms")
        val SERVER_ENDS_AT_MS = longPreferencesKey("active_server_ends_at_ms")
        val LOCAL_UNLOCK_ELAPSED_MS = longPreferencesKey("active_local_unlock_elapsed_ms")
        val SAVED_BOOT_COUNT = intPreferencesKey("active_saved_boot_count")
        val TEACHER_CARD_HASH = stringPreferencesKey("active_teacher_card_hash")
        val UNLOCK_TOKEN_HASH = stringPreferencesKey("active_unlock_token_hash")
        val PREVIOUS_DND_FILTER = intPreferencesKey("previous_dnd_filter")
        val ONBOARDING_COMPLETED = booleanPreferencesKey("onboarding_completed")
    }

    val onboardingCompletedFlow: Flow<Boolean> = dataStore.data.map { prefs ->
        prefs[Keys.ONBOARDING_COMPLETED] ?: false
    }

    val activeSessionFlow: Flow<ActiveLocalSession?> = dataStore.data.map { prefs ->
        val sessionId = prefs[Keys.SESSION_ID] ?: return@map null
        val unlockTokenHash = prefs[Keys.UNLOCK_TOKEN_HASH] ?: return@map null

        ActiveLocalSession(
            sessionId = sessionId,
            title = prefs[Keys.TITLE] ?: "حصة دراسية",
            teacherName = prefs[Keys.TEACHER_NAME] ?: "المدرس",
            pdfUrl = prefs[Keys.PDF_URL]?.takeIf { it.isNotBlank() },
            durationTotalMs = prefs[Keys.DURATION_TOTAL_MS] ?: 0L,
            serverEndsAtEpochMs = prefs[Keys.SERVER_ENDS_AT_MS] ?: 0L,
            localUnlockElapsedMs = prefs[Keys.LOCAL_UNLOCK_ELAPSED_MS] ?: 0L,
            savedBootCount = prefs[Keys.SAVED_BOOT_COUNT] ?: -1,
            teacherCardHash = prefs[Keys.TEACHER_CARD_HASH]?.takeIf { it.isNotBlank() },
            unlockTokenHash = unlockTokenHash,
            previousDndFilter = prefs[Keys.PREVIOUS_DND_FILTER] ?: -1
        )
    }

    suspend fun getActiveSession(): ActiveLocalSession? = activeSessionFlow.first()

    suspend fun setOnboardingCompleted(completed: Boolean) {
        dataStore.edit { it[Keys.ONBOARDING_COMPLETED] = completed }
    }

    suspend fun saveActiveSession(
        payload: JoinSessionPayload,
        previousDndFilter: Int
    ): ActiveLocalSession {
        val remainingMs = (payload.endsAtEpochMs - payload.serverNowEpochMs).coerceAtLeast(0L)
        val localUnlockElapsedMs = SystemClock.elapsedRealtime() + remainingMs
        val currentBootCount = getCurrentBootCount()

        dataStore.edit { prefs ->
            prefs[Keys.SESSION_ID] = payload.sessionId
            prefs[Keys.TITLE] = payload.title
            prefs[Keys.TEACHER_NAME] = payload.teacherName
            if (!payload.pdfUrl.isNullOrBlank()) {
                prefs[Keys.PDF_URL] = payload.pdfUrl
            } else {
                prefs.remove(Keys.PDF_URL)
            }
            prefs[Keys.DURATION_TOTAL_MS] = remainingMs.coerceAtLeast(1_000L)
            prefs[Keys.SERVER_ENDS_AT_MS] = payload.endsAtEpochMs
            prefs[Keys.LOCAL_UNLOCK_ELAPSED_MS] = localUnlockElapsedMs
            prefs[Keys.SAVED_BOOT_COUNT] = currentBootCount
            if (!payload.teacherCardHash.isNullOrBlank()) {
                prefs[Keys.TEACHER_CARD_HASH] = payload.teacherCardHash
            } else {
                prefs.remove(Keys.TEACHER_CARD_HASH)
            }
            prefs[Keys.UNLOCK_TOKEN_HASH] = payload.unlockTokenHash
            prefs[Keys.PREVIOUS_DND_FILTER] = previousDndFilter
        }

        return ActiveLocalSession(
            sessionId = payload.sessionId,
            title = payload.title,
            teacherName = payload.teacherName,
            pdfUrl = payload.pdfUrl,
            durationTotalMs = remainingMs.coerceAtLeast(1_000L),
            serverEndsAtEpochMs = payload.endsAtEpochMs,
            localUnlockElapsedMs = localUnlockElapsedMs,
            savedBootCount = currentBootCount,
            teacherCardHash = payload.teacherCardHash,
            unlockTokenHash = payload.unlockTokenHash,
            previousDndFilter = previousDndFilter
        )
    }

    suspend fun resyncLocalClock(serverNowEpochMs: Long) {
        val current = getActiveSession() ?: return
        val remainingMs = (current.serverEndsAtEpochMs - serverNowEpochMs).coerceAtLeast(0L)
        val updatedUnlockElapsedMs = SystemClock.elapsedRealtime() + remainingMs
        val bootCount = getCurrentBootCount()

        dataStore.edit { prefs ->
            prefs[Keys.LOCAL_UNLOCK_ELAPSED_MS] = updatedUnlockElapsedMs
            prefs[Keys.SAVED_BOOT_COUNT] = bootCount
        }
    }

    fun verifyOfflineUnlock(
        session: ActiveLocalSession,
        payload: FocusPayload
    ): OfflineUnlockCheck {
        return when (payload) {
            is FocusPayload.TeacherCard -> {
                if (session.teacherCardHash.isNullOrBlank()) {
                    OfflineUnlockCheck.Denied("لم يربط المدرس كارت NFC بهذه الحصة، استخدم QR الخروج")
                } else {
                    val scannedHash = CryptoUtils.sha256Hex(payload.rawToken)
                    if (CryptoUtils.constantTimeEquals(scannedHash, session.teacherCardHash)) {
                        OfflineUnlockCheck.Allowed(method = "UNLOCKED_BY_NFC")
                    } else {
                        OfflineUnlockCheck.Denied("هذا الكارت لا يخص مدرس الحصة الحالية")
                    }
                }
            }
            is FocusPayload.UnlockSession -> {
                if (payload.sessionId != session.sessionId) {
                    OfflineUnlockCheck.Denied("كود الخروج لا يخص الحصة الحالية")
                } else {
                    val scannedHash = CryptoUtils.sha256Hex(payload.unlockToken)
                    if (CryptoUtils.constantTimeEquals(scannedHash, session.unlockTokenHash)) {
                        OfflineUnlockCheck.Allowed(method = "UNLOCKED_BY_QR")
                    } else {
                        OfflineUnlockCheck.Denied("كود الخروج غير صحيح")
                    }
                }
            }
            is FocusPayload.StudentCard -> {
                OfflineUnlockCheck.Denied("هذا كارت حضور طالب وليس كارت المدرس لفك القفل")
            }
            is FocusPayload.JoinSession -> {
                OfflineUnlockCheck.Denied("هذا كود دخول للحصة وليس كود خروج")
            }
        }
    }

    suspend fun clearActiveSession() {
        dataStore.edit { prefs ->
            prefs.remove(Keys.SESSION_ID)
            prefs.remove(Keys.TITLE)
            prefs.remove(Keys.TEACHER_NAME)
            prefs.remove(Keys.PDF_URL)
            prefs.remove(Keys.DURATION_TOTAL_MS)
            prefs.remove(Keys.SERVER_ENDS_AT_MS)
            prefs.remove(Keys.LOCAL_UNLOCK_ELAPSED_MS)
            prefs.remove(Keys.SAVED_BOOT_COUNT)
            prefs.remove(Keys.TEACHER_CARD_HASH)
            prefs.remove(Keys.UNLOCK_TOKEN_HASH)
            prefs.remove(Keys.PREVIOUS_DND_FILTER)
        }
    }

    fun getSessionNotesFlow(sessionId: String): Flow<String> {
        val key = stringPreferencesKey("notes_$sessionId")
        return dataStore.data.map { it[key] ?: "" }
    }

    suspend fun saveSessionNotes(sessionId: String, notes: String) {
        val key = stringPreferencesKey("notes_$sessionId")
        dataStore.edit { it[key] = notes }
    }

    fun getCurrentBootCount(): Int {
        return runCatching {
            Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, -1)
        }.getOrDefault(-1)
    }
}