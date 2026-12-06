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

private suspend fun fileAction(notify: (String) -> Unit, work: suspend () -> Unit) {
    try { work() } catch (e: CancellationException) { throw e }
    catch (e: Exception) { notify("Операция не выполнена: " + (e.localizedMessage ?: "проверьте файл")) }
}

@Composable
internal fun BackupMenu(db: Records, notify: (String) -> Unit) {
    val resolver = LocalContext.current.contentResolver
    val scope = rememberCoroutineScope()
    var menu by remember { mutableStateOf(false) }
    var restore by remember { mutableStateOf<Backup?>(null) }
    var busy by remember { mutableStateOf(false) }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) scope.launch {
            fileAction(notify) {
                withContext(Dispatchers.IO) {
                    val copy = db.backup()
                    requireNotNull(resolver.openOutputStream(uri,"wt")).use(copy::write)
                }
                notify("Резервная копия сохранена")
            }
        }
    }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            fileAction(notify) {
                restore = withContext(Dispatchers.IO) {
                    requireNotNull(resolver.openInputStream(uri)).use(Backup::read)
                }
            }
        }
    }
    Box {
        TextButton(onClick = { menu = true }) { Text("Копии") }
        DropdownMenu(menu,{menu = false}) {
            DropdownMenuItem(text = { Text("Сохранить резервную копию") },onClick = {
                menu = false; save.launch("Посещаемость-${today()}.json")
            })
            DropdownMenuItem(text = { Text("Восстановить из копии") },onClick = {
                menu = false; open.launch(arrayOf("*/*"))
            })
        }
    }
    restore?.let { copy ->
        AlertDialog(onDismissRequest = { if (!busy) restore = null }, title = { Text("Восстановить из копии?") },
            text = { Text("Текущая база будет полностью заменена. В файле: болельщиков — ${copy.fans.size}, игр — ${copy.events.size}, отметок — ${copy.visits.size}.") },
            confirmButton = { TextButton(enabled = !busy,onClick = {
                busy = true
                scope.launch {
                    try {
                        fileAction(notify) { db.restore(copy); restore = null; notify("База восстановлена") }
                    } finally { busy = false }
                }
            }) { Text("Восстановить") } },
            dismissButton = { TextButton(enabled = !busy,onClick = { restore = null }) { Text("Отмена") } })
    }
}

@Composable
internal fun ImportList(db: Records, eventId: Long, title: String, notify: (String) -> Unit) {
    val resolver = LocalContext.current.contentResolver
    val scope = rememberCoroutineScope()
    var source by remember { mutableStateOf<List<SourceRow>?>(null) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            fileAction(notify) {
                source = withContext(Dispatchers.IO) {
                    requireNotNull(resolver.openInputStream(uri)).use(::parseRoster)
                }
            }
        }
    }
    TextButton(onClick = { launcher.launch(arrayOf("*/*")) }) { Text("Импорт списка") }
    source?.let { rows -> ImportPreview(db,eventId,title,rows,{ source = null },notify) }
}

