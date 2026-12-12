package com.focusclass.app.ui.teacher.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Nfc
import androidx.compose.material.icons.filled.PanTool
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.focusclass.app.data.model.ParticipantRow
import java.time.OffsetDateTime

private val FocusedGreen = Color(0xFF2E7D32)
private val ViolationRed = Color(0xFFC62828)
private val OfflineGray = Color(0xFF616161)
private val ExitedBlueGray = Color(0xFF546E7A)
private val HandAmber = Color(0xFFEF6C00)

private const val OFFLINE_THRESHOLD_MS = 35_000L

enum class StudentVisualStatus {
    FOCUSED,
    VIOLATION,
    OFFLINE,
    EXITED
}

fun ParticipantRow.resolveVisualStatus(nowEpochMs: Long): StudentVisualStatus {
    if (focusStatus == "EXITED") return StudentVisualStatus.EXITED
    if (focusStatus == "VIOLATION") return StudentVisualStatus.VIOLATION

    val lastSeenMs = runCatching {
        OffsetDateTime.parse(lastSeenAt).toInstant().toEpochMilli()
    }.getOrDefault(nowEpochMs)

    return if (nowEpochMs - lastSeenMs > OFFLINE_THRESHOLD_MS) {
        StudentVisualStatus.OFFLINE
    } else {
        StudentVisualStatus.FOCUSED
    }
}

@Composable
fun StudentMonitorList(
    participants: List<ParticipantRow>,
    nowEpochMs: Long,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = "متابعة الطلبة (${participants.size})",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold
        )

        if (participants.isEmpty()) {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "بانتظار دخول الطلبة عبر تمرير كارت الـ NFC أو مسح كود الـ QR...",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(16.dp)
                )
            }
            return
        }

        participants.forEach { student ->
            StudentMonitorItem(
                student = student,
                status = student.resolveVisualStatus(nowEpochMs)
            )
        }
    }
}

@Composable
private fun StudentMonitorItem(
    student: ParticipantRow,
    status: StudentVisualStatus
) {
    val (badgeColor, badgeText, cardTint) = when (status) {
        StudentVisualStatus.FOCUSED -> Triple(
            FocusedGreen,
            "مركّز",
            MaterialTheme.colorScheme.surface
        )
        StudentVisualStatus.VIOLATION -> Triple(
            ViolationRed,
            "خرج من الشاشة!",
            ViolationRed.copy(alpha = 0.08f)
        )
        StudentVisualStatus.OFFLINE -> Triple(
            OfflineGray,
            "غير متصل",
            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
        )
        StudentVisualStatus.EXITED -> Triple(
            ExitedBlueGray,
            "أنهى الحصة",
            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
        )
    }

    Card(
        colors = CardDefaults.cardColors(containerColor = cardTint),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f)
            ) {
                Box(
                    modifier = Modifier
                        .size(12.dp)
                        .clip(CircleShape)
                        .background(badgeColor)
                )
                Spacer(modifier = Modifier.width(10.dp))
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = student.studentName,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        if (student.handRaisedAt != null && status != StudentVisualStatus.EXITED) {
                            Spacer(modifier = Modifier.width(6.dp))
                            Icon(
                                imageVector = Icons.Default.PanTool,
                                contentDescription = "رافع اليد",
                                tint = HandAmber,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = if (student.entryMethod == "NFC") Icons.Default.Nfc else Icons.Default.QrCode2,
                            contentDescription = student.entryMethod,
                            modifier = Modifier.size(14.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = if (student.totalAwaySeconds > 0) {
                                "مدة الخروج: ${student.totalAwaySeconds} ثانية"
                            } else {
                                "دخول عبر ${student.entryMethod}"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = if (student.totalAwaySeconds > 0) {
                                ViolationRed
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        )
                    }
                }
            }

            Surface(
                color = badgeColor.copy(alpha = 0.14f),
                shape = RoundedCornerShape(12.dp)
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
