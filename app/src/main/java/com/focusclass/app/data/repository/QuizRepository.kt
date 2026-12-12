package com.focusclass.app.data.repository

import com.focusclass.app.data.model.AnswerRow
import com.focusclass.app.data.model.QuestionRow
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
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.time.Instant
import javax.inject.Inject
import javax.inject.Singleton

@Serializable
private data class QuestionInsertDto(
    @SerialName("session_id") val sessionId: String,
    val prompt: String,
    val options: List<String>,
    @SerialName("correct_index") val correctIndex: Int,
    @SerialName("is_active") val isActive: Boolean = true
)

data class LiveQuestionStats(
    val question: QuestionRow,
    val totalAnswers: Int,
    val correctCount: Int,
    val optionCounts: List<Int>
) {
    val accuracyPercent: Int
        get() = if (totalAnswers == 0) 0 else (correctCount * 100) / totalAnswers
}

@Singleton
class QuizRepository @Inject constructor(
    private val supabase: SupabaseClient
) {
    suspend fun launchQuestion(
        sessionId: String,
        prompt: String,
        options: List<String>,
        correctIndex: Int
    ): Result<QuestionRow> = runCatching {
        val cleanOptions = options.map { it.trim() }.filter { it.isNotEmpty() }
        require(cleanOptions.size >= 2) { "يجب إضافة اختيارين على الأقل" }
        require(correctIndex in cleanOptions.indices) { "يرجى تحديد الإجابة الصحيحة" }

        supabase.postgrest
            .from("questions")
            .update(buildJsonObject { put("is_active", false) }) {
                filter {
                    eq("session_id", sessionId)
                    eq("is_active", true)
                }
            }

        val insertDto = QuestionInsertDto(
            sessionId = sessionId,
            prompt = prompt.trim().ifBlank { "اختر الإجابة الصحيحة" },
            options = cleanOptions,
            correctIndex = correctIndex,
            isActive = true
        )

        supabase.postgrest
            .from("questions")
            .insert(insertDto) {
                select()
            }
            .decodeSingle<QuestionRow>()
    }

    suspend fun closeQuestion(questionId: String): Result<Unit> = runCatching {
        supabase.postgrest
            .from("questions")
            .update(buildJsonObject { put("is_active", false) }) {
                filter { eq("id", questionId) }
            }
    }

    suspend fun submitAnswer(
        questionId: String,
        selectedIndex: Int
    ): Result<Boolean> = runCatching {
        val params = buildJsonObject {
            put("p_question_id", questionId)
            put("p_selected_index", selectedIndex)
        }
        supabase.postgrest
            .rpc("submit_student_answer", params)
            .decodeAs<Boolean>()
    }

    suspend fun getMyAnswersForSession(sessionId: String): Result<Map<String, AnswerRow>> = runCatching {
        val uid = supabase.auth.currentUserOrNull()?.id ?: return@runCatching emptyMap()
        supabase.postgrest
            .from("answers")
            .select {
                filter {
                    eq("session_id", sessionId)
                    eq("student_id", uid)
                }
            }
            .decodeList<AnswerRow>()
            .associateBy { it.questionId }
    }

    fun observeActiveQuestion(sessionId: String): Flow<QuestionRow?> = channelFlow {
        runCatching { fetchActiveQuestion(sessionId) }.onSuccess { send(it) }

        val channel = supabase.realtime.channel("questions-$sessionId-${System.nanoTime()}")
        val changes = channel.postgresChangeFlow<PostgresAction>(schema = "public") {
            table = "questions"
            filter("session_id", FilterOperator.EQ, sessionId)
        }

        try {
            channel.subscribe(blockUntilSubscribed = true)
            changes.collect {
                runCatching { fetchActiveQuestion(sessionId) }.onSuccess { send(it) }
            }
        } finally {
            withContext(NonCancellable) {
                runCatching { supabase.realtime.removeChannel(channel) }
            }
        }
    }

    fun observeQuestionStats(question: QuestionRow): Flow<LiveQuestionStats> = channelFlow {
        runCatching { fetchQuestionStats(question) }.onSuccess { send(it) }

        val channel = supabase.realtime.channel("answers-${question.id}-${System.nanoTime()}")
        val changes = channel.postgresChangeFlow<PostgresAction>(schema = "public") {
            table = "answers"
            filter("question_id", FilterOperator.EQ, question.id)
        }

        try {
            channel.subscribe(blockUntilSubscribed = true)
            changes.collect {
                runCatching { fetchQuestionStats(question) }.onSuccess { send(it) }
            }
        } finally {
            withContext(NonCancellable) {
                runCatching { supabase.realtime.removeChannel(channel) }
            }
        }
    }

    suspend fun raiseHand(sessionId: String): Result<Unit> = runCatching {
        val uid = supabase.auth.currentUserOrNull()?.id ?: error("يجب تسجيل الدخول أولاً")
        supabase.postgrest
            .from("session_participants")
            .update(buildJsonObject { put("hand_raised_at", Instant.now().toString()) }) {
                filter {
                    eq("session_id", sessionId)
                    eq("student_id", uid)
                }
            }
    }

    suspend fun lowerHand(
        sessionId: String,
        targetStudentId: String? = null
    ): Result<Unit> = runCatching {
        val studentId = targetStudentId
            ?: supabase.auth.currentUserOrNull()?.id
            ?: error("يجب تسجيل الدخول أولاً")

        supabase.postgrest
            .from("session_participants")
            .update(buildJsonObject { put("hand_raised_at", JsonNull) }) {
                filter {
                    eq("session_id", sessionId)
                    eq("student_id", studentId)
                }
            }
    }

    private suspend fun fetchActiveQuestion(sessionId: String): QuestionRow? {
        return supabase.postgrest
            .from("questions")
            .select {
                filter {
                    eq("session_id", sessionId)
                    eq("is_active", true)
                }
                order("created_at", Order.DESCENDING)
                limit(1)
            }
            .decodeSingleOrNull<QuestionRow>()
    }

    private suspend fun fetchQuestionStats(question: QuestionRow): LiveQuestionStats {
        val answers = supabase.postgrest
            .from("answers")
            .select {
                filter { eq("question_id", question.id) }
            }
            .decodeList<AnswerRow>()

        val counts = MutableList(question.options.size) { 0 }
        var correct = 0
        for (ans in answers) {
            if (ans.selectedIndex in counts.indices) {
                counts[ans.selectedIndex] = counts[ans.selectedIndex] + 1
            }
            if (ans.isCorrect) correct++
        }

        return LiveQuestionStats(
            question = question,
            totalAnswers = answers.size,
            correctCount = correct,
            optionCounts = counts
        )
    }
}
