package ru.local.attendance

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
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
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    override fun attachBaseContext(newBase: android.content.Context) {
        super.attachBaseContext(newBase.localizedInterface())
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val records = AttendanceDatabase.open(this).records()
        setContent {
            Attendance(records)
        }
    }
}

@Composable
internal fun Attendance(db: Records) {
    AttendanceTheme { accent, choose -> AttendanceScreens(db, accent, choose) }
}

@Composable
private fun AttendanceScreens(db: Records, accent: Accent, choose: (Accent) -> Unit) {
    val strings = LocalContext.current
    val context = LocalContext.current
    val events by remember(db) { db.events() }.collectAsState(initial = emptyList())
    var selected by rememberSaveable { mutableLongStateOf(0L) }
    var selectedTitle by rememberSaveable { mutableStateOf("") }
    var newEvent by rememberSaveable { mutableStateOf(false) }
    var settings by rememberSaveable { mutableStateOf(false) }
    var directory by rememberSaveable { mutableStateOf(false) }
    var removeEvent by rememberSaveable { mutableLongStateOf(0L) }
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
                        val stream = context.contentResolver.openOutputStream(uri, "wt") ?: error(strings.getString(R.string.file_unavailable))
                        stream.use { WordReport.write(it, title, rows, strings.getString(R.string.report_total, rows.size),
                            arrayOf(R.string.report_number, R.string.last_name, R.string.first_name, R.string.group_label)
                                .map { label -> strings.getString(label) }.toTypedArray()) }
                    }
                    notify(strings.getString(R.string.word_saved))
                } catch (e: CancellationException) { throw e }
                catch (e: Exception) { notify(strings.getString(R.string.save_failed, e.description(strings, R.string.file_unavailable))) }
            }
        }
    }
    BackHandler(enabled = selected != 0L || directory) { selected = 0L; directory = false }
    Scaffold(snackbarHost = { SnackbarHost(messages) }) { insets ->
        Column(Modifier.fillMaxSize().padding(insets).padding(horizontal = 16.dp)) {
            if (directory) FanDirectory(db) { directory = false }
            else if (selected == 0L) {
                Spacer(Modifier.height(24.dp))
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
                    Column(Modifier.weight(1f)) {
                        Text(strings.getString(R.string.app_name), style = MaterialTheme.typography.headlineLarge)
                        Text("developed by teplovoooz", style = MaterialTheme.typography.bodySmall)
                    }
                    IconButton(onClick = { settings = true }) {
                        Icon(painterResource(R.drawable.ic_settings), contentDescription = strings.getString(R.string.settings))
                    }
                }
                Spacer(Modifier.height(20.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { newEvent = true }) { Text(strings.getString(R.string.create_event)) }
                    OutlinedButton(onClick = { directory = true }) { Text(strings.getString(R.string.directory)) }
                }
                BackupMenu(db,notify)
                Spacer(Modifier.height(20.dp))
                Text(strings.getString(R.string.events), style = MaterialTheme.typography.titleLarge)
                if (events.isEmpty()) Text(strings.getString(R.string.empty_events), modifier = Modifier.padding(vertical = 12.dp))
                LazyColumn {
                    items(events, key = { it.id }) { event ->
                        ListItem(headlineContent = { Text(event.title) }, supportingContent = {
                            Text(event.gameDate?.let(::displayDate) ?: strings.getString(R.string.date_unspecified))
                        }, trailingContent = {
                            TextButton(onClick = { removeEvent = event.id }, modifier = Modifier.testTag("delete-event-${event.id}")) { Text(strings.getString(R.string.delete)) }
                        }, modifier = Modifier.clickable {
                            selectedTitle = event.title
                            selected = event.id
                        })
                        HorizontalDivider()
                    }
                }
            } else key(selected) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween) {
                    TextButton(onClick = { selected = 0L }) { Text(strings.getString(R.string.back)) }
                    ImportList(db,selected,selectedTitle,notify)
                    TextButton(onClick = { exportName = true }) { Text(strings.getString(R.string.export_word)) }
                }
                EventScreen(db, selected, selectedTitle, notify)
            }
        }
    }
    if (settings) AppearanceDialog(accent, choose) { settings = false }
    events.find { it.id == removeEvent }?.let { event ->
        DeleteDialog(strings.getString(R.string.delete_event_question), strings.getString(R.string.delete_event_info, event.title),
            { removeEvent = 0 }) { db.deleteEvent(event) }
    }
    if (newEvent) NewEventDialog({ newEvent = false }) { title, date ->
        newEvent = false
        scope.launch {
            try {
                val id = db.insert(Event(title, gameDate = date))
                selectedTitle = title
                selected = id
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { notify(strings.getString(R.string.create_event_failed)) }
        }
    }
    if (exportName) NameDialog(strings.getString(R.string.export_word), strings.getString(R.string.filename), selectedTitle.replace(Regex("""[/\\]"""), "_"),
        strings.getString(R.string.choose_folder), { exportName = false }) { value ->
        exportName = false
        try { save.launch(WordReport.filename(value)) }
        catch (e: android.content.ActivityNotFoundException) { notify(strings.getString(R.string.picker_unavailable)) }
    }
}

