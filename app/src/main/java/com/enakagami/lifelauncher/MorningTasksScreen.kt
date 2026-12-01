package com.enakagami.lifelauncher

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.LocalDate

/**
 * 朝、今日の目標を決めたあとに出す「今日のタスク」（2026-12-01）。
 * 終わっていないタスク（昨日からの持ち越し）を見せて、今日やることを足してもらう。
 * 「これで1日を始める」までは、ホーム画面の代わりにこの画面を出し続ける（電話は使える）。
 * 「今日のタスク」のページを隠している人・設定でオフにした人には出さない
 */
@Composable
fun MorningTasksScreen(store: Store, today: LocalDate) {
    LaunchedEffect(today) { store.pruneTasks(today) }
    var text by remember { mutableStateOf("") }
    val open = store.sortedTasks().filter { it.doneDate == null }
    fun add() {
        val t = text.trim()
        if (t.isEmpty()) return
        text = ""
        store.addTask(t)
    }

    Column(
        Modifier
            .fillMaxSize()
            .systemBarsPadding()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 28.dp),
    ) {
        Text(dateWithWeekday(today), color = SubInk, fontSize = 16.sp, fontWeight = FontWeight.Bold)
        Text(stringResource(R.string.page_tasks), color = Ink, fontSize = 32.sp, fontWeight = FontWeight.Black)
        TodayGoalBanner(Modifier.padding(top = 14.dp))
        Spacer(Modifier.height(12.dp))
        Text(stringResource(R.string.mt_sub), color = SubInk, fontSize = 15.sp, lineHeight = 22.sp)
        Spacer(Modifier.height(14.dp))
        open.forEach { t ->
            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp).card().padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("・", color = Blue, fontSize = 16.sp, fontWeight = FontWeight.Black)
                Spacer(Modifier.width(4.dp))
                Text(t.text, style = userTextStyle(), color = Ink, fontSize = 16.sp, modifier = Modifier.weight(1f))
                t.due?.let { Text(stringResource(R.string.task_due_until, dueShort(it)), color = SubInk, fontSize = 12.sp) }
            }
        }
        Spacer(Modifier.height(10.dp))
        OutlinedTextField(
            textStyle = userTextStyle(),
            value = text,
            onValueChange = { text = it.replace("\n", "").take(100) },
            placeholder = { Text(stringResource(R.string.mt_hint)) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { add() }),
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
            colors = OutlinedTextFieldDefaults.colors(focusedContainerColor = CardBg, unfocusedContainerColor = CardBg),
        )
        TextButton(onClick = { add() }, enabled = text.isNotBlank()) {
            Text(stringResource(R.string.task_add), fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.height(10.dp))
        Button(
            onClick = { add(); Guard.finishMorningTasks() },
            enabled = open.isNotEmpty() || text.isNotBlank(),
            modifier = Modifier.fillMaxWidth().height(54.dp),
            shape = RoundedCornerShape(14.dp),
            colors = ButtonDefaults.buttonColors(containerColor = Blue, contentColor = OnAccent),
        ) { Text(stringResource(R.string.mt_start), fontWeight = FontWeight.Bold, fontSize = 16.sp) }
        TextButton(onClick = { Guard.finishMorningTasks() }, modifier = Modifier.align(Alignment.CenterHorizontally)) {
            Text(stringResource(R.string.mt_skip), color = SubInk, fontSize = 13.sp)
        }
        Spacer(Modifier.height(64.dp))
    }
}
