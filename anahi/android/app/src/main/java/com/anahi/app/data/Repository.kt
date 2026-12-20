package com.anahi.app.data

import com.anahi.app.data.db.RecordDao
import com.anahi.app.data.db.RecordEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.*
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.UUID

fun today(): String = LocalDate.now().toString()
fun nowTime(): String = LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm"))
fun String.plusDays(n: Long): String = LocalDate.parse(this).plusDays(n).toString()

/**
 * Acceso tipado al almacén local. Toda escritura queda marcada como "dirty" y dispara una
 * sincronización diferida; la app funciona igual sin conexión ni cuenta.
 */
class Repository(private val dao: RecordDao, private val onLocalChange: () -> Unit = {}) {

    private fun <T> decode(s: KSerializer<T>, e: RecordEntity): Rec<T>? =
        runCatching { Rec(e.id, AppJson.decodeFromString(s, e.data), e.updatedAt) }.getOrNull()

    fun <T> observe(c: String, s: KSerializer<T>): Flow<List<Rec<T>>> = dao.observe(c).map { l -> l.mapNotNull { decode(s, it) } }
    fun <T> observe(c: String, s: KSerializer<T>, from: String, to: String): Flow<List<Rec<T>>> =
        dao.observeRange(c, from, to).map { l -> l.mapNotNull { decode(s, it) } }
    fun <T> observeOne(c: String, s: KSerializer<T>, id: String): Flow<Rec<T>?> = dao.observeOne(c, id).map { it?.let { e -> decode(s, e) } }

    suspend fun <T> all(c: String, s: KSerializer<T>): List<Rec<T>> = dao.all(c).mapNotNull { decode(s, it) }
    suspend fun <T> range(c: String, s: KSerializer<T>, from: String, to: String): List<Rec<T>> = dao.range(c, from, to).mapNotNull { decode(s, it) }
    suspend fun <T> get(c: String, s: KSerializer<T>, id: String): Rec<T>? = dao.get(c, id)?.takeIf { !it.deleted }?.let { decode(s, it) }

    suspend fun <T> put(c: String, s: KSerializer<T>, value: T, id: String = UUID.randomUUID().toString()): String {
        val obj = AppJson.encodeToJsonElement(s, value).jsonObject
        putRaw(c, id, obj)
        return id
    }

    suspend fun putRaw(c: String, id: String, obj: JsonObject, updatedAt: Long = System.currentTimeMillis()) {
        val date = (obj["date"] as? JsonPrimitive)?.contentOrNull
        dao.upsert(RecordEntity(c, id, date, obj.toString(), updatedAt, deleted = false, dirty = true))
        onLocalChange()
    }

    /** Guarda una copia que ya existe en el servidor (no se vuelve a subir). */
    suspend fun putSynced(c: String, id: String, obj: JsonObject, updatedAt: Long = System.currentTimeMillis()) {
        val date = (obj["date"] as? JsonPrimitive)?.contentOrNull
        dao.upsert(RecordEntity(c, id, date, obj.toString(), updatedAt, deleted = false, dirty = false))
    }

    suspend fun delete(c: String, id: String) {
        val cur = dao.get(c, id) ?: return
        dao.upsert(cur.copy(deleted = true, dirty = true, updatedAt = System.currentTimeMillis(), data = "{}"))
        onLocalChange()
    }

    // ---- atajos tipados
    fun profile(): Flow<Profile> = observeOne(Col.PROFILE, Profile.serializer(), "me").map { it?.value ?: Profile() }
    suspend fun profileNow(): Profile = get(Col.PROFILE, Profile.serializer(), "me")?.value ?: Profile()
    suspend fun saveProfile(p: Profile) = put(Col.PROFILE, Profile.serializer(), p, "me")

    suspend fun addWater(ml: Double, date: String = today()) = put(Col.WATER, WaterEntry.serializer(), WaterEntry(date, nowTime(), ml))
    suspend fun addFood(f: FoodEntry) = put(Col.FOOD, FoodEntry.serializer(), f)

    suspend fun upsertSleep(hours: Double, quality: Int? = null, date: String = today(), source: String? = null): String {
        val prev = range(Col.SLEEP, SleepEntry.serializer(), date, date).lastOrNull()
        return put(Col.SLEEP, SleepEntry.serializer(), SleepEntry(date, hours, quality, source), prev?.id ?: UUID.randomUUID().toString())
    }

    suspend fun upsertMood(mood: Int? = null, energy: Int? = null, date: String = today()): String {
        val prev = range(Col.MOOD, MoodEntry.serializer(), date, date).lastOrNull()
        val base = prev?.value ?: MoodEntry(date)
        return put(Col.MOOD, MoodEntry.serializer(), base.copy(mood = mood ?: base.mood, energy = energy ?: base.energy), prev?.id ?: UUID.randomUUID().toString())
    }

    suspend fun latestWeight(): BodyEntry? = all(Col.BODY, BodyEntry.serializer()).map { it.value }.filter { it.weightKg != null }.maxByOrNull { it.date }

    suspend fun activeRoutine(): Rec<Routine>? = all(Col.ROUTINE, Routine.serializer()).let { l -> l.firstOrNull { it.value.active } ?: l.lastOrNull() }

    suspend fun setActiveRoutine(id: String) {
        for (r in all(Col.ROUTINE, Routine.serializer())) {
            val shouldBe = r.id == id
            if (r.value.active != shouldBe) put(Col.ROUTINE, Routine.serializer(), r.value.copy(active = shouldBe), r.id)
        }
    }

    fun dirtyCount() = dao.observeDirtyCount()

    // ---- exportación / importación (mismo formato que la plataforma web)
    suspend fun exportJson(): String {
        val byCol = dao.everything().groupBy { it.collection }
        return buildJsonObject {
            put("format", "anahi-export"); put("version", 1); put("exportedAt", java.time.Instant.now().toString())
            putJsonObject("collections") {
                for ((c, items) in byCol) putJsonArray(c) {
                    for (e in items) addJsonObject { put("id", e.id); put("updatedAt", e.updatedAt); put("data", AppJson.parseToJsonElement(e.data)) }
                }
            }
        }.toString()
    }

    /** Importa con "última escritura gana". Devuelve cuántos registros se aplicaron. */
    suspend fun importJson(text: String): Int {
        val root = AppJson.parseToJsonElement(text).jsonObject
        require(root["format"]?.jsonPrimitive?.content == "anahi-export") { "Archivo no válido" }
        var n = 0
        for ((c, arr) in root["collections"]!!.jsonObject) {
            if (c !in Col.ALL) continue
            for (it in arr.jsonArray) {
                val o = it.jsonObject
                val id = o["id"]!!.jsonPrimitive.content
                val upd = o["updatedAt"]?.jsonPrimitive?.longOrNull ?: System.currentTimeMillis()
                val cur = dao.get(c, id)
                if (cur != null && cur.updatedAt >= upd) continue
                putRaw(c, id, o["data"]!!.jsonObject, upd); n++
            }
        }
        return n
    }
}
