package com.tiketefactura.util

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.tiketefactura.R
import com.tiketefactura.MainActivity
import com.tiketefactura.data.BusinessRepository
import com.tiketefactura.data.BusinessRules
import com.tiketefactura.data.local.AppDatabase
import kotlinx.coroutines.flow.first
import java.io.File
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.concurrent.TimeUnit

@EntryPoint
@InstallIn(SingletonComponent::class)
interface MaintenanceEntryPoint {
    fun database(): AppDatabase
}

class MaintenanceWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result = runCatching {
        val db = EntryPointAccessors.fromApplication(applicationContext, MaintenanceEntryPoint::class.java).database()
        saveBackup(db)
        notifyLowStock(db)
        Result.success()
    }.getOrElse { Result.retry() }

    private suspend fun saveBackup(db: AppDatabase) {
        val directory = File(applicationContext.filesDir, "automatic-backups").apply { mkdirs() }
        val target = File(directory, "TiketeFactura-${LocalDate.now()}.json")
        val temporary = File(directory, "backup.tmp")
        temporary.writeText(BackupManager.export(db))
        if (target.exists()) target.delete()
        require(temporary.renameTo(target)) { "No se pudo completar el respaldo automático" }
        directory.listFiles { file -> file.extension == "json" }?.sortedByDescending { it.lastModified() }?.drop(7)?.forEach { it.delete() }
        applicationContext.getSharedPreferences("backup_status", Context.MODE_PRIVATE).edit {
            putString("last_auto_backup", java.time.LocalDateTime.now().toString())
        }
    }

    private suspend fun notifyLowStock(db: AppDatabase) {
        val low = db.productoDao().getAll().first().filter { it.tipo != BusinessRepository.TYPE_SERVICE && it.stock <= it.stockMinimo }
        if (low.isEmpty()) return
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(applicationContext, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val manager = applicationContext.getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) manager.createNotificationChannel(NotificationChannel(CHANNEL, "Alertas de inventario", NotificationManager.IMPORTANCE_DEFAULT))
        val detail = low.take(3).joinToString { it.nombre } + if (low.size > 3) " y ${low.size - 3} más" else ""
        val openApp = PendingIntent.getActivity(applicationContext, 0, Intent(applicationContext, MainActivity::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        manager.notify(LOW_STOCK_NOTIFICATION, NotificationCompat.Builder(applicationContext, CHANNEL)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle("Inventario bajo")
            .setContentText(detail)
            .setStyle(NotificationCompat.BigTextStyle().bigText("Revisa: $detail"))
            .setContentIntent(openApp)
            .setAutoCancel(true).build())
    }

    companion object {
        private const val CHANNEL = "inventory_alerts"
        private const val LOW_STOCK_NOTIFICATION = 2101
        fun schedule(context: Context) {
            val request = PeriodicWorkRequestBuilder<MaintenanceWorker>(24, TimeUnit.HOURS).build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork("maintenance", ExistingPeriodicWorkPolicy.KEEP, request)
            DailySummaryWorker.schedule(context)
        }
    }
}

/** Envía un resumen de las ventas del día al cierre de la jornada (20:00) si hubo ventas. */
class DailySummaryWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result = runCatching {
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(applicationContext, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            return Result.success()
        }
        val today = LocalDate.now()
        val prefs = applicationContext.getSharedPreferences("daily_summary", Context.MODE_PRIVATE)
        if (prefs.getString("last_date", null) == today.toString()) return Result.success()

        val db = EntryPointAccessors.fromApplication(applicationContext, MaintenanceEntryPoint::class.java).database()
        val activeToday = db.documentoDao().getAllWithItems().first()
            .filter { it.documento.estado != "ANULADA" && BusinessRules.datePart(it.documento.fecha) == today }
        if (activeToday.isEmpty()) return Result.success()

        val activeIds = activeToday.map { it.documento.id }.toSet()
        val returned = db.operacionesDao().reembolsos().first()
            .filter { BusinessRules.datePart(it.fecha) == today && it.documentoId in activeIds }
            .sumOf { it.monto }
        val netTotal = (activeToday.sumOf { it.documento.total } - returned).coerceAtLeast(0.0)
        val count = activeToday.size
        val salesText = if (count == 1) "1 venta" else "$count ventas"

        val manager = applicationContext.getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) {
            manager.createNotificationChannel(NotificationChannel(SUMMARY_CHANNEL, "Resumen diario", NotificationManager.IMPORTANCE_DEFAULT))
        }
        val openApp = PendingIntent.getActivity(applicationContext, 1, Intent(applicationContext, MainActivity::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val body = "Hoy vendiste ${PdfGenerator.money(netTotal)} en $salesText."
        manager.notify(
            DAILY_SUMMARY_NOTIFICATION,
            NotificationCompat.Builder(applicationContext, SUMMARY_CHANNEL)
                .setSmallIcon(R.drawable.ic_launcher_foreground)
                .setContentTitle("Resumen de tu día")
                .setContentText(body)
                .setStyle(NotificationCompat.BigTextStyle().bigText("$body Toca para revisar tus ganancias y caja."))
                .setContentIntent(openApp)
                .setAutoCancel(true)
                .build()
        )
        prefs.edit { putString("last_date", today.toString()) }
        Result.success()
    }.getOrElse { Result.retry() }

    companion object {
        private const val SUMMARY_CHANNEL = "daily_summary"
        private const val DAILY_SUMMARY_NOTIFICATION = 2102
        fun schedule(context: Context) {
            val now = LocalDateTime.now()
            val targetToday = now.toLocalDate().atTime(20, 0)
            val nextRun = if (now.isBefore(targetToday)) targetToday else targetToday.plusDays(1)
            val delayMinutes = Duration.between(now, nextRun).toMinutes().coerceAtLeast(1L)
            val request = PeriodicWorkRequestBuilder<DailySummaryWorker>(24, TimeUnit.HOURS)
                .setInitialDelay(delayMinutes, TimeUnit.MINUTES)
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork("daily_summary", ExistingPeriodicWorkPolicy.KEEP, request)
        }
    }
}
