package ru.local.attendance

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal fun FanDirectory(db: Records, back: () -> Unit) {
    val strings = LocalContext.current
    val fans by remember(db) { db.fans() }.collectAsState(initial = emptyList())
    var query by rememberSaveable { mutableStateOf("") }
    var edit by rememberSaveable { mutableStateOf<Long?>(null) }
    var remove by rememberSaveable { mutableLongStateOf(0L) }
    val visible = remember(fans, query) {
        val needle = normalized(query)
        fans.filter { normalized("${it.surname} ${it.name} ${it.groupCode}").contains(needle) }
            .sortedWith(compareBy({ normalized(it.surname) }, { normalized(it.name) }, { it.groupCode }))
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        TextButton(onClick = back) { Text(strings.getString(R.string.back)) }
        TextButton(onClick = { edit = 0 }) { Text(strings.getString(R.string.add_person)) }
    }
    Text(strings.getString(R.string.directory_count, fans.size), style = MaterialTheme.typography.headlineSmall)
    OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), singleLine = true,
        label = { Text(strings.getString(R.string.search_fans)) })
    if (visible.isEmpty()) Text(if (query.isBlank()) strings.getString(R.string.empty_directory) else strings.getString(R.string.no_results),
        Modifier.padding(vertical = 12.dp))
    LazyColumn {
        items(visible, key = { it.id }) { fan ->
            ListItem(headlineContent = { Text("${fan.surname} ${fan.name}") },
                supportingContent = { Text(if (fan.groupCode.isEmpty()) strings.getString(R.string.no_group) else strings.getString(R.string.group_value, fan.groupCode)) },
                modifier = Modifier.clickable { edit = fan.id })
            HorizontalDivider()
        }
    }
    val current = fans.find { it.id == edit }
    if (edit == 0L || current != null) key(edit) {
        FanDialog(db, current, { edit = null }, { remove = it; edit = null })
    }
    fans.find { it.id == remove }?.let { fan ->
        DeleteDialog(strings.getString(R.string.delete_from_directory_question), strings.getString(R.string.delete_fan_info, fan.surname, fan.name, fan.groupCode),
            { remove = 0 }) { db.deleteFan(fan) }
    }
}

@Composable
internal fun FanDialog(db: Records, fan: Fan?, close: () -> Unit, remove: ((Long) -> Unit)? = null) {
    val strings = LocalContext.current
    var surname by rememberSaveable { mutableStateOf(fan?.surname.orEmpty()) }
    var name by rememberSaveable { mutableStateOf(fan?.name.orEmpty()) }
    var group by rememberSaveable { mutableStateOf(fan?.groupCode.orEmpty()) }
    var error by rememberSaveable { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    AlertDialog(onDismissRequest = { if (!busy) close() },
        title = { Text(if (fan == null) strings.getString(R.string.new_fan) else strings.getString(R.string.fan_card)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedTextField(surname, { surname = it }, label = { Text(strings.getString(R.string.last_name)) }, singleLine = true)
                OutlinedTextField(name, { name = it }, label = { Text(strings.getString(R.string.first_name)) }, singleLine = true)
                OutlinedTextField(group, { group = it }, label = { Text(strings.getString(R.string.group_label)) }, singleLine = true)
                if (fan != null) {
                    val history by remember(db,fan.id) { db.history(fan.id) }.collectAsState(initial = emptyList())
                    Text(strings.getString(R.string.history_count, history.size), style = MaterialTheme.typography.titleMedium)
                    history.forEach { event -> Text("${event.gameDate?.let(::displayDate) ?: strings.getString(R.string.no_date)} · ${event.title}") }
                }
                if (fan != null && remove != null) TextButton(onClick = { remove(fan.id) }, enabled = !busy) {
                    Text(strings.getString(R.string.delete_from_directory), color = MaterialTheme.colorScheme.error)
                }
                if (error.isNotEmpty()) Text(error, color = MaterialTheme.colorScheme.error)
            }
        }, confirmButton = {
            TextButton(enabled = !busy && surname.isNotBlank() && name.isNotBlank(), onClick = {
                busy = true
                scope.launch {
                    try {
                        val card = Fan.from(surname, name, group)
                        val saved = if (fan == null) db.addFan(card) != -1L
                            else db.updateFan(card.copy(id = fan.id)) == 1
                        if (saved) close() else error = strings.getString(R.string.duplicate_card)
                    } catch (e: CancellationException) { throw e }
                    catch (e: Exception) { error = strings.getString(R.string.card_save_failed) }
                    finally { busy = false }
                }
            }) { Text(strings.getString(R.string.save)) }
        }, dismissButton = { TextButton(onClick = close, enabled = !busy) { Text(strings.getString(R.string.cancel)) } })
}

@Composable
internal fun DeleteDialog(title: String, message: String, close: () -> Unit, delete: suspend () -> Unit) {
    val strings = LocalContext.current
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    AlertDialog(onDismissRequest = { if (!busy) close() }, title = { Text(title) },
        text = { Column { Text(message); if (error) Text(strings.getString(R.string.delete_failed), color = MaterialTheme.colorScheme.error) } },
        confirmButton = {
            TextButton(enabled = !busy, onClick = {
                busy = true
                scope.launch {
                    try { delete(); close() } catch (e: CancellationException) { throw e }
                    catch (e: Exception) { error = true }
                    finally { busy = false }
                }
            }) { Text(strings.getString(R.string.delete), color = MaterialTheme.colorScheme.error) }
        }, dismissButton = { TextButton(onClick = close, enabled = !busy) { Text(strings.getString(R.string.cancel)) } })
}
