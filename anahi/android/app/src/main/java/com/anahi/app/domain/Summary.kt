package com.anahi.app.domain

import com.anahi.app.data.*
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine

data class Totals(val kcal: Double = 0.0, val protein: Double = 0.0, val carbs: Double = 0.0, val fat: Double = 0.0, val fiber: Double = 0.0, val waterMl: Double = 0.0)

data class DailySummary(
    val date: String, val profile: Profile, val targets: Targets, val consumed: Totals, val foods: List<Rec<FoodEntry>>, val water: List<Rec<WaterEntry>>,
    val workouts: List<Rec<Workout>>, val plans: List<Rec<PlanEntry>>, val sleep: SleepEntry?, val mood: MoodEntry?, val readiness: Readiness,
    val weightKg: Double?,
) {
    val remainingProtein get() = targets.protein - consumed.protein
    val remainingKcal get() = targets.kcal - consumed.kcal
    val remainingWater get() = targets.waterMl - consumed.waterMl
    val estimatedShare get() = if (foods.isEmpty()) 0 else foods.count { it.value.estimated } * 100 / foods.size
}

fun totals(foods: List<FoodEntry>, water: List<WaterEntry>) = Totals(
    foods.sumOf { it.kcal }, foods.sumOf { it.protein }, foods.sumOf { it.carbs }, foods.sumOf { it.fat }, foods.sumOf { it.fiber }, water.sumOf { it.ml },
)

fun observeDay(repo: Repository, date: String): Flow<DailySummary> {
    val a = combine(
        repo.profile(), repo.observe(Col.FOOD, FoodEntry.serializer(), date, date), repo.observe(Col.WATER, WaterEntry.serializer(), date, date),
        repo.observe(Col.WORKOUT, Workout.serializer(), date, date), repo.observe(Col.PLAN, PlanEntry.serializer(), date, date),
    ) { p, f, w, wo, pl -> listOf(p, f, w, wo, pl) }
    return combine(a, repo.observe(Col.SLEEP, SleepEntry.serializer(), date, date), repo.observe(Col.MOOD, MoodEntry.serializer(), date, date), repo.observe(Col.BODY, BodyEntry.serializer())) { l, sl, md, body ->
        @Suppress("UNCHECKED_CAST")
        val p = l[0] as Profile; val f = l[1] as List<Rec<FoodEntry>>; val w = l[2] as List<Rec<WaterEntry>>
        @Suppress("UNCHECKED_CAST") val wo = l[3] as List<Rec<Workout>>
        @Suppress("UNCHECKED_CAST") val pl = l[4] as List<Rec<PlanEntry>>
        val lw = body.map { it.value }.filter { it.weightKg != null && it.date <= date }.maxByOrNull { it.date }?.weightKg
        val s = sl.lastOrNull()?.value; val m = md.lastOrNull()?.value
        DailySummary(date, p, computeTargets(p, lw), totals(f.map { it.value }, w.map { it.value }), f, w, wo, pl, s, m,
            readiness(s?.hours, s?.quality, m?.energy, m?.mood), lw ?: p.weightKg)
    }
}

/** Recomendaciones del día basadas en reglas (no médicas). */
fun recommendations(s: DailySummary, cat: Catalog): List<String> {
    val out = mutableListOf<String>()
    if (s.remainingProtein > 20) {
        val best = cat.foods.filter { it.per100.protein >= 12 && it.category != "suplementos" }.sortedByDescending { it.per100.protein / it.per100.kcal }.take(3)
        out += "Te faltan ${s.remainingProtein.toInt()} g de proteína. Opciones: " + best.joinToString { "${it.name.lowercase()} (${it.portion.name}: ${(it.per100.protein * it.portion.grams / 100).toInt()} g)" } + "."
    }
    if (s.remainingWater > 500) out += "Faltan ${fmt(s.remainingWater / 1000)} L de agua para tu meta: un vaso cada hora te deja cerca."
    if (s.remainingKcal < -200) out += "Superaste tu meta calórica. Está bien: priorizá verduras y proteína, sin compensar con ayunos."
    if ((s.sleep?.hours ?: 8.0) < 6) out += "Dormiste poco: hoy priorizá técnica y movilidad."
    if (s.workouts.none { it.value.status == "completado" } && s.readiness.level != "baja") out += "Buen día para moverte: aunque sean 20 minutos, la constancia suma."
    if (out.isEmpty()) out += "¡Vas muy bien hoy! Seguí así. 🌿"
    return out
}
