package com.focusclass.app.ui.student

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.Nfc
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.focusclass.app.core.focus.FocusLockManager
import com.focusclass.app.core.hardware.NfcManager
import com.focusclass.app.core.hardware.NfcStatus
import com.focusclass.app.core.utils.FocusPayload
import com.focusclass.app.data.local.SessionLocalStore
import com.focusclass.app.data.repository.AuthRepository
import com.focusclass.app.data.repository.SessionRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class StudentHomeUiState(
    val studentName: String = "",
    val isJoining: Boolean = false,
    val statusMessage: String? = null,
    val errorMessage: String? = null
)

@HiltViewModel
class StudentHomeViewModel @Inject constructor(
    val nfcManager: NfcManager,
    private val authRepository: AuthRepository,
    private val sessionRepository: SessionRepository,
    private val sessionLocalStore: SessionLocalStore,
    private val focusLockManager: FocusLockManager
) : ViewModel() {

    private val _uiState = MutableStateFlow(StudentHomeUiState())
    val uiState: StateFlow<StudentHomeUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            val profile = authRepository.getCurrentProfile().getOrNull()
            _uiState.update { it.copy(studentName = profile?.fullName ?: "طالب") }
        }
    }

    fun joinWithPayload(
        payload: FocusPayload,
        onJoinedSuccess: () -> Unit
    ) {
        if (_uiState.value.isJoining) return

        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isJoining = true,
                    errorMessage = null,
                    statusMessage = "جاري التحقق من الحصة وتفعيل وضع التركيز..."
                )
            }

            sessionRepository.joinByPayload(payload).fold(
                onSuccess = { joinData ->
                    val prevDnd = focusLockManager.getCurrentDndFilter()
                    sessionLocalStore.saveActiveSession(
                        payload = joinData,
                        previousDndFilter = prevDnd
                    )
                    focusLockManager.vibrateSuccess()
                    _uiState.update { it.copy(isJoining = false, statusMessage = null) }
                    onJoinedSuccess()
                },
                onFailure = { error ->
                    _uiState.update {
                        it.copy(
                            isJoining = false,
                            statusMessage = null,
                            errorMessage = error.message ?: "تعذر الدخول للحصة، حاول مرة أخرى"
                        )
                    }
                }
            )
        }
    }

    fun showError(message: String) {
        _uiState.update { it.copy(errorMessage = message) }
    }

    fun signOut(onSignedOut: () -> Unit) {
        viewModelScope.launch {
            authRepository.signOut()
            onSignedOut()
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StudentHomeScreen(
    pendingExternalPayload: FocusPayload?,
    onConsumeExternalPayload: () -> Unit,
    onOpenQrScanner: () -> Unit,
    onOpenPermissionsCheck: () -> Unit,
    onSessionJoined: () -> Unit,
    onSignedOut: () -> Unit,
    viewModel: StudentHomeViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val activity = remember(context) { context.findStudentActivity() }
    val lifecycleOwner = LocalLifecycleOwner.current

    var nfcStatus by remember { mutableStateOf(viewModel.nfcManager.getNfcStatus(context)) }

    LaunchedEffect(pendingExternalPayload) {
        if (pendingExternalPayload != null) {
            onConsumeExternalPayload()
            viewModel.joinWithPayload(pendingExternalPayload, onSessionJoined)
        }
    }

    DisposableEffect(lifecycleOwner, activity) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    nfcStatus = viewModel.nfcManager.getNfcStatus(context)
                    if (nfcStatus == NfcStatus.READY && activity != null) {
                        viewModel.nfcManager.enableReadMode(
                            activity = activity,
                            onPayloadDetected = { payload ->
                                viewModel.joinWithPayload(payload, onSessionJoined)
                            },
                            onError = { msg -> viewModel.showError(msg) }
                        )
                    }
                }
                Lifecycle.Event.ON_PAUSE -> {
                    activity?.let { viewModel.nfcManager.disableReaderMode(it) }
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            activity?.let { viewModel.nfcManager.disableReaderMode(it) }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("FocusClass", fontWeight = FontWeight.Bold)
                        if (state.studentName.isNotBlank()) {
                            Text(
                                text = "أهلاً ${state.studentName}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                },
                actions = {
                    IconButton(onClick = onOpenPermissionsCheck) {
                        Icon(Icons.Default.Tune, contentDescription = "فحص الصلاحيات")
                    }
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
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            if (state.isJoining) {
                CircularProgressIndicator(modifier = Modifier.size(56.dp))
                Spacer(modifier = Modifier.height(16.dp))
                Text(
                    text = state.statusMessage ?: "جاري الانضمام للحصة...",
                    style = MaterialTheme.typography.titleMedium,
                    textAlign = TextAlign.Center
                )
                return@Column
            }

            Card(
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Nfc,
                        contentDescription = null,
                        modifier = Modifier.size(72.dp),
                        tint = MaterialTheme.colorScheme.primary
                    )

                    when (nfcStatus) {
                        NfcStatus.READY -> {
                            Text(
                                text = "جاهز لاستقبال كارت المدرس",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                                textAlign = TextAlign.Center
                            )
                            Text(
                                text = "بمجرد أن يمرر المدرس كارت الـ NFC على ظهر هاتفك، ستدخل تلقائياً في وضع المذاكرة.",
                                style = MaterialTheme.typography.bodyMedium,
                                textAlign = TextAlign.Center,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        NfcStatus.DISABLED -> {
                            Text(
                                text = "شريحة NFC مغلقة حالياً",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            OutlinedButton(
                                onClick = {
                                    runCatching { context.startActivity(Intent(Settings.ACTION_NFC_SETTINGS)) }
                                }
                            ) {
                                Text("تشغيل NFC الآن")
                            }
                        }

                        NfcStatus.NOT_SUPPORTED -> {
                            Text(
                                text = "الدخول عبر كود الـ QR",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "هاتفك لا يحتوي على شريحة NFC؛ استخدم الزر بالأسفل لمسح كود الحصة من شاشة المدرس.",
                                style = MaterialTheme.typography.bodyMedium,
                                textAlign = TextAlign.Center,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(24.dp))

            Button(
                onClick = onOpenQrScanner,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp)
            ) {
                Icon(Icons.Default.QrCodeScanner, contentDescription = null)
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "انضمام للحصة عبر QR Code",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            }

            if (state.errorMessage != null) {
                Spacer(modifier = Modifier.height(16.dp))
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = state.errorMessage.orEmpty(),
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }
            }
        }
    }
}

private tailrec fun Context.findStudentActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findStudentActivity()
    else -> null
}
