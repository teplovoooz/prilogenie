package ru.local.attendance

import androidx.compose.runtime.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

internal class FanSearch(fans: List<Fan>) {
    val byId = fans.associateBy { it.id }
    private val ordered = fans.map { Entry(it, normalized(it.surname), normalized(it.name), normalized(it.groupCode)) }
        .sortedWith(compareBy({ it.surname }, { it.name }, { it.fan.groupCode }))

    suspend fun find(value: String, field: Int? = null): List<Fan> = withContext(Dispatchers.Default) {
        val query = normalized(value)
        ordered.mapIndexedNotNull { index, item ->
            if (index % 256 == 0) ensureActive()
            val key = when (field) {
                0 -> item.surname
                1 -> item.name
                2 -> item.group
                else -> item.fullName
            }
            item.fan.takeIf { key.contains(query) }
        }
    }

    private data class Entry(val fan: Fan, val surname: String, val name: String, val group: String) {
        val fullName = "$surname $name $group"
    }
}

@Composable
internal fun rememberFanSearch(db: Records): FanSearch {
    val flow = remember(db) { db.fans().map(::FanSearch).flowOn(Dispatchers.Default) }
    return flow.collectAsState(initial = remember { FanSearch(emptyList()) }, context = Dispatchers.Main.immediate).value
}

@Composable
internal fun fanMatches(search: FanSearch, query: String, field: Int? = null): List<Fan>? {
    var matches by remember(search, query, field) { mutableStateOf<List<Fan>?>(null) }
    LaunchedEffect(search, query, field) {
        withContext(Dispatchers.Main.immediate) { matches = search.find(query, field) }
    }
    return matches
}