@Composable
internal fun ImportPreview(db: Records, id: Long, title: String, source: List<SourceRow>, close: () -> Unit, notify: (String) -> Unit) {
    val sections = remember(source) { source.map { it.section }.distinct() }
    var section by remember { mutableStateOf(sections.singleOrNull()) }
    var sectionMenu by remember { mutableStateOf(false) }
    var rows by remember(section) { mutableStateOf(source.filter { it.section == section }) }
    var choices by remember(section) { mutableStateOf(emptyMap<Int,Long>()) }
    var plan by remember(rows,choices) { mutableStateOf<ImportPlan?>(null) }
    var revision by remember { mutableIntStateOf(0) }
    var error by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(rows,choices,revision) {
        try { plan = db.preview(id,rows,choices) }
        catch (e: CancellationException) { throw e }
        catch (e: Exception) { error = "Не удалось прочитать базу" }
    }
    Dialog(onDismissRequest = { if (!busy) close() },properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(modifier = Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize().padding(16.dp)) {
                Text("Импорт в «$title»",style = MaterialTheme.typography.titleLarge)
                if (sections.size > 1) Box {
                    TextButton(onClick = { sectionMenu = true },enabled = !busy) {
                        Text(section?.let { "Раздел файла: игра $it" } ?: "Выберите игру из файла")
                    }
                    DropdownMenu(sectionMenu,{sectionMenu = false}) {
                        sections.forEach { n -> DropdownMenuItem(text = { Text("Игра $n") },onClick = { section = n; sectionMenu = false }) }
                    }
                }
                val result = plan
                if (result != null && section != null) {
                    Text("Новых карточек: ${result.cards} · Новых отметок: ${result.marks}")
                    Text("Требуют проверки: ${result.entries.count { it.target == null }}")
                }
                if (error.isNotEmpty()) Text(error,color = MaterialTheme.colorScheme.error)
                LazyColumn(Modifier.weight(1f)) {
                    itemsIndexed(result?.entries.orEmpty()) { index,entry ->
                        var menu by remember { mutableStateOf(false) }
                        var editing by remember { mutableStateOf(false) }
                        Text(entry.row.source,style = MaterialTheme.typography.bodySmall)
                        val selected = entry.candidates.find { it.id == entry.target }
                        val card = selected ?: entry.row.card
                        Text("${card.surname} ${card.name} · ${card.groupCode.ifEmpty { "без группы" }}")
                        Text(when {
                            entry.target == null -> "Нужно проверить"
                            entry.target == SKIP -> "Пропустить строку"
                            entry.already -> "Уже отмечен на этой игре"
                            entry.repeated -> "Повтор строки в этом списке"
                            else -> "Добавить отметку"
                        })
                        Row {
                            Box {
                                TextButton(onClick = { menu = true },enabled = !busy) { Text("Выбрать действие") }
                                DropdownMenu(menu,{menu = false}) {
                                    fun choose(value: Long) { choices = choices + (index to value); menu = false }
                                    entry.candidates.forEach { f ->
                                        DropdownMenuItem(text = { Text("${f.surname} ${f.name} · ${f.groupCode.ifEmpty { "без группы" }} (№ ${kotlin.math.abs(f.id)})") },
                                            onClick = { choose(f.id) })
                                    }
                                    if (entry.row.name.isNotBlank() && entry.row.surname.isNotBlank() &&
                                        (entry.target == null || entry.candidates.none { it.identityKey == entry.row.card.identityKey })) {
                                        DropdownMenuItem(text = { Text("Создать новую карточку") },onClick = { choose(CREATE) })
                                    }
                                    DropdownMenuItem(text = { Text("Пропустить") },onClick = { choose(SKIP) })
                                }
                            }
                            TextButton(onClick = { editing = true },enabled = !busy) { Text("Исправить строку") }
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
                    TextButton(onClick = close,enabled = !busy) { Text("Отмена") }
                    Button(enabled = !busy && result?.ready == true,onClick = {
                        if (result != null) {
                            busy = true
                            scope.launch {
                                try {
                                    db.applyImport(id,rows,choices,result)
                                    close()
                                    notify("Импорт завершён. Новых отметок: ${result.marks}")
                                } catch (e: CancellationException) { throw e }
                                catch (e: Exception) { error = e.localizedMessage ?: "Ошибка импорта"; revision++ }
                                finally { busy = false }
                            }
                        }
                    }) { Text("Подтвердить импорт") }
                }
            }
        }
    }
}

@Composable
private fun EditImportRow(row: SourceRow,close: () -> Unit,save: (SourceRow) -> Unit) {
    var s by remember { mutableStateOf(row.surname) }
    var n by remember { mutableStateOf(row.name) }
    var g by remember { mutableStateOf(row.group) }
    AlertDialog(onDismissRequest = close,title = { Text("Проверка строки") },text = {
        Column {
            Text(row.source)
            OutlinedTextField(s,{s=it},label={Text("Фамилия")},singleLine=true)
            OutlinedTextField(n,{n=it},label={Text("Имя")},singleLine=true)
            OutlinedTextField(g,{g=it},label={Text("Группа")},singleLine=true)
        }
    },confirmButton = { TextButton(enabled=s.isNotBlank() && n.isNotBlank(),onClick={save(row.copy(surname=s,name=n,group=g,review=false))}) {Text("Применить")} },
    dismissButton = { TextButton(onClick=close) {Text("Отмена")} })
}
