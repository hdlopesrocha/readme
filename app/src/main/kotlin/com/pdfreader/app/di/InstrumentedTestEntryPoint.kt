package com.pdfreader.app.di

import com.pdfreader.core.common.repository.AnnotationRepository
import com.pdfreader.core.common.repository.BookmarkRepository
import com.pdfreader.core.common.repository.DocumentContentRepository
import com.pdfreader.core.common.repository.DocumentRepository
import com.pdfreader.core.common.repository.FolderGrantRepository
import com.pdfreader.core.common.repository.PreferencesRepository
import com.pdfreader.core.common.repository.ReadingProgressRepository
import com.pdfreader.core.common.repository.TtsProgressRepository
import com.pdfreader.core.filesystem.TtsAudioCache
import com.pdfreader.feature.tts.TtsController
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

/**
 * Hilt entry point used by instrumented tests to seed data and drive the real TTS
 * controller inside the application component.
 */
@EntryPoint
@InstallIn(SingletonComponent::class)
interface InstrumentedTestEntryPoint {
    fun ttsController(): TtsController
    fun documentRepository(): DocumentRepository
    fun folderGrantRepository(): FolderGrantRepository
    fun documentContentRepository(): DocumentContentRepository
    fun preferencesRepository(): PreferencesRepository
    fun ttsProgressRepository(): TtsProgressRepository
    fun ttsAudioCache(): TtsAudioCache
    fun bookmarkRepository(): BookmarkRepository
    fun annotationRepository(): AnnotationRepository
    fun readingProgressRepository(): ReadingProgressRepository
}
