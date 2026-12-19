package com.krish.phonefinder.data

import kotlinx.coroutines.flow.Flow

class LocationRepository(
    private val locationDao: LocationDao
) {

    suspend fun saveLocation(
        latitude: Double,
        longitude: Double
    ) {
        val location = LocationEntity(
            latitude = latitude,
            longitude = longitude
        )

        locationDao.insertLocation(location)
    }

    fun getAllLocations(): Flow<List<LocationEntity>> {
        return locationDao.getAllLocations()
    }

    suspend fun getLatestLocation(): LocationEntity? {
        return locationDao.getLatestLocation()
    }

    suspend fun deleteAllLocations() {
        locationDao.deleteAllLocations()
    }
}