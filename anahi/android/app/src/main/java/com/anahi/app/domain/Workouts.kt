package com.anahi.app.domain

import com.anahi.app.data.*

/** Último registro de un ejercicio en entrenamientos completados (para progresión de cargas). */
fun lastSetsFor(history: List<Workout>, exerciseId: String): List<WorkoutSet>? =
    history.filter { it.status == "completado" }.sortedByDescending { it.date + it.startedAt.toString().padStart(15, '0') }
        .firstNotNullOfOrNull { w -> w.exercises.firstOrNull { it.exerciseId == exerciseId }?.sets?.takeIf { s -> s.any { it.done } } }

/** Crea los ejercicios de una sesión con series precargadas según la progresión sugerida. */
fun prefillExercises(cat: Catalog, items: List<RoutineExercise>, history: List<Workout>): List<WorkoutExercise> = items.map { re ->
    val ex = cat.exById[re.exerciseId]
    val last = lastSetsFor(history, re.exerciseId)
    val prog = suggestProgression(ex, last ?: emptyList(), re.reps)
    val w = prog.weightKg ?: re.weightKg ?: 0.0
    WorkoutExercise(
        exerciseId = re.exerciseId, name = ex?.name ?: re.name, targetReps = prog.reps, rest = re.rest, unit = re.unit,
        sets = List(re.sets) { WorkoutSet(reps = prog.reps.toDouble(), weightKg = w) },
        note = if (last != null) prog.reason else null,
    )
}

fun newWorkout(cat: Catalog, name: String, items: List<RoutineExercise>, history: List<Workout>, routineId: String? = null, dayIndex: Int? = null, planId: String? = null) = Workout(
    name = name, date = today(), startedAt = System.currentTimeMillis(), routineId = routineId, dayIndex = dayIndex, planId = planId,
    status = "en_curso", exercises = prefillExercises(cat, items, history),
)

/** Volumen total (kg × reps) de las series completadas. */
fun volume(w: Workout) = w.exercises.sumOf { e -> e.sets.filter { it.done }.sumOf { it.reps * it.weightKg } }
fun doneSets(w: Workout) = w.exercises.sumOf { e -> e.sets.count { it.done } }

/** Alternativas compatibles con el equipo disponible (sustitución de ejercicios). */
fun alternativesFor(cat: Catalog, exerciseId: String, equipment: List<String>): List<Exercise> {
    val ex = cat.exById[exerciseId] ?: return emptyList()
    val direct = ex.alternatives.mapNotNull { cat.exById[it] }
    val sameGroup = cat.exercises.filter { it.group == ex.group && it.id != ex.id }
    return (direct + sameGroup).distinctBy { it.id }.sortedByDescending { cat.canDo(it, equipment) }.take(8)
}
