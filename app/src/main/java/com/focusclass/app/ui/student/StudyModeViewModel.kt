package com.focusclass.app.ui.student

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.focusclass.app.core.focus.AntiCheatMonitor
import com.focusclass.app.core.focus.AntiCheatUiState
import com.focusclass.app.core.focus.FocusLockManager
import com.focusclass.app.core.focus.SessionTimerEngine
import com.focusclass.app.core.focus.StudyTimerState
import com.focusclass.app.core.hardware.NfcManager
import com.focusclass.app.core.utils.FocusPayload
import com.focusclass.app.data.local.ActiveLocalSession
import com.focusclass.app.data.local.OfflineUnlockCheck
import com.focusclass.app.data.local.SessionLocalStore
import com.focusclass.app.data.model.AnswerRow
import com.focusclass.app.data.model.QuestionRow
import com.focusclass.app.data.repository.QuizRepository
import com.focusclass.app.data.repository.SessionRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class StudyModeUiState(
    val isLoading: Boolean = true,
    val session: ActiveLocalSession? = null,
    val timer: StudyTimerState = StudyTimerState(),
    val antiCheat: AntiCheatUiState = AntiCheatUiState(),
    val activeQuestion: QuestionRow? = null,
    val myAnswers: Map<String, AnswerRow> = emptyMap(),
    val isSubmittingAnswer: Boolean = false,
    val isHandRaised: Boolean = false,
    val isTogglingHand: Boolean = false,
    val notesText: String = "",
    val unlockedReason: String? = null,
    val snackbarMessage: String? = null
)

