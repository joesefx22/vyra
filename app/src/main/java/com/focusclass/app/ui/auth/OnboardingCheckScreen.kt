package com.focusclass.app.ui.auth

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DoNotDisturbOn
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Nfc
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewModelScope
import com.focusclass.app.core.focus.FocusLockManager
import com.focusclass.app.core.hardware.NfcManager
import com.focusclass.app.core.hardware.NfcStatus
import com.focusclass.app.data.local.SessionLocalStore
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class OnboardingViewModel @Inject constructor(
    val nfcManager: NfcManager,
    val focusLockManager: FocusLockManager,
    private val sessionLocalStore: SessionLocalStore
) : ViewModel() {

    fun markCompleted(onDone: () -> Unit) {
        viewModelScope.launch {
            sessionLocalStore.setOnboardingCompleted(true)
            onDone()
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OnboardingCheckScreen(
    onFinished: () -> Unit,
    viewModel: OnboardingViewModel = hiltViewModel()
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var nfcStatus by remember { mutableStateOf(viewModel.nfcManager.getNfcStatus(context)) }
    var hasDnd by remember { mutableStateOf(viewModel.focusLockManager.hasDndPermission()) }
    var hasCamera by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }

    val cameraLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasCamera = granted
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                nfcStatus = viewModel.nfcManager.getNfcStatus(context)
                hasDnd = viewModel.focusLockManager.hasDndPermission()
                hasCamera = ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.CAMERA
                ) == PackageManager.PERMISSION_GRANTED
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("تهيئة الهاتف للحصة", fontWeight = FontWeight.Bold) }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(16.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "تُضبط هذه الصلاحيات مرة واحدة فقط لضمان دخولك للحصة في ثانية واحدة دون تشتيت.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            PermissionCheckCard(
                icon = Icons.Default.Nfc,
                title = "شريحة NFC",
                description = when (nfcStatus) {
                    NfcStatus.READY -> "مفعّلة وجاهزة لاستقبال كارت المدرس."
                    NfcStatus.DISABLED -> "مدعومة لكنها مغلقة؛ فعّلها للدخول السريع باللمس."
                    NfcStatus.NOT_SUPPORTED -> "غير مدعومة في هذا الهاتف — ستدخل عبر QR Code تلقائياً."
                },
                isReady = nfcStatus != NfcStatus.DISABLED,
                actionLabel = if (nfcStatus == NfcStatus.DISABLED) "تفعيل NFC" else null,
                onAction = {
                    runCatching { context.startActivity(Intent(Settings.ACTION_NFC_SETTINGS)) }
                }
            )

            PermissionCheckCard(
                icon = Icons.Default.CameraAlt,
                title = "الكاميرا (لمسح QR Code)",
                description = if (hasCamera) {
                    "مفعّلة لمسح كود الدخول أو الخروج."
                } else {
                    "مطلوبة للدخول في حال عدم توفر NFC أو للخروج الفردي."
                },
                isReady = hasCamera,
                actionLabel = if (!hasCamera) "السماح بالكاميرا" else null,
                onAction = { cameraLauncher.launch(Manifest.permission.CAMERA) }
            )

            PermissionCheckCard(
                icon = Icons.Default.DoNotDisturbOn,
                title = "كتم الإشعارات أثناء الحصة (Do Not Disturb)",
                description = if (hasDnd) {
                    "مفعّلة؛ تُكتم الإشعارات طوال الحصة وتعود تلقائياً بعدها."
                } else {
                    "اسمح للتطبيق بالوصول لعدم الإزعاج لمنع وصول رسائل تشتتك أثناء الشرح."
                },
                isReady = hasDnd,
                actionLabel = if (!hasDnd) "فتح الإعدادات" else null,
                onAction = {
                    runCatching { context.startActivity(viewModel.focusLockManager.createDndSettingsIntent()) }
                }
            )

            PermissionCheckCard(
                icon = Icons.Default.PushPin,
                title = "تثبيت الشاشة (Screen Pinning)",
                description = "تأكد من تفعيل خيار «تثبيت التطبيقات / App Pinning» من إعدادات الأمان (مهم لهواتف Samsung و Xiaomi و Oppo).",
                isReady = false,
                isInformational = true,
                actionLabel = "فتح إعدادات الأمان",
                onAction = {
                    runCatching { context.startActivity(viewModel.focusLockManager.createSecuritySettingsIntent()) }
                }
            )

            Spacer(modifier = Modifier.height(8.dp))

            Button(
                onClick = { viewModel.markCompleted(onFinished) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
            ) {
                Text(
                    text = "تم، الانتقال لشاشة الطالب",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

@Composable
private fun PermissionCheckCard(
    icon: ImageVector,
    title: String,
    description: String,
    isReady: Boolean,
    isInformational: Boolean = false,
    actionLabel: String?,
    onAction: () -> Unit
) {
    val okGreen = Color(0xFF2E7D32)
    Card(
        colors = CardDefaults.cardColors(
            containerColor = if (isReady) okGreen.copy(alpha = 0.08f) else MaterialTheme.colorScheme.surfaceVariant
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = if (isReady) okGreen else MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(26.dp)
                )
                Spacer(modifier = Modifier.width(10.dp))
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f)
                )
                if (isReady) {
                    Icon(
                        imageVector = Icons.Default.CheckCircle,
                        contentDescription = "جاهز",
                        tint = okGreen,
                        modifier = Modifier.size(22.dp)
                    )
                } else if (isInformational) {
                    Icon(
                        imageVector = Icons.Default.Info,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            if (actionLabel != null) {
                OutlinedButton(onClick = onAction) {
                    Text(actionLabel)
                }
            }
        }
    }
}
