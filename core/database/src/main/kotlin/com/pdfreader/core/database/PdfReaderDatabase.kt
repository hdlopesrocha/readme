package com.pdfreader.core.database

import androidx.room.Database
import androidx.room.RoomDatabase

@Database(
    entities = [
        FolderGrantEntity::class,
        DocumentEntity::class,
        TtsSettingsEntity::class,
        PageEntity::class,
        TextBlockEntity::class,
        DocumentSectionEntity::class,
        SearchEntryEntity::class,
        ReadingProgressEntity::class,
        BookmarkEntity::class,
        AnnotationEntity::class,
        TtsProgressEntity::class,
        SearchHistoryEntity::class,
    ],
    version = 2,
    exportSchema = true,
)
abstract class PdfReaderDatabase : RoomDatabase() {
    abstract fun folderGrantDao(): FolderGrantDao
    abstract fun documentDao(): DocumentDao
    abstract fun pageDao(): PageDao
    abstract fun textBlockDao(): TextBlockDao
    abstract fun sectionDao(): SectionDao
    abstract fun searchEntryDao(): SearchEntryDao
    abstract fun readingProgressDao(): ReadingProgressDao
    abstract fun bookmarkDao(): BookmarkDao
    abstract fun annotationDao(): AnnotationDao
    abstract fun ttsProgressDao(): TtsProgressDao
    abstract fun ttsSettingsDao(): TtsSettingsDao
    abstract fun searchHistoryDao(): SearchHistoryDao
}
