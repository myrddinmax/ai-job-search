package com.anahi.app.domain

import com.anahi.app.data.*
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

data class Scheme(var sets: Int, val reps: Int, var rest: Int)
fun schemeFor(goal: String) = when (goal) {
    "fuerza" -> Scheme(4, 5, 150); "hipertrofia" -> Scheme(3, 10, 90); "perder_grasa" -> Scheme(3, 12, 45)
    "recomposicion" -> Scheme(3, 10, 75); else -> Scheme(3, 12, 60)
}

private val CONTRA = mapOf(
    "rodilla" to listOf("squat", "squat_barbell", "lunge", "high_knees", "jumping_jack"),
    "hombro" to listOf("overhead_press", "bench_press", "pull_up", "triceps_overhead", "push_up", "chest_fly"),
    "espalda" to listOf("hinge", "squat_barbell", "kb_swing", "crunch"), "lumbar" to listOf("hinge", "squat_barbell", "kb_swing", "crunch"),
    "muneca" to listOf("push_up", "mountain_climber"), "muñeca" to listOf("push_up", "mountain_climber"),
)
fun blockedMotions(injuries: String): Set<String> {
    val t = injuries.lowercase()
    return CONTRA.filterKeys { t.contains(it) }.values.flatten().toSet()
}

private val SLOTS = mapOf(
    "full" to listOf("piernas", "espalda", "pecho", "gluteos", "hombros", "core", "brazos", "cardio"),
    "upper" to listOf("pecho", "espalda", "hombros", "brazos", "espalda", "pecho", "core", "brazos"),
    "lower" to listOf("piernas", "gluteos", "piernas", "gluteos", "core", "cardio", "piernas", "core"),
)

data class Session(val exercises: List<RoutineExercise>, val estimatedMinutes: Int)

/** Misma lógica que server/src/planner.js → buildSession. */
fun buildSession(
    cat: Catalog, type: String = "full", minutes: Int = 45, equipment: List<String> = emptyList(), goal: String = "mantenimiento",
    level: Int = 2, injuries: String = "", variant: Int = 0, energy: Int = 3, focus: String? = null,
): Session {
    val sc = schemeFor(goal)
    val blocked = blockedMotions(injuries)
    val pool = cat.exercises.filter { cat.canDo(it, equipment) && it.level <= level + 1 && it.motion !in blocked }
    var slots = SLOTS[type] ?: SLOTS.getValue("full")
    if (focus != null) slots = SLOTS[focus] ?: (listOf(focus, focus) + slots)
    if (energy <= 2) { sc.sets = max(2, sc.sets - 1); sc.rest += 15 }
    val perEx = (sc.sets * (sc.reps * 4 + sc.rest)) / 60.0 + 1
    val count = max(3, min(8, ((minutes - 6) / perEx).toInt()))
    val used = mutableSetOf<String>()
    val picks = mutableListOf<RoutineExercise>()
    var i = 0
    while (picks.size < count && i < slots.size * 2) {
        val g = slots[i % slots.size]
        val cands = pool.filter { it.group == g && it.id !in used && "m:" + it.motion !in used }.sortedBy { abs(it.level - level) }
        if (cands.isNotEmpty()) {
            val e = cands[(variant + i) % min(cands.size, 3)]
            used += e.id; used += "m:" + e.motion
            val timed = e.kind == "time"
            picks += RoutineExercise(e.id, e.name, sc.sets, if (timed) (if (goal == "perder_grasa") 40 else 30) else sc.reps, if (timed) 30 else sc.rest, if (timed) "segundos" else "reps")
        }
        i++
    }
    val est = (picks.sumOf { p -> p.sets * ((if (p.unit == "reps") p.reps * 4 else p.reps) + p.rest) / 60.0 } + 6).roundToInt()
    return Session(picks, est)
}

