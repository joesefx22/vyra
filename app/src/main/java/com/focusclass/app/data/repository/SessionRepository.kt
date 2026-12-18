package com.focusclass.app.data.repository

import com.focusclass.app.core.utils.FocusPayload
import com.focusclass.app.data.model.CreatedSessionDto
import com.focusclass.app.data.model.FocusEventInsert
import com.focusclass.app.data.model.JoinSessionPayload
import com.focusclass.app.data.model.ParticipantRow
import com.focusclass.app.data.model.SessionRow
import com.focusclass.app.data.model.SessionSecretRow
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.postgrest.postgrest
import io.github.jan.supabase.postgrest.query.Order
import io.github.jan.supabase.postgrest.query.filter.FilterOperator
import io.github.jan.supabase.realtime.PostgresAction
import io.github.jan.supabase.realtime.channel
import io.github.jan.supabase.realtime.postgresChangeFlow
import io.github.jan.supabase.realtime.realtime
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.time.Instant
import java.time.OffsetDateTime
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class SessionRepository @Inject constructor(
    private val supabase: SupabaseClient
) {
    suspend fun getServerTimeMs(): Result<Long> = runCatching {
        supabase.postgrest
            .rpc("get_server_time_ms")
            .decodeAs<Long>()
    }

    suspend fun createSession(
        title: String,
        durationMinutes: Int,
        pdfUrl: String? = null
    ): Result<CreatedSessionDto> = runCatching {
        val params = buildJsonObject {
            put("p_title", title.trim().ifBlank { "حصة دراسية" })
            put("p_duration_minutes", durationMinutes.coerceIn(1, 360))
            if (!pdfUrl.isNullOrBlank()) {
                put("p_pdf_url", pdfUrl.trim())
            } else {
                put("p_pdf_url", JsonNull)
            }
        }
        supabase.postgrest
            .rpc("create_study_session", params)
            .decodeAs<CreatedSessionDto>()
    }

    suspend fun getActiveTeacherSession(): Result<SessionRow?> = runCatching {
        val uid = supabase.auth.currentUserOrNull()?.id ?: return@runCatching null
        val row = supabase.postgrest
            .from("sessions")
            .select {
                filter {
                    eq("teacher_id", uid)
                    eq("status", "ACTIVE")
                }
                order("started_at", Order.DESCENDING)
                limit(1)
            }
            .decodeSingleOrNull<SessionRow>() ?: return@runCatching null

        val endsAtMs = runCatching {
            OffsetDateTime.parse(row.endsAt).toInstant().toEpochMilli()
        }.getOrDefault(0L)

        if (endsAtMs <= System.currentTimeMillis()) {
            endSession(row.id)
            return@runCatching null
        }

        val secret = supabase.postgrest
            .from("session_secrets")
            .select {
                filter { eq("session_id", row.id) }
                limit(1)
            }
            .decodeSingleOrNull<SessionSecretRow>()

        row.copy(unlockToken = secret?.unlockToken.orEmpty())
    }

    suspend fun endSession(sessionId: String): Result<Unit> = runCatching {
        val payload = buildJsonObject {
            put("status", "ENDED")
        }
        supabase.postgrest
            .from("sessions")
            .update(payload) {
                filter { eq("id", sessionId) }
            }
    }

    suspend fun joinByPayload(payload: FocusPayload): Result<JoinSessionPayload> {
        return when (payload) {
            is FocusPayload.TeacherCard -> joinByNfcCard(payload.rawToken)
            is FocusPayload.JoinSession -> joinByQr(payload.sessionId, payload.joinCode)
            is FocusPayload.StudentCard -> Result.failure(
                IllegalArgumentException("هذا كارت حضور طالب وليس كارت دخول الحصة")
            )
            is FocusPayload.UnlockSession -> Result.failure(
                IllegalArgumentException("هذا كود خروج وليس كود دخول للحصة")
            )
        }
    }

    suspend fun joinByNfcCard(rawCardToken: String): Result<JoinSessionPayload> = runCatching {
        val params = buildJsonObject {
            put("p_raw_card_token", rawCardToken.trim())
        }
        supabase.postgrest
            .rpc("join_by_nfc_card", params)
            .decodeAs<JoinSessionPayload>()
    }

    suspend fun joinByQr(sessionId: String, joinCode: String): Result<JoinSessionPayload> = runCatching {
        val params = buildJsonObject {
            put("p_session_id", sessionId.trim())
            put("p_join_code", joinCode.trim().uppercase())
        }
        supabase.postgrest
            .rpc("join_by_qr", params)
            .decodeAs<JoinSessionPayload>()
    }

    suspend fun sendHeartbeat(sessionId: String): Result<Unit> = runCatching {
        val uid = supabase.auth.currentUserOrNull()?.id ?: return@runCatching
        val payload = buildJsonObject {
            put("last_seen_at", Instant.now().toString())
        }
        supabase.postgrest
            .from("session_participants")
            .update(payload) {
                filter {
                    eq("session_id", sessionId)
                    eq("student_id", uid)
                }
            }
    }

    suspend fun reportViolationStarted(sessionId: String): Result<Unit> = runCatching {
        val uid = supabase.auth.currentUserOrNull()?.id ?: return@runCatching
        val nowIso = Instant.now().toString()

        supabase.postgrest
            .from("session_participants")
            .update(
                buildJsonObject {
                    put("focus_status", "VIOLATION")
                    put("last_seen_at", nowIso)
                }
            ) {
                filter {
                    eq("session_id", sessionId)
                    eq("student_id", uid)
                }
            }

        supabase.postgrest
            .from("focus_events")
            .insert(
                FocusEventInsert(
                    sessionId = sessionId,
                    studentId = uid,
                    eventType = "LEFT_APP",
                    durationSeconds = 0
                )
            )
    }

    suspend fun reportViolationEnded(
        sessionId: String,
        awaySeconds: Int,
        totalAwaySeconds: Int
    ): Result<Unit> = runCatching {
        val uid = supabase.auth.currentUserOrNull()?.id ?: return@runCatching
        val nowIso = Instant.now().toString()

        supabase.postgrest
            .from("session_participants")
            .update(
                buildJsonObject {
                    put("focus_status", "FOCUSED")
                    put("total_away_seconds", totalAwaySeconds)
                    put("last_seen_at", nowIso)
                }
            ) {
                filter {
                    eq("session_id", sessionId)
                    eq("student_id", uid)
                }
            }

        supabase.postgrest
            .from("focus_events")
            .insert(
                FocusEventInsert(
                    sessionId = sessionId,
                    studentId = uid,
                    eventType = "RETURNED",
                    durationSeconds = awaySeconds
                )
            )
    }

    suspend fun reportSessionExit(
        sessionId: String,
        exitEventType: String
    ): Result<Unit> = runCatching {
        val uid = supabase.auth.currentUserOrNull()?.id ?: return@runCatching
        val nowIso = Instant.now().toString()

        supabase.postgrest
            .from("session_participants")
            .update(
                buildJsonObject {
                    put("focus_status", "EXITED")
                    put("hand_raised_at", JsonNull)
                    put("last_seen_at", nowIso)
                }
            ) {
                filter {
                    eq("session_id", sessionId)
                    eq("student_id", uid)
                }
            }

        supabase.postgrest
            .from("focus_events")
            .insert(
                FocusEventInsert(
                    sessionId = sessionId,
                    studentId = uid,
                    eventType = exitEventType,
                    durationSeconds = 0
                )
            )
    }

    fun observeParticipants(sessionId: String): Flow<List<ParticipantRow>> = channelFlow {
        runCatching { fetchParticipants(sessionId) }.onSuccess { send(it) }

        val channel = supabase.realtime.channel("participants-$sessionId-${System.nanoTime()}")
        val changes = channel.postgresChangeFlow<PostgresAction>(schema = "public") {
            table = "session_participants"
            filter("session_id", FilterOperator.EQ, sessionId)
        }

        try {
            channel.subscribe(blockUntilSubscribed = true)
            changes.collect {
                runCatching { fetchParticipants(sessionId) }.onSuccess { send(it) }
            }
        } finally {
            withContext(NonCancellable) {
                runCatching { supabase.realtime.removeChannel(channel) }
            }
        }
    }

    fun observeMyParticipant(sessionId: String): Flow<ParticipantRow?> = channelFlow {
        val uid = supabase.auth.currentUserOrNull()?.id ?: return@channelFlow
        runCatching { fetchSingleParticipant(sessionId, uid) }.onSuccess { send(it) }

        val channel = supabase.realtime.channel("my-participant-$sessionId-${System.nanoTime()}")
        val changes = channel.postgresChangeFlow<PostgresAction>(schema = "public") {
            table = "session_participants"
            filter("session_id", FilterOperator.EQ, sessionId)
        }

        try {
            channel.subscribe(blockUntilSubscribed = true)
            changes.collect {
                runCatching { fetchSingleParticipant(sessionId, uid) }.onSuccess { send(it) }
            }
        } finally {
            withContext(NonCancellable) {
                runCatching { supabase.realtime.removeChannel(channel) }
            }
        }
    }

    fun observeSessionStatus(sessionId: String): Flow<String> = channelFlow {
        runCatching { fetchSessionStatus(sessionId) }.onSuccess { status ->
            if (status != null) send(status)
        }

        val channel = supabase.realtime.channel("session-status-$sessionId-${System.nanoTime()}")
        val changes = channel.postgresChangeFlow<PostgresAction.Update>(schema = "public") {
            table = "sessions"
            filter("id", FilterOperator.EQ, sessionId)
        }

        try {
            channel.subscribe(blockUntilSubscribed = true)
            changes.collect {
                runCatching { fetchSessionStatus(sessionId) }.onSuccess { status ->
                    if (status != null) send(status)
                }
            }
        } finally {
            withContext(NonCancellable) {
                runCatching { supabase.realtime.removeChannel(channel) }
            }
        }
    }

    private suspend fun fetchParticipants(sessionId: String): List<ParticipantRow> {
        val list = supabase.postgrest
            .from("session_participants")
            .select {
                filter { eq("session_id", sessionId) }
                order("joined_at", Order.ASCENDING)
            }
            .decodeList<ParticipantRow>()

        return list.sortedWith(
            compareBy<ParticipantRow>(
                {
                    when (it.focusStatus) {
                        "VIOLATION" -> 0
                        "FOCUSED" -> if (it.handRaisedAt != null) 1 else 2
                        else -> 3
                    }
                },
                { it.handRaisedAt ?: "9999" },
                { it.studentName }
            )
        )
    }

    private suspend fun fetchSingleParticipant(
        sessionId: String,
        studentId: String
    ): ParticipantRow? {
        return supabase.postgrest
            .from("session_participants")
            .select {
                filter {
                    eq("session_id", sessionId)
                    eq("student_id", studentId)
                }
                limit(1)
            }
            .decodeSingleOrNull<ParticipantRow>()
    }

    private suspend fun fetchSessionStatus(sessionId: String): String? {
        return supabase.postgrest
            .from("sessions")
            .select {
                filter { eq("id", sessionId) }
                limit(1)
            }
            .decodeSingleOrNull<SessionRow>()
            ?.status
    }
}