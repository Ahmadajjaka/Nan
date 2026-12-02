package com.example.ui.screens.reports

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.domain.model.ComprehensiveAccountingSnapshot
import com.example.domain.model.CurrencyCode
import com.example.domain.model.LocalMamoAiAnalyzer
import com.example.domain.model.MamoAiAnswer
import com.example.domain.model.NumeralStyle
import com.example.ui.theme.AlMamoColors

@Composable
fun LocalMamoAiTab(
    snapshot: ComprehensiveAccountingSnapshot,
    primaryCurrency: CurrencyCode,
    numeralStyle: NumeralStyle
) {
    val ext = AlMamoColors.current
    var queryInput by remember { mutableStateOf("") }
    var answers by remember(snapshot) {
        mutableStateOf(
            listOf(
                LocalMamoAiAnalyzer.answerQuestion("كم ربحت فعلياً؟", snapshot, primaryCurrency, numeralStyle),
                LocalMamoAiAnalyzer.answerQuestion("ما صافي أموالي الحالية؟", snapshot, primaryCurrency, numeralStyle)
            )
        )
    }

    fun ask(question: String) {
        val clean = question.trim()
        if (clean.isBlank()) return
        val res = LocalMamoAiAnalyzer.answerQuestion(clean, snapshot, primaryCurrency, numeralStyle)
        answers = listOf(res) + answers.filterNot { it.question == res.question }.take(8)
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = ext.financialCardStart,
                border = BorderStroke(1.dp, ext.financialGoldBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Default.AutoAwesome, contentDescription = null, tint = ext.financialGoldText)
                        Text(
                            "مساعد MAMO AI المالي الذكي",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = ext.financialGoldText
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Icon(Icons.Default.VerifiedUser, contentDescription = null, tint = ext.profit, modifier = Modifier.size(16.dp))
                        Text(
                            "يعمل 100% محلياً من بيانات SQLite الفعلية في ${snapshot.periodLabelAr} بدون إنترنت نهائياً.",
                            style = MaterialTheme.typography.bodySmall,
                            color = ext.onHeroCard.copy(alpha = 0.86f)
                        )
                    }
                }
            }
        }

        // Suggested Prompts Strip
        item {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("أسئلة جاهزة حول أرقام متجرك:", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(LocalMamoAiAnalyzer.suggestedQuestions) { q ->
                        AssistChip(
                            onClick = { ask(q) },
                            label = { Text(q) },
                            modifier = Modifier.testTag("mamo_ai_chip_${LocalMamoAiAnalyzer.suggestedQuestions.indexOf(q)}")
                        )
                    }
                }
            }
        }

        // Custom Arabic Question Input
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = queryInput,
                    onValueChange = { queryInput = it },
                    placeholder = { Text("اسأل عن الأرباح، المصاريف، السحوبات، الديون، المخزون...") },
                    singleLine = true,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("mamo_ai_question_input")
                )
                FilledIconButton(
                    onClick = {
                        ask(queryInput)
                        queryInput = ""
                    },
                    enabled = queryInput.isNotBlank(),
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("mamo_ai_send_button")
                ) {
                    Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "تحليل السؤال")
                }
            }
        }

        // Grounded Answers
        items(answers, key = { it.question + it.headline }) { ans ->
            MamoAiAnswerCard(ans)
        }
    }
}

@Composable
private fun MamoAiAnswerCard(ans: MamoAiAnswer) {
    val ext = AlMamoColors.current
    ElevatedCard(shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(
                    ans.question,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f)
                )
                Surface(color = ext.financialCardStart, shape = RoundedCornerShape(8.dp)) {
                    Text(
                        ans.badgeLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = ext.financialGoldText,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
            }
            Text(ans.headline, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    ans.highlightValueText,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                )
            }
            ans.bodyLines.forEach { line ->
                Text(line, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}
