package com.pdfreader.core.common.port

import com.pdfreader.core.common.model.TtsVoiceInfo

/**
 * Read-only access to the platform text-to-speech engine's voice catalogue, used by the
 * settings feature to display availability and let the user choose voices without
 * depending on the TTS feature module.
 */
interface TtsVoiceCatalog {
    suspend fun refresh(): List<TtsVoiceInfo>
    suspend fun voices(): List<TtsVoiceInfo>
    suspend fun isEngineAvailable(): Boolean
    suspend fun enginePackage(): String?
}
