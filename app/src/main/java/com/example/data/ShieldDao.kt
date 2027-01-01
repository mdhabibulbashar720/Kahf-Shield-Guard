package com.example.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface ShieldDao {
    @Query("SELECT * FROM shield_events ORDER BY timestampMs DESC LIMIT 200")
    fun observeRecentEvents(): Flow<List<ShieldEventEntity>>

    @Query("SELECT COUNT(*) FROM shield_events")
    fun observeEventCount(): Flow<Int>

    @Query("SELECT COALESCE(SUM(facesBlurred), 0) FROM shield_events")
    fun observeTotalBlurred(): Flow<Int>

    @Query("SELECT COALESCE(AVG(latencyMs), 0) FROM shield_events")
    fun observeAverageLatency(): Flow<Double>

    @Query("SELECT COALESCE(MIN(latencyMs), 0) FROM shield_events")
    fun observeFastestLatency(): Flow<Long>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertEvent(event: ShieldEventEntity)

    @Query("DELETE FROM shield_events")
    suspend fun clearAllEvents()

    @Query("SELECT * FROM app_profiles ORDER BY appName ASC")
    fun observeAppProfiles(): Flow<List<AppProfileEntity>>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertProfilesIfAbsent(profiles: List<AppProfileEntity>)

    @Query("UPDATE app_profiles SET enabled = :enabled WHERE id = :id")
    suspend fun setProfileEnabled(id: String, enabled: Boolean)

    @Query("UPDATE app_profiles SET strictAllFaces = :strict WHERE id = :id")
    suspend fun setProfileStrict(id: String, strict: Boolean)
}
