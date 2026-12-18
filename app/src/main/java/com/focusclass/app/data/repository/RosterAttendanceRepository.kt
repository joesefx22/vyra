package com.focusclass.app.data.repository

import com.focusclass.app.data.model.AttendanceScanResultDto
import com.focusclass.app.data.model.RosterStudentRow
import com.focusclass.app.data.model.SessionAttendanceRow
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
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class RosterAttendanceRepository @Inject constructor(
    private val supabase: SupabaseClient
) {
    suspend fun getMyStudents(): Result<List<RosterStudentRow>> = runCatching {
        val uid = supabase.auth.currentUserOrNull()?.id ?: error("يجب تسجيل الدخول أولاً")
        supabase.postgrest
            .from("roster_students")
            .select {
                filter { eq("teacher_id", uid) }
                order("full_name", Order.ASCENDING)
            }
            .decodeList<RosterStudentRow>()
    }

    suspend fun addStudent(
        fullName: String,
        studentCode: String? = null
    ): Result<RosterStudentRow> = runCatching {
        val cleanName = fullName.trim()
        require(cleanName.length >= 2) { "يرجى إدخال اسم الطالب بشكل صحيح" }

        val params = buildJsonObject {
            put("p_full_name", cleanName)
            if (!studentCode.isNullOrBlank()) {
                put("p_student_code", studentCode.trim())
            } else {
                put("p_student_code", JsonNull)
            }
        }
        supabase.postgrest
            .rpc("create_roster_student", params)
            .decodeAs<RosterStudentRow>()
    }

    suspend fun markStudentNfcLinked(rosterStudentId: String): Result<RosterStudentRow> = runCatching {
        val params = buildJsonObject {
            put("p_roster_student_id", rosterStudentId)
        }
        supabase.postgrest
            .rpc("mark_student_nfc_linked", params)
            .decodeAs<RosterStudentRow>()
    }

    suspend fun deleteStudent(rosterStudentId: String): Result<Unit> = runCatching {
        supabase.postgrest
            .from("roster_students")
            .delete {
                filter { eq("id", rosterStudentId) }
            }
    }

    suspend fun getSessionAttendance(sessionId: String): Result<List<SessionAttendanceRow>> = runCatching {
        fetchSessionAttendance(sessionId)
    }

    fun observeSessionAttendance(sessionId: String): Flow<List<SessionAttendanceRow>> = channelFlow {
        runCatching { fetchSessionAttendance(sessionId) }.onSuccess { send(it) }

        val channel = supabase.realtime.channel("attendance-$sessionId-${System.nanoTime()}")
        val changes = channel.postgresChangeFlow<PostgresAction>(schema = "public") {
            table = "session_attendance"
            filter("session_id", FilterOperator.EQ, sessionId)
        }

        try {
            channel.subscribe(blockUntilSubscribed = true)
            changes.collect {
                runCatching { fetchSessionAttendance(sessionId) }.onSuccess { send(it) }
            }
        } finally {
            withContext(NonCancellable) {
                runCatching { supabase.realtime.removeChannel(channel) }
            }
        }
    }

    suspend fun markAttendanceByToken(
        sessionId: String,
        cardToken: String,
        method: String
    ): Result<AttendanceScanResultDto> = runCatching {
        val params = buildJsonObject {
            put("p_session_id", sessionId)
            put("p_card_token", cardToken.trim())
            put("p_method", method.uppercase())
        }
        supabase.postgrest
            .rpc("mark_attendance_by_token", params)
            .decodeAs<AttendanceScanResultDto>()
    }

    suspend fun setManualAttendance(
        sessionId: String,
        rosterStudentId: String,
        present: Boolean
    ): Result<Unit> = runCatching {
        val params = buildJsonObject {
            put("p_session_id", sessionId)
            put("p_roster_student_id", rosterStudentId)
            put("p_present", present)
        }
        supabase.postgrest.rpc("toggle_manual_attendance", params)
    }

    private suspend fun fetchSessionAttendance(sessionId: String): List<SessionAttendanceRow> {
        return supabase.postgrest
            .from("session_attendance")
            .select {
                filter { eq("session_id", sessionId) }
            }
            .decodeList<SessionAttendanceRow>()
    }
}