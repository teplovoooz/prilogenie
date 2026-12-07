package ru.local.attendance

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private suspend fun fileAction(strings: android.content.Context, notify: (String) -> Unit, work: suspend () -> Unit) {
    try { work() } catch (e: CancellationException) { throw e }
    catch (e: Exception) { notify(strings.getString(R.string.operation_failed, e.description(strings, R.string.check_file))) }
}

@Composable
internal fun BackupMenu(db: Records, notify: (String) -> Unit) {
    val strings = LocalContext.current
    val resolver = LocalContext.current.contentResolver
    val scope = rememberCoroutineScope()
    var menu by remember { mutableStateOf(false) }
    var restore by remember { mutableStateOf<Backup?>(null) }
    var busy by remember { mutableStateOf(false) }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) scope.launch {
            fileAction(strings, notify) {
                withContext(Dispatchers.IO) {
                    val copy = db.backup()
                    requireNotNull(resolver.openOutputStream(uri,"wt")).use(copy::write)
                }
                notify(strings.getString(R.string.backup_saved))
            }
        }
    }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            fileAction(strings, notify) {
                restore = withContext(Dispatchers.IO) {
                    requireNotNull(resolver.openInputStream(uri)).use(Backup::read)
                }
            }
        }
    }
    Box {
        TextButton(onClick = { menu = true }) { Text(strings.getString(R.string.backups)) }
        DropdownMenu(menu,{menu = false}) {
            DropdownMenuItem(text = { Text(strings.getString(R.string.save_backup)) },onClick = {
                menu = false; save.launch(strings.getString(R.string.backup_filename, today()))
            })
            DropdownMenuItem(text = { Text(strings.getString(R.string.restore_backup)) },onClick = {
                menu = false; open.launch(arrayOf("*/*"))
            })
        }
    }
    restore?.let { copy ->
        AlertDialog(onDismissRequest = { if (!busy) restore = null }, title = { Text(strings.getString(R.string.restore_question)) },
            text = { Text(strings.getString(R.string.restore_details, copy.fans.size, copy.events.size, copy.visits.size)) },
            confirmButton = { TextButton(enabled = !busy,onClick = {
                busy = true
                scope.launch {
                    try {
                        fileAction(strings, notify) { db.restore(copy); restore = null; notify(strings.getString(R.string.restored)) }
                    } finally { busy = false }
                }
            }) { Text(strings.getString(R.string.restore)) } },
            dismissButton = { TextButton(enabled = !busy,onClick = { restore = null }) { Text(strings.getString(R.string.cancel)) } })
    }
}

@Composable
internal fun ImportList(db: Records, eventId: Long, title: String, notify: (String) -> Unit) {
    val strings = LocalContext.current
    val resolver = LocalContext.current.contentResolver
    val scope = rememberCoroutineScope()
    var source by remember { mutableStateOf<List<SourceRow>?>(null) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            fileAction(strings, notify) {
                source = withContext(Dispatchers.IO) {
                    requireNotNull(resolver.openInputStream(uri)).use(::parseRoster)
                }
            }
        }
    }
    TextButton(onClick = { launcher.launch(arrayOf("*/*")) }) { Text(strings.getString(R.string.import_list)) }
    source?.let { rows -> ImportPreview(db,eventId,title,rows,{ source = null },notify) }
}

