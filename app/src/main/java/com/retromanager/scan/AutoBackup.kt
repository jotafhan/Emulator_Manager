package com.retromanager.scan

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.CancellationException
import org.json.JSONArray
import java.util.concurrent.TimeUnit

/** Background save backup. Uses the folders and settings saved by the Backup screen; nothing to configure here. */
class AutoBackupWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val prefs = applicationContext.getSharedPreferences("prefs", Context.MODE_PRIVATE)
        val dest = prefs.getString("backup_dest", null)
        val sources = try {
            val a = JSONArray(prefs.getString("backup_sources", "[]") ?: "[]")
            (0 until a.length()).map { val o = a.getJSONObject(it); SaveSource(o.getString("label"), o.getString("uri")) }
        } catch (e: Exception) { emptyList() }
        if (dest == null || sources.isEmpty()) return Result.success() // not configured yet: nothing to do

        val code = try {
            BackupManager(applicationContext).backup(sources, dest, prefs.getInt("backup_keep", 10), "saves") { }.code
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            "ERROR"
        }
        prefs.edit().putLong("auto_backup_at", System.currentTimeMillis()).putString("auto_backup_code", code).apply()
        return Result.success()
    }
}

object AutoBackup {
    const val NAME = "auto_backup"

    /** mode: OFF | DAILY | WEEKLY. The exact time is chosen by Android (battery / storage constraints apply). */
    fun schedule(ctx: Context, mode: String) {
        val wm = WorkManager.getInstance(ctx)
        if (mode != "DAILY" && mode != "WEEKLY") {
            wm.cancelUniqueWork(NAME)
            return
        }
        val days = if (mode == "DAILY") 1L else 7L
        val request = PeriodicWorkRequestBuilder<AutoBackupWorker>(days, TimeUnit.DAYS)
            .setConstraints(Constraints.Builder().setRequiresBatteryNotLow(true).setRequiresStorageNotLow(true).build())
            .build()
        wm.enqueueUniquePeriodicWork(NAME, ExistingPeriodicWorkPolicy.UPDATE, request)
    }
}
