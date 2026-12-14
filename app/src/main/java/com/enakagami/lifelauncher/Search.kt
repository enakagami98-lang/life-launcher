package com.enakagami.lifelauncher

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.border
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/*
 * トップ画面（寿命の画面）の右上、歯車の左の虫眼鏡：選んだ検索エンジンですぐ検索する（2026-12-14）。
 * 押すと入力欄が出て、確定すると検索結果をブラウザで開く。検索エンジンは設定（⚙）の「検索」で選ぶ。
 * Safari は iPhone だけなので Android の選択肢には入れない
 */

/** 検索エンジン（id → 名前・検索のURL） */
val SEARCH_ENGINES = linkedMapOf(
    "google" to ("Google" to "https://www.google.com/search?q="),
    "yahoo_jp" to ("Yahoo! JAPAN" to "https://search.yahoo.co.jp/search?p="),
    "bing" to ("Bing" to "https://www.bing.com/search?q="),
    "duckduckgo" to ("DuckDuckGo" to "https://duckduckgo.com/?q="),
)

fun searchEngineName(id: String) = (SEARCH_ENGINES[id] ?: SEARCH_ENGINES.getValue("google")).first

fun openSearch(context: Context, engine: String, query: String) {
    val base = (SEARCH_ENGINES[engine] ?: SEARCH_ENGINES.getValue("google")).second
    val i = Intent(Intent.ACTION_VIEW, Uri.parse(base + Uri.encode(query.trim()))).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    runCatching { context.startActivity(i) }
}

/** 虫眼鏡を押したときの入力欄 */
@Composable
fun SearchDialog(store: Store, onDismiss: () -> Unit) {
    val context = LocalContext.current
    var q by remember { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    fun go() { if (q.isNotBlank()) { openSearch(context, store.searchEngine, q); onDismiss() } }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Bg,
        text = {
            OutlinedTextField(
                value = q, onValueChange = { q = it.replace("\n", "") }, singleLine = true, textStyle = userTextStyle(),
                placeholder = { Text(stringResource(R.string.search_with, searchEngineName(store.searchEngine))) },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { go() }),
                modifier = Modifier.fillMaxWidth().focusRequester(focus),
            )
        },
        confirmButton = { TextButton(onClick = { go() }, enabled = q.isNotBlank()) { Text(stringResource(R.string.search_go), fontWeight = FontWeight.Bold) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

/** 設定：検索エンジンを選ぶ */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SearchSection(store: Store) {
    Section(stringResource(R.string.s_search))
    Column(Modifier.padding(horizontal = 20.dp).fillMaxWidth().card().padding(16.dp)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SEARCH_ENGINES.forEach { (id, v) ->
                val sel = id == store.searchEngine
                Text(
                    v.first, color = if (sel) OnAccent else Ink, fontSize = 14.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.clip(RoundedCornerShape(16.dp))
                        .background(if (sel) Blue else Color.Transparent)
                        .border(1.dp, if (sel) Blue else SubInk, RoundedCornerShape(16.dp))
                        .clickable { store.updateSearchEngine(id) }
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                )
            }
        }
    }
}
