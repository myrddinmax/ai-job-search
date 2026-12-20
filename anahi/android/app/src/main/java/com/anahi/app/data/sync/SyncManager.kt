package com.anahi.app.data.sync

import com.anahi.app.data.Settings
import com.anahi.app.data.db.RecordDao
import com.anahi.app.data.db.RecordEntity
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.*

data class SyncResult(val pushed: Int, val pulled: Int, val conflicts: Int)

/**
 * Sincronización bidireccional con "última escritura gana":
 *  1) push de registros dirty (lotes de 500) — idempotente por UUID;
 *     si el servidor tiene una versión más nueva, se adopta la del servidor.
 *  2) pull incremental por cursor (seq del servidor) — se aplica salvo que el cambio local
 *     pendiente sea más nuevo.
 */
class SyncManager(private val dao: RecordDao, private val settings: Settings, private val api: ApiClient = ApiClient()) {
    private val mutex = Mutex()

    suspend fun sync(): SyncResult = mutex.withLock {
        val s = settings.current()
        val token = settings.token() ?: throw IllegalStateException("Sin sesión")
        require(s.serverUrl.isNotBlank()) { "Configurá la URL del servidor" }
        val device = settings.deviceId()
        var pushed = 0; var conflicts = 0; var pulled = 0

        while (true) {
            val batch = dao.dirty(500)
            if (batch.isEmpty()) break
            val body = buildJsonObject {
                put("device", device)
                putJsonArray("changes") {
                    for (r in batch) addJsonObject {
                        put("collection", r.collection); put("id", r.id); put("updatedAt", r.updatedAt)
                        if (r.deleted) put("deleted", true) else put("data", Json.parseToJsonElement(r.data))
                    }
                }
            }
            val res = api.call(s.serverUrl, "/api/sync/push", "POST", token, body).jsonObject
            val byKey = batch.associateBy { it.collection + "/" + it.id }
            for (it in res["results"]!!.jsonArray) {
                val o = it.jsonObject
                val key = o["collection"]!!.jsonPrimitive.content + "/" + o["id"]!!.jsonPrimitive.content
                val local = byKey[key] ?: continue
                if (o["applied"]!!.jsonPrimitive.boolean) { dao.markClean(local.collection, local.id, local.updatedAt); pushed++ }
                else {
                    val server = o["server"]?.jsonObject
                    if (server != null) { applyRemote(server, force = true); conflicts++ }
                    else dao.markClean(local.collection, local.id, local.updatedAt) // reintento idéntico ya aplicado
                }
            }
        }

        var cursor = settings.cursor()
        while (true) {
            val res = api.call(s.serverUrl, "/api/sync/pull?since=$cursor&limit=1000", token = token).jsonObject
            val changes = res["changes"]!!.jsonArray
            for (c in changes) if (applyRemote(c.jsonObject, force = false)) pulled++
            cursor = res["cursor"]!!.jsonPrimitive.long
            settings.setCursor(cursor)
            if (!res["hasMore"]!!.jsonPrimitive.boolean) break
        }
        runCatching { settings.setAiAvailable(api.call(s.serverUrl, "/api/ai/status").jsonObject["enabled"]?.jsonPrimitive?.boolean == true) }
        settings.setSyncResult(null)
        SyncResult(pushed, pulled, conflicts)
    }

    /** Aplica un cambio remoto respetando LWW. Devuelve true si modificó la base local. */
    internal suspend fun applyRemote(o: JsonObject, force: Boolean): Boolean {
        val c = o["collection"]!!.jsonPrimitive.content
        val id = o["id"]!!.jsonPrimitive.content
        val upd = o["updatedAt"]!!.jsonPrimitive.long
        val deleted = o["deleted"]?.jsonPrimitive?.booleanOrNull == true
        val local = dao.get(c, id)
        if (!force && local != null && local.dirty && local.updatedAt > upd) return false
        if (!force && local != null && !local.dirty && local.updatedAt == upd && local.deleted == deleted) return false
        val data = o["data"]?.takeIf { it !is JsonNull }?.jsonObject ?: JsonObject(emptyMap())
        val date = (data["date"] as? JsonPrimitive)?.contentOrNull
        dao.upsert(RecordEntity(c, id, date, data.toString(), upd, deleted = deleted, dirty = false))
        return true
    }
}