@Composable
private fun NewEventDialog(close: () -> Unit, submit: (String, String) -> Unit) {
    val strings = LocalContext.current
    var title by rememberSaveable { mutableStateOf("") }
    val current = rememberSaveable { today() }
    var chosen by rememberSaveable { mutableStateOf<String?>(null) }
    val date = chosen ?: dateFromTitle(title, current.take(4)) ?: current
    val context = LocalContext.current
    AlertDialog(onDismissRequest = close, title = { Text(strings.getString(R.string.new_event)) }, text = {
        Column {
            OutlinedTextField(title, { title = it }, singleLine = true, label = { Text(strings.getString(R.string.title_label)) })
            TextButton(onClick = {
                val (year, month, day) = date.split('-').map { it.toInt() }
                android.app.DatePickerDialog(context, { _, y, m, d ->
                    val picked = "%04d-%02d-%02d".format(java.util.Locale.ROOT, y, m + 1, d)
                    title = titleWithGameDate(title, picked)
                    chosen = picked
                }, year, month - 1, day).show()
            }) { Text(strings.getString(R.string.game_date, displayDate(date))) }
        }
    }, confirmButton = {
        TextButton(onClick = { submit(title.trim(), date) }, enabled = title.isNotBlank()) { Text(strings.getString(R.string.create)) }
    }, dismissButton = { TextButton(onClick = close) { Text(strings.getString(R.string.cancel)) } })
}

@Composable
private fun NameDialog(title: String, label: String, initial: String, confirm: String,
    close: () -> Unit, submit: (String) -> Unit) {
    val strings = LocalContext.current
    var value by rememberSaveable { mutableStateOf(initial) }
    AlertDialog(onDismissRequest = close, title = { Text(title) }, text = {
        OutlinedTextField(value, { value = it }, singleLine = true, label = { Text(label) })
    }, confirmButton = {
        TextButton(onClick = { submit(value.trim()) }, enabled = value.isNotBlank()) { Text(confirm) }
    }, dismissButton = { TextButton(onClick = close) { Text(strings.getString(R.string.cancel)) } })
}

@Composable
private fun EventScreen(db: Records, id: Long, title: String, notify: (String) -> Unit) {
    val strings = LocalContext.current
    val people by remember(db, id) { db.people(id) }.collectAsState(initial = emptyList())
    val fans by remember(db) { db.fans() }.collectAsState(initial = emptyList())
    val scope = rememberCoroutineScope()
    var edit by rememberSaveable { mutableLongStateOf(0L) }
    var remove by rememberSaveable { mutableLongStateOf(0L) }
    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp),
        contentPadding = PaddingValues(bottom = 24.dp)) {
        item {
            Text(title, style = MaterialTheme.typography.headlineMedium)
            Spacer(Modifier.height(12.dp))
            PersonForm(fans, notify) { surname, name, group, fan ->
                if (db.insert(Person(id, surname, name, group, fanId = fan)) == -1L)
                    notify(strings.getString(R.string.fan_already_marked))
            }
        }
        item {
            Text(strings.getString(R.string.present_count, people.size), style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(top = 12.dp))
            if (people.isEmpty()) Text(strings.getString(R.string.none_present), modifier = Modifier.padding(top = 8.dp))
        }
        itemsIndexed(people, key = { _, p -> p.id }) { index, p ->
            var menu by remember { mutableStateOf(false) }
            ListItem(headlineContent = { Text(p.surname + " " + p.name) },
                supportingContent = { Text(if (p.groupCode.isEmpty()) strings.getString(R.string.no_group) else strings.getString(R.string.group_value, p.groupCode)) }, leadingContent = { Text((index + 1).toString()) },
                trailingContent = {
                    Box {
                        TextButton(onClick = { menu = true }) { Text(strings.getString(R.string.actions)) }
                        DropdownMenu(menu, { menu = false }) {
                            DropdownMenuItem(text = { Text(strings.getString(R.string.correct_fan)) }, onClick = { menu = false; edit = p.fanId })
                            DropdownMenuItem(text = { Text(strings.getString(R.string.delete)) }, onClick = { menu = false; remove = p.id })
                        }
                    }
                })
            HorizontalDivider()
        }
    }
    fans.find { it.id == edit }?.let { fan ->
        FanDialog(db, fan, { edit = 0 })
    }
    people.find { it.id == remove }?.let { person ->
        AlertDialog(onDismissRequest = { remove = 0 }, title = { Text(strings.getString(R.string.unmark_question)) },
            text = { Text(strings.getString(R.string.unmark_info, person.surname, person.name)) },
            confirmButton = {
                TextButton(onClick = {
                    remove = 0
                    scope.launch {
                        try { db.delete(person) } catch (e: CancellationException) { throw e }
                        catch (e: Exception) { notify(strings.getString(R.string.remove_failed)) }
                    }
                }) { Text(strings.getString(R.string.delete)) }
            }, dismissButton = { TextButton(onClick = { remove = 0 }) { Text(strings.getString(R.string.cancel)) } })
    }
}

