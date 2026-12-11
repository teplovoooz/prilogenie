package ru.local.attendance

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.GregorianCalendar
import java.util.Locale
import java.util.TimeZone

private const val dayMillis = 86_400_000L
private val utc = TimeZone.getTimeZone("UTC")
private fun utcCalendar() = GregorianCalendar(utc).apply { gregorianChange = Date(Long.MIN_VALUE) }

internal data class GameDay(val number: Int) {
    private val instant get() = Date(number * dayMillis)
    private fun calendar() = utcCalendar().apply { time = instant }
    val iso get() = format("yyyy-MM-dd", Locale.ROOT)
    val dayOfMonth get() = calendar().get(Calendar.DAY_OF_MONTH)
    val monday get() = plus(-((calendar().get(Calendar.DAY_OF_WEEK) + 5) % 7))
    val monthStart get() = plus(1 - dayOfMonth)
    fun plus(days: Int) = GameDay(number + days)
    fun shiftMonth(amount: Int): GameDay = fromMillis(monthStart.calendar().apply { add(Calendar.MONTH, amount) }.timeInMillis)
    fun format(pattern: String, locale: Locale): String = SimpleDateFormat(pattern, locale).apply {
        calendar = utcCalendar()
    }.format(instant)

    companion object {
        private fun fromMillis(millis: Long) = GameDay((millis / dayMillis).toInt())
        fun parse(iso: String): GameDay {
            val (year, month, day) = iso.split('-').map(String::toInt)
            return fromMillis(utcCalendar().apply { clear(); set(year, month - 1, day) }.timeInMillis)
        }
    }
}

internal data class GamePage(val day: GameDay, val event: Event?)

internal class GameTimeline(events: List<Event>) {
    private val byDate = events.filter { it.gameDate != null }.groupBy { it.gameDate!! }
        .mapKeys { (date, _) -> GameDay.parse(date).number }
    private val extraDays = byDate.entries.sortedBy { it.key }.flatMap { (day, games) ->
        List(games.size - 1) { day }
    }.toIntArray()
    // The first game uses the date's normal page. Further games each add one page.
    private val extraPages = IntArray(extraDays.size) { offset ->
        extraDays[offset] - firstDay + offset + 1
    }
    fun games(day: GameDay): List<Event> = byDate[day.number].orEmpty()
    val size = lastDay - firstDay + 1 + extraPages.size

    private fun start(day: GameDay): Int = day.number - firstDay + extraDays.countBefore(day.number)

    fun index(day: GameDay, id: Long = 0L): Int {
        val safeDay = GameDay(day.number.coerceIn(firstDay,lastDay))
        return start(safeDay) + games(safeDay).indexOfFirst { it.id == id }.coerceAtLeast(0)
    }

    fun page(index: Int): GamePage {
        val day = GameDay(firstDay + index - extraPages.countBefore(index + 1))
        return GamePage(day, games(day).getOrNull(index - start(day)))
    }

    private fun IntArray.countBefore(value: Int): Int {
        var low = 0
        var high = size
        while (low < high) {
            val mid = (low + high) / 2
            if (this[mid] < value) low = mid + 1 else high = mid
        }
        return low
    }

    private companion object {
        val firstDay = GameDay.parse("0001-01-01").number
        val lastDay = GameDay.parse("9999-12-31").number
    }
}