@Composable
internal fun ImportPreview(db: Records, id: Long, title: String, source: List<SourceRow>, close: () -> Unit, notify: (String) -> Unit) {
    val strings = LocalContext.current
    val sections = remember(source) { source.map { it.section }.distinct() }
    var section by remember { mutableStateOf(sections.singleOrNull()) }
    var sectionMenu by remember { mutableStateOf(false) }
    var rows by remember(section) { mutableStateOf(source.filter { it.section == section }) }
    var choices by remember(section) { mutableStateOf(emptyMap<Int,Long>()) }
    var revision by remember { mutableIntStateOf(0) }
    var error by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    Dialog(onDismissRequest = { if (!busy) close() },properties = DialogProperties(usePlatformDefaultWidth = false)) {
        var plan by remember(rows,choices) { mutableStateOf<ImportPlan?>(null) }
        LaunchedEffect(rows,choices,revision) {
            try { plan = db.preview(id,rows,choices) }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { error = strings.getString(R.string.database_read_failed) }
        }
        Surface(modifier = Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize().padding(16.dp)) {
                Text(strings.getString(R.string.import_title, title),style = MaterialTheme.typography.titleLarge)
                if (sections.size > 1) Box {
                    TextButton(onClick = { sectionMenu = true },enabled = !busy) {
                        Text(section?.let { strings.getString(R.string.section_game, it) } ?: strings.getString(R.string.choose_game))
                    }
                    DropdownMenu(sectionMenu,{sectionMenu = false}) {
                        sections.forEach { n -> DropdownMenuItem(text = { Text(strings.getString(R.string.game_number, n)) },onClick = { section = n; sectionMenu = false }) }
                    }
                }
                val result = plan
                if (result != null && section != null) {
                    Text(strings.getString(R.string.import_counts, result.cards, result.marks))
                    Text(strings.getString(R.string.review_count, result.entries.count { it.target == null }))
                }
                if (error.isNotEmpty()) Text(error,color = MaterialTheme.colorScheme.error)
                LazyColumn(Modifier.weight(1f)) {
                    itemsIndexed(result?.entries.orEmpty()) { index,entry ->
                        var menu by remember { mutableStateOf(false) }
                        var editing by remember { mutableStateOf(false) }
                        Text(entry.row.lineNumber?.let { strings.getString(R.string.csv_row,it,entry.row.source) } ?: entry.row.source,style = MaterialTheme.typography.bodySmall)
                        val selected = entry.candidates.find { it.id == entry.target }
                        val card = selected ?: entry.row.card
                        Text("${card.surname} ${card.name} · ${card.groupCode.ifEmpty { strings.getString(R.string.without_group) }}")
                        Text(when {
                            entry.target == null -> strings.getString(R.string.review_needed)
                            entry.target == SKIP -> strings.getString(R.string.skip_row)
                            entry.already -> strings.getString(R.string.already_marked)
                            entry.repeated -> strings.getString(R.string.repeated_row)
                            else -> strings.getString(R.string.add_mark)
                        })
                        Row {
                            Box {
                                TextButton(onClick = { menu = true },enabled = !busy) { Text(strings.getString(R.string.choose_action)) }
                                DropdownMenu(menu,{menu = false}) {
                                    fun choose(value: Long) { choices = choices + (index to value); menu = false }
                                    entry.candidates.forEach { f ->
                                        DropdownMenuItem(text = { Text("${f.surname} ${f.name} · ${f.groupCode.ifEmpty { strings.getString(R.string.without_group) }} (№ ${kotlin.math.abs(f.id)})") },
                                            onClick = { choose(f.id) })
                                    }
                                    if (entry.row.name.isNotBlank() && entry.row.surname.isNotBlank() &&
                                        (entry.target == null || entry.candidates.none { it.identityKey == entry.row.card.identityKey })) {
                                        DropdownMenuItem(text = { Text(strings.getString(R.string.create_card)) },onClick = { choose(CREATE) })
                                    }
                                    DropdownMenuItem(text = { Text(strings.getString(R.string.skip)) },onClick = { choose(SKIP) })
                                }
                            }
                            TextButton(onClick = { editing = true },enabled = !busy) { Text(strings.getString(R.string.edit_row)) }
                        }
                        if (editing) EditImportRow(entry.row,{ editing = false }) { updated ->
                            rows = rows.toMutableList().also { it[index] = updated }
                            choices = choices.filterKeys { it < index }
                            editing = false
                        }
                        HorizontalDivider()
                    }
                }
                Row(horizontalArrangement = Arrangement.SpaceBetween,modifier = Modifier.fillMaxWidth()) {
                    TextButton(onClick = close,enabled = !busy) { Text(strings.getString(R.string.cancel)) }
                    Button(enabled = !busy && result?.ready == true,onClick = {
                        if (result != null) {
                            busy = true
                            scope.launch {
                                try {
                                    db.applyImport(id,rows,choices,result)
                                    close()
                                    notify(strings.getString(R.string.import_complete, result.marks))
                                } catch (e: CancellationException) { throw e }
                                catch (e: Exception) { error = e.description(strings, R.string.import_error); revision++ }
                                finally { busy = false }
                            }
                        }
                    }) { Text(strings.getString(R.string.confirm_import)) }
                }
            }
        }
    }
}

@Composable
private fun EditImportRow(row: SourceRow,close: () -> Unit,save: (SourceRow) -> Unit) {
    val strings = LocalContext.current
    var s by remember { mutableStateOf(row.surname) }
    var n by remember { mutableStateOf(row.name) }
    var g by remember { mutableStateOf(row.group) }
    AlertDialog(onDismissRequest = close,title = { Text(strings.getString(R.string.review_row)) },text = {
        Column {
            Text(row.lineNumber?.let { strings.getString(R.string.csv_row,it,row.source) } ?: row.source)
            OutlinedTextField(s,{s=it},label={Text(strings.getString(R.string.last_name))},singleLine=true)
            OutlinedTextField(n,{n=it},label={Text(strings.getString(R.string.first_name))},singleLine=true)
            OutlinedTextField(g,{g=it},label={Text(strings.getString(R.string.group_label))},singleLine=true)
        }
    },confirmButton = { TextButton(enabled=s.isNotBlank() && n.isNotBlank(),onClick={save(row.copy(surname=s,name=n,group=g,review=false))}) {Text(strings.getString(R.string.apply))} },
    dismissButton = { TextButton(onClick=close) {Text(strings.getString(R.string.cancel))} })
}
