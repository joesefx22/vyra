package com.focusclass.app.ui.teacher

import android.graphics.Bitmap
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddCircleOutline
import androidx.compose.material.icons.filled.HowToReg
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.StopCircle
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.focusclass.app.ui.teacher.components.HandRaiseQueueCard
import com.focusclass.app.ui.teacher.components.LiveResultsBar
import com.focusclass.app.ui.teacher.components.QuickQuestionDialog
import com.focusclass.app.ui.teacher.components.StudentMonitorList
import com.focusclass.app.ui.teacher.components.StudentVisualStatus
import com.focusclass.app.ui.teacher.components.resolveVisualStatus

private enum class QrDialogType { NONE, JOIN, UNLOCK }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TeacherSessionScreen(
    onOpenAttendance: (sessionId: String) -> Unit,
    onSessionEnded: () -> Unit,
    viewModel: TeacherSessionViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    var showQuestionDialog by remember { mutableStateOf(false) }
    var qrDialogType by remember { mutableStateOf(QrDialogType.NONE) }
    var showEndConfirmDialog by remember { mutableStateOf(false) }

    val focusedCount = state.participants.count {
        it.resolveVisualStatus(state.nowEpochMs) == StudentVisualStatus.FOCUSED
    }
    val violationCount = state.participants.count {
        it.resolveVisualStatus(state.nowEpochMs) == StudentVisualStatus.VIOLATION
    }
    val offlineCount = state.participants.count {
        it.resolveVisualStatus(state.nowEpochMs) == StudentVisualStatus.OFFLINE
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = state.session?.title ?: "إدارة الحصة",
                            fontWeight = FontWeight.Bold,
                            maxLines = 1
                        )
                        Text(
                            text = if (state.isTimeUp) "انتهى وقت الحصة" else "المتبقي: ${state.remainingFormatted}",
                            style = MaterialTheme.typography.bodySmall,
                            color = if (state.isTimeUp) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                },
                actions = {
                    TextButton(
                        onClick = { showEndConfirmDialog = true },
                        enabled = !state.isEndingSession
                    ) {
                        Icon(
                            imageVector = Icons.Default.StopCircle,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("إنهاء الحصة", color = MaterialTheme.colorScheme.error)
                    }
                }
            )
        }
    ) { innerPadding ->
        if (state.isLoading) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator()
            }
            return@Scaffold
        }

        if (state.session == null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .padding(24.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(state.errorMessage ?: "لا توجد حصة نشطة حالياً")
                    Button(onClick = onSessionEnded) {
                        Text("العودة للرئيسية")
                    }
                }
            }
            return@Scaffold
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 16.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Spacer(modifier = Modifier.height(2.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                StatChipCard(
                    title = "مركّزون",
                    count = focusedCount,
                    color = Color(0xFF2E7D32),
                    modifier = Modifier.weight(1f)
                )
                StatChipCard(
                    title = "مخالفات",
                    count = violationCount,
                    color = Color(0xFFC62828),
                    modifier = Modifier.weight(1f)
                )
                StatChipCard(
                    title = "غير متصل",
                    count = offlineCount,
                    color = Color(0xFF616161),
                    modifier = Modifier.weight(1f)
                )
            }

            Button(
                onClick = { showQuestionDialog = true },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
            ) {
                Icon(Icons.Default.AddCircleOutline, contentDescription = null)
                Spacer(modifier = Modifier.width(8.dp))
                Text("إضافة سؤال مباشر للفصل", fontWeight = FontWeight.Bold)
            }

            Button(
                onClick = { state.session?.id?.let(onOpenAttendance) },
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.tertiary,
                    contentColor = MaterialTheme.colorScheme.onTertiary
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
            ) {
                Icon(Icons.Default.HowToReg, contentDescription = null)
                Spacer(modifier = Modifier.width(8.dp))
                Text("أخذ الحضور والغياب (NFC / QR / يدوي)", fontWeight = FontWeight.Bold)
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                FilledTonalButton(
                    onClick = { qrDialogType = QrDialogType.JOIN },
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Default.QrCode2, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("QR الدخول")
                }
                OutlinedButton(
                    onClick = { qrDialogType = QrDialogType.UNLOCK },
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Default.LockOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("QR خروج فردي")
                }
            }

            if (state.errorMessage != null) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = state.errorMessage.orEmpty(),
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }

            HandRaiseQueueCard(
                raisedStudents = state.handRaisedParticipants,
                onDismissHand = viewModel::dismissRaisedHand
            )

            state.liveQuestionStats?.let { stats ->
                LiveResultsBar(
                    stats = stats,
                    onCloseQuestion = viewModel::closeActiveQuestion
                )
            }

            StudentMonitorList(
                participants = state.participants,
                nowEpochMs = state.nowEpochMs
            )

            Spacer(modifier = Modifier.height(20.dp))
        }
    }

    if (showQuestionDialog) {
        QuickQuestionDialog(
            isSubmitting = state.isSubmittingQuestion,
            onDismiss = { showQuestionDialog = false },
            onLaunch = { prompt, options, correctIndex ->
                viewModel.launchQuestion(prompt, options, correctIndex) {
                    showQuestionDialog = false
                }
            }
        )
    }

    if (qrDialogType != QrDialogType.NONE) {
        val isJoin = qrDialogType == QrDialogType.JOIN
        QrDisplayDialog(
            title = if (isJoin) "كود دخول الحصة (QR)" else "كود الخروج الفردي للطوارئ",
            subtitle = if (isJoin) {
                "كود الحصة: ${state.session?.joinCode.orEmpty()} — أو مرّر كارت الـ NFC مباشرة على هواتف الطلبة."
            } else {
                "اعرض هذا الكود للطالب المحدد فقط لفك قفل هاتفه دون إنهاء الحصة لباقي الفصل (أو مرّر كارت الـ NFC)."
            },
            bitmap = if (isJoin) state.joinQrBitmap else state.unlockQrBitmap,
            onDismiss = { qrDialogType = QrDialogType.NONE }
        )
    }

    if (showEndConfirmDialog) {
        AlertDialog(
            onDismissRequest = { showEndConfirmDialog = false },
            title = { Text("إنهاء الحصة للجميع؟", fontWeight = FontWeight.Bold) },
            text = { Text("سيتم فك قفل وضع المذاكرة تلقائياً على جميع هواتف الطلبة المتصلين الآن.") },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    onClick = {
                        showEndConfirmDialog = false
                        viewModel.endSessionForAll(onSessionEnded)
                    }
                ) {
                    Text("نعم، إنهاء الحصة")
                }
            },
            dismissButton = {
                TextButton(onClick = { showEndConfirmDialog = false }) {
                    Text("إلغاء")
                }
            }
        )
    }
}

@Composable
private fun StatChipCard(
    title: String,
    count: Int,
    color: Color,
    modifier: Modifier = Modifier
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = color.copy(alpha = 0.10f)),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = count.toString(),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = color
            )
            Text(
                text = title,
                style = MaterialTheme.typography.labelMedium,
                color = color
            )
        }
    }
}

@Composable
private fun QrDisplayDialog(
    title: String,
    subtitle: String,
    bitmap: Bitmap?,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, fontWeight = FontWeight.Bold) },
        text = {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                if (bitmap != null) {
                    Image(
                        bitmap = bitmap.asImageBitmap(),
                        contentDescription = title,
                        modifier = Modifier.size(240.dp)
                    )
                } else {
                    CircularProgressIndicator()
                }
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    textAlign = TextAlign.Center
                )
            }
        },
        confirmButton = {
            Button(onClick = onDismiss) {
                Text("إغلاق")
            }
        }
    )
}