package ru.local.attendance

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val records = AttendanceDatabase.open(this).records()
        setContent {
            MaterialTheme(colorScheme = lightColorScheme(primary = Color(0xFF17624C),
                primaryContainer = Color(0xFFDAEFE5), background = Color(0xFFFAFCFA))) {
                Attendance(records)
            }
        }
    }
}

@Composable
private fun Attendance(db: Records) {
    val context = LocalContext.current
    val events by remember(db) { db.events() }.collectAsState(initial = emptyList())
    var selected by rememberSaveable { mutableLongStateOf(0L) }
    var selectedTitle by rememberSaveable { mutableStateOf("") }
    var newEvent by rememberSaveable { mutableStateOf(false) }
    var exportName by rememberSaveable { mutableStateOf(false) }
    val messages = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val notify: (String) -> Unit = { scope.launch { messages.showSnackbar(it) } }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(WordReport.MIME)) { uri ->
        if (uri != null) {
            val id = selected
            val title = selectedTitle
            scope.launch {
                try {
                    withContext(Dispatchers.IO) {
                        val rows = db.snapshot(id).map { listOf(it.surname, it.name, it.groupCode) }
                        val stream = context.contentResolver.openOutputStream(uri, "wt") ?: error("Файл недоступен")
                        stream.use { WordReport.write(it, title, rows) }
                    }
                    notify("Файл Word сохранён")
                } catch (e: CancellationException) { throw e }
                catch (e: Exception) { notify("Не удалось сохранить файл: " + e.localizedMessage) }
            }
        }
    }
    BackHandler(enabled = selected != 0L) { selected = 0L }
    Scaffold(snackbarHost = { SnackbarHost(messages) }) { insets ->
        Column(Modifier.fillMaxSize().padding(insets).padding(horizontal = 16.dp)) {
            if (selected == 0L) {
                Spacer(Modifier.height(24.dp))
                Text("Посещаемость", style = MaterialTheme.typography.headlineLarge)
                Spacer(Modifier.height(20.dp))
                Button(onClick = { newEvent = true }) { Text("Создать мероприятие") }
                Spacer(Modifier.height(20.dp))
                Text("Мероприятия", style = MaterialTheme.typography.titleLarge)
                if (events.isEmpty()) Text("Пока нет мероприятий", modifier = Modifier.padding(vertical = 12.dp))
                LazyColumn {
                    items(events, key = { it.id }) { event ->
                        ListItem(headlineContent = { Text(event.title) }, modifier = Modifier.clickable {
                            selectedTitle = event.title
                            selected = event.id
                        })
                        HorizontalDivider()
                    }
                }
            } else key(selected) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween) {
                    TextButton(onClick = { selected = 0L }) { Text("Назад") }
                    TextButton(onClick = { exportName = true }) { Text("Экспорт в Word") }
                }
                EventScreen(db, selected, selectedTitle, notify)
            }
        }
    }
    if (newEvent) NameDialog("Новое мероприятие", "Название", "", "Создать", { newEvent = false }) { title ->
        newEvent = false
        scope.launch {
            try {
                val id = db.insert(Event(title))
                selectedTitle = title
                selected = id
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { notify("Не удалось создать мероприятие") }
        }
    }
    if (exportName) NameDialog("Экспорт в Word", "Имя файла", selectedTitle.replace(Regex("""[/\\]"""), "_"),
        "Выбрать папку", { exportName = false }) { value ->
        exportName = false
        try { save.launch(WordReport.filename(value)) }
        catch (e: android.content.ActivityNotFoundException) { notify("Системное окно сохранения недоступно") }
    }
}

@Composable
private fun NameDialog(title: String, label: String, initial: String, confirm: String,
    close: () -> Unit, submit: (String) -> Unit) {
    var value by rememberSaveable { mutableStateOf(initial) }
    AlertDialog(onDismissRequest = close, title = { Text(title) }, text = {
        OutlinedTextField(value, { value = it }, singleLine = true, label = { Text(label) })
    }, confirmButton = {
        TextButton(onClick = { submit(value.trim()) }, enabled = value.isNotBlank()) { Text(confirm) }
    }, dismissButton = { TextButton(onClick = close) { Text("Отмена") } })
}

