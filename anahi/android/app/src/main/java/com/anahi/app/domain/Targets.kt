package com.anahi.app.domain

import com.anahi.app.data.Profile
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.roundToInt

val ACTIVITY = linkedMapOf("sedentario" to 1.2, "ligero" to 1.375, "moderado" to 1.55, "activo" to 1.725, "muy_activo" to 1.9)
val ACTIVITY_NAMES = linkedMapOf("sedentario" to "Sedentaria", "ligero" to "Ligera (1-3 días/sem)", "moderado" to "Moderada (3-5 días/sem)", "activo" to "Activa (6-7 días/sem)", "muy_activo" to "Muy activa")
data class Goal(val kcal: Double, val proteinPerKg: Double, val label: String)
val GOALS = linkedMapOf(
    "perder_grasa" to Goal(-0.2, 2.0, "Pérdida de grasa"), "hipertrofia" to Goal(0.1, 1.8, "Hipertrofia"),
    "fuerza" to Goal(0.05, 1.8, "Fuerza"), "recomposicion" to Goal(-0.1, 2.0, "Recomposición corporal"),
    "mantenimiento" to Goal(0.0, 1.6, "Mantenimiento"),
)

data class Targets(val kcal: Int, val protein: Int, val carbs: Int, val fat: Int, val fiber: Int, val waterMl: Int, val bmr: Int, val tdee: Int)

private fun r10(v: Double) = (v / 10).roundToInt() * 10

/** Mifflin-St Jeor, idéntico a server/src/nutrition.js. */
fun computeTargets(p: Profile, latestWeightKg: Double? = null): Targets {
    val w = latestWeightKg ?: p.weightKg ?: 65.0
    val h = p.heightCm ?: 165.0
    val a = p.age ?: 30
    val bmr = 10 * w + 6.25 * h - 5 * a + if (p.sex == "m") 5 else -161
    val tdee = bmr * (ACTIVITY[p.activity] ?: 1.375)
    val goal = GOALS[p.goal] ?: GOALS.getValue("mantenimiento")
    val kcal = max(r10(tdee * (1 + goal.kcal)), r10(bmr))
    val protein = (w * goal.proteinPerKg).roundToInt()
    val fat = (kcal * 0.27 / 9).roundToInt()
    val carbs = max(0, ((kcal - protein * 4 - fat * 9) / 4.0).roundToInt())
    val fiber = (kcal / 1000.0 * 14).roundToInt()
    val water = ((w * 35) / 50).roundToInt() * 50
    val m = p.targets
    return Targets(
        kcal = m.kcal?.roundToInt() ?: kcal, protein = m.protein?.roundToInt() ?: protein, carbs = m.carbs?.roundToInt() ?: carbs,
        fat = m.fat?.roundToInt() ?: fat, fiber = fiber, waterMl = m.waterMl?.roundToInt() ?: water, bmr = bmr.roundToInt(), tdee = tdee.roundToInt(),
    )
}

data class Bmi(val value: Double, val category: String)
fun bmi(weightKg: Double?, heightCm: Double?): Bmi? {
    if (weightKg == null || heightCm == null || heightCm <= 0) return null
    val v = weightKg / (heightCm / 100).pow(2)
    val cat = when { v < 18.5 -> "bajo peso"; v < 25 -> "rango saludable"; v < 30 -> "sobrepeso"; else -> "obesidad" }
    return Bmi((v * 10).roundToInt() / 10.0, cat)
}
