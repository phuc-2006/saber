package com.saber.android.feature.editor

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.saber.android.core.database.NoteDocumentStore
import com.saber.android.core.database.NoteRepository
import com.saber.android.core.database.PreferencesRepository
import com.saber.android.core.database.SaberDatabase
import com.saber.android.core.model.CanvasMode
import com.saber.android.core.model.InkStroke
import com.saber.android.core.model.PaperTemplate
import com.saber.android.core.model.RectBounds
import com.saber.android.core.model.StrokePoint
import com.saber.android.core.model.ToolType
import com.saber.android.core.pdf.PdfDocumentManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], manifest = Config.NONE)
class EditorViewModelTest {

    private val testDispatcher = UnconfinedTestDispatcher()
    private lateinit var context: Context
    private lateinit var db: SaberDatabase
    private lateinit var repository: NoteRepository
    private lateinit var prefsRepository: PreferencesRepository
    private lateinit var pdfManager: PdfDocumentManager
    private lateinit var viewModel: EditorViewModel

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, SaberDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val store = NoteDocumentStore(context)
        repository = NoteRepository(db.noteDao(), db.folderDao(), db.tagDao(), store)
        prefsRepository = PreferencesRepository(context)
        pdfManager = PdfDocumentManager(context)
        viewModel = EditorViewModel(repository, prefsRepository, pdfManager)
    }

    @After
    fun tearDown() {
        db.close()
        Dispatchers.resetMain()
    }

    @Test
    fun undoRedoMultiNoteTabsAndPageOperationsWork() = runBlocking {
        val note1Id = repository.createNote(
            title = "Math Notes",
            canvasMode = CanvasMode.PAGED_VERTICAL,
            paperTemplate = PaperTemplate.GRID,
        )
        val note2Id = repository.createNote(
            title = "Chemistry Lab",
            canvasMode = CanvasMode.PAGED_VERTICAL,
            paperTemplate = PaperTemplate.HEXAGONAL_GRID,
        )

        // Open note 1, then open note 2 -> both appear in openTabs
        viewModel.openNote(note1Id, isDarkMode = false)
        val state1 = withTimeout(5_000) {
            viewModel.uiState.first { it.isLoaded && it.document.id == note1Id }
        }
        assertEquals("Math Notes", state1.document.title)
        assertEquals(1, state1.openTabs.size)

        viewModel.openNote(note2Id, isDarkMode = false)
        val state2 = withTimeout(5_000) {
            viewModel.uiState.first { it.isLoaded && it.document.id == note2Id }
        }
        assertEquals("Chemistry Lab", state2.document.title)
        assertEquals(2, state2.openTabs.size)

        // Commit stroke -> undo -> redo
        val stroke = InkStroke(
            id = "stroke-1",
            pageIndex = 0,
            toolType = ToolType.FOUNTAIN_PEN,
            colorArgb = 0xFF358DF1,
            size = 4f,
            points = listOf(StrokePoint(50f, 50f), StrokePoint(200f, 100f)),
        )
        viewModel.commitStroke(stroke)
        assertEquals(1, viewModel.uiState.value.currentPage.strokes.size)
        assertTrue(viewModel.uiState.value.canUndo)
        assertFalse(viewModel.uiState.value.canRedo)

        viewModel.undo()
        assertEquals(0, viewModel.uiState.value.currentPage.strokes.size)
        assertFalse(viewModel.uiState.value.canUndo)
        assertTrue(viewModel.uiState.value.canRedo)

        viewModel.redo()
        assertEquals(1, viewModel.uiState.value.currentPage.strokes.size)

        // Page insert, duplicate, bookmark, and delete
        viewModel.addNewPageAfterCurrent()
        assertEquals(2, viewModel.uiState.value.document.pages.size)
        assertEquals(1, viewModel.uiState.value.currentPageIndex)

        viewModel.toggleCurrentPageBookmark()
        assertTrue(viewModel.uiState.value.currentPage.isBookmarked)

        viewModel.duplicatePage(1)
        assertEquals(3, viewModel.uiState.value.document.pages.size)

        viewModel.deletePage(2)
        assertEquals(2, viewModel.uiState.value.document.pages.size)

        // Study Tape add & global reveal toggle
        viewModel.addStudyTape(RectBounds(100f, 200f, 300f, 240f))
        assertEquals(1, viewModel.uiState.value.currentPage.studyTapes.size)
        assertFalse(viewModel.uiState.value.currentPage.studyTapes.single().isRevealed)

        viewModel.toggleAllStudyTapes()
        assertTrue(viewModel.uiState.value.currentPage.studyTapes.single().isRevealed)

        // Close active tab switches cleanly back to remaining tab
        var closedAll = false
        viewModel.closeTab(note2Id) { closedAll = true }
        val afterClose = withTimeout(5_000) {
            viewModel.uiState.first { it.document.id == note1Id && it.openTabs.size == 1 }
        }
        assertFalse(closedAll)
        assertEquals(note1Id, afterClose.document.id)
        assertEquals(1, afterClose.openTabs.size)
    }

    // Upstream #1918: pencil -> eraser -> auto-deselect must restore the
    // PENCIL the user was actually using, not the FOUNTAIN_PEN default.
    @Test
    fun eraserAutoDeselectRestoresLastDrawingTool_upstream1918() = runBlocking {
        val noteId = repository.createNote(
            title = "Tool Restore",
            canvasMode = CanvasMode.PAGED_VERTICAL,
            paperTemplate = PaperTemplate.RULED,
        )
        viewModel.openNote(noteId, isDarkMode = false)
        withTimeout(5_000) {
            while (!viewModel.uiState.value.isLoaded) { /* wait */ }
        }
        viewModel.selectTool(ToolType.PENCIL)
        assertEquals(ToolType.PENCIL, viewModel.uiState.value.toolConfig.activeTool)
        viewModel.updateToolConfig { it.copy(autoDeselectEraser = true) }
        viewModel.selectTool(ToolType.ERASER)
        viewModel.onEraserStrokeFinished()
        assertEquals(
            "Eraser auto-deselect must restore last drawing tool (PENCIL)",
            ToolType.PENCIL,
            viewModel.uiState.value.toolConfig.activeTool,
        )
    }

    // Upstream #1057: a colour chosen with selectQuickColor must survive
    // (persisted), not vanish on restart/update.
    @Test
    fun quickColorPersistsAcrossViewModels_upstream1057() = runBlocking {
        val noteId = repository.createNote(
            title = "Colour Persist",
            canvasMode = CanvasMode.PAGED_VERTICAL,
            paperTemplate = PaperTemplate.RULED,
        )
        viewModel.openNote(noteId, isDarkMode = false)
        withTimeout(5_000) { while (!viewModel.uiState.value.isLoaded) { } }
        val chosen = 0xFF123456L
        viewModel.selectQuickColor(chosen)
        assertEquals(chosen, viewModel.uiState.value.toolConfig.colorArgb)

        // selectQuickColor persists asynchronously on viewModelScope.
        // Poll the flow with a hard deadline instead of first{predicate},
        // which can suspend forever on the test dispatcher.
        val deadline = System.currentTimeMillis() + 5_000L
        var persisted = prefsRepository.preferences.first().colorArgb
        while (persisted != chosen && System.currentTimeMillis() < deadline) {
            Thread.sleep(50)
            persisted = prefsRepository.preferences.first().colorArgb
        }
        assertEquals(
            "Chosen pen colour must be written to Preferences",
            chosen, persisted,
        )

        val vm2 = EditorViewModel(repository, prefsRepository, pdfManager)
        vm2.openNote(noteId, isDarkMode = false)
        withTimeout(5_000) { while (!vm2.uiState.value.isLoaded) { } }
        assertEquals(
            "Reopened editor must restore persisted pen colour",
            chosen, vm2.uiState.value.toolConfig.colorArgb,
        )
    }
}
