package com.retromanager.data

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.retromanager.scan.SsCreds

/** Stores scraper credentials encrypted (Android Keystore). Falls back to private prefs if the keystore is unavailable. */
class Secrets(ctx: Context) {
    private val prefs: SharedPreferences = try {
        val key = MasterKey.Builder(ctx).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build()
        EncryptedSharedPreferences.create(
            ctx, "secrets", key,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
    } catch (e: Exception) {
        ctx.getSharedPreferences("secrets_plain", Context.MODE_PRIVATE)
    }

    fun load() = SsCreds(
        user = prefs.getString("ss_user", "") ?: "",
        pass = prefs.getString("ss_pass", "") ?: "",
        devId = prefs.getString("ss_dev_id", "") ?: "",
        devPass = prefs.getString("ss_dev_pass", "") ?: ""
    )

    fun save(c: SsCreds) {
        prefs.edit()
            .putString("ss_user", c.user).putString("ss_pass", c.pass)
            .putString("ss_dev_id", c.devId).putString("ss_dev_pass", c.devPass)
            .apply()
    }
}
