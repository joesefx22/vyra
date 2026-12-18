package com.focusclass.app.ui.student

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.activity.compose.BackHandler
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
import androidx.compose.material.icons.filled.Calculate
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.EditNote
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Nfc
import androidx.compose.material.icons.filled.PanTool
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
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
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.focusclass.app.core.hardware.NfcStatus
import com.focusclass.app.ui.student.tools.CalculatorSheet
import com.focusclass.app.ui.student.tools.LiveQuizCard
import com.focusclass.app.ui.student.tools.PdfViewerSheet
import com.focusclass.app.ui.student.tools.QuickNotesSheet

private enum class ActiveToolSheet {
    NONE, CALCULATOR, NOTES, PDF, QR_UNLOCK
}

@Composable
fun StudyModeScreen(
    onUnlockedAndExit: (reasonMessage: String) -> Unit,
    viewModel: StudyModeViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val activity = remember(context) { context.findStudyActivity() }
    val lifecycleOwner = LocalLifecycleOwner.current
    val snackbarHostState = remember { SnackbarHostState() }

    var activeTool by remember { mutableStateOf(ActiveToolSheet.NONE) }
    var lockActivatedOnce by remember { mutableStateOf(false) }

    BackHandler(enabled = true) {
        if (activeTool != ActiveToolSheet.NONE) {
            activeTool = ActiveToolSheet.NONE
        }
    }

    LaunchedEffect(state.session, activity) {
        if (state.session == null) return@LaunchedEffect
        if (activity != null && !lockActivatedOnce) {
            lockActivatedOnce = true
            viewModel.antiCheatMonitor.suppressFor(4_500L)
            viewModel.focusLockManager.activateFocusMode(activity)
        }
    }

    // إعادة تفعيل قارئ NFC تلقائياً مع كل ON_RESUME حتى بعد نافذة تثبيت الشاشة
    DisposableEffect(lifecycleOwner, activity, state.session?.sessionId) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    if (activity != null &&
                        state.session != null &&
                        viewModel.nfcManager.getNfcStatus(context) == NfcStatus.READY
                    ) {
                        viewModel.nfcManager.enableReadMode(
                            activity = activity,
                            onPayloadDetected = { payload ->
                                viewModel.handleUnlockPayload(payload)
                            },
                            onError = { msg ->
                                viewModel.showSnackbar(msg)
                            }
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

    LaunchedEffect(state.unlockedReason) {
        val reason = state.unlockedReason ?: return@LaunchedEffect
        if (activity != null) {
            viewModel.nfcManager.disableReaderMode(activity)
            viewModel.focusLockManager.deactivateFocusMode(
                activity = activity,
                previousDndFilter = state.session?.previousDndFilter ?: -1
            )
        }
        onUnlockedAndExit(reason)
    }

    LaunchedEffect(state.snackbarMessage) {
        val msg = state.snackbarMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        viewModel.clearSnackbar()
    }

    Scaffold(
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        bottomBar = {
            NavigationBar {
                NavigationBarItem(
                    selected = activeTool == ActiveToolSheet.CALCULATOR,
                    onClick = { activeTool = ActiveToolSheet.CALCULATOR },
                    icon = { Icon(Icons.Default.Calculate, contentDescription = "حاسبة") },
                    label = { Text("حاسبة") }
                )
                NavigationBarItem(
                    selected = activeTool == ActiveToolSheet.NOTES,
                    onClick = { activeTool = ActiveToolSheet.NOTES },
                    icon = { Icon(Icons.Default.EditNote, contentDescription = "ملاحظات") },
                    label = { Text("ملاحظات") }
                )
                NavigationBarItem(
                    selected = activeTool == ActiveToolSheet.PDF,
                    onClick = { activeTool = ActiveToolSheet.PDF },
                    icon = { Icon(Icons.Default.Description, contentDescription = "ملخص PDF") },
                    label = { Text("ملخص PDF") }
                )
                NavigationBarItem(
                    selected = activeTool == ActiveToolSheet.QR_UNLOCK,
                    onClick = {
                        viewModel.antiCheatMonitor.suppressFor(2_000L)
                        activeTool = ActiveToolSheet.QR_UNLOCK
                    },
                    icon = { Icon(Icons.Default.LockOpen, contentDescription = "خروج QR") },
                    label = { Text("خروج QR") }
                )
            }
        }
    ) { innerPadding ->
        if (state.isLoading || state.session == null) {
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

        val session = state.session!!

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 16.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Spacer(modifier = Modifier.height(6.dp))

            if (state.antiCheat.isPinningBroken) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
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
                                imageVector = Icons.Default.Warning,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "تثبيت الشاشة غير مفعّل — أعد تفعيله لتجنب تسجيل مخالفة",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        FilledTonalButton(
                            onClick = {
                                if (activity != null) {
                                    viewModel.antiCheatMonitor.suppressFor(4_000L)
                                    viewModel.focusLockManager.startScreenPinning(activity)
                                }
                            }
                        ) {
                            Text("تثبيت")
                        }
                    }
                }
            }

            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Default.Lock,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "وضع المذاكرة مُفعّل",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        Text(
                            text = "أ. ${session.teacherName}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }

                    Text(
                        text = session.title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )

                    Text(
                        text = state.timer.formattedTime,
                        style = MaterialTheme.typography.displaySmall,
                        fontWeight = FontWeight.ExtraBold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )

                    LinearProgressIndicator(
                        progress = { state.timer.progress },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(8.dp),
                        strokeCap = StrokeCap.Round
                    )

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.Nfc,
                            contentDescription = null,
                            modifier = Modifier.size(15.dp),
                            tint = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.75f)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = if (session.teacherCardHash != null) {
                                "يُغلق تلقائياً بانتهاء الوقت أو بتمرير كارت المدرس (NFC) أو QR الخروج"
                            } else {
                                "يُغلق تلقائياً بانتهاء الوقت أو بمسح QR الخروج (لم يربط المدرس كارت NFC)"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
                        )
                    }
                }
            }

            val handAmber = Color(0xFFE65100)
            Button(
                onClick = viewModel::toggleRaiseHand,
                enabled = !state.isTogglingHand,
                colors = if (state.isHandRaised) {
                    ButtonDefaults.buttonColors(containerColor = handAmber, contentColor = Color.White)
                } else {
                    ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp)
            ) {
                Icon(Icons.Default.PanTool, contentDescription = null)
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = if (state.isHandRaised) {
                        "يدك مرفوعة الآن (اضغط للإلغاء)"
                    } else {
                        "رفع اليد — لم أفهم هذه النقطة"
                    },
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold
                )
            }

            LiveQuizCard(
                question = state.activeQuestion,
                submittedAnswer = state.activeQuestion?.let { state.myAnswers[it.id] },
                isSubmitting = state.isSubmittingAnswer,
                onSelectOption = { index ->
                    state.activeQuestion?.let { q -> viewModel.submitAnswer(q, index) }
                }
            )

            Spacer(modifier = Modifier.height(16.dp))
        }
    }

    when (activeTool) {
        ActiveToolSheet.CALCULATOR -> CalculatorSheet(onDismiss = { activeTool = ActiveToolSheet.NONE })
        ActiveToolSheet.NOTES -> QuickNotesSheet(
            notesText = state.notesText,
            onNotesChange = viewModel::updateNotes,
            onDismiss = { activeTool = ActiveToolSheet.NONE }
        )
        ActiveToolSheet.PDF -> PdfViewerSheet(
            pdfUrl = state.session?.pdfUrl,
            sessionId = state.session?.sessionId.orEmpty(),
            onDismiss = { activeTool = ActiveToolSheet.NONE }
        )
        ActiveToolSheet.QR_UNLOCK -> {
            Dialog(
                onDismissRequest = { activeTool = ActiveToolSheet.NONE },
                properties = DialogProperties(usePlatformDefaultWidth = false)
            ) {
                QrScanScreen(
                    title = "مسح QR الخروج الفردي",
                    hintText = "وجّه الكاميرا نحو كود الخروج الفردي على شاشة المدرس",
                    onPayloadScanned = { payload ->
                        activeTool = ActiveToolSheet.NONE
                        viewModel.handleUnlockPayload(payload)
                    },
                    onBack = { activeTool = ActiveToolSheet.NONE }
                )
            }
        }
        ActiveToolSheet.NONE -> Unit
    }
}

private tailrec fun Context.findStudyActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findStudyActivity()
    else -> null
}