@Composable
private fun EventScreen(db: Records, id: Long, title: String, notify: (String) -> Unit) {
    val people by remember(db, id) { db.people(id) }.collectAsState(initial = emptyList())
    val scope = rememberCoroutineScope()
    var edit by rememberSaveable { mutableLongStateOf(0L) }
    var remove by rememberSaveable { mutableLongStateOf(0L) }
    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp),
        contentPadding = PaddingValues(bottom = 24.dp)) {
        item {
            Text(title, style = MaterialTheme.typography.headlineMedium)
            Spacer(Modifier.height(12.dp))
            PersonForm(null, "Добавить", notify) { surname, name, group ->
                db.insert(Person(id, surname, name, group))
            }
        }
        item {
            Text("Присутствующие · " + people.size, style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(top = 12.dp))
            if (people.isEmpty()) Text("Пока никто не отмечен", modifier = Modifier.padding(top = 8.dp))
        }
        itemsIndexed(people, key = { _, p -> p.id }) { index, p ->
            var menu by remember { mutableStateOf(false) }
            ListItem(headlineContent = { Text(p.surname + " " + p.name) },
                supportingContent = { Text("Группа " + p.groupCode) }, leadingContent = { Text((index + 1).toString()) },
                trailingContent = {
                    Box {
                        TextButton(onClick = { menu = true }) { Text("Действия") }
                        DropdownMenu(menu, { menu = false }) {
                            DropdownMenuItem(text = { Text("Редактировать") }, onClick = { menu = false; edit = p.id })
                            DropdownMenuItem(text = { Text("Удалить") }, onClick = { menu = false; remove = p.id })
                        }
                    }
                })
            HorizontalDivider()
        }
    }
    people.find { it.id == edit }?.let { person ->
        AlertDialog(onDismissRequest = { edit = 0 }, title = { Text("Редактирование") }, text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                PersonForm(person, "Сохранить", notify) { surname, name, group ->
                    db.update(person.copy(surname = surname, name = name, groupCode = group))
                    edit = 0
                }
            }
        }, confirmButton = {}, dismissButton = { TextButton(onClick = { edit = 0 }) { Text("Отмена") } })
    }
    people.find { it.id == remove }?.let { person ->
        AlertDialog(onDismissRequest = { remove = 0 }, title = { Text("Удалить участника?") },
            text = { Text(person.surname + " " + person.name + ", группа " + person.groupCode) },
            confirmButton = {
                TextButton(onClick = {
                    remove = 0
                    scope.launch {
                        try { db.delete(person) } catch (e: CancellationException) { throw e }
                        catch (e: Exception) { notify("Не удалось удалить участника") }
                    }
                }) { Text("Удалить") }
            }, dismissButton = { TextButton(onClick = { remove = 0 }) { Text("Отмена") } })
    }
}

@Composable
private fun PersonForm(initial: Person?, action: String, notify: (String) -> Unit,
    save: suspend (String, String, String) -> Unit) {
    var surname by rememberSaveable { mutableStateOf(initial?.surname.orEmpty()) }
    var name by rememberSaveable { mutableStateOf(initial?.name.orEmpty()) }
    var group by rememberSaveable { mutableStateOf(initial?.groupCode.orEmpty()) }
    var busy by remember { mutableStateOf(false) }
    val valid = surname.isNotBlank() && name.isNotBlank() && group.isNotBlank() && !busy
    val first = remember { FocusRequester() }
    val focus = LocalFocusManager.current
    val scope = rememberCoroutineScope()
    val commit: () -> Unit = {
        if (valid && !busy) {
            busy = true
            scope.launch {
                try {
                    save(surname.trim(), name.trim(), group.trim())
                    if (initial == null) {
                        surname = ""
                        name = ""
                        group = ""
                        first.requestFocus()
                    }
                } catch (e: CancellationException) { throw e }
                catch (e: Exception) { notify("Не удалось сохранить участника") }
                finally { busy = false }
            }
        }
    }
    val next = KeyboardOptions(imeAction = ImeAction.Next)
    val advance = KeyboardActions(onNext = { focus.moveFocus(androidx.compose.ui.focus.FocusDirection.Next) })
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        OutlinedTextField(surname, { surname = it }, Modifier.fillMaxWidth().focusRequester(first),
            readOnly = busy, label = { Text("Фамилия") }, singleLine = true, keyboardOptions = next, keyboardActions = advance)
        OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), readOnly = busy, label = { Text("Имя") },
            singleLine = true, keyboardOptions = next, keyboardActions = advance)
        OutlinedTextField(group, { group = it }, Modifier.fillMaxWidth(), readOnly = busy, label = { Text("Группа") },
            singleLine = true, keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { commit() }))
        Button(onClick = commit, enabled = valid, modifier = Modifier.fillMaxWidth()) { Text(action) }
    }
}
