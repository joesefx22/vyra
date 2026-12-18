package com.focusclass.app.ui.teacher

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Nfc
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.focusclass.app.core.focus.FocusLockManager
import com.focusclass.app.core.hardware.NfcManager
import com.focusclass.app.core.hardware.NfcStatus
import com.focusclass.app.core.utils.FocusPayload
import com.focusclass.app.data.model.RosterStudentRow
import com.focusclass.app.data.model.SessionAttendanceRow
import com.focusclass.app.data.repository.RosterAttendanceRepository
import com.focusclass.app.ui.student.QrScanScreen
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

enum class AttendanceFilter {
    ALL, PRESENT, ABSENT
}

data class AttendanceDisplayItem(
    val student: RosterStudentRow,
    val isPresent: Boolean,
    val method: String?
)

data class SessionAttendanceUiState(
    val isLoading: Boolean = true,
    val students: List<RosterStudentRow> = emptyList(),
    val attendanceByStudentId: Map<String, SessionAttendanceRow> = emptyMap(),
    val filter: AttendanceFilter = AttendanceFilter.ALL,
    val searchQuery: String = "",
    val togglingIds: Set<String> = emptySet(),
    val lastScanBanner: String? = null,
    val snackbarMessage: String? = null
) {
    val allItems: List<AttendanceDisplayItem>
        get() = students.map { student ->
            val rec = attendanceByStudentId[student.id]
            val present = rec?.status == "PRESENT"
            AttendanceDisplayItem(
                student = student,
                isPresent = present,
                method = if (present) rec?.method else null
            )
        }

    val presentCount: Int
        get() = allItems.count { it.isPresent }

    val absentCount: Int
        get() = allItems.count { !it.isPresent }

    val filteredItems: List<AttendanceDisplayItem>
        get() {
            val q = searchQuery.trim()
            return allItems.filter { item ->
                val matchesFilter = when (filter) {
                    AttendanceFilter.ALL -> true
                    AttendanceFilter.PRESENT -> item.isPresent
                    AttendanceFilter.ABSENT -> !item.isPresent
                }
                val matchesQuery = q.isEmpty() ||
                    item.student.fullName.contains(q, ignoreCase = true) ||
                    item.student.studentCode.orEmpty().contains(q, ignoreCase = true)
                matchesFilter && matchesQuery
            }
        }
}

