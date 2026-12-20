package com.anahi.app.data.sync

import com.anahi.app.data.Settings
import com.anahi.app.domain.FoodItem
import kotlinx.serialization.json.*

/** Llamadas que requieren el servidor (IA de fotos/texto y coach con IA). */
class Remote(private val api: ApiClient, private val settings: Settings) {
    suspend fun available(): Boolean = settings.token() != null && settings.current().serverUrl.isNotBlank()
    suspend fun aiAvailable(): Boolean = available() && settings.current().serverAi

    private suspend fun post(path: String, body: JsonObject): JsonObject {
        val s = settings.current()
        return api.call(s.serverUrl, path, "POST", settings.token(), body).jsonObject
    }

    data class FoodAnalysis(val items: List<FoodItem>, val notes: String, val source: String)

    private fun parseItems(o: JsonObject, source: String) = FoodAnalysis(
        o["items"]?.jsonArray.orEmpty().map { e ->
            val i = e.jsonObject
            fun d(k: String) = i[k]?.jsonPrimitive?.doubleOrNull ?: 0.0
            FoodItem(i["name"]?.jsonPrimitive?.content ?: "Alimento", d("grams"), d("kcal"), d("protein"), d("carbs"), d("fat"), d("fiber"),
                estimated = i["estimated"]?.jsonPrimitive?.booleanOrNull ?: true, source = source, confidence = i["confidence"]?.jsonPrimitive?.contentOrNull, foodId = i["foodId"]?.jsonPrimitive?.contentOrNull)
        },
        o["notes"]?.jsonPrimitive?.contentOrNull ?: "", o["source"]?.jsonPrimitive?.contentOrNull ?: source,
    )

    suspend fun foodPhoto(dataUrl: String, hint: String = "") = parseItems(post("/api/ai/food-photo", buildJsonObject { put("image", dataUrl); put("hint", hint) }), "foto_ia")
    suspend fun foodText(text: String) = parseItems(post("/api/ai/food-text", buildJsonObject { put("text", text) }), "texto_ia")

    data class CoachReply(val text: String, val messageId: String?, val actions: List<String>, val mode: String)
    suspend fun coach(message: String, clientId: String, image: String? = null): CoachReply {
        val o = post("/api/coach", buildJsonObject { put("message", message); put("id", clientId); image?.let { put("image", it) } })
        return CoachReply(o["reply"]?.jsonPrimitive?.content ?: "", o["messageId"]?.jsonPrimitive?.contentOrNull,
            o["actions"]?.jsonArray.orEmpty().mapNotNull { it.jsonObject["tool"]?.jsonPrimitive?.contentOrNull }, o["mode"]?.jsonPrimitive?.contentOrNull ?: "ia")
    }

    suspend fun login(base: String, email: String, password: String, register: Boolean, name: String = ""): String {
        checkServerUrl(base)
        val o = api.call(base, if (register) "/api/auth/register" else "/api/auth/login", "POST", null, buildJsonObject {
            put("email", email); put("password", password); put("device", "android"); if (register && name.isNotBlank()) put("name", name)
        }).jsonObject
        return o["token"]!!.jsonPrimitive.content
    }

    companion object {
        /** Exige HTTPS salvo para servidores en la red local (casa) o en el propio equipo. */
        fun checkServerUrl(base: String) {
            val uri = java.net.URI(base.trim())
            val host = uri.host?.lowercase() ?: throw IllegalArgumentException("Dirección del servidor inválida")
            when (uri.scheme?.lowercase()) {
                "https" -> return
                "http" -> if (!isLocalHost(host)) throw IllegalArgumentException("Por seguridad usá https:// (http:// solo se permite en la red de tu casa)")
                else -> throw IllegalArgumentException("La dirección debe empezar con https://")
            }
        }

        fun isLocalHost(host: String): Boolean {
            if (host == "localhost" || host.endsWith(".local") || host.endsWith(".lan") || host.endsWith(".home.arpa")) return true
            val p = host.split('.').mapNotNull { it.toIntOrNull() }
            if (p.size != 4) return false
            return p[0] == 10 || p[0] == 127 || (p[0] == 192 && p[1] == 168) || (p[0] == 172 && p[1] in 16..31) || (p[0] == 100 && p[1] in 64..127)
        }
    }
}
