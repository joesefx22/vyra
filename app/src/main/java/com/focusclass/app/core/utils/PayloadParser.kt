package com.focusclass.app.core.utils

import android.net.Uri

sealed interface FocusPayload {
    data class TeacherCard(val rawToken: String) : FocusPayload
    data class StudentCard(val rawToken: String) : FocusPayload
    data class JoinSession(val sessionId: String, val joinCode: String) : FocusPayload
    data class UnlockSession(val sessionId: String, val unlockToken: String) : FocusPayload
}

object PayloadParser {

    const val SCHEME = "fc"
    private const val HOST_CARD = "card"
    private const val HOST_STUDENT = "student"
    private const val HOST_JOIN = "join"
    private const val HOST_UNLOCK = "unlock"

    fun buildCardUri(rawToken: String): String =
        "$SCHEME://$HOST_CARD/${Uri.encode(rawToken.trim())}"

    fun buildStudentUri(rawToken: String): String =
        "$SCHEME://$HOST_STUDENT/${Uri.encode(rawToken.trim())}"

    fun buildJoinUri(sessionId: String, joinCode: String): String =
        "$SCHEME://$HOST_JOIN/${Uri.encode(sessionId.trim())}/${Uri.encode(joinCode.trim().uppercase())}"

    fun buildUnlockUri(sessionId: String, unlockToken: String): String =
        "$SCHEME://$HOST_UNLOCK/${Uri.encode(sessionId.trim())}/${Uri.encode(unlockToken.trim())}"

    fun parse(rawInput: String?): FocusPayload? {
        val cleaned = rawInput?.trim().orEmpty()
        if (cleaned.isEmpty()) return null

        val uri = runCatching { Uri.parse(cleaned) }.getOrNull() ?: return null
        if (!uri.scheme.equals(SCHEME, ignoreCase = true)) return null

        val segments = uri.pathSegments.orEmpty()
        return when (uri.host?.lowercase()) {
            HOST_CARD -> {
                val token = segments.firstOrNull()?.takeIf { it.length >= 16 } ?: return null
                FocusPayload.TeacherCard(rawToken = token)
            }
            HOST_STUDENT -> {
                val token = segments.firstOrNull()?.takeIf { it.length >= 16 } ?: return null
                FocusPayload.StudentCard(rawToken = token)
            }
            HOST_JOIN -> {
                if (segments.size < 2) return null
                val sessionId = segments[0].takeIf { it.isNotBlank() } ?: return null
                val joinCode = segments[1].takeIf { it.isNotBlank() }?.uppercase() ?: return null
                FocusPayload.JoinSession(sessionId = sessionId, joinCode = joinCode)
            }
            HOST_UNLOCK -> {
                if (segments.size < 2) return null
                val sessionId = segments[0].takeIf { it.isNotBlank() } ?: return null
                val unlockToken = segments[1].takeIf { it.isNotBlank() } ?: return null
                FocusPayload.UnlockSession(sessionId = sessionId, unlockToken = unlockToken)
            }
            else -> null
        }
    }
}