@HiltViewModel
class SessionAttendanceViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    val nfcManager: NfcManager,
    private val repository: RosterAttendanceRepository,
    private val focusLockManager: FocusLockManager
) : ViewModel() {

    private val sessionId: String = checkNotNull(savedStateHandle["sessionId"])

    private val _uiState = MutableStateFlow(SessionAttendanceUiState())
    val uiState: StateFlow<SessionAttendanceUiState> = _uiState.asStateFlow()

    private var observeJob: Job? = null

    init {
        refresh()
    }

    fun refresh() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true) }
            val studentsResult = repository.getMyStudents()
            studentsResult.fold(
                onSuccess = { list ->
                    _uiState.update { it.copy(isLoading = false, students = list) }
                    startObservingAttendance()
                },
                onFailure = { error ->
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            snackbarMessage = error.message ?: "تعذر تحميل قائمة الطلبة"
                        )
                    }
                }
            )
        }
    }

    private fun startObservingAttendance() {
        observeJob?.cancel()
        observeJob = viewModelScope.launch {
            repository.observeSessionAttendance(sessionId)
                .catch { error ->
                    _uiState.update { it.copy(snackbarMessage = error.message) }
                }
                .collect { rows ->
                    _uiState.update {
                        it.copy(attendanceByStudentId = rows.associateBy { r -> r.rosterStudentId })
                    }
                }
        }
    }

    fun onFilterSelected(filter: AttendanceFilter) {
        _uiState.update { it.copy(filter = filter) }
    }

    fun onSearchChange(query: String) {
        _uiState.update { it.copy(searchQuery = query) }
    }

    fun handleScannedPayload(payload: FocusPayload, method: String) {
        if (payload !is FocusPayload.StudentCard) {
            _uiState.update {
                it.copy(snackbarMessage = "هذا الكود ليس كارت طالب؛ امسح كارت أو QR الطالب")
            }
            return
        }

        viewModelScope.launch {
            repository.markAttendanceByToken(
                sessionId = sessionId,
                cardToken = payload.rawToken,
                method = method
            ).fold(
                onSuccess = { result ->
                    focusLockManager.vibrateSuccess()
                    val label = if (result.method == "NFC") "NFC" else "QR"
                    val msg = if (result.alreadyPresent) {
                        "الطالب ${result.studentName} مسجّل حضور بالفعل"
                    } else {
                        "تم تسجيل حضور ${result.studentName} عبر $label"
                    }
                    _uiState.update { it.copy(lastScanBanner = msg) }
                    repository.getSessionAttendance(sessionId).onSuccess { rows ->
                        _uiState.update {
                            it.copy(attendanceByStudentId = rows.associateBy { r -> r.rosterStudentId })
                        }
                    }
                },
                onFailure = { error ->
                    _uiState.update {
                        it.copy(snackbarMessage = error.message ?: "تعذر تسجيل حضور الطالب")
                    }
                }
            )
        }
    }

    fun toggleManualAttendance(item: AttendanceDisplayItem) {
        val studentId = item.student.id
        if (studentId in _uiState.value.togglingIds) return
        val nextPresent = !item.isPresent

        viewModelScope.launch {
            _uiState.update { it.copy(togglingIds = it.togglingIds + studentId) }
            repository.setManualAttendance(
                sessionId = sessionId,
                rosterStudentId = studentId,
                present = nextPresent
            ).fold(
                onSuccess = {
                    val optimistic = SessionAttendanceRow(
                        id = "manual-$studentId",
                        sessionId = sessionId,
                        rosterStudentId = studentId,
                        status = if (nextPresent) "PRESENT" else "ABSENT",
                        method = "MANUAL"
                    )
                    _uiState.update { state ->
                        state.copy(
                            togglingIds = state.togglingIds - studentId,
                            attendanceByStudentId = state.attendanceByStudentId + (studentId to optimistic)
                        )
                    }
                },
                onFailure = { error ->
                    _uiState.update {
                        it.copy(
                            togglingIds = it.togglingIds - studentId,
                            snackbarMessage = error.message ?: "تعذر تحديث حالة الحضور"
                        )
                    }
                }
            )
        }
    }

    fun showMessage(msg: String) {
        _uiState.update { it.copy(snackbarMessage = msg) }
    }

    fun clearSnackbar() {
        _uiState.update { it.copy(snackbarMessage = null) }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SessionAttendanceScreen(
    onOpenStudentsRoster: () -> Unit,
    onBack: () -> Unit,
    viewModel: SessionAttendanceViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val activity = remember(context) { context.findAttendanceActivity() }
    val lifecycleOwner = LocalLifecycleOwner.current
    val snackbarHostState = remember { SnackbarHostState() }

    var nfcStatus by remember { mutableStateOf(viewModel.nfcManager.getNfcStatus(context)) }
    var showQrScanner by remember { mutableStateOf(false) }

    LaunchedEffect(state.snackbarMessage) {
        val msg = state.snackbarMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        viewModel.clearSnackbar()
    }

    DisposableEffect(lifecycleOwner, activity, showQrScanner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    viewModel.refresh()
                    nfcStatus = viewModel.nfcManager.getNfcStatus(context)
                    if (!showQrScanner && nfcStatus == NfcStatus.READY && activity != null) {
                        viewModel.nfcManager.enableReadMode(
                            activity = activity,
                            onPayloadDetected = { payload ->
                                viewModel.handleScannedPayload(payload, method = "NFC")
                            },
                            onError = { msg -> viewModel.showMessage(msg) }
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

    val presentGreen = Color(0xFF2E7D32)
    val absentRed = Color(0xFFC62828)

    Scaffold(
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("أخذ الحضور والغياب", fontWeight = FontWeight.Bold)
                        Text(
                            text = "حاضر: ${state.presentCount} | غائب: ${state.absentCount}",
                            style = MaterialTheme.typography.bodySmall,
                            color = presentGreen,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "رجوع")
                    }
                },
                actions = {
                    IconButton(onClick = onOpenStudentsRoster) {
                        Icon(Icons.Default.PersonAdd, contentDescription = "إدارة الطلبة")
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = if (nfcStatus == NfcStatus.READY) {
                        presentGreen.copy(alpha = 0.10f)
                    } else {
                        MaterialTheme.colorScheme.surfaceVariant
                    }
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Nfc,
                            contentDescription = null,
                            tint = if (nfcStatus == NfcStatus.READY) presentGreen else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = when (nfcStatus) {
                                NfcStatus.READY -> "قارئ NFC نشط — مرّر كارت أي طالب لتسجيل حضوره فوراً"
                                NfcStatus.DISABLED -> "NFC مغلق — فعّله أو استخدم QR / التحضير اليدوي"
                                NfcStatus.NOT_SUPPORTED -> "الهاتف بدون NFC — استخدم QR أو التحضير اليدوي"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Medium
                        )
                    }
                    if (nfcStatus == NfcStatus.DISABLED) {
                        OutlinedButton(
                            onClick = {
                                runCatching { context.startActivity(Intent(Settings.ACTION_NFC_SETTINGS)) }
                            }
                        ) {
                            Text("تفعيل")
                        }
                    }
                }
            }

            state.lastScanBanner?.let { banner ->
                Card(
                    colors = CardDefaults.cardColors(containerColor = presentGreen.copy(alpha = 0.14f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = banner,
                        color = presentGreen,
                        fontWeight = FontWeight.Bold,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                    )
                }
            }

            Button(
                onClick = { showQrScanner = true },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
            ) {
                Icon(Icons.Default.QrCodeScanner, contentDescription = null)
                Spacer(modifier = Modifier.width(8.dp))
                Text("تسجيل حضور طالب بمسح QR", fontWeight = FontWeight.Bold)
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterChip(
                    selected = state.filter == AttendanceFilter.ALL,
                    onClick = { viewModel.onFilterSelected(AttendanceFilter.ALL) },
                    label = { Text("الكل (${state.students.size})") },
                    modifier = Modifier.weight(1f)
                )
                FilterChip(
                    selected = state.filter == AttendanceFilter.PRESENT,
                    onClick = { viewModel.onFilterSelected(AttendanceFilter.PRESENT) },
                    label = { Text("حاضر (${state.presentCount})") },
                    modifier = Modifier.weight(1f)
                )
                FilterChip(
                    selected = state.filter == AttendanceFilter.ABSENT,
                    onClick = { viewModel.onFilterSelected(AttendanceFilter.ABSENT) },
                    label = { Text("غائب (${state.absentCount})") },
                    modifier = Modifier.weight(1f)
                )
            }

            OutlinedTextField(
                value = state.searchQuery,
                onValueChange = viewModel::onSearchChange,
                label = { Text("بحث في قائمة الحضور اليدوي") },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            when {
                state.isLoading -> {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                }
                state.students.isEmpty() -> {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier.padding(24.dp)
                        ) {
                            Text(
                                text = "قائمة طلبتك فارغة حالياً.\nأضف أسماء الطلبة أولاً ليظهروا في سجل الحضور والغياب.",
                                textAlign = TextAlign.Center,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Button(onClick = onOpenStudentsRoster) {
                                Icon(Icons.Default.PersonAdd, contentDescription = null)
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("إضافة طلبة الآن")
                            }
                        }
                    }
                }
                else -> {
                    LazyColumn(
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        items(state.filteredItems, key = { it.student.id }) { item ->
                            val isBusy = item.student.id in state.togglingIds
                            AttendanceStudentRowCard(
                                item = item,
                                isBusy = isBusy,
                                presentColor = presentGreen,
                                absentColor = absentRed,
                                onToggle = { viewModel.toggleManualAttendance(item) }
                            )
                        }
                        item { Spacer(modifier = Modifier.height(16.dp)) }
                    }
                }
            }
        }
    }

    if (showQrScanner) {
        Dialog(
            onDismissRequest = { showQrScanner = false },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            QrScanScreen(
                title = "مسح QR كارت الطالب",
                hintText = "وجّه الكاميرا نحو كود QR الخاص بالطالب لتسجيل حضوره",
                onPayloadScanned = { payload ->
                    showQrScanner = false
                    viewModel.handleScannedPayload(payload, method = "QR")
                },
                onBack = { showQrScanner = false }
            )
        }
    }
}

@Composable
private fun AttendanceStudentRowCard(
    item: AttendanceDisplayItem,
    isBusy: Boolean,
    presentColor: Color,
    absentColor: Color,
    onToggle: () -> Unit
) {
    val badgeColor = if (item.isPresent) presentColor else absentColor
    val badgeText = if (item.isPresent) {
        when (item.method) {
            "NFC" -> "حاضر (NFC)"
            "QR" -> "حاضر (QR)"
            else -> "حاضر (يدوي)"
        }
    } else {
        "غائب"
    }

    Card(
        colors = CardDefaults.cardColors(
            containerColor = if (item.isPresent) {
                presentColor.copy(alpha = 0.08f)
            } else {
                MaterialTheme.colorScheme.surface
            }
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = !isBusy, onClick = onToggle)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f)
            ) {
                if (isBusy) {
                    CircularProgressIndicator(
                        modifier = Modifier
                            .padding(horizontal = 12.dp)
                            .size(20.dp),
                        strokeWidth = 2.dp
                    )
                } else {
                    Checkbox(
                        checked = item.isPresent,
                        onCheckedChange = { onToggle() }
                    )
                }
                Column {
                    Text(
                        text = item.student.fullName,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                    if (!item.student.studentCode.isNullOrBlank()) {
                        Text(
                            text = "كود: ${item.student.studentCode}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            Surface(
                color = badgeColor.copy(alpha = 0.14f),
                shape = RoundedCornerShape(10.dp)
            ) {
                Text(
                    text = badgeText,
                    color = badgeColor,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                )
            }
        }
    }
}

private tailrec fun Context.findAttendanceActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findAttendanceActivity()
    else -> null
}