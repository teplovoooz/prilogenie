package ru.local.attendance

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import kotlinx.coroutines.async
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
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
        val dark = appearancePreferences().getBoolean("dark_theme",false)
        syncStartupTheme(dark)
        applySystemBars(dark)
        window.setBackgroundDrawableResource(android.R.color.transparent)
        val records = AttendanceDatabase.open(this).records()
        setContent {
            Attendance(records)
        }
    }
    internal fun applySystemBars(dark: Boolean) {
        val color = android.graphics.Color.parseColor(if (dark) "#101419" else "#F4FAFF")
        window.statusBarColor = color
        window.navigationBarColor = color
        androidx.core.view.WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = !dark
            isAppearanceLightNavigationBars = !dark
        }
    }

}

@Composable
internal fun Attendance(db: Records) {
    AttendanceTheme { dark, setDark ->
        val events by remember(db) { db.events() }.collectAsState(initial = null, context = Dispatchers.Main.immediate)
        val loaded = events
        if (loaded == null) {
            Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                Box(contentAlignment = Alignment.Center) {
                    Image(painterResource(R.drawable.startup_logo),
                        contentDescription = null, colorFilter = ColorFilter.tint(MaterialTheme.colorScheme.primary),
                        modifier = Modifier.widthIn(max = 320.dp).fillMaxWidth(.7f))
                }
            }
        } else AttendanceScreens(db, loaded, dark, setDark)
    }
}

