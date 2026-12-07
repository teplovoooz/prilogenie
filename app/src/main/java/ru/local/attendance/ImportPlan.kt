package ru.local.attendance

data class SourceRow(val surname: String, val name: String, val group: String, val source: String, val section: Int = 1,
    val review: Boolean = false, val sourceKey: String = Fan.from(surname,name,group).identityKey, val lineNumber: Int? = null) {
    val card = Fan.from(surname,name,group)
}
const val SKIP = 0L
const val CREATE = Long.MIN_VALUE
data class PlannedRow(val row: SourceRow, val candidates: List<Fan>, val target: Long?, val already: Boolean, val repeated: Boolean)
data class ImportPlan(val entries: List<PlannedRow>, val cards: Int, val marks: Int) {
    val ready get() = entries.isNotEmpty() && entries.all { it.target != null }
}

fun planImport(rows: List<SourceRow>, choices: Map<Int,Long>, fans: List<Fan>, visited: Set<Long>,
    remembered: List<ImportMatch>): ImportPlan {
    fun nameKey(f: Fan) = normalized(f.surname) to normalized(f.name)
    val byName = fans.groupBy(::nameKey).mapValues { it.value.toMutableList() }.toMutableMap()
    val byId = fans.associateBy { it.id }.toMutableMap()
    val seen = visited.toMutableSet()
    val resolved = remembered.associate { it.sourceKey to it.fanId }.toMutableMap()
    val inFile = mutableMapOf<String,Long>()
    var cards = 0
    val entries = rows.mapIndexed { i, row ->
        val card = row.card
        val candidates = byName.getOrPut(nameKey(card)) { mutableListOf() }
        val previous = resolved[row.sourceKey] ?: inFile[card.identityKey]
        val priorCard = byId[previous]
        val options = if (priorCard != null && priorCard !in candidates) candidates + priorCard else candidates.toList()
        val exact = options.filter { it.identityKey == card.identityKey }
        val choice = choices[i]
        val target = when {
            choice == SKIP -> SKIP
            choice == null && previous != null -> previous
            card.name.isBlank() || card.surname.isBlank() -> null
            choice == CREATE -> -(i+1L)
            choice != null -> choice.takeIf { id -> options.any { it.id == id } || id == previous }
            row.review -> null
            card.groupCode.isNotEmpty() && exact.size == 1 -> exact.single().id
            options.isEmpty() -> -(i+1L)
            else -> null
        }
        val already = target in visited
        var repeated = false
        if (target != null && target != SKIP) {
            if (target == -(i+1L)) {
                val newCard = card.copy(id = target)
                candidates.add(newCard)
                byId[target] = newCard
                cards++
            }
            resolved[row.sourceKey] = target
            inFile[card.identityKey] = target
            repeated = !seen.add(target) && !already
        }
        PlannedRow(row,options,target,already,repeated)
    }
    return ImportPlan(entries,cards,seen.size-visited.size)
}
