package com.anahi.app.notify

import android.Manifest
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.*
import com.anahi.app.AnahiApp
import com.anahi.app.MainActivity
import com.anahi.app.R
import com.anahi.app.data.*
import com.anahi.app.domain.computeTargets
import kotlinx.coroutines.flow.first
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.util.concurrent.TimeUnit

/**
 * Recordatorios inteligentes: se evalúan cada hora y solo notifican cuando hace falta
 * (agua atrasada respecto a la meta, entrenamiento planificado sin hacer, pesaje semanal).
 * Cada tipo notifica como máximo una vez por día.
 */
class ReminderWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext as AnahiApp
        val s = app.settings.current()
        if (!s.onboarded) return Result.success()
        val now = LocalTime.now(); val d = today()
        val repo = app.repo
        val profile = repo.profileNow()
        if (s.remindWater && now.hour in 10..20 && app.settings.lastNotified("water") != d) {
            val target = computeTargets(profile, repo.latestWeight()?.weightKg).waterMl
            val drank = repo.range(Col.WATER, WaterEntry.serializer(), d, d).sumOf { it.value.ml }
            val expected = target * ((now.hour - 8).coerceIn(0, 13) / 13.0)
            if (drank < expected - 500) {
                notify(1, "Un vasito de agua 💧", "Llevás ${drank.toInt()} ml de ${target} ml. Te faltan ${(target - drank).toInt()} ml para tu meta.", "nutricion")
                app.settings.setNotified("water", d)
            }
        }
        if (s.remindWorkout && now.hour in 17..20 && app.settings.lastNotified("workout") != d) {
            val plan = repo.range(Col.PLAN, PlanEntry.serializer(), d, d).firstOrNull { !it.value.done }
            val done = repo.range(Col.WORKOUT, Workout.serializer(), d, d).any { it.value.status == "completado" }
            if (plan != null && !done) {
                notify(2, "Tu entrenamiento te espera 🌸", "Hoy toca: ${plan.value.name}. ¿Lo hacemos? Aunque sean 20 minutos, suma.", "entrenar")
                app.settings.setNotified("workout", d)
            }
        }
        if (s.remindWeigh && LocalDate.now().dayOfWeek == DayOfWeek.MONDAY && now.hour in 7..11 && app.settings.lastNotified("weigh") != d) {
            val last = repo.latestWeight()?.date
            if (last == null || last < d.plusDays(-6)) {
                notify(3, "Pesaje semanal", "Si querés, registrá tu peso en ayunas: es un dato más, no una calificación.", "progreso")
                app.settings.setNotified("weigh", d)
            }
        }
        return Result.success()
    }

    private fun notify(id: Int, title: String, text: String, route: String) {
        val ctx = applicationContext
        if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED && android.os.Build.VERSION.SDK_INT >= 33) return
        val pi = PendingIntent.getActivity(ctx, id, Intent(ctx, MainActivity::class.java).putExtra("route", route).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val n = NotificationCompat.Builder(ctx, AnahiApp.CH_REMINDERS).setSmallIcon(R.drawable.ic_notification).setContentTitle(title).setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text)).setContentIntent(pi).setAutoCancel(true).build()
        runCatching { NotificationManagerCompat.from(ctx).notify(id, n) }
    }

    companion object {
        fun schedule(ctx: Context) {
            WorkManager.getInstance(ctx).enqueueUniquePeriodicWork("reminders", ExistingPeriodicWorkPolicy.KEEP, PeriodicWorkRequestBuilder<ReminderWorker>(1, TimeUnit.HOURS).build())
        }
    }
}
