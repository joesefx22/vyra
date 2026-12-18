package com.focusclass.app.ui.teacher

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.graphics.Bitmap
import android.provider.Settings
import androidx.compose.foundation.Image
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
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Nfc
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FloatingActionButton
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
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.graphics.asImageBitmap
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
import com.focusclass.app.core.hardware.QrGenerator
import com.focusclass.app.data.model.RosterStudentRow
import com.focusclass.app.data.repository.RosterAttendanceRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

sealed interface StudentNfcWriteState {
    data object Idle : StudentNfcWriteState
    data class WaitingForTag(val student: RosterStudentRow) : StudentNfcWriteState
    data class Saving(val student: RosterStudentRow) : StudentNfcWriteState
    data class Success(val student: RosterStudentRow) : StudentNfcWriteState
    data class Error(val student: RosterStudentRow, val message: String) : StudentNfcWriteState
}

data class StudentsRosterUiState(
    val isLoading: Boolean = true,
    val students: List<RosterStudentRow> = emptyList(),
    val searchQuery: String = "",
    val isAddingStudent: Boolean = false,
    val nfcWriteState: StudentNfcWriteState = StudentNfcWriteState.Idle,
    val qrDialogStudent: RosterStudentRow? = null,
    val qrDialogBitmap: Bitmap? = null,
    val snackbarMessage: String? = null
) {
    val filteredStudents: List<RosterStudentRow>
        get() {
            val q = searchQuery.trim()
            if (q.isEmpty()) return students
            return students.filter {
                it.fullName.contains(q, ignoreCase = true) ||
                    it.studentCode.orEmpty().contains(q, ignoreCase = true)
            }
        }
}

