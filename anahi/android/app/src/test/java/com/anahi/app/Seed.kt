package com.anahi.app

import com.anahi.app.data.*
import com.anahi.app.domain.*

/** Datos de ejemplo (ficticios) para pruebas visuales: 3 semanas de uso. */
object Seed {
    suspend fun fill(app: AnahiApp) {
        val repo = app.repo; val cat = app.catalog
        val p = Profile(name = "Dahiana", age = 28, sex = "f", heightCm = 162.0, weightKg = 61.2, activity = "moderado", goal = "recomposicion",
            level = 2, location = "casa", equipment = listOf("mancuernas", "banda", "banco"), daysPerWeek = 4, minutesPerSession = 45, dietPreferences = "comida paraguaya")
        repo.saveProfile(p)
        val r = generateRoutine(cat, p)
        val rid = repo.put(Col.ROUTINE, Routine.serializer(), r, "rutina-1")
        val t = today()
        val start = t.plusDays(-21)
        for (pe in schedulePlan(rid, r, start, 6, trainingWeekdays(4))) repo.put(Col.PLAN, PlanEntry.serializer(), pe.copy(done = pe.date < t))
        val foods = listOf("chipa_almidon" to "desayuno", "huevo_entero_cocido" to "desayuno", "arroz_blanco_cocido" to "almuerzo", "banana" to "merienda")
        for (i in 0..20) {
            val d = start.plusDays(i.toLong())
            repo.put(Col.BODY, BodyEntry.serializer(), BodyEntry(d, weightKg = r1(61.2 - i * 0.06 + (i % 3) * 0.1), waistCm = if (i % 7 == 0) 74.0 - i * 0.1 else null), "b$i")
            for ((fid, meal) in foods) {
                val f = cat.foods.first { it.id == fid }
                repo.addFood(fromPer100(f.name, f.per100, f.portion.grams * (1 + (i % 3) * 0.3), "base", foodId = f.id).toEntry(d, meal, "12:00"))
            }
            repo.addFood(FoodEntry(d, "20:30", "cena", "Pollo a la plancha con ensalada", 280.0, 420.0, 52.0, 12.0, 17.0, 4.0, "foto_ia", estimated = true))
            repo.addWater(1500.0 + (i % 4) * 250, d)
            repo.upsertSleep(6.0 + (i % 4) * 0.6, 3 + i % 2, d)
            repo.upsertMood(3 + i % 3, 2 + i % 4, d)
        }
        val hist = mutableListOf<Workout>()
        for (pe in schedulePlan(rid, r, start, 3, trainingWeekdays(4)).filter { it.date < t }) {
            val w = newWorkout(cat, pe.name, r.days[pe.dayIndex].exercises, hist, rid, pe.dayIndex)
            val done = w.copy(date = pe.date, status = "completado", durationSec = 2580, exercises = w.exercises.map { e ->
                e.copy(sets = e.sets.map { it.copy(done = true, weightKg = if (it.weightKg == 0.0 && e.unit == "reps") 6.0 else it.weightKg) })
            })
            hist += done
            repo.put(Col.WORKOUT, Workout.serializer(), done)
        }
        // Hoy: desayuno y algo de agua
        val chipa = cat.foods.first { it.id == "chipa_almidon" }
        repo.addFood(fromPer100(chipa.name, chipa.per100, 80.0, "base", foodId = chipa.id).toEntry(t, "desayuno", "08:10"))
        repo.addFood(FoodEntry(t, "08:10", "desayuno", "Cocido con leche", 250.0, 120.0, 6.0, 14.0, 4.5, source = "texto_ia", estimated = true))
        repo.addFood(FoodEntry(t, "13:00", "almuerzo", "Yogur griego natural (código)", 170.0, 165.0, 17.0, 6.0, 8.0, source = "codigo", barcode = "7840000000000"))
        repo.addWater(750.0, t)
        repo.upsertSleep(7.5, 4, t); repo.upsertMood(4, 4, t)
        repo.put(Col.COACH_MESSAGE, CoachMessage.serializer(), CoachMessage(t, "user", "¿Cuántas proteínas me faltan hoy?", at = 1))
        repo.put(Col.COACH_MESSAGE, CoachMessage.serializer(), CoachMessage(t, "assistant",
            "Hoy llevás 29 g de proteína de 122 g. Te faltan 93 g: una opción es pollo a la plancha (150 g ≈ 47 g) y huevos en la cena. ¿Lo agrego como plan?", at = 2))
        repo.put(Col.COACH_MESSAGE, CoachMessage.serializer(), CoachMessage(t, "user", "Registrá 500 ml de agua", at = 3))
        repo.put(Col.COACH_MESSAGE, CoachMessage.serializer(), CoachMessage(t, "assistant", "¡Registrado! Sumaste 500 ml. Vas 1250 de 2150 ml (58%). 💧", at = 4, actions = listOf(CoachAction("log_water"))))
    }
}
