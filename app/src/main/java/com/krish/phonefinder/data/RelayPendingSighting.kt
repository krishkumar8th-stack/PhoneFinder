package com.krish.phonefinder.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * A relay sighting awaiting authenticated upload. Stored locally only on
 * an opted-in helper device and removed after upload or expiry.
 */
@Entity(tableName = "relay_pending_sightings")
data class RelayPendingSighting(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val beaconToken: String,
    val latitude: Double,
    val longitude: Double,
    val accuracyMeters: Float?,
    val rssi: Int,
    val seenAt: Long,
    @ColumnInfo(defaultValue = "0") val hopCount: Int = 0,
    val attemptCount: Int = 0,
    val nextAttemptAt: Long = System.currentTimeMillis(),
    val queuedAt: Long = System.currentTimeMillis()
)
