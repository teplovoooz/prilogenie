package ru.local.attendance

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val dateInTitle = Regex("""(?<![\d.])(\d{1,2})\.(\d{1,2})(?:\.(\d{4}))?(?![\d.])""")
private fun formatter(pattern: String) = SimpleDateFormat(pattern, Locale.ROOT).apply { isLenient = false }
internal fun today() = formatter("yyyy-MM-dd").format(Date())
internal fun displayDate(iso: String) = iso.split('-').reversed().joinToString(".")

internal fun titleWithGameDate(title: String, iso: String): String {
    val formatted = displayDate(iso)
    val existing = dateInTitle.findAll(title).firstOrNull { dateFromTitle(it.value, iso.take(4)) != null }
    if (existing != null) return title.replaceRange(existing.range, formatted)
    return listOf(title.trimEnd(), formatted).filter { it.isNotBlank() }.joinToString(" ")
}

internal fun dateFromTitle(title: String, defaultYear: String): String? {
    val match = dateInTitle.find(title) ?: return null
    val (day, month, year) = match.destructured
    val iso = "${year.ifEmpty { defaultYear }}-${month.padStart(2,'0')}-${day.padStart(2,'0')}"
    return iso.takeIf { runCatching { formatter("yyyy-MM-dd").parse(it) }.isSuccess }
}
