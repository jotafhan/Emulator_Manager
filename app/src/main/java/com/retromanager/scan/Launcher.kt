package com.retromanager.scan

import android.content.Context
import android.content.Intent
import android.net.Uri
import com.retromanager.data.Rom

/**
 * Opens a ROM in another app with a normal "open this file" intent. It works with emulators that can open a game
 * file by themselves; the app to use can be chosen per system (otherwise Android shows its own chooser).
 */
object Launcher {
    data class AppOption(val label: String, val pkg: String)

    private fun base(rom: Rom): Intent =
        Intent(Intent.ACTION_VIEW)
            .setDataAndType(Uri.parse(rom.uri), "application/octet-stream")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)

    fun intentFor(rom: Rom, pkg: String?): Intent {
        val i = base(rom)
        return if (pkg != null) i.setPackage(pkg)
        else Intent.createChooser(i, rom.name).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    fun installed(ctx: Context, pkg: String): Boolean =
        try { ctx.packageManager.getPackageInfo(pkg, 0); true } catch (e: Exception) { false }

    fun label(ctx: Context, pkg: String): String = try {
        val pm = ctx.packageManager
        pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
    } catch (e: Exception) { pkg }

    /** Apps that can open this ROM (the exact intent used to play it). */
    @Suppress("DEPRECATION")
    fun resolve(ctx: Context, rom: Rom): List<AppOption> {
        val pm = ctx.packageManager
        return try {
            pm.queryIntentActivities(base(rom), 0)
                .map { AppOption(it.loadLabel(pm).toString(), it.activityInfo.packageName) }
                .distinctBy { it.pkg }
                .sortedBy { it.label.lowercase() }
        } catch (e: Exception) { emptyList() }
    }
}
