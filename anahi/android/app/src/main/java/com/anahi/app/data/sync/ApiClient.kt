package com.anahi.app.data.sync

import com.anahi.app.data.AppJson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit

class ApiException(val code: Int, message: String) : IOException(message)

/** Cliente HTTP mínimo para la API de Anahí (y Open Food Facts). */
class ApiClient(private val http: OkHttpClient = defaultClient) {
    companion object {
        val defaultClient: OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS).readTimeout(90, TimeUnit.SECONDS).writeTimeout(60, TimeUnit.SECONDS).build()
        private val JSON = "application/json; charset=utf-8".toMediaType()
    }

    suspend fun call(base: String, path: String, method: String = "GET", token: String? = null, body: JsonElement? = null): JsonElement = withContext(Dispatchers.IO) {
        val rb = Request.Builder().url(base.trimEnd('/') + path).header("Accept", "application/json")
        if (token != null) rb.header("Authorization", "Bearer $token")
        when (method) {
            "GET" -> rb.get()
            "DELETE" -> rb.delete()
            else -> rb.method(method, (body ?: JsonObject(emptyMap())).toString().toRequestBody(JSON))
        }
        http.newCall(rb.build()).execute().use { r ->
            val txt = r.body.string()
            val json = runCatching { AppJson.parseToJsonElement(txt) }.getOrElse { JsonObject(emptyMap()) }
            if (!r.isSuccessful) throw ApiException(r.code, (json as? JsonObject)?.get("error")?.jsonPrimitive?.contentOrNull ?: "Error ${r.code}")
            json
        }
    }

    /** Busca un producto por código de barras directamente en Open Food Facts (gratis, sin servidor propio). */
    suspend fun openFoodFacts(barcode: String): JsonObject? = withContext(Dispatchers.IO) {
        val req = Request.Builder()
            .url("https://world.openfoodfacts.org/api/v2/product/$barcode.json?fields=product_name,brands,nutriments,serving_quantity")
            .header("User-Agent", "Anahi-Android/1.0 (app de bienestar; open source)").build()
        http.newCall(req).execute().use { r ->
            if (!r.isSuccessful) return@withContext null
            val j = AppJson.parseToJsonElement(r.body.string()).jsonObject
            if (j["status"]?.jsonPrimitive?.intOrNull != 1) null else j["product"]?.jsonObject
        }
    }
}
