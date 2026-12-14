package com.enakagami.lifelauncher

import android.content.Intent
import androidx.compose.ui.res.stringResource
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import java.time.LocalDate

@Composable
fun SettingsDialog(store: Store, apps: List<AppInfo>, onDismiss: () -> Unit, onTutorial: () -> Unit = {}) {
    val context = LocalContext.current
    val b = store.birth
    var year by remember { mutableStateOf(b?.year?.toString() ?: "") }
    var month by remember { mutableStateOf(b?.monthValue?.toString() ?: "") }
    var day by remember { mutableStateOf(b?.dayOfMonth?.toString() ?: "") }
    var life by remember { mutableStateOf(store.lifespan.toString()) }
    // 寿命を日付で決める（年齢ではなく、何年何月何日まで）
    var byDate by remember { mutableStateOf(store.lifeEnd != null) }
    val e0 = store.deathDate()
    var eYear by remember { mutableStateOf(e0?.year?.toString() ?: "") }
    var eMonth by remember { mutableStateOf(e0?.monthValue?.toString() ?: "") }
    var eDay by remember { mutableStateOf(e0?.dayOfMonth?.toString() ?: "") }

    val parsed = runCatching { LocalDate.of(year.toInt(), month.toInt(), day.toInt()) }.getOrNull()
    val lifeNum = life.toIntOrNull()
    val endParsed = runCatching { LocalDate.of(eYear.toInt(), eMonth.toInt(), eDay.toInt()) }.getOrNull()
    val birthOk = parsed != null && parsed.year >= 1900 && !parsed.isAfter(LocalDate.now())
    val lifeOk = if (byDate)
        endParsed != null && endParsed.isAfter(LocalDate.now()) && (parsed == null || !endParsed.isAfter(parsed.plusYears(150)))
    else lifeNum != null && lifeNum in 1..150 && (parsed == null || parsed.plusYears(lifeNum.toLong()).isAfter(LocalDate.now()))
    val valid = birthOk && lifeOk
    val errBirth = stringResource(R.string.err_birth)
    val errLife = stringResource(R.string.err_life)
    val errEnd = stringResource(R.string.err_life_end)
    val error = when {
        year.isEmpty() || month.isEmpty() || day.isEmpty() -> null
        !birthOk -> errBirth
        !byDate && life.isNotEmpty() && !lifeOk -> errLife
        byDate && eYear.isNotEmpty() && eMonth.isNotEmpty() && eDay.isNotEmpty() && !lifeOk -> errEnd
        else -> null
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = Bg) {
            Column(Modifier.fillMaxSize().systemBarsPadding().verticalScroll(rememberScrollState())) {
                PageHeader(stringResource(R.string.settings)) {
                    RoundButton(Icons.Filled.Close, stringResource(R.string.close), CardBg, Ink, onDismiss)
                }

                Section(stringResource(R.string.s_birth))
                Column(Modifier.padding(horizontal = 20.dp).fillMaxWidth().card().padding(20.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        NumberField(stringResource(R.string.year), year, { year = it }, Modifier.weight(1.4f))
                        NumberField(stringResource(R.string.month), month, { month = it }, Modifier.weight(1f))
                        NumberField(stringResource(R.string.day), day, { day = it }, Modifier.weight(1f))
                    }
                    Spacer(Modifier.height(12.dp))
                    if (byDate) {
                        Text(stringResource(R.string.s_life_end), fontSize = 14.sp, fontWeight = FontWeight.Bold, color = Ink)
                        Spacer(Modifier.height(6.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            NumberField(stringResource(R.string.year), eYear, { eYear = it }, Modifier.weight(1.4f))
                            NumberField(stringResource(R.string.month), eMonth, { eMonth = it }, Modifier.weight(1f))
                            NumberField(stringResource(R.string.day), eDay, { eDay = it }, Modifier.weight(1f))
                        }
                    } else {
                        NumberField(stringResource(R.string.s_lifespan), life, { life = it }, Modifier.fillMaxWidth())
                    }
                    // 年齢で決める ⇔ 日付で決める。日付に切り替えたときは、今の「◯歳まで」の日を最初に入れておく
                    TextButton(onClick = {
                        if (!byDate) {
                            val d = parsed?.plusYears((lifeNum ?: store.lifespan).toLong())
                            if (d != null) { eYear = d.year.toString(); eMonth = d.monthValue.toString(); eDay = d.dayOfMonth.toString() }
                        }
                        byDate = !byDate
                    }) {
                        Text(stringResource(if (byDate) R.string.s_life_by_age else R.string.s_life_by_date), fontWeight = FontWeight.Bold)
                    }
                    if (error != null) {
                        Spacer(Modifier.height(8.dp))
                        Text(error, color = Danger, fontSize = 13.sp)
                    }
                    Spacer(Modifier.height(16.dp))
                    Button(
                        onClick = {
                            if (byDate) store.saveProfile(parsed!!, store.lifespan, endParsed!!)
                            else store.saveProfile(parsed!!, lifeNum!!)
                            onDismiss()
                        },
                        enabled = valid,
                        modifier = Modifier.fillMaxWidth().height(50.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Blue, contentColor = OnAccent),
                    ) { Text(stringResource(R.string.save), fontWeight = FontWeight.Bold, fontSize = 16.sp) }
                }

                ColorSection(store)
                PagesSection(store)
                ReminderSection(apps)
                UnlockSection()
                LockSection(apps)

                if (BuildConfig.PAYWALL) {
                    Column(Modifier.padding(horizontal = 20.dp, vertical = 4.dp).fillMaxWidth()) {
                        TextButton(onClick = {
                            runCatching {
                                context.startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(Billing.manageUrl(context.packageName)))
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                            }
                        }) { Text(stringResource(R.string.pay_manage)) }
                    }
                }
                // 使い方をもう一度
                Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp).fillMaxWidth()) {
                    Button(
                        onClick = onTutorial,
                        modifier = Modifier.fillMaxWidth().height(50.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = CardBg, contentColor = Ink),
                    ) { Text(stringResource(R.string.s_tutorial), fontWeight = FontWeight.Bold) }
                }

                SearchSection(store)

                Section(stringResource(R.string.s_home))
                Column(Modifier.padding(horizontal = 20.dp).fillMaxWidth().card().padding(20.dp)) {
                    MoreInfo(stringResource(R.string.s_home_desc), fontSize = 14.sp)
                    Spacer(Modifier.height(12.dp))
                    Button(
                        onClick = {
                            val intent = Intent(Settings.ACTION_HOME_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            runCatching { context.startActivity(intent) }.onFailure {
                                context.startActivity(Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                            }
                        },
                        modifier = Modifier.fillMaxWidth().height(50.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Blue, contentColor = OnAccent),
                    ) { Text(stringResource(R.string.s_home_open), fontWeight = FontWeight.Bold) }
                }

                Section(stringResource(R.string.s_hidden))
                Column(Modifier.padding(horizontal = 20.dp).fillMaxWidth().card().padding(vertical = 8.dp)) {
                    if (store.hidden.isEmpty()) {
                        Text(
                            stringResource(R.string.s_hidden_none),
                            fontSize = 14.sp, color = SubInk,
                            modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
                        )
                    }
                    store.hidden.toList().forEach { pkg ->
                        val label = apps.firstOrNull { it.pkg == pkg }?.label ?: pkg
                        Row(
                            Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(label, fontSize = 16.sp, color = Ink, modifier = Modifier.weight(1f))
                            TextButton(onClick = { store.unhide(pkg) }) { Text(stringResource(R.string.s_unhide)) }
                        }
                    }
                }
                // 一番下が、画面下のナビゲーションの線に隠れないように余白をとる
                Spacer(Modifier.height(120.dp))
            }
        }
    }
}

@Composable
fun Section(title: String) {
    Text(
        title,
        fontSize = 14.sp,
        fontWeight = FontWeight.Bold,
        color = SubInk,
        modifier = Modifier.padding(start = 28.dp, top = 20.dp, bottom = 8.dp),
    )
}

@Composable
private fun NumberField(label: String, value: String, onChange: (String) -> Unit, modifier: Modifier) {
    OutlinedTextField(
        textStyle = userTextStyle(),
        value = value,
        onValueChange = { v -> onChange(v.filter { it.isDigit() }.take(4)) },
        label = { Text(label) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        modifier = modifier,
    )
}