@Composable
private fun PersonForm(fans: List<Fan>, notify: (String) -> Unit,
    save: suspend (String, String, String, Long) -> Unit) {
    val strings = LocalContext.current
    var surname by rememberSaveable { mutableStateOf("") }
    var name by rememberSaveable { mutableStateOf("") }
    var group by rememberSaveable { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var selectedFan by rememberSaveable { mutableLongStateOf(0L) }
    var active by rememberSaveable { mutableIntStateOf(-1) }
    val valid = surname.isNotBlank() && name.isNotBlank() && !busy
    val first = remember { FocusRequester() }
    val focus = LocalFocusManager.current
    val scope = rememberCoroutineScope()
    val commit: () -> Unit = {
        if (valid && !busy) {
            busy = true
            scope.launch {
                try {
                    save(surname.trim(), name.trim(), group.trim(), selectedFan)
                    surname = ""
                    name = ""
                    group = ""
                    selectedFan = 0
                    active = -1
                    first.requestFocus()
                } catch (e: CancellationException) { throw e }
                catch (e: Exception) { notify(e.description(strings, R.string.attendee_save_failed)) }
                finally { busy = false }
            }
        }
    }
    val next = KeyboardOptions(imeAction = ImeAction.Next)
    val advance = KeyboardActions(onNext = { focus.moveFocus(androidx.compose.ui.focus.FocusDirection.Next) })
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf(strings.getString(R.string.last_name) to surname, strings.getString(R.string.first_name) to name, strings.getString(R.string.group_label) to group).forEachIndexed { index, (label, value) ->
            val modifier = if (index == 0) Modifier.focusRequester(first) else Modifier
            OutlinedTextField(value, { input ->
                when (index) { 0 -> surname = input; 1 -> name = input; else -> group = input }
                selectedFan = 0
                active = index
            }, modifier.fillMaxWidth().onFocusChanged {
                if (!it.hasFocus && active == index) active = -1
            }, readOnly = busy, label = { Text(label) }, singleLine = true,
                keyboardOptions = if (index == 2) KeyboardOptions(imeAction = ImeAction.Done) else next,
                keyboardActions = if (index == 2) KeyboardActions(onDone = { commit() }) else advance)
            if (active == index && value.isNotBlank()) {
                val matches = remember(fans, index, value) {
                    val query = normalized(value)
                    fans.filter {
                        val part = when (index) { 0 -> it.surname; 1 -> it.name; else -> it.groupCode }
                        normalized(part).contains(query)
                    }.sortedWith(compareBy({ normalized(it.surname) }, { normalized(it.name) }, { it.groupCode }))
                }
                if (matches.isNotEmpty()) LazyColumn(Modifier.fillMaxWidth().heightIn(max = 160.dp)) {
                    items(matches, key = { it.id }) { fan ->
                        Text("${fan.surname} ${fan.name} · ${fan.groupCode.ifEmpty { strings.getString(R.string.without_group) }}",
                            Modifier.fillMaxWidth().clickable(enabled = !busy) {
                                surname = fan.surname
                                name = fan.name
                                group = fan.groupCode
                                selectedFan = fan.id
                                active = -1
                            }.padding(12.dp))
                    }
                }
            }
        }
        Button(onClick = commit, enabled = valid, modifier = Modifier.fillMaxWidth()) { Text(strings.getString(R.string.add)) }
    }
}
