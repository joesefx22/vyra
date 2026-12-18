package com.focusclass.app.ui.teacher

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.CreditCard
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Nfc
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.focusclass.app.data.model.SessionRow
import com.focusclass.app.data.repository.AuthRepository
import com.focusclass.app.data.repository.CardRepository
import com.focusclass.app.data.repository.SessionRepository
import com.focusclass.app.data.repository.TeacherCardRow
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class TeacherHomeUiState(
    val teacherName: String = "",
    val activeCard: TeacherCardRow? = null,
    val activeSession: SessionRow? = null,
    val sessionTitle: String = "",
    val durationMinutesText: String = "45",
    val pdfUrl: String = "",
    val isLoading: Boolean = true,
    val isCreating: Boolean = false,
    val errorMessage: String? = null
)

@HiltViewModel
class TeacherHomeViewModel @Inject constructor(
    private val authRepository: AuthRepository,
    private val cardRepository: CardRepository,
    private val sessionRepository: SessionRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow(TeacherHomeUiState())
    val uiState: StateFlow<TeacherHomeUiState> = _uiState.asStateFlow()

    fun refresh() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }

            val profile = authRepository.getCurrentProfile().getOrNull()
            val activeCard = cardRepository.getActiveCard().getOrNull()
            val activeSession = sessionRepository.getActiveTeacherSession().getOrNull()

            _uiState.update {
                it.copy(
                    teacherName = profile?.fullName ?: "المدرس",
                    activeCard = activeCard,
                    activeSession = activeSession,
                    isLoading = false
                )
            }
        }
    }

    fun onTitleChange(value: String) = _uiState.update { it.copy(sessionTitle = value, errorMessage = null) }

    fun onDurationChange(value: String) {
        val digitsOnly = value.filter { it.isDigit() }.take(3)
        _uiState.update { it.copy(durationMinutesText = digitsOnly, errorMessage = null) }
    }

    fun selectPresetDuration(minutes: Int) {
        _uiState.update { it.copy(durationMinutesText = minutes.toString(), errorMessage = null) }
    }

    fun onPdfUrlChange(value: String) = _uiState.update { it.copy(pdfUrl = value, errorMessage = null) }

    fun startNewSession(onSessionReady: () -> Unit) {
        val state = _uiState.value
        if (state.isCreating) return

        val minutes = state.durationMinutesText.toIntOrNull()
        if (minutes == null || minutes !in 1..360) {
            _uiState.update { it.copy(errorMessage = "أدخل مدة حصة صحيحة بين 1 و 360 دقيقة") }
            return
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isCreating = true, errorMessage = null) }
            sessionRepository.createSession(
                title = state.sessionTitle.ifBlank { "حصة دراسية" },
                durationMinutes = minutes,
                pdfUrl = state.pdfUrl.trim().takeIf { it.isNotBlank() }
            ).fold(
                onSuccess = {
                    _uiState.update { it.copy(isCreating = false) }
                    onSessionReady()
                },
                onFailure = { error ->
                    _uiState.update {
                        it.copy(
                            isCreating = false,
                            errorMessage = error.message ?: "تعذر بدء الحصة، تحقق من الاتصال"
                        )
                    }
                }
            )
        }
    }

    fun signOut(onSignedOut: () -> Unit) {
        viewModelScope.launch {
            authRepository.signOut()
            onSignedOut()
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun TeacherHomeScreen(
    onOpenCardSetup: () -> Unit,
    onOpenStudentsRoster: () -> Unit,
    onOpenActiveSession: () -> Unit,
    onSignedOut: () -> Unit,
    viewModel: TeacherHomeViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    LaunchedEffect(Unit) {
        viewModel.refresh()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("لوحة المدرس", fontWeight = FontWeight.Bold)
                        if (state.teacherName.isNotBlank()) {
                            Text(
                                text = "أهلاً أ. ${state.teacherName}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                },
                actions = {
                    IconButton(onClick = { viewModel.signOut(onSignedOut) }) {
                        Icon(Icons.AutoMirrored.Filled.Logout, contentDescription = "تسجيل الخروج")
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 16.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Spacer(modifier = Modifier.height(4.dp))

            state.activeSession?.let { running ->
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.primaryContainer
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "لديك حصة نشطة الآن: ${running.title}",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                        Text(
                            text = "كود الدخول: ${running.joinCode}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                        Button(
                            onClick = onOpenActiveSession,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Default.PlayArrow, contentDescription = null)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("العودة لإدارة الحصة النشطة")
                        }
                    }
                }
            }

            Card(
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            imageVector = if (state.activeCard != null) Icons.Default.CreditCard else Icons.Default.Nfc,
                            contentDescription = null,
                            tint = if (state.activeCard != null) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            modifier = Modifier.size(32.dp)
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column {
                            Text(
                                text = if (state.activeCard != null) {
                                    "كارت المدرس مربوط (${state.activeCard?.label})"
                                } else {
                                    "لم يتم ربط كارت المدرس بعد"
                                },
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "يمرّر على هواتف الطلبة لفتح وضع التركيز وإغلاقه",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    OutlinedButton(onClick = onOpenCardSetup) {
                        Text(if (state.activeCard != null) "تغيير" else "تجهيز")
                    }
                }
            }

            Card(
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.65f)
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Groups,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(32.dp)
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column {
                            Text(
                                text = "إدارة الطلبة وكروتهم",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "إضافة الطلبة، برمجة كروت NFC، وإنشاء QR لكل طالب للحضور",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    OutlinedButton(onClick = onOpenStudentsRoster) {
                        Text("فتح")
                    }
                }
            }

            Card(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = "بدء حصة جديدة",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold
                    )

                    OutlinedTextField(
                        value = state.sessionTitle,
                        onValueChange = viewModel::onTitleChange,
                        label = { Text("عنوان الحصة (مثال: فيزياء - الباب الثاني)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Text(
                        text = "مدة الحصة (بالدقائق)",
                        style = MaterialTheme.typography.labelLarge
                    )

                    val presets = listOf(15, 30, 45, 60, 90, 120)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        presets.forEach { preset ->
                            FilterChip(
                                selected = state.durationMinutesText == preset.toString(),
                                onClick = { viewModel.selectPresetDuration(preset) },
                                label = { Text("$preset دقيقة") }
                            )
                        }
                    }

                    OutlinedTextField(
                        value = state.durationMinutesText,
                        onValueChange = viewModel::onDurationChange,
                        label = { Text("أو أدخل مدة مخصصة بالدقائق") },
                        leadingIcon = { Icon(Icons.Default.Schedule, contentDescription = null) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    OutlinedTextField(
                        value = state.pdfUrl,
                        onValueChange = viewModel::onPdfUrlChange,
                        label = { Text("رابط ملف PDF لملخص الحصة (اختياري)") },
                        leadingIcon = { Icon(Icons.Default.Link, contentDescription = null) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    if (state.errorMessage != null) {
                        Text(
                            text = state.errorMessage.orEmpty(),
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }

                    Button(
                        onClick = { viewModel.startNewSession(onOpenActiveSession) },
                        enabled = !state.isCreating,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp)
                    ) {
                        if (state.isCreating) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(22.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary
                            )
                        } else {
                            Icon(Icons.Default.PlayArrow, contentDescription = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("بدء الحصة وتفعيل NFC + QR")
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}