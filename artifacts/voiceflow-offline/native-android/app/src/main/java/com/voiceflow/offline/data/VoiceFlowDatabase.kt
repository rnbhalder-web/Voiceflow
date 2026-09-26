package com.voiceflow.offline.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(entities = [SessionEntity::class], version = 1, exportSchema = false)
abstract class VoiceFlowDatabase : RoomDatabase() {
    abstract fun sessionDao(): SessionDao

    companion object {
        fun create(context: Context): VoiceFlowDatabase =
            Room.databaseBuilder(
                context,
                VoiceFlowDatabase::class.java,
                "voiceflow-local.db",
            ).build()
    }
}