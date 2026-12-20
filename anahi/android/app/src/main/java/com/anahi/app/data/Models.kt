package com.anahi.app.data

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** JSON compartido: tolera campos desconocidos (el servidor y la web pueden agregar campos). */
val AppJson = Json {
    ignoreUnknownKeys = true
    explicitNulls = false
    encodeDefaults = true
    coerceInputValues = true
    isLenient = true
}

object Col {
    const val PROFILE = "profile"; const val ROUTINE = "routine"; const val PLAN = "plan"; const val WORKOUT = "workout"
    const val FOOD = "food"; const val WATER = "water"; const val BODY = "body"; const val SLEEP = "sleep"; const val MOOD = "mood"
    const val PHOTO = "photo"; const val COACH_MESSAGE = "coach_message"; const val COACH_MEMORY = "coach_memory"; const val CUSTOM_EXERCISE = "custom_exercise"
    val ALL = listOf(PROFILE, ROUTINE, PLAN, WORKOUT, FOOD, WATER, BODY, SLEEP, MOOD, PHOTO, COACH_MESSAGE, COACH_MEMORY, CUSTOM_EXERCISE)
}

@Serializable
data class ManualTargets(val kcal: Double? = null, val protein: Double? = null, val carbs: Double? = null, val fat: Double? = null, val waterMl: Double? = null)

@Serializable
data class Profile(
    val name: String = "",
    val age: Int? = null,
    val sex: String = "f",
    val heightCm: Double? = null,
    val weightKg: Double? = null,
    val activity: String = "ligero",
    val goal: String = "mantenimiento",
    val level: Int = 2,
    val location: String = "casa",
    val equipment: List<String> = emptyList(),
    val daysPerWeek: Int = 3,
    val minutesPerSession: Int = 45,
    val injuries: String = "",
    val dietPreferences: String = "",
    val restrictions: List<String> = emptyList(),
    val targets: ManualTargets = ManualTargets(),
    val timezone: String? = null,
)

@Serializable
data class RoutineExercise(val exerciseId: String, val name: String? = null, val sets: Int = 3, val reps: Int = 10, val rest: Int = 90, val unit: String = "reps", val weightKg: Double? = null)

@Serializable
data class RoutineDay(val name: String, val exercises: List<RoutineExercise> = emptyList())

@Serializable
data class Routine(val name: String, val notes: String = "", val days: List<RoutineDay> = emptyList(), val source: String = "manual", val active: Boolean = false, val goal: String? = null, val createdAt: Long = 0)

@Serializable
data class PlanEntry(val date: String, val routineId: String, val dayIndex: Int = 0, val name: String = "", val done: Boolean = false)

@Serializable
data class WorkoutSet(val reps: Double = 0.0, val weightKg: Double = 0.0, val done: Boolean = false)

@Serializable
data class WorkoutExercise(val exerciseId: String? = null, val name: String? = null, val targetReps: Int = 10, val rest: Int = 90, val unit: String = "reps", val sets: List<WorkoutSet> = emptyList(), val note: String? = null)

@Serializable
data class Workout(
    val name: String,
    val date: String,
    val startedAt: Long = 0,
    val endedAt: Long? = null,
    val durationSec: Long = 0,
    val routineId: String? = null,
    val dayIndex: Int? = null,
    val planId: String? = null,
    val status: String = "en_curso", // en_curso | pausado | completado
    val exercises: List<WorkoutExercise> = emptyList(),
    val notes: String = "",
    val source: String = "app",
    val currentIndex: Int = 0,
)

@Serializable
data class FoodEntry(
    val date: String, val time: String = "", val meal: String = "snack", val name: String,
    val grams: Double? = null, val kcal: Double = 0.0, val protein: Double = 0.0, val carbs: Double = 0.0, val fat: Double = 0.0, val fiber: Double = 0.0,
    val source: String = "manual", val estimated: Boolean = false, val barcode: String? = null, val foodId: String? = null,
)

@Serializable
data class WaterEntry(val date: String, val time: String = "", val ml: Double)

@Serializable
data class BodyEntry(
    val date: String, val weightKg: Double? = null, val bodyFatPct: Double? = null, val waistCm: Double? = null, val hipCm: Double? = null,
    val chestCm: Double? = null, val armCm: Double? = null, val thighCm: Double? = null, val notes: String? = null, val source: String? = null,
)

@Serializable
data class SleepEntry(val date: String, val hours: Double, val quality: Int? = null, val source: String? = null)

@Serializable
data class MoodEntry(val date: String, val mood: Int? = null, val energy: Int? = null, val notes: String? = null)

@Serializable
data class PhotoEntry(val date: String, val file: String, val label: String = "frente", val note: String = "", val weightKg: Double? = null)

@Serializable
data class CoachAction(val tool: String, val ok: Boolean = true)

@Serializable
data class CoachMessage(val date: String, val role: String, val text: String, val hasImage: Boolean = false, val at: Long = 0, val actions: List<CoachAction> = emptyList())

@Serializable
data class CoachMemory(val text: String, val date: String = "")

/** Registro tipado con su id y marca de tiempo. */
data class Rec<T>(val id: String, val value: T, val updatedAt: Long)
