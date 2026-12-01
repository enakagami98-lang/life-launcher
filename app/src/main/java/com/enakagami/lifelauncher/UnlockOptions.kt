package com.enakagami.lifelauncher

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat

/**
 * スマホを開くとき（ロック解除時の確認）の設定。「身体の調子」の画面と設定（⚙）の両方から同じものを出す。
 * 開く前にすること（理由を書く／単語帳 めくる／単語帳 入力）、単語帳の編集、何分使うか、未来の自分へのメッセージ
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun UnlockOptions(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var editingVocab by remember { mutableStateOf(false) }
    var editingFuture by remember { mutableStateOf(false) }
    val askNotify = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }

    Column(modifier) {
        Text(stringResource(R.string.ul_mode), fontSize = 14.sp, fontWeight = FontWeight.Bold, color = Ink)
        Spacer(Modifier.height(6.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("write" to R.string.ul_mode_write, "flip" to R.string.ul_mode_flip, "type" to R.string.ul_mode_type).forEach { (mode, label) ->
                val sel = Guard.askMode == mode
                Text(
                    stringResource(label),
                    color = if (sel) OnAccent else Ink, fontSize = 14.sp,
                    fontWeight = if (sel) FontWeight.Bold else FontWeight.Normal,
                    modifier = Modifier.clip(RoundedCornerShape(18.dp))
                        .background(if (sel) Blue else Color.Transparent)
                        .border(1.dp, if (sel) Blue else SubInk, RoundedCornerShape(18.dp))
                        .clickable { Guard.updateAskMode(mode) }
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                )
            }
        }
        if (Guard.askMode != "write") {
            Spacer(Modifier.height(4.dp))
            MoreInfo(stringResource(R.string.vocab_desc))
            TextButton(onClick = { editingVocab = true }) {
                Text(stringResource(R.string.vocab_edit, Guard.cards.size), fontWeight = FontWeight.Bold)
            }
            if (Guard.cards.isEmpty()) {
                Text(stringResource(R.string.vocab_empty_note), fontSize = 12.sp, color = Danger, lineHeight = 18.sp)
            }
        }
        Spacer(Modifier.height(6.dp))
        OptionSwitch(stringResource(R.string.ut_switch), Guard.useTimerOn) { on ->
            Guard.updateUseTimerOn(on)
            // お知らせを出すには許可が要る（Android 13 以降）
            if (on && Build.VERSION.SDK_INT >= 33 &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            ) askNotify.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        MoreInfo(stringResource(R.string.ut_desc))
        Spacer(Modifier.height(6.dp))
        OptionSwitch(stringResource(R.string.fm_switch), Guard.futureOn) { Guard.updateFutureOn(it) }
        MoreInfo(stringResource(R.string.fm_desc))
        TextButton(onClick = { editingFuture = true }) {
            Text(stringResource(R.string.fm_edit, Guard.futureMsgs.size), fontWeight = FontWeight.Bold)
        }
    }
    if (editingVocab) VocabDialog { editingVocab = false }
    if (editingFuture) FutureDialog { editingFuture = false }
}

@Composable
private fun OptionSwitch(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().clickable { onChange(!checked) }.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = Ink, fontSize = 14.sp, lineHeight = 20.sp, modifier = Modifier.weight(1f))
        Spacer(Modifier.width(8.dp))
        Switch(
            checked = checked,
            onCheckedChange = onChange,
            modifier = Modifier.semantics { contentDescription = label },
            colors = SwitchDefaults.colors(checkedTrackColor = Blue, checkedThumbColor = OnAccent),
        )
    }
}

/** 単語帳の問題の一覧・追加・削除。タップで書き直し */
@Composable
private fun VocabDialog(onDismiss: () -> Unit) {
    var front by remember { mutableStateOf("") }
    var back by remember { mutableStateOf("") }
    var editingId by remember { mutableStateOf<Long?>(null) }
    fun save() {
        if (front.isBlank() || back.isBlank()) return
        val id = editingId
        if (id == null) Guard.addCard(front, back) else Guard.updateCard(id, front, back)
        front = ""
        back = ""
        editingId = null
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Bg,
        title = { Text(stringResource(R.string.vocab_title_edit), fontWeight = FontWeight.Bold) },
        text = {
            Column(Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState())) {
                OutlinedTextField(
                    textStyle = userTextStyle(), value = front, onValueChange = { front = it.take(100) },
                    label = { Text(stringResource(R.string.vocab_front)) }, modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(
                    textStyle = userTextStyle(), value = back, onValueChange = { back = it.take(100) },
                    label = { Text(stringResource(R.string.vocab_back)) }, modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(4.dp))
                Text(stringResource(R.string.vocab_back_note), fontSize = 12.sp, color = SubInk, lineHeight = 17.sp)
                Row {
                    TextButton(onClick = { save() }, enabled = front.isNotBlank() && back.isNotBlank()) {
                        Text(stringResource(if (editingId == null) R.string.vocab_add else R.string.save), fontWeight = FontWeight.Bold)
                    }
                    if (editingId != null) {
                        TextButton(onClick = {
                            editingId?.let { Guard.deleteCard(it) }
                            front = ""
                            back = ""
                            editingId = null
                        }) {
                            Text(stringResource(R.string.delete), color = Danger)
                        }
                    }
                }
                Spacer(Modifier.height(6.dp))
                if (Guard.cards.isEmpty()) Text(stringResource(R.string.vocab_none), fontSize = 13.sp, color = SubInk)
                Guard.cards.asReversed().forEach { c ->
                    Column(
                        Modifier.fillMaxWidth().padding(vertical = 3.dp).clip(RoundedCornerShape(12.dp)).background(CardBg)
                            .clickable { front = c.front; back = c.back; editingId = c.id }
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                    ) {
                        Text(c.front, style = userTextStyle(), color = Ink, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                        Text(c.back, style = userTextStyle(), color = SubInk, fontSize = 13.sp)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.close)) } },
    )
}

/** 未来の自分へのメッセージの一覧・追加・削除 */
@Composable
private fun FutureDialog(onDismiss: () -> Unit) {
    var text by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Bg,
        title = { Text(stringResource(R.string.fm_title), fontWeight = FontWeight.Bold) },
        text = {
            Column(Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState())) {
                OutlinedTextField(
                    textStyle = userTextStyle(), value = text, onValueChange = { text = it.replace("\n", "").take(80) },
                    placeholder = { Text(stringResource(R.string.fm_hint), color = SubInk) }, modifier = Modifier.fillMaxWidth(),
                )
                TextButton(onClick = { Guard.addFutureMsg(text); text = "" }, enabled = text.isNotBlank()) {
                    Text(stringResource(R.string.vocab_add), fontWeight = FontWeight.Bold)
                }
                Guard.futureMsgs.toList().forEachIndexed { i, m ->
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 3.dp).clip(RoundedCornerShape(12.dp)).background(CardBg)
                            .padding(start = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(m, style = userTextStyle(), color = Ink, fontSize = 15.sp, modifier = Modifier.weight(1f).padding(vertical = 8.dp))
                        TextButton(onClick = { Guard.removeFutureMsg(i) }) { Text(stringResource(R.string.delete), color = Danger) }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.close)) } },
    )
}