fun generateRoutine(cat: Catalog, p: Profile, days: Int = p.daysPerWeek, minutes: Int = p.minutesPerSession): Routine {
    val d = days.coerceIn(1, 7)
    val split = if (d <= 3) (0 until d).map { "full" to "Cuerpo completo ${"ABC"[it]}" }
    else (listOf("upper" to "Tren superior A", "lower" to "Tren inferior A", "upper" to "Tren superior B", "lower" to "Tren inferior B",
        "full" to "Cuerpo completo", "full" to "Cuerpo completo + cardio", "full" to "Metabólico")).take(d)
    return Routine(
        name = "Plan $d días — ${(GOALS[p.goal]?.label ?: p.goal).lowercase()}",
        source = "reglas", active = true, goal = p.goal, createdAt = System.currentTimeMillis(),
        days = split.mapIndexed { i, (type, name) -> RoutineDay(name, buildSession(cat, type, minutes, p.equipment, p.goal, p.level, p.injuries, i).exercises) },
        notes = if (p.injuries.isNotBlank()) "Se excluyeron ejercicios por: ${p.injuries}. Consultá a un profesional ante dolor." else "",
    )
}

data class Progression(val action: String, val weightKg: Double?, val reps: Int, val reason: String)

/** Doble progresión (igual que el servidor). */
fun suggestProgression(ex: Exercise?, lastSets: List<WorkoutSet>, targetReps: Int): Progression {
    val done = lastSets.filter { it.done }
    if (done.isEmpty()) return Progression("empezar", null, targetReps, "Sin historial: elegí un peso con el que llegues a las repeticiones con 2 de reserva.")
    val w = done.maxOf { it.weightKg }
    val allHit = done.size >= min(lastSets.size, 2) && done.all { it.reps >= targetReps }
    val misses = done.count { it.reps < targetReps - 2 }
    val step = if (ex?.equipment?.any { it.contains("barra") && !it.contains("dominadas") } == true) 2.5 else 1.0
    if (w == 0.0) return if (allHit) Progression("subir", 0.0, targetReps + 2, "Completaste todo: sumá 2 repeticiones o una variante más difícil.")
    else Progression("mantener", 0.0, targetReps, "Consolidá las repeticiones actuales.")
    if (allHit) return Progression("subir", ((w + step) * 2).roundToInt() / 2.0, targetReps, "Completaste todas las series: subí $step kg.")
    if (misses >= 2) return Progression("bajar", (w * 0.95 * 2).roundToInt() / 2.0, targetReps, "Bajá ~5% y priorizá la técnica.")
    return Progression("mantener", w, targetReps, "Mantené el peso hasta completar todas las repeticiones.")
}

data class Readiness(val score: Int, val level: String, val recommendation: String, val notes: List<String>)

fun readiness(sleepHours: Double?, sleepQuality: Int?, energy: Int?, mood: Int?): Readiness {
    var s = 70.0; val notes = mutableListOf<String>()
    if (sleepHours != null) { s += (min(sleepHours, 9.0) - 7) * 8; if (sleepHours < 6) notes += "Dormiste ${fmt(sleepHours)} h: menos de lo recomendado (7-9 h)." }
    if (sleepQuality != null) s += (sleepQuality - 3) * 4
    if (energy != null) { s += (energy - 3) * 8; if (energy <= 2) notes += "Energía baja reportada." }
    if (mood != null) s += (mood - 3) * 3
    val score = s.roundToInt().coerceIn(0, 100)
    val level = if (score >= 75) "alta" else if (score >= 50) "media" else "baja"
    val rec = when (level) {
        "alta" -> "Buen día para entrenar con intensidad normal o intentar progresar cargas."
        "media" -> "Entrená normal pero sin buscar récords; escuchá al cuerpo."
        else -> "Reducí el volumen ~30% (una serie menos por ejercicio), bajá la intensidad 10% o hacé movilidad y caminata. Si te sentís mal, descansá."
    }
    return Readiness(score, level, rec, notes)
}

fun fmt(v: Double): String = if (v % 1.0 == 0.0) v.toInt().toString() else String.format(java.util.Locale.US, "%.1f", v)
