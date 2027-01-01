package com.saber.android.harness

import android.content.Context
import androidx.room.Room
import com.saber.android.core.database.DatabaseModule
import com.saber.android.core.database.PreferencesRepository
import com.saber.android.core.database.SaberDatabase
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import dagger.hilt.testing.TestInstallIn
import javax.inject.Singleton

/**
 * Instrumented-only Hilt module.
 *
 * Replaces the production [com.saber.android.core.database.DatabaseModule]
 * bindings with an in-memory Room database and an isolated Preferences
 * DataStore file, so M1 tests can launch the real [com.saber.android.MainActivity]
 * without touching `saber_native.db` / `saber_preferences` on the emulator.
 *
 * Installed only in androidTest (kspAndroidTest). The shapes below mirror
 * the production bindings one-for-one so a signature change in production
 * fails here at compile time instead of silently in a test run.
 */
@Module
@TestInstallIn(
    components = [SingletonComponent::class],
    replaces = [DatabaseModule::class],
)
object TestDatabaseModule {

    @Provides
    @Singleton
    fun provideSaberDatabase(@ApplicationContext context: Context): SaberDatabase =
        Room.inMemoryDatabaseBuilder(context, SaberDatabase::class.java)
            .allowMainThreadQueries()
            .build()

    @Provides
    fun provideFolderDao(db: SaberDatabase) = db.folderDao()

    @Provides
    fun provideNoteDao(db: SaberDatabase) = db.noteDao()

    @Provides
    fun provideTagDao(db: SaberDatabase) = db.tagDao()

    @Provides
    @Singleton
    fun providePreferencesRepository(@ApplicationContext context: Context): PreferencesRepository =
        PreferencesRepository.createIsolatedForTest(context.cacheDir)
}
