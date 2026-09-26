package com.voiceflow.offline

import android.app.Application
import com.voiceflow.offline.data.VoiceFlowDatabase
import com.voiceflow.offline.data.VoiceFlowRepository

class VoiceFlowApplication : Application() {
    val database by lazy { VoiceFlowDatabase.create(this) }
    val repository by lazy { VoiceFlowRepository(database.sessionDao()) }
}