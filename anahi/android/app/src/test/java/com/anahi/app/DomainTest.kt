package com.anahi.app

import com.anahi.app.data.*
import com.anahi.app.domain.*
import org.junit.Assert.*
import org.junit.Test

/** Paridad con la lógica del servidor (mismos casos que server/test/api.test.js). */
class DomainTest {
    private val cat = TestCatalog.catalog

    @Test fun catalogos_completos() {
        assertEquals(41, cat.exercises.size)
        assertTrue(cat.foods.size >= 100)
        for (e in cat.exercises) {
            assertNotNull("movimiento ${e.motion}", cat.motions[e.motion])
            for (a in e.alternatives) assertNotNull("alternativa $a", cat.exById[a])
        }
    }

    @Test fun metas_mifflin_igual_que_servidor() {
        val p = Profile(name = "Dahiana", age = 28, sex = "f", heightCm = 162.0, weightKg = 60.0, activity = "moderado", goal = "recomposicion")
        val t = computeTargets(p)
        assertEquals(1830, t.kcal)
        assertEquals(120, t.protein)
        assertEquals(2100, t.waterMl)
        // metas manuales tienen prioridad
        assertEquals(1700, computeTargets(p.copy(targets = ManualTargets(kcal = 1700.0))).kcal)
        assertEquals("rango saludable", bmi(60.0, 162.0)!!.category)
    }

    @Test fun plan_respeta_equipo_y_lesiones() {
        val p = Profile(goal = "hipertrofia", equipment = emptyList(), injuries = "dolor de rodilla", daysPerWeek = 3, minutesPerSession = 45)
        val r = generateRoutine(cat, p)
        assertEquals(3, r.days.size)
        val blocked = blockedMotions("rodilla")
        for (d in r.days) for (e in d.exercises) {
            val ex = cat.exById.getValue(e.exerciseId)
            assertTrue("${ex.id} requiere equipo", ex.equipment.isEmpty())
            assertFalse("${ex.id} carga la rodilla", ex.motion in blocked)
        }
        assertTrue(r.days.all { it.exercises.size >= 3 })
    }

    @Test fun sesion_corta_con_mancuernas() {
        val s = buildSession(cat, "full", 30, listOf("mancuernas"), "perder_grasa", 2)
        assertTrue(s.exercises.isNotEmpty())
        assertTrue("dura ${s.estimatedMinutes}", s.estimatedMinutes <= 40)
        assertTrue(s.exercises.all { cat.canDo(cat.exById.getValue(it.exerciseId), listOf("mancuernas")) })
    }

    @Test fun progresion_doble() {
        val ex = cat.exById.getValue("sentadilla_barra")
        val up = suggestProgression(ex, List(3) { WorkoutSet(8.0, 40.0, true) }, 8)
        assertEquals("subir", up.action); assertEquals(42.5, up.weightKg!!, 0.001)
        val down = suggestProgression(ex, listOf(WorkoutSet(4.0, 40.0, true), WorkoutSet(5.0, 40.0, true), WorkoutSet(8.0, 40.0, true)), 8)
        assertEquals("bajar", down.action); assertEquals(38.0, down.weightKg!!, 0.001)
        val db = suggestProgression(cat.exById.getValue("curl_biceps"), List(3) { WorkoutSet(10.0, 8.0, true) }, 10)
        assertEquals(9.0, db.weightKg!!, 0.001)
    }

    @Test fun disposicion() {
        assertEquals("baja", readiness(5.0, 2, 2, 3).level)
        assertEquals("alta", readiness(8.0, 4, 4, 4).level)
    }

    @Test fun texto_a_alimentos_sin_ia() {
        val (items, unknown) = parseFoodText("2 huevos, 150 g de arroz blanco y una banana", cat)
        assertTrue(unknown.isEmpty())
        assertEquals(100.0, items.first { it.name.startsWith("Huevo") }.grams, 0.01)
        val rice = items.first { it.name.startsWith("Arroz") }
        assertEquals(150.0, rice.grams, 0.01); assertEquals(195.0, rice.kcal, 0.01)
        assertTrue(items.any { it.name == "Banana" })
        assertEquals(390.0, rice.scaledTo(300.0).kcal, 0.01)
    }

    @Test fun etiqueta_ocr_por_porcion() {
        val ocr = """INFORMACIÓN NUTRICIONAL
            Porción 30 g (1 taza)
            Valor energético 120 kcal = 504 kJ
            Carbohidratos 20 g
            Proteínas 3,5 g
            Grasas totales 2,4 g
            Fibra alimentaria 1,8 g""".trimIndent()
        val l = parseNutritionLabel(ocr)!!
        assertEquals(30.0, l.portionGrams!!, 0.01)
        assertEquals(400.0, l.per100.kcal, 0.5)
        assertEquals(11.7, l.per100.protein, 0.1)
        assertEquals(66.7, l.per100.carbs, 0.1)
        assertNull(parseNutritionLabel("hola mundo"))
    }

    @Test fun agenda_del_plan() {
        val r = Routine("x", days = listOf(RoutineDay("A"), RoutineDay("B")))
        val plan = schedulePlan("r1", r, "2026-12-21", 2, trainingWeekdays(3)) // lunes
        assertEquals(6, plan.size)
        assertEquals(listOf("A", "B", "A", "B", "A", "B"), plan.map { it.name })
        assertEquals("2026-12-21", plan.first().date)
    }

    @Test fun precarga_con_progresion() {
        val hist = listOf(Workout("Piernas", "2026-12-10", status = "completado", exercises = listOf(WorkoutExercise("sentadilla_barra", sets = List(3) { WorkoutSet(8.0, 40.0, true) }))))
        val ex = prefillExercises(cat, listOf(RoutineExercise("sentadilla_barra", sets = 3, reps = 8)), hist).first()
        assertEquals(3, ex.sets.size)
        assertTrue(ex.sets.all { it.weightKg == 42.5 && !it.done })
        assertEquals(42.5 * 8 * 0, volume(Workout("x", "d", exercises = listOf(ex))), 0.0)
    }

    @Test fun servidor_exige_https_salvo_red_local() {
        com.anahi.app.data.sync.Remote.checkServerUrl("https://anahi.ejemplo.com")
        com.anahi.app.data.sync.Remote.checkServerUrl("http://192.168.0.10:8080")
        com.anahi.app.data.sync.Remote.checkServerUrl("http://localhost:8080")
        assertThrows(IllegalArgumentException::class.java) { com.anahi.app.data.sync.Remote.checkServerUrl("http://anahi.ejemplo.com") }
        assertThrows(IllegalArgumentException::class.java) { com.anahi.app.data.sync.Remote.checkServerUrl("http://8.8.8.8") }
        assertThrows(IllegalArgumentException::class.java) { com.anahi.app.data.sync.Remote.checkServerUrl("ftp://x") }
    }
}

