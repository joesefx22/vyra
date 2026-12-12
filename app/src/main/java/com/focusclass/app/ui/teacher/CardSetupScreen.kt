package com.focusclass.app.ui.teacher

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Nfc
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import com.focusclass.app.core.hardware.NfcWriteResult
import com.focusclass.app.core.utils.CryptoUtils
import com.focusclass.app.data.repository.CardRepository
import com.focusclass.app.data.repository.TeacherCardRow
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

sealed interface CardWriteStage {
    data object Idle : CardWriteStage
    data class WaitingForTag(val rawToken: String) : CardWriteStage
    data class SavingToServer(val rawToken: String) : CardWriteStage
    data class ServerSaveFailed(val rawToken: String, val message: String) : CardWriteStage
    data object Success : CardWriteStage
    data class Failed(val message: String) : CardWriteStage
}

data class CardSetupUiState(
    val activeCard: TeacherCardRow? = null,
    val labelInput: String = "الكارت الأساسي",
    val writeStage: CardWriteStage = CardWriteStage.Idle,
    val isDeactivating: Boolean = false
)

@HiltViewModel
class CardSetupViewModel @Inject constructor(
    val nfcManager: NfcManager,
    private val cardRepository: CardRepository,
    private val focusLockManager: FocusLockManager
) : ViewModel() {

    private val _uiState = MutableStateFlow(CardSetupUiState())
    val uiState: StateFlow<CardSetupUiState> = _uiState.asStateFlow()

    init {
        loadActiveCard()
    }

    fun loadActiveCard() {
        viewModelScope.launch {
            val card = cardRepository.getActiveCard().getOrNull()
            _uiState.update { it.copy(activeCard = card) }
        }
    }

    fun onLabelChange(value: String) {
        _uiState.update { it.copy(labelInput = value) }
    }

    fun beginWriteFlow() {
        val newToken = CryptoUtils.generateCardToken()
        _uiState.update { it.copy(writeStage = CardWriteStage.WaitingForTag(newToken)) }
    }

    fun cancelWriteFlow() {
        _uiState.update { it.copy(writeStage = CardWriteStage.Idle) }
    }

    fun onTagWriteCompleted(rawToken: String, result: NfcWriteResult) {
        when (result) {
            is NfcWriteResult.Success -> {
                focusLockManager.vibrateSuccess()
                saveTokenToServer(rawToken)
            }
            is NfcWriteResult.TagReadOnly -> {
                _uiState.update {
                    it.copy(writeStage = CardWriteStage.Failed("هذا الكارت مقفول للقراءة فقط ولا يمكن الكتابة عليه"))
                }
            }
            is NfcWriteResult.InsufficientCapacity -> {
                _uiState.update {
                    it.copy(
                        writeStage = CardWriteStage.Failed(
                            "مساحة الكارت صغيرة (${result.availableBytes} بايت والمطلوب ${result.requiredBytes} بايت). استخدم كارت NTAG213 أو NTAG215."
                        )
                    )
                }
            }
            is NfcWriteResult.Error -> {
                _uiState.update { it.copy(writeStage = CardWriteStage.Failed(result.message)) }
            }
        }
    }

    fun retryServerSave() {
        val stage = _uiState.value.writeStage as? CardWriteStage.ServerSaveFailed ?: return
        saveTokenToServer(stage.rawToken)
    }

    private fun saveTokenToServer(rawToken: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(writeStage = CardWriteStage.SavingToServer(rawToken)) }
            cardRepository.registerCard(
                rawCardToken = rawToken,
                label = _uiState.value.labelInput
            ).fold(
                onSuccess = {
                    val card = cardRepository.getActiveCard().getOrNull()
                    _uiState.update {
                        it.copy(
                            activeCard = card,
                            writeStage = CardWriteStage.Success
                        )
                    }
                },
                onFailure = { error ->
                    _uiState.update {
                        it.copy(
                            writeStage = CardWriteStage.ServerSaveFailed(
                                rawToken = rawToken,
                                message = error.message ?: "تمت كتابة الكارت لكن فشل الحفظ في السيرفر، تحقق من الإنترنت"
                            )
                        )
                    }
                }
            )
        }
    }

    fun deactivateCurrentCard() {
        viewModelScope.launch {
            _uiState.update { it.copy(isDeactivating = true) }
            cardRepository.deactivateActiveCards()
            _uiState.update { it.copy(activeCard = null, isDeactivating = false) }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CardSetupScreen(
    onBack: () -> Unit,
    viewModel: CardSetupViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    val lifecycleOwner = LocalLifecycleOwner.current
    var nfcStatus by remember { mutableStateOf(viewModel.nfcManager.getNfcStatus(context)) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                nfcStatus = viewModel.nfcManager.getNfcStatus(context)
            } else if (event == Lifecycle.Event.ON_PAUSE) {
                activity?.let { viewModel.nfcManager.disableReaderMode(it) }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            activity?.let { viewModel.nfcManager.disableReaderMode(it) }
        }
    }

    val waitingToken = (state.writeStage as? CardWriteStage.WaitingForTag)?.rawToken
    LaunchedEffect(waitingToken, nfcStatus) {
        if (waitingToken != null && nfcStatus == NfcStatus.READY && activity != null) {
            viewModel.nfcManager.enableWriteTeacherCardMode(
                activity = activity,
                rawCardToken = waitingToken
            ) { result ->
                viewModel.nfcManager.disableReaderMode(activity)
                viewModel.onTagWriteCompleted(waitingToken, result)
            }
        } else if (activity != null) {
            viewModel.nfcManager.disableReaderMode(activity)
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("تجهيز كارت الـ NFC", fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "رجوع")
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            if (nfcStatus == NfcStatus.NOT_SUPPORTED) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "هاتفك الحالي لا يدعم شريحة NFC. يمكنك إدارة الحصص بالكامل باستخدام أكواد QR Code.",
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.padding(16.dp)
                    )
                }
                return@Column
            }

            if (nfcStatus == NfcStatus.DISABLED) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = "شريحة NFC مغلقة حالياً في جهازك.",
                            fontWeight = FontWeight.Bold
                        )
                        Button(
                            onClick = {
                                runCatching {
                                    context.startActivity(Intent(Settings.ACTION_NFC_SETTINGS))
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("تفعيل NFC من الإعدادات")
                        }
                    }
                }
                return@Column
            }

            state.activeCard?.let { card ->
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "الكارت النشط حالياً: ${card.label}",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "عند برمجة كارت جديد يتم إلغاء الكارت القديم تلقائياً لضمان الأمان.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        OutlinedButton(
                            onClick = viewModel::deactivateCurrentCard,
                            enabled = !state.isDeactivating
                        ) {
                            Icon(Icons.Default.DeleteForever, contentDescription = null)
                            Spacer(modifier = Modifier.size(6.dp))
                            Text("إلغاء الكارت الحالي (في حال فقدانه)")
                        }
                    }
                }
            }

            OutlinedTextField(
                value = state.labelInput,
                onValueChange = viewModel::onLabelChange,
                label = { Text("اسم تمييزي للكارت") },
                enabled = state.writeStage !is CardWriteStage.WaitingForTag &&
                    state.writeStage !is CardWriteStage.SavingToServer,
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            Spacer(modifier = Modifier.height(8.dp))

            when (val stage = state.writeStage) {
                is CardWriteStage.Idle -> {
                    Icon(
                        imageVector = Icons.Default.Nfc,
                        contentDescription = null,
                        modifier = Modifier.size(84.dp),
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = "استخدم كارت NFC من نوع NTAG213 أو NTAG215. يُبرمج مرة واحدة فقط ويُستخدم مع كل حصصك.",
                        textAlign = TextAlign.Center,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Button(
                        onClick = viewModel::beginWriteFlow,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp)
                    ) {
                        Text("ابدأ برمجة كارت جديد")
                    }
                }

                is CardWriteStage.WaitingForTag -> {
                    CircularProgressIndicator(modifier = Modifier.size(56.dp))
                    Text(
                        text = "قرّب كارت الـ NFC من ظهر هاتفك وثبّته ثانية واحدة...",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center
                    )
                    OutlinedButton(onClick = viewModel::cancelWriteFlow) {
                        Text("إلغاء")
                    }
                }

                is CardWriteStage.SavingToServer -> {
                    CircularProgressIndicator(modifier = Modifier.size(48.dp))
                    Text(
                        text = "تمت كتابة الكارت! جاري ربطه بحسابك في السيرفر...",
                        textAlign = TextAlign.Center
                    )
                }

                is CardWriteStage.ServerSaveFailed -> {
                    Icon(
                        imageVector = Icons.Default.ErrorOutline,
                        contentDescription = null,
                        modifier = Modifier.size(64.dp),
                        tint = MaterialTheme.colorScheme.error
                    )
                    Text(
                        text = stage.message,
                        color = MaterialTheme.colorScheme.error,
                        textAlign = TextAlign.Center
                    )
                    Button(
                        onClick = viewModel::retryServerSave,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("إعادة محاولة الربط بالسيرفر")
                    }
                }

                is CardWriteStage.Success -> {
                    Icon(
                        imageVector = Icons.Default.CheckCircle,
                        contentDescription = null,
                        modifier = Modifier.size(72.dp),
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = "تم تجهيز الكارت وربطه بحسابك بنجاح!",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center
                    )
                    Button(
                        onClick = onBack,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("العودة لبدء الحصة")
                    }
                }

                is CardWriteStage.Failed -> {
                    Icon(
                        imageVector = Icons.Default.ErrorOutline,
                        contentDescription = null,
                        modifier = Modifier.size(64.dp),
                        tint = MaterialTheme.colorScheme.error
                    )
                    Text(
                        text = stage.message,
                        color = MaterialTheme.colorScheme.error,
                        textAlign = TextAlign.Center
                    )
                    Button(
                        onClick = viewModel::beginWriteFlow,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("حاول مرة أخرى")
                    }
                }
            }
        }
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
