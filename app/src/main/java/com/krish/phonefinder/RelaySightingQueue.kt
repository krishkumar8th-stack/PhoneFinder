package com.krish.phonefinder

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

internal data class PendingRelaySighting(
    val id: String,
    val beaconToken: String,
    val latitude: Double,
    val longitude: Double,
    val accuracyMeters: Float?,
    val rssi: Int,
    val seenAt: String
)

/**
 * Small durable, app-private queue for sightings waiting for network access.
 * Entries older than seven days are discarded and the queue is capped at 500.
 */
internal class RelaySightingQueue(context: Context) {
    private val preferences = context.applicationContext.getSharedPreferences(
        PREFS_NAME,
        Context.MODE_PRIVATE
    )

    @Synchronized
    fun enqueue(
        beaconToken: String,
        latitude: Double,
        longitude: Double,
        accuracyMeters: Float?,
        rssi: Int,
        seenAt: String
    ) {
        val items = readItems()
        pruneExpired(items)

        if (items.length() >= MAX_ITEMS) {
            items.remove(0)
        }

        items.put(
            JSONObject()
                .put("id", UUID.randomUUID().toString())
                .put("beaconToken", beaconToken)
                .put("latitude", latitude)
                .put("longitude", longitude)
                .put("accuracyMeters", accuracyMeters?.toDouble() ?: JSONObject.NULL)
                .put("rssi", rssi)
                .put("seenAt", seenAt)
                .put("queuedAt", System.currentTimeMillis())
        )
        save(items)
    }

    @Synchronized
    fun peekOldest(): PendingRelaySighting? {
        val items = readItems()
        pruneExpired(items)
        save(items)

        val item = items.optJSONObject(0) ?: return null
        return PendingRelaySighting(
            id = item.optString("id"),
            beaconToken = item.optString("beaconToken"),
            latitude = item.optDouble("latitude"),
            longitude = item.optDouble("longitude"),
            accuracyMeters = if (item.isNull("accuracyMeters")) null
                else item.optDouble("accuracyMeters").toFloat(),
            rssi = item.optInt("rssi"),
            seenAt = item.optString("seenAt")
        )
    }

    @Synchronized
    fun remove(id: String) {
        val items = readItems()
        val remaining = JSONArray()
        for (index in 0 until items.length()) {
            val item = items.optJSONObject(index) ?: continue
            if (item.optString("id") != id) remaining.put(item)
        }
        save(remaining)
    }

    private fun readItems(): JSONArray {
        val raw = preferences.getString(KEY_ITEMS, null) ?: return JSONArray()
        return runCatching { JSONArray(raw) }.getOrElse { JSONArray() }
    }

    private fun pruneExpired(items: JSONArray) {
        val cutoff = System.currentTimeMillis() - MAX_AGE_MS
        val retained = JSONArray()
        for (index in 0 until items.length()) {
            val item = items.optJSONObject(index) ?: continue
            if (item.optLong("queuedAt") >= cutoff) retained.put(item)
        }
        while (items.length() > 0) items.remove(0)
        for (index in 0 until retained.length()) {
            retained.optJSONObject(index)?.let(items::put)
        }
    }

    private fun save(items: JSONArray) {
        // commit() makes the queued location durable before the service continues.
        preferences.edit().putString(KEY_ITEMS, items.toString()).commit()
    }

    companion object {
        private const val PREFS_NAME = "phone_finder_relay_queue"
        private const val KEY_ITEMS = "pending_sightings"
        private const val MAX_ITEMS = 500
        private const val MAX_AGE_MS = 7L * 24L * 60L * 60L * 1000L
    }
}
