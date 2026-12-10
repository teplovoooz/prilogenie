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
    private val first = GameDay.parse("0001-01-01")
    private val last = GameDay.parse("9999-12-31")
    private val byDate = events.filter { it.gameDate != null }.groupBy { it.gameDate!! }
    private val extraDays = byDate.entries.sortedBy { it.key }.flatMap { (date, games) ->
        List(games.size - 1) { GameDay.parse(date).number }
    }
    fun games(day: GameDay): List<Event> = byDate[day.iso].orEmpty()
    val size = start(last) + maxOf(1, games(last).size)

    private fun start(day: GameDay): Int {
        var low = 0
        var high = extraDays.size
        while (low < high) {
            val mid = (low + high) / 2
            if (extraDays[mid] < day.number) low = mid + 1 else high = mid
        }
        return day.number - first.number + low
    }

    fun index(day: GameDay, id: Long = 0L): Int {
        val safeDay = GameDay(day.number.coerceIn(first.number,last.number))
        return start(safeDay) + games(safeDay).indexOfFirst { it.id == id }.coerceAtLeast(0)
    }

    fun page(index: Int): GamePage {
        var low = first.number
        var high = last.number
        while (low < high) {
            val mid = (low + high + 1) / 2
            if (start(GameDay(mid)) <= index) low = mid else high = mid - 1
        }
        val day = GameDay(low)
        return GamePage(day, games(day).getOrNull(index - start(day)))
    }
}
