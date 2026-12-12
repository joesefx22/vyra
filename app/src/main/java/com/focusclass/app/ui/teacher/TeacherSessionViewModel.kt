package com.focusclass.app.ui.teacher

import android.graphics.Bitmap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.focusclass.app.core.focus.SessionTimerEngine
import com.focusclass.app.core.hardware.QrGenerator
import com.focusclass.app.data.model.ParticipantRow
import com.focusclass.app.data.model.QuestionRow
import com.focusclass.app.data.model.SessionRow
import com.focusclass.app.data.repository.LiveQuestionStats
import com.focusclass.app.data.repository.QuizRepository
import com.focusclass.app.data.repository.SessionRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.time.OffsetDateTime
import javax.inject.Inject

data class TeacherSessionUiState(
    val isLoading: Boolean = true,
    val session: SessionRow? = null,
    val remainingFormatted: String = "--:--",
    val isTimeUp: Boolean = false,
    val nowEpochMs: Long = System.currentTimeMillis(),
    val participants: List<ParticipantRow> = emptyList(),
    val activeQuestion: QuestionRow? = null,
    val liveQuestionStats: LiveQuestionStats? = null,
    val joinQrBitmap: Bitmap? = null,
    val unlockQrBitmap: Bitmap? = null,
    val isEndingSession: Boolean = false,
    val isSubmittingQuestion: Boolean = false,
    val errorMessage: String? = null
) {
    val handRaisedParticipants: List<ParticipantRow>
        get() = participants
            .filter { it.handRaisedAt != null && it.focusStatus != "EXITED" }
            .sortedBy { it.handRaisedAt }
}

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class TeacherSessionViewModel @Inject constructor(
    private val sessionRepository: SessionRepository,
    private val quizRepository: QuizRepository,
    private val qrGenerator: QrGenerator,
    private val timerEngine: SessionTimerEngine
) : ViewModel() {

    private val _uiState = MutableStateFlow(TeacherSessionUiState())
    val uiState: StateFlow<TeacherSessionUiState> = _uiState.asStateFlow()

    private var timerJob: Job? = null
    private var participantsJob: Job? = null
    private var quizJob: Job? = null

    init {
        loadActiveSession()
    }

    fun loadActiveSession() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }

            sessionRepository.getActiveTeacherSession().fold(
                onSuccess = { session ->
                    if (session == null) {
                        _uiState.update {
                            it.copy(
                                isLoading = false,
                                session = null,
                                errorMessage = "لا توجد حصة نشطة حالياً"
                            )
                        }
                        return@launch
                    }

                    _uiState.update { it.copy(isLoading = false, session = session) }
                    generateQrs(session)
                    startCountdown(session)
                    startObservingParticipants(session.id)
                    startObservingQuiz(session.id)
                },
                onFailure = { error ->
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            errorMessage = error.message ?: "تعذر تحميل بيانات الحصة"
                        )
                    }
                }
            )
        }
    }

    private fun generateQrs(session: SessionRow) {
        viewModelScope.launch {
            val joinBmp = runCatching {
                qrGenerator.generateJoinQr(session.id, session.joinCode)
            }.getOrNull()
            val unlockBmp = runCatching {
                qrGenerator.generateUnlockQr(session.id, session.unlockToken)
            }.getOrNull()

            _uiState.update {
                it.copy(
                    joinQrBitmap = joinBmp,
                    unlockQrBitmap = unlockBmp
                )
            }
        }
    }

    private fun startCountdown(session: SessionRow) {
        timerJob?.cancel()
        timerJob = viewModelScope.launch {
            val endsAtMs = runCatching {
                OffsetDateTime.parse(session.endsAt).toInstant().toEpochMilli()
            }.getOrDefault(System.currentTimeMillis())

            while (isActive) {
                val now = System.currentTimeMillis()
                val remaining = (endsAtMs - now).coerceAtLeast(0L)
                _uiState.update {
                    it.copy(
                        nowEpochMs = now,
                        remainingFormatted = timerEngine.formatDuration(remaining),
                        isTimeUp = remaining <= 0L
                    )
                }
                delay(1_000L)
            }
        }
    }

    private fun startObservingParticipants(sessionId: String) {
        participantsJob?.cancel()
        participantsJob = viewModelScope.launch {
            sessionRepository.observeParticipants(sessionId)
                .catch { error ->
                    _uiState.update { it.copy(errorMessage = error.message) }
                }
                .collect { list ->
                    _uiState.update { it.copy(participants = list) }
                }
        }
    }

    private fun startObservingQuiz(sessionId: String) {
        quizJob?.cancel()
        quizJob = viewModelScope.launch {
            quizRepository.observeActiveQuestion(sessionId)
                .flatMapLatest { question ->
                    _uiState.update { it.copy(activeQuestion = question) }
                    if (question == null) {
                        flowOf(null)
                    } else {
                        quizRepository.observeQuestionStats(question)
                    }
                }
                .catch { error ->
                    _uiState.update { it.copy(errorMessage = error.message) }
                }
                .collect { stats ->
                    _uiState.update { it.copy(liveQuestionStats = stats) }
                }
        }
    }

    fun launchQuestion(
        prompt: String,
        options: List<String>,
        correctIndex: Int,
        onLaunched: () -> Unit
    ) {
        val sessionId = _uiState.value.session?.id ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isSubmittingQuestion = true, errorMessage = null) }
            quizRepository.launchQuestion(
                sessionId = sessionId,
                prompt = prompt,
                options = options,
                correctIndex = correctIndex
            ).fold(
                onSuccess = {
                    _uiState.update { it.copy(isSubmittingQuestion = false) }
                    onLaunched()
                },
                onFailure = { error ->
                    _uiState.update {
                        it.copy(
                            isSubmittingQuestion = false,
                            errorMessage = error.message ?: "تعذر إرسال السؤال"
                        )
                    }
                }
            )
        }
    }

    fun closeActiveQuestion() {
        val questionId = _uiState.value.activeQuestion?.id ?: return
        viewModelScope.launch {
            quizRepository.closeQuestion(questionId)
        }
    }

    fun dismissRaisedHand(studentId: String) {
        val sessionId = _uiState.value.session?.id ?: return
        viewModelScope.launch {
            quizRepository.lowerHand(sessionId = sessionId, targetStudentId = studentId)
        }
    }

    fun endSessionForAll(onEnded: () -> Unit) {
        val sessionId = _uiState.value.session?.id ?: return
        if (_uiState.value.isEndingSession) return

        viewModelScope.launch {
            _uiState.update { it.copy(isEndingSession = true) }
            sessionRepository.endSession(sessionId).fold(
                onSuccess = {
                    _uiState.update { it.copy(isEndingSession = false) }
                    onEnded()
                },
                onFailure = { error ->
                    _uiState.update {
                        it.copy(
                            isEndingSession = false,
                            errorMessage = error.message ?: "تعذر إنهاء الحصة"
                        )
                    }
                }
            )
        }
    }

    fun clearError() {
        _uiState.update { it.copy(errorMessage = null) }
    }
}
