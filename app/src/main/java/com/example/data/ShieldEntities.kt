package com.example.data

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "shield_events")
data class ShieldEventEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val timestampMs: Long = System.currentTimeMillis(),
    val source: String,         // EventSource.key
    val sourceLabel: String,
    val facesDetected: Int,
    val facesBlurred: Int,
    val latencyMs: Long,
    val blurStyle: String,      // BlurStyle.key
    val engineLabel: String
)

@Entity(tableName = "app_profiles")
data class AppProfileEntity(
    @PrimaryKey val id: String,
    val appName: String,
    val category: String,
    val iconKey: String,
    val enabled: Boolean,
    val strictAllFaces: Boolean
)
