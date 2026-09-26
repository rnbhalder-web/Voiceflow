package com.voiceflow.offline.data

import kotlinx.coroutines.flow.Flow

class VoiceFlowRepository(private val dao: SessionDao) {
    val sessions: Flow<List<SessionEntity>> = dao.observeSessions()

    suspend fun save(transcript: String, language: String) {
        if (transcript.isBlank()) return
        dao.insert(
            SessionEntity(
                id = "${System.currentTimeMillis()}-${transcript.hashCode()}",
                transcript = transcript.trim(),
                language = language,
                createdAt = System.currentTimeMillis(),
            ),
        )
    }
}