@HiltViewModel
class StudyModeViewModel @Inject constructor(
    val nfcManager: NfcManager,
    val focusLockManager: FocusLockManager,
    val antiCheatMonitor: AntiCheatMonitor,
    private val sessionLocalStore: SessionLocalStore,
    private val sessionTimerEngine: SessionTimerEngine,
    private val sessionRepository: SessionRepository,
    private val quizRepository: QuizRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow(StudyModeUiState())
    val uiState: StateFlow<StudyModeUiState> = _uiState.asStateFlow()

    private var timerJob: Job? = null
    private var statusJob: Job? = null
    private var participantJob: Job? = null
    private var quizJob: Job? = null
    private var notesJob: Job? = null
    private var monitorCollectJob: Job? = null
    private var hasUnlocked = false

    init {
        initializeActiveSession()
    }

    private fun initializeActiveSession() {
        viewModelScope.launch {
            val localSession = sessionLocalStore.getActiveSession()
            if (localSession == null) {
                _uiState.update {
                    it.copy(isLoading = false, unlockedReason = "لا توجد حصة نشطة")
                }
                return@launch
            }

            _uiState.update { it.copy(isLoading = false, session = localSession) }

            quizRepository.getMyAnswersForSession(localSession.sessionId).onSuccess { map ->
                _uiState.update { it.copy(myAnswers = map) }
            }

            startTimer(localSession)
            startAntiCheat(localSession)
            observeRemoteSessionStatus(localSession.sessionId)
            observeMyParticipantState(localSession.sessionId)
            observeLiveQuestions(localSession.sessionId)
            observeLocalNotes(localSession.sessionId)
        }
    }

    private fun startTimer(session: ActiveLocalSession) {
        timerJob?.cancel()
        timerJob = viewModelScope.launch {
            var resyncAttempted = false
            sessionTimerEngine.observeTimer(
                session = session,
                bootCountProvider = { sessionLocalStore.getCurrentBootCount() }
            ).collect { timerState ->
                _uiState.update { it.copy(timer = timerState) }

                if (timerState.rebootDetected && !resyncAttempted) {
                    resyncAttempted = true
                    sessionRepository.getServerTimeMs().onSuccess { serverNowMs ->
                        sessionLocalStore.resyncLocalClock(serverNowMs)
                        sessionLocalStore.getActiveSession()?.let { refreshed ->
                            _uiState.update { it.copy(session = refreshed) }
                            startTimer(refreshed)
                        }
                    }
                }

                if (timerState.isExpired) {
                    finishAndUnlock(
                        eventType = "TIME_ENDED",
                        reasonMessage = "انتهى وقت الحصة بنجاح!"
                    )
                }
            }
        }
    }

    private fun startAntiCheat(session: ActiveLocalSession) {
        antiCheatMonitor.startMonitoring(
            scope = viewModelScope,
            onHeartbeat = {
                sessionRepository.sendHeartbeat(session.sessionId)
            },
            onViolationStarted = {
                viewModelScope.launch {
                    sessionRepository.reportViolationStarted(session.sessionId)
                }
            },
            onViolationEnded = { awaySeconds ->
                viewModelScope.launch {
                    val total = antiCheatMonitor.state.value.totalAwaySeconds
                    sessionRepository.reportViolationEnded(
                        sessionId = session.sessionId,
                        awaySeconds = awaySeconds,
                        totalAwaySeconds = total
                    )
                }
            }
        )

        monitorCollectJob?.cancel()
        monitorCollectJob = viewModelScope.launch {
            antiCheatMonitor.state.collect { monitorState ->
                _uiState.update { it.copy(antiCheat = monitorState) }
            }
        }
    }

    private fun observeRemoteSessionStatus(sessionId: String) {
        statusJob?.cancel()
        statusJob = viewModelScope.launch {
            sessionRepository.observeSessionStatus(sessionId)
                .catch { }
                .collect { status ->
                    if (status == "ENDED") {
                        finishAndUnlock(
                            eventType = "TIME_ENDED",
                            reasonMessage = "أنهى المدرس الحصة للجميع"
                        )
                    }
                }
        }
    }

    private fun observeMyParticipantState(sessionId: String) {
        participantJob?.cancel()
        participantJob = viewModelScope.launch {
            sessionRepository.observeMyParticipant(sessionId)
                .catch { }
                .collect { participant ->
                    val remoteRaised = participant?.handRaisedAt != null
                    val wasRaised = _uiState.value.isHandRaised
                    val dismissedByTeacher = wasRaised && !remoteRaised && !_uiState.value.isTogglingHand

                    _uiState.update {
                        it.copy(
                            isHandRaised = remoteRaised,
                            snackbarMessage = if (dismissedByTeacher) {
                                "أغلق المدرس طلب رفع اليد بعد الشرح"
                            } else {
                                it.snackbarMessage
                            }
                        )
                    }
                }
        }
    }

    private fun observeLiveQuestions(sessionId: String) {
        quizJob?.cancel()
        quizJob = viewModelScope.launch {
            quizRepository.observeActiveQuestion(sessionId)
                .catch { }
                .collect { question ->
                    _uiState.update { it.copy(activeQuestion = question) }
                }
        }
    }

    private fun observeLocalNotes(sessionId: String) {
        notesJob?.cancel()
        notesJob = viewModelScope.launch {
            sessionLocalStore.getSessionNotesFlow(sessionId).collect { saved ->
                _uiState.update { it.copy(notesText = saved) }
            }
        }
    }

    fun handleUnlockPayload(payload: FocusPayload) {
        val session = _uiState.value.session ?: return
        when (val check = sessionLocalStore.verifyOfflineUnlock(session, payload)) {
            is OfflineUnlockCheck.Allowed -> {
                val msg = if (check.method == "UNLOCKED_BY_NFC") {
                    "تم فك القفل بكارت الـ NFC الخاص بالمدرس"
                } else {
                    "تم فك القفل بكود الخروج الخاص بالمدرس"
                }
                finishAndUnlock(eventType = check.method, reasonMessage = msg)
            }
            is OfflineUnlockCheck.Denied -> {
                _uiState.update { it.copy(snackbarMessage = check.reason) }
            }
        }
    }

    fun showSnackbar(message: String) {
        _uiState.update { it.copy(snackbarMessage = message) }
    }

    fun submitAnswer(question: QuestionRow, selectedIndex: Int) {
        if (_uiState.value.isSubmittingAnswer) return
        if (_uiState.value.myAnswers.containsKey(question.id)) return

        viewModelScope.launch {
            _uiState.update { it.copy(isSubmittingAnswer = true) }
            quizRepository.submitAnswer(question.id, selectedIndex).fold(
                onSuccess = { isCorrect ->
                    val recorded = AnswerRow(
                        id = "local-${question.id}",
                        questionId = question.id,
                        sessionId = question.sessionId,
                        studentId = "",
                        selectedIndex = selectedIndex,
                        isCorrect = isCorrect
                    )
                    _uiState.update {
                        it.copy(
                            isSubmittingAnswer = false,
                            myAnswers = it.myAnswers + (question.id to recorded),
                            snackbarMessage = if (isCorrect) "إجابة صحيحة! أحسنت" else "إجابة غير صحيحة، راجع الحل مع المدرس"
                        )
                    }
                },
                onFailure = { error ->
                    _uiState.update {
                        it.copy(
                            isSubmittingAnswer = false,
                            snackbarMessage = error.message ?: "تعذر إرسال الإجابة، تحقق من الإنترنت"
                        )
                    }
                }
            )
        }
    }

    fun toggleRaiseHand() {
        val sessionId = _uiState.value.session?.sessionId ?: return
        if (_uiState.value.isTogglingHand) return

        val nextState = !_uiState.value.isHandRaised
        viewModelScope.launch {
            _uiState.update { it.copy(isTogglingHand = true) }
            val result = if (nextState) {
                quizRepository.raiseHand(sessionId)
            } else {
                quizRepository.lowerHand(sessionId)
            }

            result.fold(
                onSuccess = {
                    _uiState.update {
                        it.copy(
                            isTogglingHand = false,
                            isHandRaised = nextState,
                            snackbarMessage = if (nextState) {
                                "تم إرسال طلبك للمدرس بأن هذه النقطة غير واضحة"
                            } else {
                                "تم إلغاء رفع اليد"
                            }
                        )
                    }
                },
                onFailure = {
                    _uiState.update {
                        it.copy(
                            isTogglingHand = false,
                            snackbarMessage = "تعذر تحديث حالة رفع اليد، تحقق من الإنترنت"
                        )
                    }
                }
            )
        }
    }

    fun updateNotes(newNotes: String) {
        val sessionId = _uiState.value.session?.sessionId ?: return
        _uiState.update { it.copy(notesText = newNotes) }
        viewModelScope.launch {
            sessionLocalStore.saveSessionNotes(sessionId, newNotes)
        }
    }

    fun clearSnackbar() {
        _uiState.update { it.copy(snackbarMessage = null) }
    }

    private fun finishAndUnlock(eventType: String, reasonMessage: String) {
        if (hasUnlocked) return
        hasUnlocked = true

        val session = _uiState.value.session
        antiCheatMonitor.stopMonitoring()
        timerJob?.cancel()
        statusJob?.cancel()
        participantJob?.cancel()
        quizJob?.cancel()

        viewModelScope.launch {
            if (session != null) {
                runCatching { sessionRepository.reportSessionExit(session.sessionId, eventType) }
            }
            sessionLocalStore.clearActiveSession()
            _uiState.update { it.copy(unlockedReason = reasonMessage) }
        }
    }

    override fun onCleared() {
        antiCheatMonitor.stopMonitoring()
        super.onCleared()
    }
}