package com.pdfreader.core.database

import android.content.Context
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import com.pdfreader.core.common.repository.AnnotationRepository
import com.pdfreader.core.common.repository.BookmarkRepository
import com.pdfreader.core.common.repository.DocumentContentRepository
import com.pdfreader.core.common.repository.DocumentRepository
import com.pdfreader.core.common.repository.FolderGrantRepository
import com.pdfreader.core.common.repository.ReadingProgressRepository
import com.pdfreader.core.common.repository.SearchRepository
import com.pdfreader.core.common.repository.TtsProgressRepository
import com.pdfreader.core.common.repository.TtsSettingsRepository
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.Dispatchers
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {
    /**
     * Room runs on the bundled SQLite driver (SQLite compiled with FTS5) because the platform
     * SQLite shipped by stock Android has no FTS5 module. The FTS5 virtual table and triggers
     * are created lazily by [FtsIndex], with an automatic LIKE fallback if FTS5 is unavailable.
     */
    @Provides
    @Singleton
    fun provideDatabase(@ApplicationContext context: Context): PdfReaderDatabase =
        Room.databaseBuilder(context, PdfReaderDatabase::class.java, "pdf_reader.db")
            .setDriver(BundledSQLiteDriver())
            .setQueryCoroutineContext(Dispatchers.IO)
            .addMigrations(*DatabaseMigrations.ALL)
            .setJournalMode(RoomDatabase.JournalMode.TRUNCATE)
            .build()
}

@Module
@InstallIn(SingletonComponent::class)
abstract class RepositoryBindingsModule {
    @Binds @Singleton abstract fun bindFolderGrantRepository(impl: RoomFolderGrantRepository): FolderGrantRepository
    @Binds @Singleton abstract fun bindDocumentRepository(impl: RoomDocumentRepository): DocumentRepository
    @Binds @Singleton abstract fun bindReadingProgressRepository(impl: RoomReadingProgressRepository): ReadingProgressRepository
    @Binds @Singleton abstract fun bindDocumentContentRepository(impl: RoomDocumentContentRepository): DocumentContentRepository
    @Binds @Singleton abstract fun bindSearchRepository(impl: RoomSearchRepository): SearchRepository
    @Binds @Singleton abstract fun bindAnnotationRepository(impl: RoomAnnotationRepository): AnnotationRepository
    @Binds @Singleton abstract fun bindBookmarkRepository(impl: RoomBookmarkRepository): BookmarkRepository
    @Binds @Singleton abstract fun bindTtsProgressRepository(impl: RoomTtsProgressRepository): TtsProgressRepository
    @Binds @Singleton abstract fun bindTtsSettingsRepository(impl: RoomTtsSettingsRepository): TtsSettingsRepository
}
