package com.anahi.app.data

import android.content.Context
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.util.UUID

private val Context.settingsStore by preferencesDataStore("settings")
private val Context.authStore by preferencesDataStore("auth")

data class SettingsState(
    val onboarded: Boolean = false,
    val theme: String = "system",
    val serverUrl: String = "",
    val email: String = "",
    val loggedIn: Boolean = false,
    val lastSync: Long = 0,
    val lastSyncError: String? = null,
    val remindWater: Boolean = true,
    val remindWorkout: Boolean = true,
    val remindWeigh: Boolean = true,
    val healthConnect: Boolean = false,
    val serverAi: Boolean = false,
)

/** Preferencias (DataStore). El token se guarda aparte y se excluye de las copias de seguridad. */
class Settings(private val ctx: Context) {
    private object K {
        val onboarded = booleanPreferencesKey("onboarded"); val theme = stringPreferencesKey("theme")
        val server = stringPreferencesKey("server"); val email = stringPreferencesKey("email")
        val cursor = longPreferencesKey("cursor"); val device = stringPreferencesKey("device")
        val lastSync = longPreferencesKey("lastSync"); val lastErr = stringPreferencesKey("lastErr")
        val rWater = booleanPreferencesKey("rWater"); val rWorkout = booleanPreferencesKey("rWorkout"); val rWeigh = booleanPreferencesKey("rWeigh")
        val hc = booleanPreferencesKey("hc"); val ai = booleanPreferencesKey("ai")
        val token = stringPreferencesKey("token")
        fun notified(kind: String) = stringPreferencesKey("notified_$kind")
    }

    val state: Flow<SettingsState> = ctx.settingsStore.data.map { p ->
        SettingsState(
            onboarded = p[K.onboarded] ?: false, theme = p[K.theme] ?: "system", serverUrl = p[K.server] ?: "", email = p[K.email] ?: "",
            loggedIn = (p[K.email] ?: "").isNotEmpty(), lastSync = p[K.lastSync] ?: 0, lastSyncError = p[K.lastErr],
            remindWater = p[K.rWater] ?: true, remindWorkout = p[K.rWorkout] ?: true, remindWeigh = p[K.rWeigh] ?: true,
            healthConnect = p[K.hc] ?: false, serverAi = p[K.ai] ?: false,
        )
    }

    suspend fun current() = state.first()
    suspend fun token(): String? = ctx.authStore.data.first()[K.token]
    suspend fun cursor(): Long = ctx.settingsStore.data.first()[K.cursor] ?: 0
    suspend fun deviceId(): String {
        val cur = ctx.settingsStore.data.first()[K.device]
        if (cur != null) return cur
        val id = "android-" + UUID.randomUUID().toString().take(8)
        ctx.settingsStore.edit { it[K.device] = id }
        return id
    }

    suspend fun setOnboarded(v: Boolean) = ctx.settingsStore.edit { it[K.onboarded] = v }
    suspend fun setTheme(v: String) = ctx.settingsStore.edit { it[K.theme] = v }
    suspend fun setServer(url: String) = ctx.settingsStore.edit { it[K.server] = url.trim().trimEnd('/') }
    suspend fun setCursor(c: Long) = ctx.settingsStore.edit { it[K.cursor] = c }
    suspend fun setAiAvailable(v: Boolean) = ctx.settingsStore.edit { it[K.ai] = v }
    suspend fun setSyncResult(error: String?) = ctx.settingsStore.edit {
        if (error == null) { it[K.lastSync] = System.currentTimeMillis(); it.remove(K.lastErr) } else it[K.lastErr] = error
    }
    suspend fun setReminder(kind: String, v: Boolean) = ctx.settingsStore.edit {
        when (kind) { "water" -> it[K.rWater] = v; "workout" -> it[K.rWorkout] = v; else -> it[K.rWeigh] = v }
    }
    suspend fun setHealthConnect(v: Boolean) = ctx.settingsStore.edit { it[K.hc] = v }
    suspend fun login(email: String, token: String) {
        ctx.authStore.edit { it[K.token] = token }
        ctx.settingsStore.edit { it[K.email] = email; it[K.cursor] = 0 }
    }
    suspend fun logout() {
        ctx.authStore.edit { it.remove(K.token) }
        ctx.settingsStore.edit { it.remove(K.email); it[K.cursor] = 0; it.remove(K.lastErr) }
    }
    suspend fun lastNotified(kind: String): String? = ctx.settingsStore.data.first()[K.notified(kind)]
    suspend fun setNotified(kind: String, value: String) = ctx.settingsStore.edit { it[K.notified(kind)] = value }
}
