package com.anahi.app.data

import android.content.Context
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*
import java.text.Normalizer

@Serializable data class ExerciseDefaults(val sets: Int = 3, val reps: Int = 10, val rest: Int = 60)

@Serializable
data class Exercise(
    val id: String, val name: String, val group: String, val muscles: List<String> = emptyList(), val equipment: List<String> = emptyList(),
    val motion: String, val props: List<String> = emptyList(), val level: Int = 1, val kind: String = "reps", val defaults: ExerciseDefaults = ExerciseDefaults(),
    val cues: List<String> = emptyList(), val breathing: String = "", val errors: List<String> = emptyList(), val alternatives: List<String> = emptyList(),
)

@Serializable data class Per100(val kcal: Double, val protein: Double, val carbs: Double, val fat: Double, val fiber: Double = 0.0)
@Serializable data class Portion(val name: String, val grams: Double)
@Serializable data class Food(val id: String, val name: String, val category: String, val per100: Per100, val portion: Portion, val paraguay: Boolean = false)

/** Fotograma de animación: valores escalares (trunk, pitch, rootZ) y segmentos [elev, azimut]. */
data class Frame(val t: Float, val label: String, val breath: String, val scalars: Map<String, Float>, val segs: Map<String, FloatArray>)
sealed interface Ground { data object Feet : Ground; data object Lowest : Ground; data class Pelvis(val y: Float) : Ground; data class Hands(val y: Float) : Ground }
data class Motion(val id: String, val duration: Float, val ground: Ground, val frames: List<Frame>)

val EQUIPMENT_NAMES = linkedMapOf(
    "mancuernas" to "Mancuernas", "barra" to "Barra", "kettlebell" to "Kettlebell", "banco" to "Banco",
    "banda" to "Banda elástica", "barra_dominadas" to "Barra de dominadas", "maquina" to "Máquinas", "polea" to "Polea",
)
val GROUP_NAMES = linkedMapOf("piernas" to "Piernas", "gluteos" to "Glúteos", "pecho" to "Pecho", "espalda" to "Espalda", "hombros" to "Hombros", "brazos" to "Brazos", "core" to "Core", "cardio" to "Cardio")

fun norm(s: String): String = Normalizer.normalize(s, Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "").lowercase().trim()

class Catalog(val exercises: List<Exercise>, val foods: List<Food>, val motions: Map<String, Motion>) {
    val exById = exercises.associateBy { it.id }

    fun canDo(e: Exercise, equipment: Collection<String>) = e.equipment.all { req -> req.split('|').any { it in equipment } }

    fun searchFoods(query: String, limit: Int = 12): List<Food> {
        val toks = norm(query).split(Regex("[^a-z0-9ñ]+")).filter { it.length > 1 }
        if (toks.isEmpty()) return emptyList()
        return foods.map { f ->
            val n = norm(f.name)
            var s = 0.0
            for (t in toks) {
                val stem = if (t.length > 4) t.replace(Regex("(es|s)$"), "") else t
                s += when { Regex("\\b" + Regex.escape(stem)).containsMatchIn(n) -> 2.0; n.contains(stem) -> 1.0; else -> 0.0 }
            }
            if (n.startsWith(toks[0])) s += 1
            f to s / (1 + n.split(' ').size * 0.08)
        }.filter { it.second > 0 }.sortedByDescending { it.second }.take(limit).map { it.first }
    }

    companion object {
        fun load(ctx: Context): Catalog {
            fun read(name: String) = ctx.assets.open(name).bufferedReader().use { it.readText() }
            return parse(read("exercises.json"), read("foods.json"), read("motions.json"))
        }

        fun parse(exJson: String, foodJson: String, motionJson: String): Catalog {
            val ex = AppJson.decodeFromJsonElement<List<Exercise>>(AppJson.parseToJsonElement(exJson).jsonObject["exercises"]!!)
            val fd = AppJson.decodeFromJsonElement<List<Food>>(AppJson.parseToJsonElement(foodJson).jsonObject["foods"]!!)
            val mo = AppJson.parseToJsonElement(motionJson).jsonObject["motions"]!!.jsonObject.mapValues { (id, v) -> parseMotion(id, v.jsonObject) }
            return Catalog(ex, fd, mo)
        }

        private fun parseMotion(id: String, o: JsonObject): Motion {
            val g = o["ground"]
            val ground = when {
                g == null -> Ground.Feet
                g is JsonPrimitive && g.isString -> if (g.content == "lowest") Ground.Lowest else Ground.Feet
                g is JsonPrimitive -> Ground.Pelvis(g.float)
                g is JsonObject -> Ground.Hands(g["hands"]!!.jsonPrimitive.float)
                else -> Ground.Feet
            }
            val frames = o["frames"]!!.jsonArray.map { fe ->
                val f = fe.jsonObject
                val scalars = mutableMapOf<String, Float>(); val segs = mutableMapOf<String, FloatArray>()
                for ((k, v) in f) when {
                    k in setOf("t", "label", "breath") -> {}
                    v is JsonArray -> segs[k] = floatArrayOf(v[0].jsonPrimitive.float, v[1].jsonPrimitive.float)
                    v is JsonPrimitive -> v.floatOrNull?.let { scalars[k] = it }
                }
                Frame(f["t"]!!.jsonPrimitive.float, f["label"]?.jsonPrimitive?.content ?: "", f["breath"]?.jsonPrimitive?.content ?: "", scalars, segs)
            }
            return Motion(id, o["duration"]!!.jsonPrimitive.float, ground, frames)
        }
    }
}
