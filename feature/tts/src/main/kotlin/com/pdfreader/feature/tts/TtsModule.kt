package com.pdfreader.feature.tts

import com.pdfreader.core.common.port.TtsPlaybackPort
import com.pdfreader.core.common.port.TtsVoiceCatalog
import com.pdfreader.feature.tts.engine.TtsEngineManager
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class TtsModule {
    @Binds
    @Singleton
    abstract fun bindTtsPlaybackPort(impl: TtsController): TtsPlaybackPort

    @Binds
    @Singleton
    abstract fun bindTtsVoiceCatalog(impl: TtsEngineManager): TtsVoiceCatalog
}
