package com.saber.android.harness

import android.content.Context
import com.saber.android.core.database.NoteRepository
import com.saber.android.core.database.PreferencesRepository
import com.saber.android.core.model.CanvasMode
import com.saber.android.core.model.NoteDocument
import com.saber.android.core.model.PaperTemplate
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.runBlocking

/**
 * Seed/access point for instrumented tests.
 *
 * Resolves the same singleton [NoteRepository] / [PreferencesRepository]
 * that the launched app will use (both come from [TestDatabaseModule]
 * under the test runner), so data inserted here is visible to the UI
 * after `MainActivity` starts. Call [seedNote] / [seedPreferences]
 * *before* launching the activity.
 */
object TestSeed {

    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface Access {
        fun noteRepository(): NoteRepository
        fun preferencesRepository(): PreferencesRepository
    }

    fun access(context: Context): Access =
        EntryPointAccessors.fromApplication(context, Access::class.java)

    /** Creates a note through the production repository; returns its id. */
    fun seedNote(context: Context, title: String): String = runBlocking {
        access(context).noteRepository().createNote(
            title = title,
            canvasMode = CanvasMode.PAGED_VERTICAL,
            paperTemplate = PaperTemplate.RULED,
        )
    }

    /** Loads a persisted document (fails the test if the note is gone). */
    fun loadDocument(context: Context, noteId: String): NoteDocument = runBlocking {
        access(context).noteRepository().loadDocument(noteId)
    }

    fun repository(context: Context): NoteRepository = access(context).noteRepository()

    fun preferences(context: Context): PreferencesRepository = access(context).preferencesRepository()
}
