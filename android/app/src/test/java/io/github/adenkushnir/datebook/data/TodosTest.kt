// Tests for to-dos: a new one's day and morning nudge, which ones show (open first, then today's crossed-off ones),
// and when one was done
package io.github.adenkushnir.datebook.data
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Test

// Checks to-dos from adding to crossing off
class TodosTest {
    private val zone = ZoneId.of("America/New_York")
    private val now = LocalDateTime.of(2026, 12, 1, 15, 10).atZone(zone).toInstant().toEpochMilli()
    private val today = LocalDate.of(2026, 12, 1)

    @Test
    fun aDayGetsAMorningNudge() {
        val friday = newTodo(" Return library book ", "2026-12-04", now, zone)
        assertEquals(KIND_TODO, friday.kind)
        assertEquals("Return library book", friday.title)
        assertEquals("2026-12-04", friday.date)
        assertEquals(LocalDateTime.of(2026, 12, 4, 9, 0).atZone(zone).toInstant().toEpochMilli(), friday.nextNudge)
        assertEquals(0L, newTodo("Buy milk", "", now, zone).nextNudge)
        assertEquals(0L, newTodo("Late", "2026-12-01", now, zone).nextNudge)  // 9 AM today has passed
    }

    @Test
    fun openFirstThenDoneToday() {
        val milk = newTodo("Buy milk", "", now - 2000, zone).copy(id = 1)
        val book = newTodo("Return library book", "2026-12-04", now - 1000, zone).copy(id = 2)
        val bank = newTodo("Call the bank", "", now, zone).copy(id = 3, status = FollowUp.DONE,
            time = "2026-12-01T15:10")
        val old = newTodo("Old", "", now, zone).copy(id = 4, status = FollowUp.DONE, time = "2026-11-30T09:00")
        assertEquals(listOf(2L, 1L, 3L), todosToShow(listOf(milk, book, bank, old), today).map { it.id })
        assertEquals("3:10 PM", doneClock(bank))
        assertEquals("", doneClock(milk))
    }
}
