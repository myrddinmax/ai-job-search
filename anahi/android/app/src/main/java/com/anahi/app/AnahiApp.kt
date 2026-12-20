package com.anahi.app

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import com.anahi.app.data.Catalog
import com.anahi.app.data.Repository
import com.anahi.app.data.Settings
import com.anahi.app.data.db.AnahiDatabase
import com.anahi.app.data.sync.ApiClient
import com.anahi.app.data.sync.SyncManager
import com.anahi.app.data.sync.SyncWorker
import com.anahi.app.domain.LocalCoach
import com.anahi.app.health.HealthConnectManager
import com.anahi.app.notify.ReminderWorker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** Contenedor de dependencias de la app (sin frameworks de inyección para mantenerla liviana). */
open class AnahiApp : Application() {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    open val dbName: String? = "anahi.db"
    val db by lazy { AnahiDatabase.build(this, dbName) }
    val settings by lazy { Settings(this) }
    val api by lazy { ApiClient() }
    val repo by lazy { Repository(db.records()) { onLocalChange() } }
    val catalog by lazy { Catalog.load(this) }
    val sync by lazy { SyncManager(db.records(), settings, api) }
    val localCoach by lazy { LocalCoach(repo, catalog) }
    val remote by lazy { com.anahi.app.data.sync.Remote(api, settings) }
    val health by lazy { HealthConnectManager(this, repo) }

    /** En pruebas se desactiva WorkManager. */
    open val backgroundWork = true

    private fun onLocalChange() {
        if (!backgroundWork) return
        scope.launch { if (settings.token() != null) SyncWorker.requestSoon(this@AnahiApp) }
    }

    override fun onCreate() {
        super.onCreate()
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CH_REMINDERS, "Recordatorios", NotificationManager.IMPORTANCE_DEFAULT).apply { description = "Agua, entrenamiento y pesaje" })
        nm.createNotificationChannel(NotificationChannel(CH_TIMER, "Descanso entre series", NotificationManager.IMPORTANCE_HIGH).apply { description = "Aviso al terminar el descanso" })
        if (backgroundWork) {
            SyncWorker.schedulePeriodic(this)
            ReminderWorker.schedule(this)
        }
    }

    /** Sincroniza ya, si hay sesión. Devuelve el mensaje de error o null. */
    suspend fun syncNow(): String? {
        if (settings.token() == null) return "Sin cuenta conectada"
        return try { sync.sync(); null } catch (e: Exception) { val m = e.message ?: "Error de red"; settings.setSyncResult(m); m }
    }

    companion object {
        const val CH_REMINDERS = "recordatorios"
        const val CH_TIMER = "descanso"
    }
}
