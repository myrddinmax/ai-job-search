package com.anahi.app.domain

import com.anahi.app.data.PlanEntry
import com.anahi.app.data.Routine
import java.time.DayOfWeek
import java.time.LocalDate

/** Días de entrenamiento sugeridos según la frecuencia semanal (con descanso intercalado). */
fun trainingWeekdays(days: Int): List<DayOfWeek> = when (days.coerceIn(1, 7)) {
    1 -> listOf(DayOfWeek.WEDNESDAY)
    2 -> listOf(DayOfWeek.TUESDAY, DayOfWeek.FRIDAY)
    3 -> listOf(DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY, DayOfWeek.FRIDAY)
    4 -> listOf(DayOfWeek.MONDAY, DayOfWeek.TUESDAY, DayOfWeek.THURSDAY, DayOfWeek.FRIDAY)
    5 -> listOf(DayOfWeek.MONDAY, DayOfWeek.TUESDAY, DayOfWeek.WEDNESDAY, DayOfWeek.FRIDAY, DayOfWeek.SATURDAY)
    6 -> DayOfWeek.entries.filter { it != DayOfWeek.SUNDAY }
    else -> DayOfWeek.entries.toList()
}

/** Agenda la rutina en el calendario (rotando sus días) a partir de [start] durante [weeks] semanas. */
fun schedulePlan(routineId: String, r: Routine, start: String, weeks: Int, weekdays: List<DayOfWeek>): List<PlanEntry> {
    if (r.days.isEmpty()) return emptyList()
    val out = mutableListOf<PlanEntry>()
    var d = LocalDate.parse(start); var k = 0
    val end = d.plusWeeks(weeks.toLong())
    while (d.isBefore(end)) {
        if (d.dayOfWeek in weekdays) {
            val i = k % r.days.size
            out += PlanEntry(d.toString(), routineId, i, r.days[i].name); k++
        }
        d = d.plusDays(1)
    }
    return out
}
