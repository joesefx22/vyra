package com.focusclass.app.data.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

enum class UserRole {
    TEACHER, STUDENT
}

@Serializable
data class UserProfile(
    val id: String,
    @SerialName("full_name") val fullName: String,
    val role: String
) {
    val userRole: UserRole
        get() = if (role == "TEACHER") UserRole.TEACHER else UserRole.STUDENT
}

@Serializable
data class CreatedSessionDto(
    @SerialName("session_id") val sessionId: String,
    val title: String,
    @SerialName("join_code") val joinCode: String,
    @SerialName("unlock_token") val unlockToken: String,
    @SerialName("ends_at_epoch_ms") val endsAtEpochMs: Long,
    @SerialName("server_now_epoch_ms") val serverNowEpochMs: Long
)

@Serializable
data class JoinSessionPayload(
    @SerialName("session_id") val sessionId: String,
    val title: String,
    @SerialName("teacher_name") val teacherName: String,
    @SerialName("pdf_url") val pdfUrl: String? = null,
    @SerialName("ends_at_epoch_ms") val endsAtEpochMs: Long,
    @SerialName("server_now_epoch_ms") val serverNowEpochMs: Long,
    @SerialName("teacher_card_hash") val teacherCardHash: String? = null,
    @SerialName("unlock_token_hash") val unlockTokenHash: String
)

@Serializable
data class SessionRow(
    val id: String,
    @SerialName("teacher_id") val teacherId: String,
    val title: String,
    @SerialName("join_code") val joinCode: String,
    @SerialName("unlock_token") val unlockToken: String = "",
    @SerialName("duration_minutes") val durationMinutes: Int,
    @SerialName("ends_at") val endsAt: String,
    val status: String,
    @SerialName("pdf_url") val pdfUrl: String? = null
)

@Serializable
data class SessionSecretRow(
    @SerialName("session_id") val sessionId: String,
    @SerialName("unlock_token") val unlockToken: String
)

@Serializable
data class ParticipantRow(
    val id: String,
    @SerialName("session_id") val sessionId: String,
    @SerialName("student_id") val studentId: String,
    @SerialName("student_name") val studentName: String,
    @SerialName("entry_method") val entryMethod: String,
    @SerialName("focus_status") val focusStatus: String,
    @SerialName("total_away_seconds") val totalAwaySeconds: Int = 0,
    @SerialName("hand_raised_at") val handRaisedAt: String? = null,
    @SerialName("last_seen_at") val lastSeenAt: String
)

@Serializable
data class QuestionRow(
    val id: String,
    @SerialName("session_id") val sessionId: String,
    val prompt: String,
    val options: List<String>,
    @SerialName("correct_index") val correctIndex: Int,
    @SerialName("is_active") val isActive: Boolean = true,
    @SerialName("created_at") val createdAt: String? = null
)

@Serializable
data class AnswerRow(
    val id: String,
    @SerialName("question_id") val questionId: String,
    @SerialName("session_id") val sessionId: String,
    @SerialName("student_id") val studentId: String,
    @SerialName("selected_index") val selectedIndex: Int,
    @SerialName("is_correct") val isCorrect: Boolean
)

@Serializable
data class FocusEventInsert(
    @SerialName("session_id") val sessionId: String,
    @SerialName("student_id") val studentId: String,
    @SerialName("event_type") val eventType: String,
    @SerialName("duration_seconds") val durationSeconds: Int = 0
)

@Serializable
data class RosterStudentRow(
    val id: String,
    @SerialName("teacher_id") val teacherId: String,
    @SerialName("full_name") val fullName: String,
    @SerialName("student_code") val studentCode: String? = null,
    @SerialName("card_token") val cardToken: String,
    @SerialName("nfc_linked") val nfcLinked: Boolean = false,
    @SerialName("created_at") val createdAt: String? = null
)

@Serializable
data class SessionAttendanceRow(
    val id: String,
    @SerialName("session_id") val sessionId: String,
    @SerialName("roster_student_id") val rosterStudentId: String,
    val status: String,
    val method: String,
    @SerialName("checked_in_at") val checkedInAt: String? = null,
    @SerialName("updated_at") val updatedAt: String? = null
)

@Serializable
data class AttendanceScanResultDto(
    @SerialName("roster_student_id") val rosterStudentId: String,
    @SerialName("student_name") val studentName: String,
    val method: String,
    @SerialName("already_present") val alreadyPresent: Boolean = false
)