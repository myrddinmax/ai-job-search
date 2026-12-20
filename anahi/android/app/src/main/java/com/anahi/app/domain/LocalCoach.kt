package com.anahi.app.domain

import com.anahi.app.data.*
import kotlinx.coroutines.flow.first

/**
 * Coach sin conexión: entiende las intenciones más comunes con reglas y actúa sobre la base local.
 * Se usa cuando no hay cuenta, no hay red o el servidor no tiene IA configurada.
 */
class LocalCoach(private val repo: Repository, private val cat: Catalog) {
    data class Reply(val text: String, val actions: List<CoachAction>)

    private fun num(t: String, re: String): Double? = Regex(re).find(t)?.groupValues?.get(1)?.replace(',', '.')?.toDoubleOrNull()

    suspend fun reply(message: String, date: String = today()): Reply {
        val t = message.lowercase()
        val actions = mutableListOf<CoachAction>()
        val ml = num(t, "(\\d+(?:[.,]\\d+)?)\\s*(?:ml|mililitros)") ?: num(t, "(\\d+(?:[.,]\\d+)?)\\s*(?:l|litros?)\\b")?.times(1000)
        val text: String = when {
            Regex("agua|tom[eé]|hidrat").containsMatchIn(t) && ml != null -> {
                repo.addWater(ml, date); actions += CoachAction("log_water")
                val s = observeDay(repo, date).first()
                "¡Registrado! Sumaste ${ml.toInt()} ml. Vas ${s.consumed.waterMl.toInt()} de ${s.targets.waterMl} ml (${(s.consumed.waterMl * 100 / s.targets.waterMl).toInt()}%). 💧"
            }
            Regex("dorm[ií]").containsMatchIn(t) && num(t, "(\\d+(?:[.,]\\d+)?)\\s*h") != null -> {
                val h = num(t, "(\\d+(?:[.,]\\d+)?)\\s*h")!!
                val tired = Regex("cansad|agotad|sin energ").containsMatchIn(t)
                repo.upsertSleep(h, date = date); actions += CoachAction("log_sleep")
                if (tired) { repo.upsertMood(energy = 2, date = date); actions += CoachAction("log_mood") }
                val s = observeDay(repo, date).first()
                val p = s.profile
                val ses = buildSession(cat, "full", p.minutesPerSession, p.equipment, p.goal, p.level, p.injuries, energy = if (tired) 2 else 3)
                "Anoté ${fmt(h)} h de sueño. Tu disposición hoy es ${s.readiness.level} (${s.readiness.score}/100). ${s.readiness.recommendation}\n\nTe propongo: " +
                    ses.exercises.joinToString { "${cat.exById[it.exerciseId]?.name ?: it.name} ${it.sets}×${it.reps}" } + " (~${ses.estimatedMinutes} min)."
            }
            Regex("prote[ií]na|calor|macro|me falta|cu[aá]nto llevo").containsMatchIn(t) -> {
                val s = observeDay(repo, date).first()
                "Hoy llevás ${s.consumed.kcal.toInt()} kcal de ${s.targets.kcal}, ${s.consumed.protein.toInt()} g de proteína de ${s.targets.protein} g. " +
                    "Te faltan ${maxOf(0, s.remainingProtein.toInt())} g de proteína y ${maxOf(0, s.remainingKcal.toInt())} kcal." +
                    (if (s.estimatedShare > 0) " (${s.estimatedShare}% de los registros son estimaciones)" else "") +
                    "\n\n" + recommendations(s, cat).first()
            }
            Regex("rutina|entren|ejercicio").containsMatchIn(t) -> {
                val p = repo.profileNow()
                val minutes = num(t, "(\\d+)\\s*min")?.toInt() ?: p.minutesPerSession
                val eq = buildList {
                    if ("mancuern" in t) add("mancuernas"); if ("barra" in t) add("barra")
                    if (Regex("kettlebell|pesa rusa").containsMatchIn(t)) add("kettlebell"); if (Regex("banda|el[aá]stic").containsMatchIn(t)) add("banda")
                }
                val equipment = if (eq.isNotEmpty() || Regex("sin equipo|peso corporal").containsMatchIn(t)) eq else p.equipment
                val ses = buildSession(cat, "full", minutes, equipment, p.goal, p.level, p.injuries)
                val kg = num(t, "(\\d+(?:[.,]\\d+)?)\\s*kg")
                "Tu sesión (~${ses.estimatedMinutes} min):\nEntrada en calor: 5 min de movilidad articular y 2 series livianas del primer ejercicio.\n" +
                    ses.exercises.mapIndexed { i, e -> "${i + 1}. ${cat.exById[e.exerciseId]?.name ?: e.name}: ${e.sets} × ${e.reps} ${e.unit}, descanso ${e.rest} s" }.joinToString("\n") +
                    (if (kg != null) "\nCon ${fmt(kg)} kg: si las últimas 2 repeticiones salen fáciles, sumá repeticiones o hacé más lento el descenso (3 s)." else "") +
                    "\nVuelta a la calma: 3-5 min de estiramientos suaves y respiración."
            }
            Regex("compar|evoluci|progreso|semanas").containsMatchIn(t) -> {
                val weeks = num(t, "(\\d+)\\s*semanas")?.toInt() ?: 4
                weeklyReport(weeks)
            }
            else -> "Sin conexión con la IA puedo: registrar agua (\"registrá 500 ml de agua\"), sueño (\"dormí 6 horas\"), decirte cuánto te falta (\"¿cuántas proteínas me faltan?\"), " +
                "armarte una rutina (\"rutina de 30 min con mancuernas\") o comparar tu progreso (\"compará mis últimas 4 semanas\"). Para conversación libre y análisis de fotos, conectá tu cuenta a un servidor con IA."
        }
        return Reply(text, actions)
    }

    private suspend fun weeklyReport(weeks: Int): String {
        val end = today(); val start = end.plusDays(-(weeks * 7L) + 1)
        val foods = repo.range(Col.FOOD, FoodEntry.serializer(), start, end).map { it.value }
        val wos = repo.range(Col.WORKOUT, Workout.serializer(), start, end).map { it.value }.filter { it.status == "completado" }
        val body = repo.range(Col.BODY, BodyEntry.serializer(), start, end).map { it.value }.filter { it.weightKg != null }.sortedBy { it.date }
        val lines = (0 until weeks).map { w ->
            val a = start.plusDays(w * 7L); val b = a.plusDays(6)
            val f = foods.filter { it.date in a..b }; val days = f.map { it.date }.toSet().size.coerceAtLeast(1)
            val bw = body.filter { it.date in a..b }.mapNotNull { it.weightKg }
            "• Semana del ${a.substring(8)}/${a.substring(5, 7)}: ${wos.count { it.date in a..b }} entrenos, ${(f.sumOf { it.kcal } / days).toInt()} kcal/día, ${(f.sumOf { it.protein } / days).toInt()} g prot/día" +
                (if (bw.isNotEmpty()) ", peso ${fmt(r1(bw.average()))} kg" else "")
        }
        val change = if (body.size >= 2) r1(body.last().weightKg!! - body.first().weightKg!!) else null
        return "Tu evolución semanal:\n" + lines.joinToString("\n") + (change?.let { "\nCambio de peso: ${if (it > 0) "+" else ""}${fmt(it)} kg." } ?: "")
    }
}
