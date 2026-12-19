package dev.continoid.android

import android.content.Context
import java.util.UUID

/**
 * The ID advertised in discovery and signed in pairing messages must outlive app updates.
 * Keep a copy with the pairing trust so losing the general preferences alone does not give
 * a still-paired phone a new ID. Both stores are cleared by Reset Everything.
 */
internal class LocalDeviceIdStore(context: Context) {
    private val preferences = context.getSharedPreferences("continoid", Context.MODE_PRIVATE)
    private val trust = context.getSharedPreferences("continoid.trust", Context.MODE_PRIVATE)
    private val primary get() = validId(preferences.getString("device_id", null))
    private val backup get() = validId(trust.getString("local_device_id", null))

    // The original preference takes precedence for compatibility with older builds.
    val existingId: String? get() = primary ?: backup

    fun loadOrCreate(): String {
        val id = existingId ?: UUID.randomUUID().toString()
        // Persist before discovery or pairing can advertise the ID. Keep the original
        // preference populated so a downgrade also continues to use the same ID.
        val backupSaved = backup == id || trust.edit().putString("local_device_id", id).commit()
        val primarySaved = primary == id || preferences.edit().putString("device_id", id).commit()
        check(primarySaved || backupSaved) { "Could not persist local device ID" }
        return id
    }

    private fun validId(value: String?): String? =
        value?.takeIf { runCatching { UUID.fromString(it).toString().equals(it, ignoreCase = true) }.getOrDefault(false) }
}
