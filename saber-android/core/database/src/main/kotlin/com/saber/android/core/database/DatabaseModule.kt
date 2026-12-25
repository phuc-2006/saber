package com.saber.android.core.database

import android.content.Context
import androidx.room.Room
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {
    @Provides
    @Singleton
    fun provideSaberDatabase(@ApplicationContext context: Context): SaberDatabase =
        Room.databaseBuilder(
            context,
            SaberDatabase::class.java,
            "saber_native.db",
        ).fallbackToDestructiveMigration(dropAllTables = true).build()

    @Provides
    fun provideFolderDao(db: SaberDatabase): FolderDao = db.folderDao()

    @Provides
    fun provideNoteDao(db: SaberDatabase): NoteDao = db.noteDao()

    @Provides
    fun provideTagDao(db: SaberDatabase): TagDao = db.tagDao()
}
