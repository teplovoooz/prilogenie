package ru.local.attendance

import android.util.Xml
import org.xmlpull.v1.XmlPullParser
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.util.zip.ZipInputStream

private const val fileLimit = 12 * 1024 * 1024

internal fun InputStream.limitedBytes(): ByteArray {
    val result = ByteArrayOutputStream()
    val buffer = ByteArray(8192)
    while (true) {
        val n = read(buffer)
        if (n < 0) break
        if (result.size() + n > fileLimit) throw MessageError(R.string.file_limit)
        result.write(buffer,0,n)
    }
    return result.toByteArray()
}

fun parseRoster(input: InputStream): List<SourceRow> {
    val bytes = input.limitedBytes()
    val rows = if (bytes.size >= 4 && bytes[0] == 80.toByte() && bytes[1] == 75.toByte()) {
        ZipInputStream(bytes.inputStream()).use { zip ->
            var entry = zip.nextEntry
            while (entry != null && entry.name != "word/document.xml") { entry = zip.nextEntry }
            if (entry == null) throw MessageError(R.string.not_word)
            wordRows(zip.limitedBytes())
        }
    } else csvRows(bytes.inputStream().readerStrict().readText().removePrefix("\uFEFF"))
    if (rows.isEmpty()) throw MessageError(R.string.no_roster_rows)
    // Keep an explicit choice scoped to this file and row. Another list may contain
    // a different person with the same name and no group.
    val digest = java.security.MessageDigest.getInstance("SHA-256").digest(bytes)
        .joinToString("") { "%02x".format(it) }
    return rows.mapIndexed { index, row -> row.copy(sourceKey = "$digest:$index") }
}

private fun columnName(value: String) = when (val header = normalized(value)) {
    "last name", "surname" -> "фамилия"
    "first name", "given name" -> "имя"
    "group" -> "группа"
    else -> header
}

private fun csvRows(text: String): List<SourceRow> {
    val delimiter = listOf(';', ',', '\t').maxBy { sep -> text.lineSequence().first().count { it == sep } }
    val records = mutableListOf<List<String>>()
    var fields = mutableListOf<String>()
    val cell = StringBuilder()
    var quoted = false
    var closed = false
    var i = 0
    fun finishCell() { fields.add(tidy(cell.toString())); cell.clear(); closed = false }
    fun finishRow() { finishCell(); if (fields.any { it.isNotEmpty() }) records.add(fields); fields = mutableListOf() }
    while (i < text.length) {
        val c = text[i++]
        when {
            quoted && c == '"' -> if (i < text.length && text[i] == '"') { cell.append('"'); i++ }
                else { quoted = false; closed = true }
            quoted -> cell.append(c)
            c == delimiter -> finishCell()
            c == '\n' || c == '\r' -> { if (c == '\r' && text.getOrNull(i) == '\n') i++; finishRow() }
            c == '"' && cell.isEmpty() && !closed -> quoted = true
            else -> { if (closed || c == '"') throw MessageError(R.string.csv_quotes); cell.append(c) }
        }
    }
    if (quoted) throw MessageError(R.string.csv_unclosed)
    finishRow()
    val headers = records.firstOrNull()?.map(::columnName).orEmpty()
    val columns = listOf("фамилия","имя","группа").map { label ->
        if (headers.count { it == label } != 1) throw MessageError(R.string.csv_headers)
        headers.indexOf(label)
    }
    return records.drop(1).mapIndexed { index, values ->
        val (s,n,g) = columns.map { values.getOrNull(it).orEmpty() }
        SourceRow(s,n,g,values.joinToString(" · "),review = values.size > headers.size, lineNumber = index+2)
    }
}

private fun wordRows(xml: ByteArray): List<SourceRow> {
    val parser = Xml.newPullParser()
    parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES,true)
    parser.setFeature(XmlPullParser.FEATURE_PROCESS_DOCDECL,false)
    parser.setInput(xml.inputStream(),null)
    val word = "http://schemas.openxmlformats.org/wordprocessingml/2006/main"
    val line = StringBuilder()
    val lines = mutableListOf<String>()
    var inTable = false
    fun flush() {
        val s = line.toString().trim()
        if (s.isNotEmpty()) lines.add(s)
        line.clear()
    }
    while (parser.next() != XmlPullParser.END_DOCUMENT) {
        if (parser.namespace != word) continue
        if (parser.eventType == XmlPullParser.START_TAG) when (parser.name) {
            "t" -> line.append(parser.nextText())
            "br","cr" -> flush()
            "tab" -> line.append(' ')
            "tr" -> inTable = true
        }
        if (parser.eventType == XmlPullParser.END_TAG) when (parser.name) {
            "p" -> if (!inTable) flush()
            "tc" -> line.append('\t')
            "tr" -> { flush(); inTable = false }
        }
    }
    flush()
    val rows = mutableListOf<SourceRow>()
    var section = 1
    val heading = Regex("""(\d+)\s+игра""",RegexOption.IGNORE_CASE)
    val groupLine = Regex("""Группа\s+(\S+).*""",RegexOption.IGNORE_CASE)
    val groupToken = Regex("""(?:\p{L}+-)?\d+[\p{L}\d-]*""")
    val tableHeader = lines.indexOfFirst { line ->
        line.split('\t').map(::columnName).containsAll(listOf("фамилия","имя","группа"))
    }
    val rosterLines = if (tableHeader < 0) lines else lines.drop(tableHeader + 1)
    for (original in rosterLines) {
        val text = tidy(original)
        if (text.all { it in "—–-_" }) { section++; continue }
        val game = heading.matchEntire(text)
        if (game != null) { section = game.groupValues[1].toInt(); continue }
        if (text.matches(Regex("""\d{1,2}\.\d{1,2}(\.\d{4})?"""))) continue
        val continuation = groupLine.matchEntire(text)
        if (continuation != null && rows.lastOrNull()?.let { it.section == section && it.group.isEmpty() } == true) {
            val last = rows.removeAt(rows.lastIndex)
            val group = continuation.groupValues[1]
            rows.add(last.copy(group = group,source = last.source+" / "+text,review = true,
                sourceKey = Fan.from(last.surname,last.name,group).identityKey))
            continue
        }
        if ('\t' in original) {
            val parts = original.split('\t').map(::tidy).dropWhile { it in listOf("№","No.") || it.toIntOrNull() != null }
            if (parts.firstOrNull()?.let(::columnName) == "фамилия") continue
            rows.add(SourceRow(parts.getOrNull(0).orEmpty(),parts.getOrNull(1).orEmpty(),
                parts.getOrNull(2).orEmpty(),text,section,parts.size !in 2..3))
            continue
        }
        val words = text.replace(',', ' ').split(Regex("""\s+"""))
        val group = words.drop(2).firstOrNull { groupToken.matches(it) }.orEmpty()
        rows.add(SourceRow(words.first(),words.getOrNull(1).orEmpty(),group,text,section,
            words.size != (if (group.isEmpty()) 2 else 3)))
    }
    return rows
}
