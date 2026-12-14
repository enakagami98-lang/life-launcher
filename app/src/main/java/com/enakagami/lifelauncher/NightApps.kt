package com.enakagami.lifelauncher

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.provider.MediaStore
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/*
 * おやすみ時間でも使えるアプリと、いつでも使えるカメラ（2026-12-14）。
 * 急な飲み会の夜に「割り勘（PayPay）・終電の検索・地図」が使えない、という相談から。
 * ルールは Guard.nightApps のコメントを参照（足すとすぐ使える／おやすみ中に足すときはひと手間／ゲームは足せない）。
 */

private var cameraCache: Set<String>? = null

/**
 * スマホに最初から入っているカメラのアプリ（パッケージ名）。これはいつでも開ける。
 * 後から入れたアプリは「写真を撮る」に対応していても入れない（ゲームなどの抜け道にしないため）
 */
fun cameraPackages(context: Context): Set<String> = cameraCache ?: run {
    val pm = context.packageManager
    val found = listOf(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA, MediaStore.ACTION_IMAGE_CAPTURE).flatMap { action ->
        runCatching { pm.queryIntentActivities(Intent(action), 0) }.getOrDefault(emptyList())
    }.mapNotNull { it.activityInfo?.applicationInfo }
        .filter { it.flags and (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0 }
        .map { it.packageName }.toSet()
    found.also { cameraCache = it }
}

/** カメラを開く。簡易モードでも閉じられないよう、おやすみ・集中の画面から開いた印を付ける */
fun openCamera(context: Context) {
    val pkg = cameraPackages(context).firstOrNull()
    Guard.focusOpened = pkg ?: "camera"
    runCatching { context.startActivity(Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        .onFailure { Guard.focusOpened = null }
}

/** アプリの種類が「ゲーム」か（作った人がゲームとして登録しているもの） */
@Suppress("DEPRECATION")
fun isGame(context: Context, pkg: String): Boolean = runCatching {
    val ai = context.packageManager.getApplicationInfo(pkg, PackageManager.GET_META_DATA)
    ai.category == ApplicationInfo.CATEGORY_GAME || ai.flags and ApplicationInfo.FLAG_IS_GAME != 0
}.getOrDefault(false)

/** おやすみ時間の画面の「カメラ」と「使えるアプリ」のボタン */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun NightAppButtons(apps: List<AppInfo>, text: Color, chip: Color) {
    val context = LocalContext.current
    var adding by remember { mutableStateOf(false) }
    val allowed = Guard.nightApps.mapNotNull { pkg -> apps.firstOrNull { it.pkg == pkg } }
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Chip(stringResource(R.string.camera), text, chip) { openCamera(context) }
        allowed.forEach { app ->
            Chip(app.label, text, chip) { Guard.focusOpened = app.pkg; launchApp(context, app.key) }
        }
    }
    Spacer(Modifier.height(4.dp))
    TextButton(onClick = { adding = true }) {
        Text("＋ " + stringResource(R.string.na_add), color = chip, fontSize = 15.sp, fontWeight = FontWeight.Bold)
    }
    if (adding) NightAddDialog(apps, gate = true) { adding = false }
}

@Composable
private fun Chip(label: String, text: Color, chip: Color, onClick: () -> Unit) {
    Text(
        label, color = text, fontSize = 16.sp, fontWeight = FontWeight.Bold, style = userTextStyle(),
        modifier = Modifier.clip(RoundedCornerShape(24.dp)).background(chip)
            .clickable(onClick = onClick).padding(horizontal = 22.dp, vertical = 12.dp),
    )
}

/**
 * 使えるアプリを足す。gate＝おやすみ時間の最中なので、選んだあとに理由（または算数）を求めてから足して開く。
 * ゲームは一覧に出すが選べない（「ゲームは選べません」）
 */
@Composable
fun NightAddDialog(apps: List<AppInfo>, gate: Boolean, onDismiss: () -> Unit) {
    val context = LocalContext.current
    var q by remember { mutableStateOf("") }
    var picked by remember { mutableStateOf<AppInfo?>(null) }
    val games = remember(apps) { apps.map { it.pkg }.distinct().filter { isGame(context, it) }.toSet() }
    val cameras = remember { cameraPackages(context) }
    val p = picked
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Bg,
        title = { Text(stringResource(if (p == null) R.string.na_add else R.string.na_why), fontWeight = FontWeight.Bold) },
        text = {
            if (p == null) {
                val shown = apps.distinctBy { it.pkg }
                    .filter { it.pkg !in Guard.nightApps && it.pkg !in cameras }
                    .filter { q.isBlank() || it.label.contains(q.trim(), ignoreCase = true) }
                Column {
                    OutlinedTextField(textStyle = userTextStyle(), value = q, onValueChange = { q = it }, singleLine = true,
                        placeholder = { Text(stringResource(R.string.search_apps)) }, modifier = Modifier.fillMaxWidth())
                    Spacer(Modifier.height(8.dp))
                    LazyColumn(Modifier.heightIn(max = 380.dp)) {
                        items(shown, key = { it.pkg }) { app ->
                            val game = app.pkg in games
                            Column(
                                Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                                    .clickable(enabled = !game) {
                                        if (gate) picked = app
                                        else { Guard.setNightApp(app.pkg, true); onDismiss() }
                                    }
                                    .padding(vertical = 10.dp, horizontal = 4.dp),
                            ) {
                                Text(app.label, color = if (game) SubInk else Ink, fontSize = 17.sp)
                                if (game) Text(stringResource(R.string.na_game), color = SubInk, fontSize = 12.sp)
                            }
                        }
                    }
                }
            } else {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text(p.label, color = Blue, fontSize = 17.sp, fontWeight = FontWeight.Bold, style = userTextStyle())
                    Spacer(Modifier.height(10.dp))
                    val done = {
                        Guard.setNightApp(p.pkg, true)
                        onDismiss()
                        Guard.focusOpened = p.pkg
                        launchApp(context, p.key)
                    }
                    if (Guard.askMode == "math") NightMath(done) else NightWhy(done)
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

/** 理由を書く（「なんとなく」は不可） */
@Composable
private fun NightWhy(done: () -> Unit) {
    val context = LocalContext.current
    var why by remember { mutableStateOf("") }
    val vague = isVague(context, why)
    OutlinedTextField(
        textStyle = userTextStyle(), value = why, onValueChange = { why = it.replace("\n", "").take(100) },
        placeholder = { Text(stringResource(R.string.na_why_hint), color = SubInk) }, modifier = Modifier.fillMaxWidth(),
    )
    if (vague) Text(stringResource(R.string.ask_vague), color = Danger, fontSize = 13.sp, lineHeight = 19.sp, modifier = Modifier.padding(top = 6.dp))
    Spacer(Modifier.height(14.dp))
    Button(
        onClick = done, enabled = why.isNotBlank() && !vague, modifier = Modifier.fillMaxWidth().height(50.dp),
        shape = RoundedCornerShape(14.dp), colors = ButtonDefaults.buttonColors(containerColor = Blue, contentColor = OnAccent),
    ) { Text(stringResource(R.string.na_confirm), fontWeight = FontWeight.Bold) }
}

/** 算数（2桁×2桁）を1問。3回まちがえたら別の問題 */
@Composable
private fun NightMath(done: () -> Unit) {
    var problem by remember { mutableStateOf(MathQuiz.make()) }
    var input by remember { mutableStateOf("") }
    var misses by remember { mutableIntStateOf(0) }
    var wrong by remember { mutableStateOf(false) }
    Text(stringResource(R.string.math_title), color = SubInk, fontSize = 13.sp)
    Spacer(Modifier.height(8.dp))
    Text(problem.text + " = ?", color = Ink, fontSize = 28.sp, fontWeight = FontWeight.Black, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
    Spacer(Modifier.height(8.dp))
    OutlinedTextField(
        value = input, onValueChange = { v -> input = v.filter { it.isDigit() }.take(4); wrong = false }, singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth(),
    )
    if (wrong) Text(stringResource(R.string.math_wrong), color = Danger, fontSize = 13.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 6.dp))
    Spacer(Modifier.height(14.dp))
    Button(
        onClick = {
            if (input.toIntOrNull() == problem.answer) done()
            else {
                wrong = true; input = ""; misses++
                if (misses >= 3) { problem = MathQuiz.make(); misses = 0 }
            }
        },
        enabled = input.isNotEmpty(), modifier = Modifier.fillMaxWidth().height(50.dp),
        shape = RoundedCornerShape(14.dp), colors = ButtonDefaults.buttonColors(containerColor = Blue, contentColor = OnAccent),
    ) { Text(stringResource(R.string.na_confirm), fontWeight = FontWeight.Bold) }
}

/** 設定の「使えない時間帯」の中：おやすみ時間でも使えるアプリの一覧（足す・外す） */
@Composable
fun NightAppsEditor(apps: List<AppInfo>) {
    var adding by remember { mutableStateOf(false) }
    Column(Modifier.padding(horizontal = 20.dp, vertical = 10.dp)) {
        Text(stringResource(R.string.na_title), color = Ink, fontSize = 18.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(4.dp))
        Text(stringResource(R.string.na_desc), color = SubInk, fontSize = 13.sp, lineHeight = 19.sp)
        Spacer(Modifier.height(6.dp))
        val allowed = Guard.nightApps.map { pkg -> pkg to (apps.firstOrNull { it.pkg == pkg }?.label ?: pkg) }
        if (allowed.isEmpty()) Text(stringResource(R.string.na_none), color = SubInk, fontSize = 13.sp, modifier = Modifier.padding(vertical = 6.dp))
        allowed.forEach { (pkg, label) ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(label, color = Ink, fontSize = 15.sp, modifier = Modifier.weight(1f), style = userTextStyle())
                IconButton(onClick = { Guard.setNightApp(pkg, false) }) {
                    Icon(Icons.Filled.Close, stringResource(R.string.delete), tint = SubInk, modifier = Modifier.size(18.dp))
                }
            }
        }
        TextButton(onClick = { adding = true }) { Text("＋ " + stringResource(R.string.na_add), color = Blue, fontWeight = FontWeight.Bold) }
    }
    // 設定はおやすみ時間の外でしか開けないので、ここでは理由を聞かずに足す
    if (adding) NightAddDialog(apps, gate = Guard.activeLock() != null) { adding = false }
}
