package com.krish.phonefinder.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query

@Dao
interface RelayPendingSightingDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(sighting: RelayPendingSighting): Long

    @Query("SELECT EXISTS(SELECT 1 FROM relay_pending_sightings WHERE beaconToken = :token AND seenAt = :seenAt AND latitude = :latitude AND longitude = :longitude)")
    suspend fun hasObservation(token: String, seenAt: Long, latitude: Double, longitude: Double): Boolean

    @Query("UPDATE relay_pending_sightings SET hopCount = MAX(hopCount, :hopCount) WHERE beaconToken = :token AND seenAt = :seenAt AND latitude = :latitude AND longitude = :longitude")
    suspend fun updateHopCount(token: String, seenAt: Long, latitude: Double, longitude: Double, hopCount: Int)

    @Query("SELECT * FROM relay_pending_sightings WHERE beaconToken = :token ORDER BY seenAt DESC LIMIT 1")
    suspend fun getLatestForToken(token: String): RelayPendingSighting?

    @Query("SELECT * FROM relay_pending_sightings WHERE nextAttemptAt <= :now ORDER BY queuedAt ASC LIMIT 25")
    suspend fun getDue(now: Long): List<RelayPendingSighting>

    @Query("SELECT * FROM relay_pending_sightings WHERE hopCount < 8 ORDER BY queuedAt DESC LIMIT 10")
    suspend fun getRecentForPeer(): List<RelayPendingSighting>

    @Query("UPDATE relay_pending_sightings SET attemptCount = :attempts, nextAttemptAt = :nextAttemptAt WHERE id = :id")
    suspend fun scheduleRetry(id: Long, attempts: Int, nextAttemptAt: Long)

    @Query("DELETE FROM relay_pending_sightings WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("DELETE FROM relay_pending_sightings")
    suspend fun deleteAll()

    @Query("DELETE FROM relay_pending_sightings WHERE queuedAt < :cutoff")
    suspend fun deleteExpired(cutoff: Long)

    @Query("DELETE FROM relay_pending_sightings WHERE id NOT IN (SELECT id FROM relay_pending_sightings ORDER BY queuedAt DESC LIMIT 100)")
    suspend fun keepNewestHundred()
}
