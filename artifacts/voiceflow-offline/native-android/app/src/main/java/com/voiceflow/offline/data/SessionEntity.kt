package com.voiceflow.offline.data

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "sessions")
data class SessionEntity(
    @PrimaryKey val id: String,
    val transcript: String,
    val language: String,
    val createdAt: Long,
)