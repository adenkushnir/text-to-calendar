// To-dos: a plain list of things to do (from the Lists tab, John or the wall), each with an optional day; one with a
// day gets a quiet nudge that morning. A crossed-off to-do stays struck through for the rest of the day (when it was
// done is kept in its time field), then drops off
package io.github.adenkushnir.datebook.data
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
const val KIND_TODO = "todo"
private const val TODO_NUDGE_HOUR = 9  // a to-do with a day is nudged at 9 that morning
private val CLOCK = DateTimeFormatter.ofPattern("h:mm a", Locale.US)

// A new to-do: its words and its day ("2026-12-04", or "" for none); the nudge is booked for 9 AM that day unless it
// has passed
fun newTodo(title: String, day: String, nowMillis: Long, zone: ZoneId): FollowUp {
    val date = runCatching { LocalDate.parse(day.trim()) }.getOrNull()
    val nudge = date?.atTime(TODO_NUDGE_HOUR, 0)?.atZone(zone)?.toInstant()?.toEpochMilli()?.takeIf { it > nowMillis }
        ?: 0L
    return FollowUp(kind = KIND_TODO, title = title.trim(), date = date?.toString().orEmpty(), amount = "",
        sender = "", app = "", conversation = "", status = FollowUp.OPEN, createdAt = nowMillis, nextNudge = nudge,
        nudges = 0)
}

// Cross a to-do off (or bring it back), keeping when it was done so it shows struck through for the rest of the day
suspend fun setTodoDone(dao: DatebookDao, id: Long, done: Boolean, nowMillis: Long = System.currentTimeMillis(),
    zone: ZoneId = ZoneId.systemDefault()) {
    val todo = dao.followUp(id) ?: return
    val at = LocalDateTime.ofInstant(Instant.ofEpochMilli(nowMillis), zone).withSecond(0).withNano(0).toString()
    dao.updateFollowUp(todo.copy(status = if (done) FollowUp.DONE else FollowUp.OPEN, time = if (done) at else ""))
}

// The to-dos to show: open ones (those with a day first, soonest first, then the rest as they came), then the ones
// crossed off today
fun todosToShow(todos: List<FollowUp>, today: LocalDate): List<FollowUp> {
    val open = todos.filter { it.status == FollowUp.OPEN }
        .sortedWith(compareBy({ it.date.isBlank() }, { it.date }, { it.createdAt }))
    val doneToday = todos.filter { it.status == FollowUp.DONE && it.time.startsWith(today.toString()) }
    return open + doneToday
}

// When a crossed-off to-do was done, "3:10 PM" ("" for one still to do)
fun doneClock(todo: FollowUp): String {
    val at = runCatching { LocalDateTime.parse(todo.time) }.getOrNull()
    return if (todo.status == FollowUp.DONE && at != null) at.format(CLOCK) else ""
}
