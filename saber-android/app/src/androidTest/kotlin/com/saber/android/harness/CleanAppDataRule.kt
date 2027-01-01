package com.saber.android.harness

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.rules.TestWatcher
import org.junit.runner.Description
import java.io.File

/**
 * Wipes every on-disk artifact the app writes under filesDir/cacheDir
 * before each instrumented test.
 *
 * Complements [TestDatabaseModule]: the Room DB and Preferences DataStore
 * are already in-memory/isolated, but [com.saber.android.core.database.NoteDocumentStore],
 * [com.saber.android.core.pdf.PdfDocumentManager] and
 * [com.saber.android.core.pdf.OfficeDocumentImporter] still write note
 * JSON, thumbnails, PDFs and exports to real dirs. Clearing them here
 * Keeps each M1 journey independent even when a previous test crashed
 * mid-write. Cleans in [finished] (AFTER the test's activity is torn
 * down) rather than [starting]: EditorViewModel.flushPendingSave()
 * fire-and-forgets an IO save on dispose — deleting filesDir/notes
 * while that save is writing its .tmp file races to ENOENT.
 */
class CleanAppDataRule : TestWatcher() {

    override fun finished(description: Description?) {
        clean(ApplicationProvider.getApplicationContext())
    }

    companion object {
        fun clean(context: Context) {
            listOf(
                "notes", "thumbnails", "pdfs", "images",
            ).forEach { name ->
                File(context.filesDir, name).deleteRecursively()
            }
            File(context.cacheDir, "exports").deleteRecursively()
            // Production DB/DataStore files too, in case a test ever runs
            // against the production graph (non-Hilt smoke tests).
            context.getDatabasePath("saber_native.db").delete()
            File(context.filesDir, "datastore/saber_preferences.preferences_pb").delete()
        }
    }
}
