package com.focusclass.app.ui.student.tools

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Quiz
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.focusclass.app.data.model.AnswerRow
import com.focusclass.app.data.model.QuestionRow

private val AnswerCorrectGreen = Color(0xFF2E7D32)
private val AnswerWrongRed = Color(0xFFC62828)

@Composable
fun LiveQuizCard(
    question: QuestionRow?,
    submittedAnswer: AnswerRow?,
    isSubmitting: Boolean,
    onSelectOption: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    if (question == null) {
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
            modifier = modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Quiz,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(34.dp)
                )
                Text(
                    text = "لا يوجد سؤال مباشر حالياً",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "بمجرد أن يطلق المدرس سؤالاً سيظهر لك هنا فوراً للإجابة عليه.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        return
    }

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "سؤال مباشر من المدرس",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.Bold
                )
                if (isSubmitting) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                }
            }

            Text(
                text = question.prompt,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )

            Spacer(modifier = Modifier.height(2.dp))

            question.options.forEachIndexed { index, optionText ->
                val isSelected = submittedAnswer?.selectedIndex == index
                val isCorrectOption = index == question.correctIndex
                val answered = submittedAnswer != null

                val borderColor = when {
                    answered && isCorrectOption -> AnswerCorrectGreen
                    answered && isSelected && !submittedAnswer!!.isCorrect -> AnswerWrongRed
                    else -> MaterialTheme.colorScheme.outlineVariant
                }

                val containerColor = when {
                    answered && isCorrectOption -> AnswerCorrectGreen.copy(alpha = 0.12f)
                    answered && isSelected && !submittedAnswer!!.isCorrect -> AnswerWrongRed.copy(alpha = 0.12f)
                    else -> MaterialTheme.colorScheme.surface
                }

                OutlinedCard(
                    onClick = {
                        if (!answered && !isSubmitting) {
                            onSelectOption(index)
                        }
                    },
                    enabled = !answered && !isSubmitting,
                    border = BorderStroke(if (isSelected || (answered && isCorrectOption)) 2.dp else 1.dp, borderColor),
                    colors = CardDefaults.outlinedCardColors(
                        containerColor = containerColor,
                        disabledContainerColor = containerColor
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = optionText,
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = if (isSelected || (answered && isCorrectOption)) FontWeight.Bold else FontWeight.Normal,
                            modifier = Modifier.weight(1f)
                        )
                        if (answered && isCorrectOption) {
                            Spacer(modifier = Modifier.width(8.dp))
                            Icon(
                                imageVector = Icons.Default.CheckCircle,
                                contentDescription = "صحيح",
                                tint = AnswerCorrectGreen
                            )
                        } else if (answered && isSelected && !submittedAnswer!!.isCorrect) {
                            Spacer(modifier = Modifier.width(8.dp))
                            Icon(
                                imageVector = Icons.Default.Cancel,
                                contentDescription = "خطأ",
                                tint = AnswerWrongRed
                            )
                        }
                    }
                }
            }

            if (submittedAnswer != null) {
                Text(
                    text = if (submittedAnswer.isCorrect) {
                        "إجابتك صحيحة!"
                    } else {
                        "الإجابة الصحيحة محددة باللون الأخضر."
                    },
                    color = if (submittedAnswer.isCorrect) AnswerCorrectGreen else AnswerWrongRed,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}
