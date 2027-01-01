package com.saber.android.core.database

import android.content.Context
import androidx.room.Room
import com.saber.android.core.model.InkStroke
import com.saber.android.core.model.NoteDocument
import com.saber.android.core.model.NotePage
import com.saber.android.core.model.PaperTemplate
import com.saber.android.core.model.StrokePoint
import com.saber.android.core.model.ToolType
import com.saber.android.core.sbncodec.Sbn2Codec
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], manifest = Config.NONE)
class SaberDatabaseTest {

    private lateinit var db: SaberDatabase
    private lateinit var folderDao: FolderDao
    private lateinit var noteDao: NoteDao
    private lateinit var tagDao: TagDao

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, SaberDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        folderDao = db.folderDao()
        noteDao = db.noteDao()
        tagDao = db.tagDao()
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun folderHierarchyColorUpdateAndDeleteWork() = runTest {
        val now = 1_700_000_000_000L
        folderDao.upsert(FolderEntity(id = "f-root", name = "University", colorName = "BLUE", createdAt = now, updatedAt = now))
        folderDao.upsert(FolderEntity(id = "f-child", name = "Calculus", parentId = "f-root", colorName = "GREEN", createdAt = now, updatedAt = now))

        val initial = folderDao.observeAllFolders().first()
        assertEquals(2, initial.size)
        assertEquals("f-root", initial.first { it.id == "f-child" }.parentId)

        folderDao.updateMeta("f-child", "Linear Algebra", "PURPLE", now + 1000)
        val updated = folderDao.observeAllFolders().first().first { it.id == "f-child" }
        assertEquals("Linear Algebra", updated.name)
        assertEquals("PURPLE", updated.colorName)

        folderDao.deleteById("f-child")
        assertEquals(1, folderDao.observeAllFolders().first().size)
    }

    @Test
    fun notesFavoritesTrashRestoreAndFts4SearchWork() = runTest {
        val now = 1_700_000_000_000L
        noteDao.upsert(
            NoteEntity(
                id = "n1",
                title = "Quantum Mechanics Lecture",
                searchableText = "Schrodinger equation wave function",
                createdAt = now,
                updatedAt = now + 10,
            ),
        )
        noteDao.upsert(
            NoteEntity(
                id = "n2",
                title = "Grocery List",
                searchableText = "Avocado matcha oat milk",
                createdAt = now,
                updatedAt = now + 20,
            ),
        )

        // Active ordering by updatedAt DESC
        val active = noteDao.observeActiveNotes().first()
        assertEquals(listOf("n2", "n1"), active.map { it.id })

        // FTS4 search matches title & searchable_text
        val ftsTitle = noteDao.searchNotesFts("Quantum*").first()
        assertEquals(listOf("n1"), ftsTitle.map { it.id })

        val ftsBody = noteDao.searchNotesFts("Schrodinger*").first()
        assertEquals(listOf("n1"), ftsBody.map { it.id })

        // Favorite toggle
        noteDao.setFavorite("n1", true)
        assertTrue(noteDao.getById("n1")!!.isFavorite)

        // Move to trash excludes from active & FTS search
        noteDao.moveToTrash("n1", now + 50)
        assertEquals(listOf("n2"), noteDao.observeActiveNotes().first().map { it.id })
        assertEquals(listOf("n1"), noteDao.observeTrashedNotes().first().map { it.id })
        assertTrue(noteDao.searchNotesFts("Quantum*").first().isEmpty())

        // Restore brings it back
        noteDao.restoreFromTrash("n1")
        assertFalse(noteDao.getById("n1")!!.isTrashed)
        assertEquals(2, noteDao.observeActiveNotes().first().size)

        // Trash & emptyTrash permanently deletes
        noteDao.moveToTrash("n2", now + 60)
        noteDao.emptyTrash()
        assertEquals(1, noteDao.countAll())
    }