@Composable
private fun AttendanceScreens(db: Records, events: List<Event>, dark: Boolean, setDark: (Boolean) -> Unit) {
    val strings = LocalContext.current
    val context = strings
    val timeline = remember(events) { GameTimeline(events) }
    val search = rememberFanSearch(db)
    val pageState = rememberSaveableStateHolder()
    var dayNumber by rememberSaveable { mutableIntStateOf(GameDay.parse(today()).number) }
    var selectedId by rememberSaveable { mutableLongStateOf(0L) }
    var requestedId by rememberSaveable { mutableLongStateOf(0L) }
    var navigation by rememberSaveable { mutableIntStateOf(0) }
    var draft by rememberSaveable { mutableStateOf(false) }
    var legacy by rememberSaveable { mutableLongStateOf(0L) }
    var legacyPicker by rememberSaveable { mutableStateOf(false) }
    var month by rememberSaveable { mutableStateOf(false) }
    var settings by rememberSaveable { mutableStateOf(false) }
    var directory by rememberSaveable { mutableStateOf(false) }
    var removeEvent by rememberSaveable { mutableLongStateOf(0L) }
    var exportName by rememberSaveable { mutableStateOf(false) }
    var exportId by rememberSaveable { mutableLongStateOf(0L) }
    var exportTitle by rememberSaveable { mutableStateOf("") }
    val messages = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val notify: (String) -> Unit = { scope.launch { messages.showSnackbar(it) } }
    fun open(day: GameDay, id: Long = 0L) {
        dayNumber = day.number
        selectedId = id
        legacy = 0
        draft = false
        navigation++
    }
    LaunchedEffect(events, requestedId) {
        events.firstOrNull { it.id == requestedId }?.let {
            open(GameDay.parse(checkNotNull(it.gameDate)),it.id)
            requestedId = 0
        }
    }
    suspend fun create(day: GameDay, title: String, person: Person?) {
        scope.async {
            try {
                val event = Event(title, gameDate = day.iso)
                requestedId = if (person == null) db.insert(event) else db.createWithAttendee(event,person)
                null
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { e }
        }.await()?.let { throw it }
    }
    val export: (Event) -> Unit = { event ->
        exportId = event.id
        exportTitle = event.title
        exportName = true
    }
    val undated = remember(events) { events.filter { it.gameDate == null } }
    val legacyEvent = undated.find { it.id == legacy }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(WordReport.MIME)) { uri ->
        if (uri != null) {
            val id = exportId
            val title = exportTitle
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
    BackHandler(enabled = directory || legacy != 0L || draft) {
        directory = false
        legacy = 0
        draft = false
    }
    Scaffold(containerColor = MaterialTheme.colorScheme.background, snackbarHost = { SnackbarHost(messages) }) { insets ->
        Column(Modifier.fillMaxSize().padding(insets).padding(horizontal = 12.dp)) {
            if (directory) FanDirectory(db,search) { directory = false }
            else {
                Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(strings.getString(R.string.app_name), style = MaterialTheme.typography.headlineSmall)
                        Text("developed by teplovoooz", style = MaterialTheme.typography.bodySmall)
                    }
                    IconButton(onClick = { settings = true }) {
                        Icon(painterResource(R.drawable.ic_settings), contentDescription = strings.getString(R.string.settings))
                    }
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween) {
                    TextButton(onClick = { directory = true }) { Text(strings.getString(R.string.directory)) }
                    BackupMenu(db,notify)
                    TextButton(onClick = { month = true }) { Text(strings.getString(R.string.month)) }
                    TextButton(onClick = { open(GameDay.parse(today())) }) { Text(strings.getString(R.string.today)) }
                }
                key(timeline) {
                    val pager = rememberPagerState(initialPage = timeline.index(GameDay(dayNumber),selectedId)) { timeline.size }
                    val pageIndex = pager.currentPage
                    val current = remember(pageIndex) { timeline.page(pageIndex) }
                    LaunchedEffect(pager, navigation) {
                        val destination = timeline.index(GameDay(dayNumber),selectedId)
                        if (pager.currentPage != destination || pager.isScrollInProgress) pager.scrollToPage(destination)
                        snapshotFlow { pager.settledPage }.collect { index ->
                            val page = timeline.page(index)
                            dayNumber = page.day.number
                            selectedId = page.event?.id ?: 0
                        }
                    }
                    WeekStrip(current.day,timeline) { open(it) }
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(remember(current.day) { displayDate(current.day.iso) }, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                        if (undated.isNotEmpty())
                            TextButton(onClick = { legacyPicker = true }) { Text(strings.getString(R.string.no_date)) }
                        if (legacyEvent == null && current.event != null && !draft)
                            TextButton(onClick = { draft = true }) { Text(strings.getString(R.string.add_another_game)) }
                    }
                    when {
                        legacyEvent != null -> {
                            TextButton(onClick = { legacy = 0 }) { Text(strings.getString(R.string.back)) }
                            key(legacyEvent.id) { GameCard(db,search,legacyEvent,notify,export,{ removeEvent = it.id }) }
                        }
                        draft -> key(current.day) {
                            DraftCard(search,current.day, false, notify, { draft = false }) { title, person ->
                                create(current.day,title,person)
                            }
                        }
                        else -> HorizontalPager(pager, Modifier.weight(1f).testTag("game-pager"),
                            verticalAlignment = Alignment.Top,
                            key = { index -> timeline.page(index).let { it.event?.id?.let { id -> "game-$id" } ?: "day-${it.day.number}" } }) { index ->
                            val page = remember(timeline,index) { timeline.page(index) }
                            val game = page.event
                            if (index != pager.settledPage) {
                                Card(Modifier.fillMaxSize().padding(bottom = 6.dp),
                                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                                    Text(game?.title ?: strings.getString(R.string.empty_day),
                                        Modifier.padding(12.dp), style = MaterialTheme.typography.titleLarge)
                                }
                            } else if (game == null) {
                                DraftCard(search,page.day, true, notify) { title, person -> create(page.day,title,person) }
                            } else pageState.SaveableStateProvider(game.id) {
                                GameCard(db,search,game,notify,export,{ removeEvent = it.id }) {
                                    val games = timeline.games(page.day)
                                    if (games.size > 1) SameDayGames(games,game.id) { open(page.day,it) }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    if (settings) AppearanceDialog(dark, setDark) { settings = false }
    if (month) MonthDialog(GameDay(dayNumber),timeline,{ month = false }) { day, id ->
        month = false
        open(day,id)
    }
    if (legacyPicker) AlertDialog(onDismissRequest = { legacyPicker = false },
        title = { Text(strings.getString(R.string.undated_games)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                undated.forEach { event ->
                    TextButton(onClick = { legacyPicker = false; legacy = event.id; draft = false }) { Text(event.title) }
                }
            }
        }, confirmButton = { TextButton(onClick = { legacyPicker = false }) { Text(strings.getString(R.string.done)) } })
    events.find { it.id == removeEvent }?.let { event ->
        DeleteDialog(strings.getString(R.string.delete_event_question), strings.getString(R.string.delete_event_info, event.title),
            { removeEvent = 0 }) {
            db.deleteEvent(event)
            pageState.removeState(event.id)
        }
    }
    if (exportName) NameDialog(strings.getString(R.string.export_word), strings.getString(R.string.filename), exportTitle.replace(Regex("""[/\\]"""), "_"),
        strings.getString(R.string.choose_folder), { exportName = false }) { value ->
        exportName = false
        try { save.launch(WordReport.filename(value)) }
        catch (e: android.content.ActivityNotFoundException) { notify(strings.getString(R.string.picker_unavailable)) }
    }
}

@Composable
private fun GameCard(db: Records, search: FanSearch, event: Event, notify: (String) -> Unit,
    export: (Event) -> Unit, remove: (Event) -> Unit, navigation: @Composable () -> Unit = {}) {
    val strings = LocalContext.current
    var expanded by rememberSaveable(event.id) { mutableStateOf(true) }
    val size = if (expanded) Modifier.fillMaxSize() else Modifier.fillMaxWidth()
    Card(size.padding(bottom = 6.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        navigation()
        ListItem(
            headlineContent = { Text(event.title, style = MaterialTheme.typography.titleLarge) },
            trailingContent = {
                Text(if (expanded) "−" else "+", Modifier.padding(8.dp))
            },
            modifier = Modifier.clickable(onClickLabel = strings.getString(if (expanded) R.string.collapse_game else R.string.expand_game)) {
                expanded = !expanded
            }
        )
        if (expanded) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                ImportList(db,event.id,event.title,notify)
                TextButton(onClick = { export(event) }) { Text(strings.getString(R.string.export_word)) }
                TextButton(onClick = { remove(event) }, modifier = Modifier.testTag("delete-event-${event.id}")) {
                    Text(strings.getString(R.string.delete_game))
                }
            }
            Box(Modifier.weight(1f).padding(horizontal = 10.dp)) { EventScreen(db,search,event.id,notify) }
        }
    }
}

@Composable
private fun DraftCard(search: FanSearch, day: GameDay, emptyDay: Boolean, notify: (String) -> Unit, cancel: (() -> Unit)? = null,
    save: suspend (String, Person?) -> Unit) {
    val strings = LocalContext.current
    var title by rememberSaveable(stateSaver = TextFieldValue.Saver) { mutableStateOf(TextFieldValue()) }
    val titleFocus = remember { FocusRequester() }
    val shortDate = remember(day) { day.format("dd.MM",java.util.Locale.ROOT) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    suspend fun commit(person: Person?) {
        if (busy) return
        busy = true
        try { save(title.text.trim(), person) }
        finally { busy = false }
    }
    Card(Modifier.fillMaxSize().padding(bottom = 6.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        LazyColumn(Modifier.fillMaxSize().padding(horizontal = 12.dp),
            contentPadding = PaddingValues(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                Text(strings.getString(if (emptyDay) R.string.empty_day else R.string.new_event),
                    style = MaterialTheme.typography.titleLarge)
                OutlinedTextField(title,{ title = it },Modifier.fillMaxWidth().focusRequester(titleFocus),singleLine = true,
                    readOnly = busy,label = { Text(strings.getString(R.string.title_label)) })
                Row {
                    TextButton(enabled = !busy, onClick = {
                        val existing = title.text.trimStart()
                        val text = when {
                            existing == shortDate -> "$shortDate "
                            existing.startsWith("$shortDate ") -> existing
                            else -> "$shortDate $existing"
                        }
                        title = TextFieldValue(text,TextRange(text.length))
                        titleFocus.requestFocus()
                    }) { Text(shortDate) }
                    TextButton(enabled = title.text.isNotBlank() && !busy, onClick = {
                        scope.launch {
                            try { commit(null) }
                            catch (e: CancellationException) { throw e }
                            catch (e: Exception) { notify(strings.getString(R.string.create_event_failed)) }
                        }
                    }) { Text(strings.getString(R.string.save_title)) }
                    if (cancel != null) TextButton(onClick = cancel, enabled = !busy) { Text(strings.getString(R.string.cancel)) }
                }
                PersonForm(search,notify,canSave = title.text.isNotBlank() && !busy) { surname, name, group, fan ->
                    commit(Person(0,surname,name,group,fanId = fan))
                }
            }
        }
    }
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
private fun EventScreen(db: Records, search: FanSearch, id: Long, notify: (String) -> Unit) {
    val strings = LocalContext.current
    val people by remember(db, id) { db.people(id) }.collectAsState(initial = emptyList(), context = Dispatchers.Main.immediate)
    val scope = rememberCoroutineScope()
    var edit by rememberSaveable { mutableLongStateOf(0L) }
    var remove by rememberSaveable { mutableLongStateOf(0L) }
    LazyColumn(Modifier.testTag("attendees"), verticalArrangement = Arrangement.spacedBy(8.dp),
        contentPadding = PaddingValues(bottom = 24.dp)) {
        item {
            PersonForm(search, notify) { surname, name, group, fan ->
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
    search.byId[edit]?.let { fan ->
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
private fun PersonForm(search: FanSearch, notify: (String) -> Unit, canSave: Boolean = true,
    save: suspend (String, String, String, Long) -> Unit) {
    val strings = LocalContext.current
    var surname by rememberSaveable { mutableStateOf("") }
    var name by rememberSaveable { mutableStateOf("") }
    var group by rememberSaveable { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var selectedFan by rememberSaveable { mutableLongStateOf(0L) }
    var active by rememberSaveable { mutableIntStateOf(-1) }
    val valid = canSave && surname.isNotBlank() && name.isNotBlank() && !busy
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
                val matches = fanMatches(search,value,index).orEmpty()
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
