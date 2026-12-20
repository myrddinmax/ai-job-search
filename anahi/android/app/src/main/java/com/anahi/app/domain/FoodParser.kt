package com.anahi.app.domain

import com.anahi.app.data.*
import kotlin.math.roundToInt

data class FoodItem(
    val name: String, val grams: Double, val kcal: Double, val protein: Double, val carbs: Double, val fat: Double, val fiber: Double = 0.0,
    val estimated: Boolean = true, val source: String = "base", val confidence: String? = null, val barcode: String? = null, val foodId: String? = null,
) {
    fun scaledTo(newGrams: Double): FoodItem {
        if (grams <= 0) return copy(grams = newGrams)
        val k = newGrams / grams
        return copy(grams = newGrams, kcal = (kcal * k).roundToInt().toDouble(), protein = r1(protein * k), carbs = r1(carbs * k), fat = r1(fat * k), fiber = r1(fiber * k))
    }
    fun toEntry(date: String, meal: String, time: String) = FoodEntry(date, time, meal, name, grams, kcal, protein, carbs, fat, fiber, source, estimated, barcode, foodId)
}

fun r1(v: Double) = (v * 10).roundToInt() / 10.0

fun fromPer100(name: String, p: Per100, grams: Double, source: String, estimated: Boolean = true, foodId: String? = null, barcode: String? = null) = FoodItem(
    name, grams, (p.kcal * grams / 100).roundToInt().toDouble(), r1(p.protein * grams / 100), r1(p.carbs * grams / 100), r1(p.fat * grams / 100), r1(p.fiber * grams / 100),
    estimated, source, null, barcode, foodId,
)

private val NUM = mapOf("un" to 1.0, "una" to 1.0, "uno" to 1.0, "medio" to 0.5, "media" to 0.5, "dos" to 2.0, "tres" to 3.0, "cuatro" to 4.0, "cinco" to 5.0, "seis" to 6.0)

/** "2 huevos, 150 g de arroz y una banana" → alimentos de la base local (sin IA). Igual que el servidor. */
fun parseFoodText(text: String, cat: Catalog): Pair<List<FoodItem>, List<String>> {
    val parts = text.split(Regex(",|;|\\s+y\\s+|\\s+con\\s+|\\s+más\\s+|\\n", RegexOption.IGNORE_CASE)).map { it.trim() }.filter { it.isNotEmpty() }
    val items = mutableListOf<FoodItem>(); val unknown = mutableListOf<String>()
    for (p in parts) {
        var qty = 1.0; var grams: Double? = null
        val g = Regex("(\\d+(?:[.,]\\d+)?)\\s*(g|gr|gramos|ml|cc)\\b", RegexOption.IGNORE_CASE).find(p)
        if (g != null) grams = g.groupValues[1].replace(',', '.').toDouble()
        else {
            val n = Regex("^(\\d+(?:[.,]\\d+)?)").find(p)
            if (n != null) qty = n.groupValues[1].replace(',', '.').toDouble() else NUM[norm(p).split(' ').first()]?.let { qty = it }
        }
        val clean = p.replace(Regex("\\d+(?:[.,]\\d+)?\\s*(g|gr|gramos|ml|cc)?\\b", RegexOption.IGNORE_CASE), "")
            .replace(Regex("\\b(de|del|la|el|los|las|un|una|uno|medio|media|porcion|porción|plato|vaso|taza)\\b", RegexOption.IGNORE_CASE), " ")
        val f = cat.searchFoods(clean, 1).firstOrNull()
        if (f == null) { unknown += p; continue }
        items += fromPer100(f.name, f.per100, grams ?: (f.portion.grams * qty).roundToInt().toDouble(), "base", foodId = f.id)
    }
    return items to unknown
}

data class LabelData(val per100: Per100, val portionGrams: Double?, val name: String = "Producto (etiqueta)")

/**
 * Interpreta el texto OCR de una tabla nutricional (formato MERCOSUR u otros):
 * "Porción 30 g ... Valor energético 120 kcal ... Carbohidratos 20 g ... Proteínas 3,5 g ...".
 * Si la tabla está por porción, se convierte a 100 g.
 */
fun parseNutritionLabel(raw: String): LabelData? {
    val t = norm(raw).replace(',', '.')
    fun num(vararg keys: String): Double? {
        for (k in keys) {
            val m = Regex("$k[^0-9]{0,40}?(\\d+(?:\\.\\d+)?)").find(t) ?: continue
            return m.groupValues[1].toDoubleOrNull()
        }
        return null
    }
    val kcal = Regex("(\\d+(?:\\.\\d+)?)\\s*kcal").find(t)?.groupValues?.get(1)?.toDoubleOrNull() ?: num("valor energetico", "energia", "calorias")
    val protein = num("proteina")
    val carbs = num("carbohidrato", "hidratos de carbono", "glucidos")
    val fat = num("grasas totales", "grasa total", "grasas", "lipidos")
    val fiber = num("fibra")
    if (kcal == null && protein == null && carbs == null) return null
    val portion = Regex("porcion[^0-9]{0,20}(\\d+(?:\\.\\d+)?)\\s*(g|ml)").find(t)?.groupValues?.get(1)?.toDoubleOrNull()
    val per100Explicit = Regex("100\\s*(g|ml)").containsMatchIn(t) && portion == null
    val k = if (!per100Explicit && portion != null && portion > 0) 100.0 / portion else 1.0
    return LabelData(Per100(r1((kcal ?: 0.0) * k), r1((protein ?: 0.0) * k), r1((carbs ?: 0.0) * k), r1((fat ?: 0.0) * k), r1((fiber ?: 0.0) * k)), portion)
}
