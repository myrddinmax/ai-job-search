package com.anahi.app

import androidx.test.core.app.ApplicationProvider
import com.anahi.app.data.*
import com.anahi.app.data.sync.ApiClient
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import org.junit.AfterClass
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.BeforeClass
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.net.ServerSocket
import java.net.URL
import java.nio.file.Files

/**
 * Prueba de extremo a extremo: el motor de sincronización de Android contra el servidor Node REAL
 * (el mismo que usan la web y ChatGPT). Simula a ChatGPT registrando datos vía Acciones.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = TestApp::class, sdk = [35])
class SyncIntegrationTest {
    companion object {
        private var proc: Process? = null
        private var base = ""
        private var dataDir: File? = null

        @BeforeClass @JvmStatic fun startServer() {
            val serverDir = listOf("../../server", "../server").map(::File).firstOrNull { File(it, "src/index.js").exists() }
            val node = listOf("/opt/node22/bin/node", "/usr/bin/node", "/usr/local/bin/node").firstOrNull { File(it).exists() }
            if (serverDir == null || node == null) return
            val port = ServerSocket(0).use { it.localPort }
            dataDir = Files.createTempDirectory("anahi-sync").toFile()
            val pb = ProcessBuilder(node, "--disable-warning=ExperimentalWarning", "src/index.js").directory(serverDir).redirectErrorStream(true)
                .redirectOutput(File(dataDir, "server.log"))
            pb.environment().apply { put("PORT", "$port"); put("HOST", "127.0.0.1"); put("DATA_DIR", dataDir!!.path); remove("AI_API_KEY"); put("AUTH_RATE_LIMIT", "1000"); put("NO_PROXY", "127.0.0.1") }
            proc = pb.start()
            base = "http://127.0.0.1:$port"
            repeat(60) {
                if (runCatching { URL("$base/api/health").openConnection(java.net.Proxy.NO_PROXY).getInputStream().close() }.isSuccess) return
                Thread.sleep(250)
            }
            error("El servidor no arrancó: " + File(dataDir, "server.log").readText())
        }

        @AfterClass @JvmStatic fun stop() { proc?.destroy(); dataDir?.deleteRecursively() }
    }

    private val app get() = ApplicationProvider.getApplicationContext<TestApp>()
    private val api = ApiClient(okhttp3.OkHttpClient.Builder().proxy(java.net.Proxy.NO_PROXY).build())

    @Test fun sincroniza_android_servidor_chatgpt_sin_duplicados() = runBlocking {
        assumeTrue("Node no disponible", proc != null)
        val sync = com.anahi.app.data.sync.SyncManager(app.db.records(), app.settings, api)
        val remote = com.anahi.app.data.sync.Remote(api, app.settings)
        val token = remote.login(base, "sync${System.nanoTime()}@prueba.app", "clave-segura-123", register = true, name = "Prueba")
        app.settings.setServer(base); app.settings.login("prueba@anahi.app", token)
        val day = "2026-12-15"
        val repo = app.repo

        // 1) Android registra sin conexión y luego sincroniza
        repo.addWater(500.0, day)
        val foodId = repo.addFood(FoodEntry(day, "08:00", "desayuno", "Chipa", 80.0, 280.0, 6.0, 38.0, 11.0, source = "base", estimated = true))
        val r1 = sync.sync()
        assertEquals(2, r1.pushed)
        val sum = api.call(base, "/api/summary?date=$day", token = token).jsonObject
        assertEquals(500.0, sum["consumed"]!!.jsonObject["waterMl"]!!.jsonPrimitive.double, 0.1)
        assertEquals(280.0, sum["consumed"]!!.jsonObject["kcal"]!!.jsonPrimitive.double, 0.1)

        // 2) "ChatGPT" registra agua con una Acción → llega a Android
        api.call(base, "/api/actions/log_water", "POST", token, buildJsonObject { put("ml", 250); put("date", day) })
        val r2 = sync.sync()
        assertTrue("pulled=${r2.pulled}", r2.pulled >= 1)
        assertEquals(750.0, repo.range(Col.WATER, WaterEntry.serializer(), day, day).sumOf { it.value.ml }, 0.1)

        // 3) Repetir la sincronización no duplica nada
        val r3 = sync.sync()
        assertEquals(0, r3.pushed); assertEquals(0, r3.pulled)
        assertEquals(2, repo.range(Col.WATER, WaterEntry.serializer(), day, day).size)
        val serverWater = api.call(base, "/api/records/water?from=$day&to=$day", token = token).jsonObject["items"]!!.jsonArray
        assertEquals(2, serverWater.size)

        // 4) Conflicto: la web edita después; un cambio local más viejo pierde (última escritura gana)
        api.call(base, "/api/records/food/$foodId", "PUT", token, buildJsonObject {
            put("date", day); put("name", "Chipa (editada en la web)"); put("kcal", 300); put("meal", "desayuno")
        })
        val old = AppJson.encodeToJsonElement(FoodEntry.serializer(), FoodEntry(day, name = "Chipa vieja", kcal = 1.0)).jsonObject
        repo.putRaw(Col.FOOD, foodId, old, updatedAt = 1_000L)
        val r4 = sync.sync()
        assertEquals(1, r4.conflicts)
        assertEquals("Chipa (editada en la web)", repo.get(Col.FOOD, FoodEntry.serializer(), foodId)!!.value.name)

        // 5) Borrado en Android se propaga (lápida)
        repo.delete(Col.FOOD, foodId)
        sync.sync()
        val foods = api.call(base, "/api/records/food?from=$day&to=$day", token = token).jsonObject["items"]!!.jsonArray
        assertTrue(foods.isEmpty())
        assertEquals(0, app.db.records().dirty().size)
    }

    @Test fun exportar_e_importar_mismo_formato_que_la_web() = runBlocking {
        val repo = app.repo
        repo.addWater(300.0, "2026-12-10")
        repo.saveProfile(Profile(name = "Dahiana", age = 28))
        val json = repo.exportJson()
        val root = Json.parseToJsonElement(json).jsonObject
        assertEquals("anahi-export", root["format"]!!.jsonPrimitive.content)
        app.db.records().clear()
        assertEquals(2, repo.importJson(json))
        assertEquals("Dahiana", repo.profileNow().name)
        assertEquals(0, repo.importJson(json)) // reimportar no duplica
    }
}
