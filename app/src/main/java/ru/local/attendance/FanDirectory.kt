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
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal fun FanDirectory(db: Records, back: () -> Unit) {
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
        TextButton(onClick = back) { Text("Назад") }
        TextButton(onClick = { edit = 0 }) { Text("Добавить человека") }
    }
    Text("База болельщиков · ${fans.size}", style = MaterialTheme.typography.headlineSmall)
    OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), singleLine = true,
        label = { Text("Фамилия, имя или группа") })
    if (visible.isEmpty()) Text(if (query.isBlank()) "База пуста" else "Никого не найдено",
        Modifier.padding(vertical = 12.dp))
    LazyColumn {
        items(visible, key = { it.id }) { fan ->
            ListItem(headlineContent = { Text("${fan.surname} ${fan.name}") },
                supportingContent = { Text(if (fan.groupCode.isEmpty()) "Группа не указана" else "Группа ${fan.groupCode}") },
                modifier = Modifier.clickable { edit = fan.id })
            HorizontalDivider()
        }
    }
    val current = fans.find { it.id == edit }
    if (edit == 0L || current != null) key(edit) {
        FanDialog(db, current, { edit = null }, { remove = it; edit = null })
    }
    fans.find { it.id == remove }?.let { fan ->
        DeleteDialog("Удалить из базы?", "${fan.surname} ${fan.name} · ${fan.groupCode}. Карточка и все отметки этого человека во всех играх будут удалены.",
            { remove = 0 }) { db.deleteFan(fan) }
    }
}

@Composable
internal fun FanDialog(db: Records, fan: Fan?, close: () -> Unit, remove: ((Long) -> Unit)? = null) {
    var surname by rememberSaveable { mutableStateOf(fan?.surname.orEmpty()) }
    var name by rememberSaveable { mutableStateOf(fan?.name.orEmpty()) }
    var group by rememberSaveable { mutableStateOf(fan?.groupCode.orEmpty()) }
    var error by rememberSaveable { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    AlertDialog(onDismissRequest = { if (!busy) close() },
        title = { Text(if (fan == null) "Новый болельщик" else "Карточка болельщика") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedTextField(surname, { surname = it }, label = { Text("Фамилия") }, singleLine = true)
                OutlinedTextField(name, { name = it }, label = { Text("Имя") }, singleLine = true)
                OutlinedTextField(group, { group = it }, label = { Text("Группа") }, singleLine = true)
                if (fan != null) {
                    val history by remember(db,fan.id) { db.history(fan.id) }.collectAsState(initial = emptyList())
                    Text("Посещено игр: ${history.size}", style = MaterialTheme.typography.titleMedium)
                    history.forEach { event -> Text("${event.gameDate?.let(::displayDate) ?: "Без даты"} · ${event.title}") }
                }
                if (fan != null && remove != null) TextButton(onClick = { remove(fan.id) }, enabled = !busy) {
                    Text("Удалить из базы", color = MaterialTheme.colorScheme.error)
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
                        if (saved) close() else error = "Такая карточка уже есть в базе"
                    } catch (e: CancellationException) { throw e }
                    catch (e: Exception) { error = "Не удалось сохранить карточку" }
                    finally { busy = false }
                }
            }) { Text("Сохранить") }
        }, dismissButton = { TextButton(onClick = close, enabled = !busy) { Text("Отмена") } })
}

@Composable
internal fun DeleteDialog(title: String, message: String, close: () -> Unit, delete: suspend () -> Unit) {
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    AlertDialog(onDismissRequest = { if (!busy) close() }, title = { Text(title) },
        text = { Column { Text(message); if (error) Text("Не удалось удалить запись", color = MaterialTheme.colorScheme.error) } },
        confirmButton = {
            TextButton(enabled = !busy, onClick = {
                busy = true
                scope.launch {
                    try { delete(); close() } catch (e: CancellationException) { throw e }
                    catch (e: Exception) { error = true }
                    finally { busy = false }
                }
            }) { Text("Удалить", color = MaterialTheme.colorScheme.error) }
        }, dismissButton = { TextButton(onClick = close, enabled = !busy) { Text("Отмена") } })
}
