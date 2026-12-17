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
import com.tiketefactura.data.local.AppDatabase
import kotlinx.coroutines.flow.first
import java.io.File
import java.time.LocalDate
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
        }
    }
}
