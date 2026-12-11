package ru.local.attendance

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import java.util.Locale

@Composable
private fun DateCell(day: GameDay, text: String, selected: Boolean, count: Int, modifier: Modifier, choose: () -> Unit) {
    val context = LocalContext.current
    val scheme = MaterialTheme.colorScheme
    val date = remember(day) { displayDate(day.iso) }
    val description = context.getString(R.string.calendar_day, date, count)
    Surface(modifier.selectable(selected = selected, role = Role.Button, onClick = choose)
        .semantics { contentDescription = description },
        shape = MaterialTheme.shapes.small,
        color = if (selected) scheme.primaryContainer else scheme.surface,
        contentColor = if (selected) scheme.onPrimaryContainer else scheme.onSurface) {
        Column(Modifier.heightIn(min = 45.dp).padding(vertical = 3.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Text(text, style = MaterialTheme.typography.labelLarge)
            if (count > 0) Text(if (count == 1) "•" else "• $count", color = scheme.primary,
                style = MaterialTheme.typography.labelSmall)
        }
    }
}

@Composable
internal fun WeekStrip(day: GameDay, timeline: GameTimeline, choose: (GameDay) -> Unit) {
    val locale = Locale.forLanguageTag(LocalContext.current.interfaceLanguage())
    val monday = remember(day) { day.monday }
    val labels = remember(monday,locale) { List(7) { monday.plus(it).format("EE d", locale) } }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        repeat(7) { index ->
            val cell = monday.plus(index)
            DateCell(cell, labels[index], cell == day, timeline.games(cell).size, Modifier.weight(1f)) { choose(cell) }
        }
    }
}

@Composable
internal fun SameDayGames(games: List<Event>, eventId: Long, choose: (Long) -> Unit) {
    val strings = LocalContext.current
    val index = games.indexOfFirst { it.id == eventId }
    var menu by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically) {
        TextButton(onClick = { choose(games[index - 1].id) }, enabled = index > 0) {
            Text("‹", Modifier.semantics { contentDescription = strings.getString(R.string.previous_game) })
        }
        Box {
            TextButton(onClick = { menu = true }) { Text(strings.getString(R.string.game_position, index + 1, games.size) + " ▾") }
            if (menu) DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                games.forEach { event ->
                    DropdownMenuItem(text = { Text(event.title) }, onClick = {
                        menu = false
                        choose(event.id)
                    })
                }
            }
        }
        TextButton(onClick = { choose(games[index + 1].id) }, enabled = index < games.lastIndex) {
            Text("›", Modifier.semantics { contentDescription = strings.getString(R.string.next_game) })
        }
    }
}

@Composable
internal fun MonthDialog(selected: GameDay, timeline: GameTimeline, close: () -> Unit,
    choose: (GameDay, Long) -> Unit) {
    val strings = LocalContext.current
    val locale = Locale.forLanguageTag(strings.interfaceLanguage())
    var monthNumber by rememberSaveable { mutableIntStateOf(selected.monthStart.number) }
    val month = GameDay(monthNumber)
    val nextMonth = remember(month) { month.shiftMonth(1) }
    val monthGames = remember(month, nextMonth, timeline) {
        (month.number until nextMonth.number).flatMap { number ->
            val day = GameDay(number)
            timeline.games(day).map { day to it }
        }
    }
    AlertDialog(onDismissRequest = close, title = { Text(strings.getString(R.string.month)) },
        text = {
            LazyColumn(Modifier.heightIn(max = 520.dp)) {
                item {
                    Column {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically) {
                            TextButton(onClick = { monthNumber = month.shiftMonth(-1).number }) {
                                Text("‹", Modifier.semantics { contentDescription = strings.getString(R.string.previous_month) })
                            }
                            Text(month.format("LLLL yyyy", locale), style = MaterialTheme.typography.titleMedium)
                            TextButton(onClick = { monthNumber = nextMonth.number }) {
                                Text("›", Modifier.semantics { contentDescription = strings.getString(R.string.next_month) })
                            }
                        }
                        Row(Modifier.fillMaxWidth()) {
                            repeat(7) { index -> Text(month.monday.plus(index).format("EE",locale), Modifier.weight(1f),
                                style = MaterialTheme.typography.labelSmall, textAlign = androidx.compose.ui.text.style.TextAlign.Center) }
                        }
                        val start = month.monday
                        val dayCount = nextMonth.number - start.number
                        repeat((dayCount + 6) / 7) { week ->
                            Row(Modifier.fillMaxWidth()) {
                                repeat(7) { weekday ->
                                    val day = start.plus(week * 7 + weekday)
                                    if (day.number in month.number until nextMonth.number) {
                                        DateCell(day, day.dayOfMonth.toString(), day == selected, timeline.games(day).size,
                                            Modifier.weight(1f)) { choose(day,0) }
                                    } else Spacer(Modifier.weight(1f))
                                }
                            }
                        }
                    }
                }
                items(monthGames, key = { it.second.id }) { (day, event) ->
                    TextButton(onClick = { choose(day,event.id) }) {
                        Text("${remember(day) { displayDate(day.iso) }} · ${event.title}")
                    }
                }
            }
        }, confirmButton = { TextButton(onClick = close) { Text(strings.getString(R.string.done)) } })
}