@HiltViewModel
class StudentsRosterViewModel @Inject constructor(
    val nfcManager: NfcManager,
    private val repository: RosterAttendanceRepository,
    private val qrGenerator: QrGenerator,
    private val focusLockManager: FocusLockManager
) : ViewModel() {

    private val _uiState = MutableStateFlow(StudentsRosterUiState())
    val uiState: StateFlow<StudentsRosterUiState> = _uiState.asStateFlow()

    init {
        loadStudents()
    }

    fun loadStudents() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true) }
            repository.getMyStudents().fold(
                onSuccess = { list ->
                    _uiState.update { it.copy(isLoading = false, students = list) }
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

    fun onSearchChange(value: String) {
        _uiState.update { it.copy(searchQuery = value) }
    }

    fun addStudent(fullName: String, studentCode: String, onAdded: () -> Unit) {
        if (_uiState.value.isAddingStudent) return
        viewModelScope.launch {
            _uiState.update { it.copy(isAddingStudent = true) }
            repository.addStudent(fullName, studentCode.takeIf { it.isNotBlank() }).fold(
                onSuccess = { created ->
                    _uiState.update { state ->
                        val updated = (state.students + created).sortedBy { it.fullName }
                        state.copy(
                            isAddingStudent = false,
                            students = updated,
                            snackbarMessage = "تمت إضافة الطالب ${created.fullName} بنجاح"
                        )
                    }
                    onAdded()
                },
                onFailure = { error ->
                    _uiState.update {
                        it.copy(
                            isAddingStudent = false,
                            snackbarMessage = error.message ?: "تعذر إضافة الطالب"
                        )
                    }
                }
            )
        }
    }

    fun deleteStudent(student: RosterStudentRow) {
        viewModelScope.launch {
            repository.deleteStudent(student.id).fold(
                onSuccess = {
                    _uiState.update { state ->
                        state.copy(
                            students = state.students.filterNot { it.id == student.id },
                            snackbarMessage = "تم حذف الطالب ${student.fullName}"
                        )
                    }
                },
                onFailure = { error ->
                    _uiState.update {
                        it.copy(snackbarMessage = error.message ?: "تعذر حذف الطالب")
                    }
                }
            )
        }
    }

    fun openStudentQr(student: RosterStudentRow) {
        _uiState.update { it.copy(qrDialogStudent = student, qrDialogBitmap = null) }
        viewModelScope.launch {
            val bmp = runCatching {
                qrGenerator.generateStudentQr(student.cardToken)
            }.getOrNull()
            _uiState.update { it.copy(qrDialogBitmap = bmp) }
        }
    }

    fun closeStudentQr() {
        _uiState.update { it.copy(qrDialogStudent = null, qrDialogBitmap = null) }
    }

    fun startLinkNfcCard(student: RosterStudentRow) {
        _uiState.update { it.copy(nfcWriteState = StudentNfcWriteState.WaitingForTag(student)) }
    }

    fun closeNfcDialog() {
        _uiState.update { it.copy(nfcWriteState = StudentNfcWriteState.Idle) }
    }

    fun onNfcWriteCompleted(student: RosterStudentRow, result: NfcWriteResult) {
        when (result) {
            is NfcWriteResult.Success -> {
                focusLockManager.vibrateSuccess()
                viewModelScope.launch {
                    _uiState.update { it.copy(nfcWriteState = StudentNfcWriteState.Saving(student)) }
                    repository.markStudentNfcLinked(student.id).fold(
                        onSuccess = { updatedRow ->
                            _uiState.update { state ->
                                state.copy(
                                    students = state.students.map {
                                        if (it.id == updatedRow.id) updatedRow else it
                                    },
                                    nfcWriteState = StudentNfcWriteState.Success(updatedRow)
                                )
                            }
                        },
                        onFailure = { error ->
                            _uiState.update {
                                it.copy(
                                    nfcWriteState = StudentNfcWriteState.Error(
                                        student = student,
                                        message = error.message ?: "تمت كتابة الكارت لكن تعذر تحديث الحالة في السيرفر"
                                    )
                                )
                            }
                        }
                    )
                }
            }
            is NfcWriteResult.TagReadOnly -> {
                _uiState.update {
                    it.copy(
                        nfcWriteState = StudentNfcWriteState.Error(
                            student,
                            "هذا الكارت للقراءة فقط ولا يمكن الكتابة عليه"
                        )
                    )
                }
            }
            is NfcWriteResult.InsufficientCapacity -> {
                _uiState.update {
                    it.copy(
                        nfcWriteState = StudentNfcWriteState.Error(
                            student,
                            "مساحة الكارت صغيرة (${result.availableBytes} بايت). استخدم كارت NTAG213 أو NTAG215."
                        )
                    )
                }
            }
            is NfcWriteResult.Error -> {
                _uiState.update {
                    it.copy(nfcWriteState = StudentNfcWriteState.Error(student, result.message))
                }
            }
        }
    }

    fun clearSnackbar() {
        _uiState.update { it.copy(snackbarMessage = null) }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StudentsRosterScreen(
    onBack: () -> Unit,
    viewModel: StudentsRosterViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val activity = remember(context) { context.findRosterActivity() }
    val lifecycleOwner = LocalLifecycleOwner.current
    val snackbarHostState = remember { SnackbarHostState() }

    var nfcStatus by remember { mutableStateOf(viewModel.nfcManager.getNfcStatus(context)) }
    var showAddDialog by remember { mutableStateOf(false) }
    var studentPendingDelete by remember { mutableStateOf<RosterStudentRow?>(null) }

    LaunchedEffect(state.snackbarMessage) {
        val msg = state.snackbarMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        viewModel.clearSnackbar()
    }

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

    val waitingStudent = (state.nfcWriteState as? StudentNfcWriteState.WaitingForTag)?.student
    LaunchedEffect(waitingStudent, nfcStatus) {
        if (waitingStudent != null && nfcStatus == NfcStatus.READY && activity != null) {
            viewModel.nfcManager.enableWriteStudentCardMode(
                activity = activity,
                rawStudentToken = waitingStudent.cardToken
            ) { result ->
                viewModel.nfcManager.disableReaderMode(activity)
                viewModel.onNfcWriteCompleted(waitingStudent, result)
            }
        } else if (activity != null) {
            viewModel.nfcManager.disableReaderMode(activity)
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("إدارة الطلبة وكروتهم", fontWeight = FontWeight.Bold)
                        Text(
                            text = "إجمالي الطلبة: ${state.students.size}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "رجوع")
                    }
                }
            )
        },
        floatingActionButton = {
            FloatingActionButton(onClick = { showAddDialog = true }) {
                Icon(Icons.Default.PersonAdd, contentDescription = "إضافة طالب")
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            OutlinedTextField(
                value = state.searchQuery,
                onValueChange = viewModel::onSearchChange,
                label = { Text("بحث بالاسم أو الكود") },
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
                state.filteredStudents.isEmpty() -> {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier.padding(24.dp)
                        ) {
                            Text(
                                text = if (state.students.isEmpty()) {
                                    "لم تضف أي طالب بعد.\nاضغط الزر بالأسفل لإضافة طلبتك وربط كروت الـ NFC والـ QR الخاصة بهم."
                                } else {
                                    "لا توجد نتائج مطابقة للبحث"
                                },
                                textAlign = TextAlign.Center,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (state.students.isEmpty()) {
                                Button(onClick = { showAddDialog = true }) {
                                    Icon(Icons.Default.PersonAdd, contentDescription = null)
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text("إضافة أول طالب")
                                }
                            }
                        }
                    }
                }
                else -> {
                    LazyColumn(
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        items(state.filteredStudents, key = { it.id }) { student ->
                            RosterStudentItemCard(
                                student = student,
                                onLinkNfc = { viewModel.startLinkNfcCard(student) },
                                onShowQr = { viewModel.openStudentQr(student) },
                                onDelete = { studentPendingDelete = student }
                            )
                        }
                        item { Spacer(modifier = Modifier.height(72.dp)) }
                    }
                }
            }
        }
    }

    if (showAddDialog) {
        AddRosterStudentDialog(
            isSubmitting = state.isAddingStudent,
            onDismiss = { showAddDialog = false },
            onConfirm = { name, code ->
                viewModel.addStudent(name, code) {
                    showAddDialog = false
                }
            }
        )
    }

    state.qrDialogStudent?.let { student ->
        AlertDialog(
            onDismissRequest = viewModel::closeStudentQr,
            title = { Text("كود QR الطالب", fontWeight = FontWeight.Bold) },
            text = {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = student.fullName,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    if (!student.studentCode.isNullOrBlank()) {
                        Text(
                            text = "الكود: ${student.studentCode}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (state.qrDialogBitmap != null) {
                        Image(
                            bitmap = state.qrDialogBitmap!!.asImageBitmap(),
                            contentDescription = "QR الطالب",
                            modifier = Modifier.size(230.dp)
                        )
                    } else {
                        CircularProgressIndicator()
                    }
                    Text(
                        text = "يمكن طباعة هذا الكود على بطاقة الطالب أو إرساله له لمسحه عند تسجيل الحضور.",
                        style = MaterialTheme.typography.bodySmall,
                        textAlign = TextAlign.Center,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            confirmButton = {
                Button(onClick = viewModel::closeStudentQr) {
                    Text("إغلاق")
                }
            }
        )
    }

    if (state.nfcWriteState !is StudentNfcWriteState.Idle) {
        StudentNfcLinkDialog(
            writeState = state.nfcWriteState,
            nfcStatus = nfcStatus,
            onOpenNfcSettings = {
                runCatching { context.startActivity(Intent(Settings.ACTION_NFC_SETTINGS)) }
            },
            onRetry = { student -> viewModel.startLinkNfcCard(student) },
            onDismiss = viewModel::closeNfcDialog
        )
    }

    studentPendingDelete?.let { target ->
        AlertDialog(
            onDismissRequest = { studentPendingDelete = null },
            title = { Text("حذف الطالب؟", fontWeight = FontWeight.Bold) },
            text = { Text("سيتم حذف «${target.fullName}» وسجل حضوره من القائمة نهائياً.") },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    onClick = {
                        viewModel.deleteStudent(target)
                        studentPendingDelete = null
                    }
                ) {
                    Text("حذف")
                }
            },
            dismissButton = {
                TextButton(onClick = { studentPendingDelete = null }) {
                    Text("إلغاء")
                }
            }
        )
    }
}

@Composable
private fun RosterStudentItemCard(
    student: RosterStudentRow,
    onLinkNfc: () -> Unit,
    onShowQr: () -> Unit,
    onDelete: () -> Unit
) {
    val nfcOkGreen = Color(0xFF2E7D32)
    Card(
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = student.fullName,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    if (!student.studentCode.isNullOrBlank()) {
                        Text(
                            text = "كود الطالب: ${student.studentCode}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Surface(
                        color = if (student.nfcLinked) {
                            nfcOkGreen.copy(alpha = 0.14f)
                        } else {
                            MaterialTheme.colorScheme.surfaceVariant
                        },
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text(
                            text = if (student.nfcLinked) "NFC مربوط" else "QR فقط",
                            color = if (student.nfcLinked) nfcOkGreen else MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                    IconButton(onClick = onDelete) {
                        Icon(
                            imageVector = Icons.Default.Delete,
                            contentDescription = "حذف",
                            tint = MaterialTheme.colorScheme.error
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilledTonalButton(
                    onClick = onLinkNfc,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Default.Nfc, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(if (student.nfcLinked) "تغيير NFC" else "برمجة NFC")
                }
                OutlinedButton(
                    onClick = onShowQr,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Default.QrCode2, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("عرض QR")
                }
            }
        }
    }
}

@Composable
private fun AddRosterStudentDialog(
    isSubmitting: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (fullName: String, studentCode: String) -> Unit
) {
    var fullName by remember { mutableStateOf("") }
    var studentCode by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = { if (!isSubmitting) onDismiss() },
        title = { Text("إضافة طالب جديد", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = fullName,
                    onValueChange = {
                        fullName = it
                        error = null
                    },
                    label = { Text("اسم الطالب بالكامل") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = studentCode,
                    onValueChange = { studentCode = it },
                    label = { Text("كود أو رقم تمييزي (اختياري)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (error != null) {
                    Text(
                        text = error.orEmpty(),
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        },
        confirmButton = {
            Button(
                enabled = !isSubmitting,
                onClick = {
                    if (fullName.trim().length < 2) {
                        error = "أدخل اسم الطالب بشكل صحيح"
                        return@Button
                    }
                    onConfirm(fullName, studentCode)
                }
            ) {
                if (isSubmitting) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary
                    )
                } else {
                    Text("حفظ الطالب")
                }
            }
        },
        dismissButton = {
            TextButton(enabled = !isSubmitting, onClick = onDismiss) {
                Text("إلغاء")
            }
        }
    )
}

@Composable
private fun StudentNfcLinkDialog(
    writeState: StudentNfcWriteState,
    nfcStatus: NfcStatus,
    onOpenNfcSettings: () -> Unit,
    onRetry: (RosterStudentRow) -> Unit,
    onDismiss: () -> Unit
) {
    val student = when (writeState) {
        is StudentNfcWriteState.WaitingForTag -> writeState.student
        is StudentNfcWriteState.Saving -> writeState.student
        is StudentNfcWriteState.Success -> writeState.student
        is StudentNfcWriteState.Error -> writeState.student
        StudentNfcWriteState.Idle -> return
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("ربط كارت NFC للطالب", fontWeight = FontWeight.Bold) },
        text = {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = student.fullName,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )

                when {
                    nfcStatus == NfcStatus.NOT_SUPPORTED -> {
                        Text(
                            text = "هذا الهاتف لا يدعم NFC. يمكنك استخدام كود QR الطالب بدلاً منه.",
                            textAlign = TextAlign.Center,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                    nfcStatus == NfcStatus.DISABLED -> {
                        Text(
                            text = "شريحة NFC مغلقة حالياً. فعّلها أولاً لبرمجة كارت الطالب.",
                            textAlign = TextAlign.Center
                        )
                        Button(onClick = onOpenNfcSettings) {
                            Text("فتح إعدادات NFC")
                        }
                    }
                    writeState is StudentNfcWriteState.WaitingForTag -> {
                        CircularProgressIndicator(modifier = Modifier.size(48.dp))
                        Text(
                            text = "قرّب كارت الطالب (NTAG213 / NTAG215) من ظهر هاتفك وثبّته ثانية واحدة...",
                            textAlign = TextAlign.Center
                        )
                    }
                    writeState is StudentNfcWriteState.Saving -> {
                        CircularProgressIndicator(modifier = Modifier.size(48.dp))
                        Text("تمت الكتابة! جاري الحفظ في السيرفر...", textAlign = TextAlign.Center)
                    }
                    writeState is StudentNfcWriteState.Success -> {
                        Icon(
                            imageVector = Icons.Default.CheckCircle,
                            contentDescription = null,
                            tint = Color(0xFF2E7D32),
                            modifier = Modifier.size(64.dp)
                        )
                        Text(
                            text = "تم ربط كارت الـ NFC باسم ${student.fullName} بنجاح!",
                            fontWeight = FontWeight.Bold,
                            textAlign = TextAlign.Center
                        )
                    }
                    writeState is StudentNfcWriteState.Error -> {
                        Icon(
                            imageVector = Icons.Default.ErrorOutline,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(56.dp)
                        )
                        Text(
                            text = writeState.message,
                            color = MaterialTheme.colorScheme.error,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }
        },
        confirmButton = {
            if (writeState is StudentNfcWriteState.Error) {
                Button(onClick = { onRetry(student) }) {
                    Text("إعادة المحاولة")
                }
            } else {
                Button(onClick = onDismiss) {
                    Text(if (writeState is StudentNfcWriteState.Success) "تم" else "إغلاق")
                }
            }
        }
    )
}

private tailrec fun Context.findRosterActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findRosterActivity()
    else -> null
}