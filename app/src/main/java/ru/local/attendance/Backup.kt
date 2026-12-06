package ru.local.attendance

import android.util.JsonReader
import android.util.JsonToken
import android.util.JsonWriter
import java.io.InputStream
import java.io.OutputStream
import java.nio.charset.StandardCharsets

data class Backup(val fans: List<Fan>, val events: List<Event>, val visits: List<Visit>, val matches: List<ImportMatch>) {
    fun validate() {
        fun ids(values: List<Long>): Set<Long> {
            require(values.all { it > 0 && it < Long.MAX_VALUE } && values.distinct().size == values.size)
            return values.toSet()
        }
        val people = ids(fans.map { it.id })
        val games = ids(events.map { it.id })
        ids(visits.map { it.id })
        require(fans.all { it.surname.isNotBlank() && it.name.isNotBlank() })
        require(events.all {
            val date = it.gameDate
            it.title.isNotBlank() && (date == null || (Regex("""\d{4}-\d{2}-\d{2}""").matches(date) &&
                dateFromTitle(displayDate(date),date.take(4)) == date))
        })
        require(visits.all { it.eventId in games && it.fanId in people })
        require(visits.distinctBy { it.eventId to it.fanId }.size == visits.size)
        require(matches.all { it.eventId in games && it.fanId in people && it.sourceKey.isNotEmpty() })
        require(matches.distinctBy { it.eventId to it.sourceKey }.size == matches.size)
    }

    fun write(output: OutputStream) {
        JsonWriter(output.bufferedWriter(Charsets.UTF_8)).use { w ->
            w.beginArray().value("attendance-backup").value(1L)
            w.beginArray()
            fans.forEach { w.beginArray().value(it.id).value(it.surname).value(it.name).value(it.groupCode).endArray() }
            w.endArray().beginArray()
            events.forEach { w.beginArray().value(it.id).value(it.title).value(it.gameDate).endArray() }
            w.endArray().beginArray()
            visits.forEach { w.beginArray().value(it.id).value(it.eventId).value(it.fanId).endArray() }
            w.endArray().beginArray()
            matches.forEach { w.beginArray().value(it.eventId).value(it.sourceKey).value(it.fanId).endArray() }
            w.endArray().endArray()
        }
    }

    companion object {
        fun read(input: InputStream): Backup = JsonReader(input.readerStrict()).use { r ->
            fun number(): Long {
                require(r.peek() == JsonToken.NUMBER)
                return r.nextString().toLong()
            }
            fun string(): String {
                require(r.peek() == JsonToken.STRING)
                return r.nextString()
            }
            fun <T> rows(read: () -> T): List<T> {
                val list = mutableListOf<T>()
                r.beginArray()
                while (r.hasNext()) {
                    r.beginArray()
                    list.add(read())
                    r.endArray()
                }
                r.endArray()
                return list
            }
            r.beginArray()
            require(string() == "attendance-backup" && number() == 1L)
            val fans = rows { val id = number(); Fan.from(string(), string(), string()).copy(id = id) }
            val events = rows {
                val id = number()
                val title = string()
                val date = if (r.peek() == JsonToken.NULL) { r.nextNull(); null } else string()
                Event(title,id,date)
            }
            val visits = rows { val id = number(); Visit(number(),number(),id) }
            val matches = rows { ImportMatch(number(),string(),number()) }
            r.endArray()
            require(r.peek() == JsonToken.END_DOCUMENT)
            Backup(fans,events,visits,matches).also { it.validate() }
        }
    }
}

internal fun InputStream.readerStrict() = java.io.InputStreamReader(this, StandardCharsets.UTF_8.newDecoder())
