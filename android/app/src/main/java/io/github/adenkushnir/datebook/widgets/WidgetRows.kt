// What the Lists at a glance widget says: one row for packages on the way, one for the next bill and one for the next
// assignment, each left out when its list is empty, and every thing by list when it's opened up; how big the
// widgets' text is at their size; and when the trains widget next loads
package io.github.adenkushnir.datebook.widgets
import io.github.adenkushnir.datebook.data.FollowUp
import io.github.adenkushnir.datebook.data.Suggestion
import io.github.adenkushnir.datebook.data.followUpDay
import io.github.adenkushnir.datebook.followups.assignmentDue
import io.github.adenkushnir.datebook.lists.LIST_BILLS
import io.github.adenkushnir.datebook.lists.LIST_DUE
import io.github.adenkushnir.datebook.lists.LIST_PACKAGES
import io.github.adenkushnir.datebook.lists.arrivalText
import io.github.adenkushnir.datebook.lists.daysAway
import java.time.LocalDate
private const val HEADER_DP = 60f  // the widget's padding plus its header row
private const val SOON_MILLIS = 30L * 60 * 1000  // how close a train is before the board is checked more often
private const val CLOSE_TICK_MILLIS = 5L * 60 * 1000
private const val TICK_AFTER_MILLIS = 30_000L  // refresh a little after a train leaves

// One row of the widget: the list it opens, the main line, the line under it and the chip on the right (like
// "in 5 days")
data class GlanceRow(val list: String, val main: String, val sub: String, val chip: String)

// The row text size (sp) that fills a widget's height (dp): the rows share the room under the header, from 14 up to
// a cap
fun fillText(heightDp: Float, rows: Int, share: Float, cap: Float): Float {
    return ((heightDp - HEADER_DP) / rows * share).coerceIn(14f, cap)
}

// The trains widget's row text: 4 rows (the train that left and the next 3), up to 22sp
fun trainsText(heightDp: Float): Float {
    return fillText(heightDp, 4, 0.62f, 22f)
}

// The Lists widget's main line text: 3 two-line rows, up to 20sp
fun listsText(heightDp: Float): Float {
    return fillText(heightDp, 3, 0.42f, 20f)
}

// A widget's header text, growing a little with its rows
fun headerText(rowText: Float): Float {
    return (rowText * 0.78f).coerceIn(13f, 16f)
}

// When the trains widget should next load its board: every 5 minutes in the half hour before the next train (and
// just after it leaves), otherwise half an hour before it; 0 when no train is coming
fun nextTickAt(nextDeparture: Long, nowMillis: Long): Long {
    // No train coming: the 15-minute refresh is enough
    if (nextDeparture <= 0) {
        return 0
    }
    val soon = nextDeparture - SOON_MILLIS

    // Close to the train: every 5 minutes until just after it leaves
    if (nowMillis >= soon) {
        return minOf(nowMillis + CLOSE_TICK_MILLIS, nextDeparture + TICK_AFTER_MILLIS)
    }
    return soon
}

// How far away a "yyyy-MM-dd" day is, or a fallback when there's no day
private fun chipFor(date: String, today: LocalDate, fallback: String): String {
    val day = runCatching { LocalDate.parse(date.take(10)) }.getOrNull() ?: return fallback
    return daysAway(day, today)
}

// The widget's rows from the packages on the way (not yet received), the open bills and the open assignments
fun glanceRows(packages: List<Suggestion>, bills: List<FollowUp>, assignments: List<FollowUp>,
    today: LocalDate, noDay: Set<Long> = emptySet()): List<GlanceRow> {
    val rows = mutableListOf<GlanceRow>()
    val soonest = packages.sortedBy { it.start.ifBlank { "9999" } }.firstOrNull()

    // Packages: how many, and when the soonest one arrives
    if (soonest != null) {
        val count = if (packages.size == 1) "1 package on the way" else "${packages.size} packages on the way"
        val known = soonest.id !in noDay  // false when it only said it shipped
        val arrives = arrivalText(soonest, known, today).replaceFirstChar { it.lowercase() }  // "arrives Mon Nov 16"
        rows.add(GlanceRow(LIST_PACKAGES, count, "${soonest.title} · $arrives",
            if (known) chipFor(soonest.start, today, "Soon").replace("Overdue", "Late") else "Soon"))  // late, not owed
    }
    val bill = bills.minByOrNull { it.date.ifBlank { "9999" } }

    // The next bill, with its amount when known
    if (bill != null) {
        val amount = if (bill.amount.isBlank()) "" else " · ${bill.amount}"  // only when known
        val due = followUpDay(bill).ifBlank { "soon" }
        rows.add(GlanceRow(LIST_BILLS, bill.title + amount, "Due $due", chipFor(bill.date, today, "Soon")))
    }
    val assignment = assignments.minByOrNull { it.date.ifBlank { "9999" } + it.time.ifBlank { "99:99" } }

    // The next assignment
    if (assignment != null) {
        rows.add(GlanceRow(LIST_DUE, assignment.title, assignmentDue(assignment, today),
            chipFor(assignment.date, today, "Soon")))
    }
    return rows
}

// One thing in the opened Lists card: its id, the list it's on, its words, the line under them and its chip
data class OpenItem(val id: Long, val list: String, val main: String, val sub: String, val chip: String)

// One list in the opened Lists card: the list, its heading and its things, soonest first
data class OpenSection(val list: String, val name: String, val items: List<OpenItem>)

// Every package on the way, open bill and open assignment for the opened Lists card, as sections (an empty list is
// left out); a package past its day is Late, a bill past its day Overdue
fun openSections(packages: List<Suggestion>, bills: List<FollowUp>, assignments: List<FollowUp>, today: LocalDate,
    noDay: Set<Long> = emptySet()): List<OpenSection> {
    val parcels = packages.sortedBy { it.start.ifBlank { "9999" } }.map {
        val known = it.id !in noDay  // false when it only said it shipped
        OpenItem(it.id, LIST_PACKAGES, it.title, arrivalText(it, known, today),
            if (known) chipFor(it.start, today, "Soon").replace("Overdue", "Late") else "Soon")
    }
    val dues = bills.sortedBy { it.date.ifBlank { "9999" } }.map {
        val amount = if (it.amount.isBlank()) "" else " · ${it.amount}"  // only when known
        OpenItem(it.id, LIST_BILLS, it.title + amount, "Due ${followUpDay(it).ifBlank { "soon" }}",
            chipFor(it.date, today, "Soon"))
    }
    val work = assignments.sortedBy { it.date.ifBlank { "9999" } + it.time.ifBlank { "99:99" } }.map {
        OpenItem(it.id, LIST_DUE, it.title, assignmentDue(it, today), chipFor(it.date, today, "Soon"))
    }
    return listOf(OpenSection(LIST_PACKAGES, "Packages", parcels), OpenSection(LIST_BILLS, "Bills", dues),
        OpenSection(LIST_DUE, "Assignments", work)).filter { it.items.isNotEmpty() }
}

// What the Undo bar says once a thing is ticked off: received, paid or handed in
fun tickedText(item: OpenItem): String {
    // Packages arrive, bills get paid, assignments get handed in
    return when (item.list) {
        LIST_PACKAGES -> "${item.main} marked received"
        LIST_BILLS -> "${item.main.substringBefore(" · ")} marked paid"
        else -> "${item.main} handed in"
    }
}
