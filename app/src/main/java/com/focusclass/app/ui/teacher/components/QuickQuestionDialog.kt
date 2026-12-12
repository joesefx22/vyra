package com.focusclass.app.ui.teacher.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

@Composable
fun QuickQuestionDialog(
    isSubmitting: Boolean,
    onDismiss: () -> Unit,
    onLaunch: (prompt: String, options: List<String>, correctIndex: Int) -> Unit
) {
    var isFastMode by remember { mutableStateOf(true) }
    var prompt by remember { mutableStateOf("") }
    var fastCorrectIndex by remember { mutableIntStateOf(0) }

    val customOptions = remember { mutableStateListOf("", "", "", "") }
    var customCorrectIndex by remember { mutableIntStateOf(0) }
    var validationError by remember { mutableStateOf<String?>(null) }

    val fastLetters = listOf("A", "B", "C", "D")

    AlertDialog(
        onDismissRequest = { if (!isSubmitting) onDismiss() },
        title = {
            Text(
                text = "إضافة سؤال مباشر",
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(
                        selected = isFastMode,
                        onClick = {
                            isFastMode = true
                            validationError = null
                        },
                        label = { Text("سريع (A / B / C / D)") },
                        modifier = Modifier.weight(1f)
                    )
                    FilterChip(
                        selected = !isFastMode,
                        onClick = {
                            isFastMode = false
                            validationError = null
                        },
                        label = { Text("سؤال نصي") },
                        modifier = Modifier.weight(1f)
                    )
                }

                OutlinedTextField(
                    value = prompt,
                    onValueChange = {
                        prompt = it
                        validationError = null
                    },
                    label = {
                        Text(
                            if (isFastMode) "عنوان مختصر (اختياري - مثال: سؤال السبورة)" else "نص السؤال"
                        )
                    },
                    modifier = Modifier.fillMaxWidth(),
                    maxLines = 3
                )

                if (isFastMode) {
                    Text(
                        text = "اختر الإجابة الصحيحة:",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        fastLetters.forEachIndexed { index, letter ->
                            FilterChip(
                                selected = fastCorrectIndex == index,
                                onClick = { fastCorrectIndex = index },
                                label = { Text(letter, fontWeight = FontWeight.Bold) },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                } else {
                    Text(
                        text = "اكتب الاختيارات وحدد الدائرة أمام الإجابة الصحيحة:",
                        style = MaterialTheme.typography.labelLarge
                    )
                    customOptions.forEachIndexed { index, value ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            RadioButton(
                                selected = customCorrectIndex == index,
                                onClick = { customCorrectIndex = index }
                            )
                            OutlinedTextField(
                                value = value,
                                onValueChange = {
                                    customOptions[index] = it
                                    validationError = null
                                },
                                label = { Text("اختيار ${index + 1}") },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }

                if (validationError != null) {
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = validationError.orEmpty(),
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
                    if (isFastMode) {
                        onLaunch(
                            prompt.trim().ifBlank { "اختر الإجابة الصحيحة" },
                            fastLetters,
                            fastCorrectIndex
                        )
                    } else {
                        val nonEmptyPairs = customOptions
                            .mapIndexed { idx, txt -> idx to txt.trim() }
                            .filter { it.second.isNotEmpty() }

                        if (nonEmptyPairs.size < 2) {
                            validationError = "يرجى كتابة اختيارين على الأقل"
                            return@Button
                        }

                        val mappedCorrectIndex = nonEmptyPairs.indexOfFirst { it.first == customCorrectIndex }
                        if (mappedCorrectIndex == -1) {
                            validationError = "الإجابة الصحيحة المحددة فارغة، اختر إجابة مكتوبة"
                            return@Button
                        }

                        onLaunch(
                            prompt.trim().ifBlank { "اختر الإجابة الصحيحة" },
                            nonEmptyPairs.map { it.second },
                            mappedCorrectIndex
                        )
                    }
                }
            ) {
                if (isSubmitting) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary
                    )
                } else {
                    Text("إطلاق السؤال الآن")
                }
            }
        },
        dismissButton = {
            TextButton(
                enabled = !isSubmitting,
                onClick = onDismiss
            ) {
                Text("إلغاء")
            }
        }
    )
}