    @Test
    fun tagsAttachAndDetachToNotes() = runTest {
        tagDao.upsert(TagEntity(id = "t1", name = "Exam", colorArgb = 0xFFE53838))
        tagDao.upsert(TagEntity(id = "t2", name = "Important", colorArgb = 0xFF358DF1))
        tagDao.attachTag(NoteTagCrossRef(noteId = "n1", tagId = "t1"))
        tagDao.attachTag(NoteTagCrossRef(noteId = "n1", tagId = "t2"))

        assertEquals(2, tagDao.observeAllTags().first().size)
        assertEquals(2, tagDao.observeAllCrossRefs().first().size)

        tagDao.detachTag("n1", "t1")
        val remaining = tagDao.observeAllCrossRefs().first()
        assertEquals(1, remaining.size)
        assertEquals("t2", remaining.single().tagId)
    }

    @Test
    fun noteRepositoryEndToEndPersistenceAndSbn2ImportExport() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val store = NoteDocumentStore(context)
        val repo = NoteRepository(noteDao, folderDao, tagDao, store)

        repo.ensureSeedData()
        val seededNotes = repo.observeActiveNotes().first()
        assertEquals(1, seededNotes.size)
        assertEquals("Welcome to Saber Native", seededNotes.single().title)
        assertEquals(2, repo.observeFolders().first().size)
        assertEquals(2, repo.observeTags().first().size)

        // Search finds seeded note via FTS
        val hits = repo.searchNotes("Saber").first()
        assertEquals(1, hits.size)

        // Export to .sbn2 and re-import as a new note
        val loaded = repo.loadDocument(seededNotes.single().id)
        val exportedFile = repo.exportSbn2(loaded)
        assertTrue(exportedFile.exists() && exportedFile.length() > 10)

        val importedId = repo.importSbn2(exportedFile.readBytes(), title = "Reimported Welcome")
        val reimported = repo.loadDocument(importedId)
        assertEquals("Reimported Welcome", reimported.title)
        assertEquals(loaded.pages.size, reimported.pages.size)
    }

    @Test
    fun importFromSbn2BytesPreservesStrokesForSbaArchive() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val store = NoteDocumentStore(context)
        val repo = NoteRepository(noteDao, folderDao, tagDao, store)
        val original = NoteDocument(
            id = "doc-sba-import-1",
            title = "Sba Import",
            lastViewedPageIndex = 1,
            pages = listOf(
                NotePage(
                    index = 0,
                    strokes = listOf(
                        InkStroke(
                            id = "s1",
                            pageIndex = 0,
                            toolType = ToolType.FOUNTAIN_PEN,
                            colorArgb = 0xFF358DF1,
                            size = 4.5f,
                            points = listOf(
                                StrokePoint(10f, 20f, 0.3f),
                                StrokePoint(50.5f, 80.25f, 0.7f),
                                StrokePoint(120f, 140f, 0.9f),
                            ),
                        ),
                    ),
                ),
                NotePage(
                    index = 1,
                    strokes = listOf(
                        InkStroke(
                            id = "s2",
                            pageIndex = 1,
                            toolType = ToolType.PENCIL,
                            colorArgb = 0xFF222222,
                            size = 3f,
                            points = listOf(
                                StrokePoint(15f, 25f, 0.6f),
                                StrokePoint(95f, 125f, 0.4f),
                            ),
                        ),
                    ),
                ),
            ),
        )
        val sbaBytes = Sbn2Codec.writeSba(original)
        assertTrue(sbaBytes[0] == 'P'.code.toByte() && sbaBytes[1] == 'K'.code.toByte())
        val importedId = repo.importSbn2(sbaBytes, title = "Imported Sba")
        val imported = repo.loadDocument(importedId)
        assertEquals(2, imported.pages.size)
        assertEquals(1, imported.pages[0].strokes.size)
        assertEquals(ToolType.FOUNTAIN_PEN, imported.pages[0].strokes[0].toolType)
        assertEquals(50.5f, imported.pages[0].strokes[0].points[1].x, 0.01f)
        assertEquals(1, imported.pages[1].strokes.size)
    }
}
