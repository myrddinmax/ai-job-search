package com.anahi.app.health

import android.content.Context
import androidx.activity.result.contract.ActivityResultContract
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.PermissionController
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.SleepSessionRecord
import androidx.health.connect.client.records.WeightRecord
import androidx.health.connect.client.records.metadata.Metadata
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import androidx.health.connect.client.units.Mass
import com.anahi.app.data.BodyEntry
import com.anahi.app.data.Col
import com.anahi.app.data.Repository
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime

/** Integración opcional con Health Connect: importa peso y sueño; exporta pesajes. */
class HealthConnectManager(private val ctx: Context, private val repo: Repository) {
    enum class Availability { Available, NeedsUpdate, Unavailable }

    companion object {
        val PERMISSIONS = setOf(
            HealthPermission.getReadPermission(WeightRecord::class), HealthPermission.getWritePermission(WeightRecord::class),
            HealthPermission.getReadPermission(SleepSessionRecord::class),
        )
        private const val PROVIDER = "com.google.android.apps.healthdata"
    }

    fun availability(): Availability = when (HealthConnectClient.getSdkStatus(ctx, PROVIDER)) {
        HealthConnectClient.SDK_AVAILABLE -> Availability.Available
        HealthConnectClient.SDK_UNAVAILABLE_PROVIDER_UPDATE_REQUIRED -> Availability.NeedsUpdate
        else -> Availability.Unavailable
    }

    fun permissionContract(): ActivityResultContract<Set<String>, Set<String>> = PermissionController.createRequestPermissionResultContract()

    private val client by lazy { HealthConnectClient.getOrCreate(ctx) }

    private suspend fun granted() = availability() == Availability.Available && client.permissionController.getGrantedPermissions().containsAll(PERMISSIONS)

    /** Importa los últimos [days] días. Usa ids deterministas para no duplicar en reimportaciones. */
    suspend fun importRecent(days: Long): Int {
        if (!granted()) return 0
        val end = Instant.now(); val start = end.minus(Duration.ofDays(days))
        val zone = ZoneId.systemDefault()
        var n = 0
        val weights = client.readRecords(ReadRecordsRequest(WeightRecord::class, TimeRangeFilter.between(start, end))).records
        for (w in weights.filter { it.metadata.dataOrigin.packageName != ctx.packageName }) {
            val date = w.time.atZone(zone).toLocalDate().toString()
            repo.put(Col.BODY, BodyEntry.serializer(), BodyEntry(date, weightKg = Math.round(w.weight.inKilograms * 10) / 10.0, source = "health_connect"), "hc-weight-$date")
            n++
        }
        val sleeps = client.readRecords(ReadRecordsRequest(SleepSessionRecord::class, TimeRangeFilter.between(start, end))).records
        for ((date, list) in sleeps.groupBy { it.endTime.atZone(zone).toLocalDate().toString() }) {
            val hours = list.sumOf { Duration.between(it.startTime, it.endTime).toMinutes() } / 60.0
            repo.upsertSleep(Math.round(hours * 10) / 10.0, date = date, source = "health_connect"); n++
        }
        return n
    }

    suspend fun writeWeight(kg: Double) {
        if (!granted()) return
        val now = ZonedDateTime.now()
        client.insertRecords(listOf(WeightRecord(now.toInstant(), now.offset, Mass.kilograms(kg), Metadata.manualEntry())))
    }
}
