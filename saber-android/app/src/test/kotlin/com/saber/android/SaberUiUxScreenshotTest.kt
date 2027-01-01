package com.saber.android

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.material3.windowsizeclass.WindowWidthSizeClass
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.saber.android.core.database.NoteDocumentStore
import com.saber.android.core.database.NoteRepository
import com.saber.android.core.database.PreferencesRepository
import com.saber.android.core.database.SaberDatabase
import com.saber.android.core.designsystem.SaberTheme
import com.saber.android.core.model.CanvasMode
import com.saber.android.core.model.FloatingTextBox
import com.saber.android.core.model.FolderColor
import com.saber.android.core.model.InkStroke
import com.saber.android.core.model.PaperTemplate
import com.saber.android.core.model.RulerMode
import com.saber.android.core.model.ShapeKind
import com.saber.android.core.model.StrokePoint
import com.saber.android.core.model.StudyTapeItem
import com.saber.android.core.model.ToolType
import com.saber.android.core.pdf.OfficeDocumentImporter
import com.saber.android.core.pdf.PdfDocumentManager
import com.saber.android.engine.ink.HoldToDrawRecognizer
import com.saber.android.feature.editor.EditorScreen
import com.saber.android.feature.editor.EditorViewModel
import com.saber.android.feature.home.HomeScreen
import com.saber.android.feature.home.HomeViewModel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper
import java.io.File
import java.io.FileOutputStream
import kotlin.math.PI
import kotlin.math.sin

/**
 * Headless Native Graphics (Skia) UI/UX Verification & Screenshot Audit Suite.
 * Executes real Jetpack Compose interactions and captures pixel-accurate PNG screenshots across
 * Tablet Expanded & Phone Compact form factors in both Light and True OLED Dark themes.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class)
class SaberUiUxScreenshotTest {

    @Suppress("DEPRECATION")
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private lateinit var context: Context
    private lateinit var db: SaberDatabase
    private lateinit var repository: NoteRepository
    private lateinit var prefsRepository: PreferencesRepository
    private lateinit var pdfManager: PdfDocumentManager
    private lateinit var officeImporter: OfficeDocumentImporter

    private val screenshotDir: File by lazy {
        val customPath = System.getProperty("saber.screenshot.dir")
        File(customPath ?: "build/ui-screenshots").apply { mkdirs() }
    }

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, SaberDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val store = NoteDocumentStore(context)
        repository = NoteRepository(db.noteDao(), db.folderDao(), db.tagDao(), store)
        prefsRepository = PreferencesRepository.createIsolatedForTest(context.cacheDir)
        pdfManager = PdfDocumentManager(context)
        officeImporter = OfficeDocumentImporter(context)
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    @Config(qualifiers = "w1024dp-h700dp-xhdpi")
    fun homeTabletLight_masterDetailSearchAndQuickCreate() {
        runBlocking { seedRichWorkspace() }
        val viewModel = HomeViewModel(repository, prefsRepository, pdfManager, officeImporter)

        composeRule.setContent {
            SaberTheme(darkTheme = false, oledDark = false) {
                HomeScreen(
                    windowWidthSizeClass = WindowWidthSizeClass.Expanded,
                    onOpenNote = {},
                    viewModel = viewModel,
                )
            }
        }

        waitUntilSettled { viewModel.uiState.value.notes.size >= 4 }

        composeRule.onNodeWithText("Saber").assertIsDisplayed()
        composeRule.onAllNodesWithText("All Notes").onFirst().assertIsDisplayed()
        composeRule.onNodeWithText("Calculus III — Vector Fields").assertIsDisplayed()
        composeRule.onNodeWithText("Organic Chemistry Lab").assertIsDisplayed()
        composeRule.onNodeWithText("Architecture Mindmap").assertIsDisplayed()

        saveCompositeWindowScreenshot("01_home_tablet_light.png")

        composeRule.onNodeWithText("Search notes & text…").performTextInput("Calculus")
        waitUntilSettled {
            viewModel.uiState.value.notes.size == 1 &&
                viewModel.uiState.value.notes.first().title.contains("Calculus")
        }
        composeRule.onNodeWithText("Calculus III — Vector Fields").assertIsDisplayed()

        composeRule.onNodeWithText("New Note").performClick()
        composeRule.waitForIdle()
        ShadowLooper.idleMainLooper()
        composeRule.onNodeWithText("Create or Import Note").assertIsDisplayed()
        composeRule.onNodeWithText("Paper Template").assertIsDisplayed()
        composeRule.onNodeWithText("Import PDF").assertIsDisplayed()
        composeRule.onNodeWithText("Word (.docx)").assertIsDisplayed()
        composeRule.onNodeWithText("Slides (.pptx)").assertIsDisplayed()
        composeRule.onNodeWithText("Saber .sbn2").assertIsDisplayed()

        saveCompositeWindowScreenshot("02_home_quick_create_sheet.png")
    }

    @Test
    @Config(qualifiers = "w1024dp-h700dp-xhdpi")
    fun homeTabletOledDark_rendersTrueBlackSurfaceLadder() {
        runBlocking { seedRichWorkspace() }
        val viewModel = HomeViewModel(repository, prefsRepository, pdfManager, officeImporter)

        composeRule.setContent {
            SaberTheme(darkTheme = true, oledDark = true) {
                HomeScreen(
                    windowWidthSizeClass = WindowWidthSizeClass.Expanded,
                    onOpenNote = {},
                    viewModel = viewModel,
                )
            }
        }

        waitUntilSettled { viewModel.uiState.value.notes.size >= 4 }
        composeRule.onNodeWithText("Calculus III — Vector Fields").assertIsDisplayed()
        saveCompositeWindowScreenshot("03_home_tablet_oled_dark.png")
    }

    @Test
    @Config(qualifiers = "w412dp-h892dp-xxhdpi")
    fun homePhoneCompact_rendersFloatingBottomPillAndFavoritesSwitch() {
        runBlocking { seedRichWorkspace() }
        val viewModel = HomeViewModel(repository, prefsRepository, pdfManager, officeImporter)

        composeRule.setContent {
            SaberTheme(darkTheme = false, oledDark = false) {
                HomeScreen(
                    windowWidthSizeClass = WindowWidthSizeClass.Compact,
                    onOpenNote = {},
                    viewModel = viewModel,
                )
            }
        }

        waitUntilSettled { viewModel.uiState.value.notes.size >= 4 }

        composeRule.onAllNodesWithText("All Notes").onFirst().assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Favorites").assertIsDisplayed()
        composeRule.onNodeWithText("New Note").assertIsDisplayed()

        saveCompositeWindowScreenshot("04_home_phone_compact_light.png")

        composeRule.onNodeWithContentDescription("Favorites").performClick()
        waitUntilSettled {
            viewModel.uiState.value.notes.size == 2 &&
                viewModel.uiState.value.notes.all { it.isFavorite }
        }
        composeRule.onNodeWithText("Calculus III — Vector Fields").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w1024dp-h700dp-xhdpi")
    fun editorTabletLight_floatingPillTabsCanvasAndZeroReflowPenPopover() {
        val (note1Id, note2Id) = runBlocking { seedRichEditorNotes() }
        runBlocking { prefsRepository.setOpenTabIds(listOf(note2Id, note1Id)) }
        val viewModel = EditorViewModel(repository, prefsRepository, pdfManager)

        composeRule.setContent {
            SaberTheme(darkTheme = false, oledDark = false) {
                EditorScreen(
                    noteId = note1Id,
                    isDarkTheme = false,
                    onNavigateBack = {},
                    viewModel = viewModel,
                )
            }
        }

        waitUntilSettled {
            viewModel.uiState.value.isLoaded &&
                viewModel.uiState.value.document.id == note1Id &&
                viewModel.uiState.value.openTabs.size == 2
        }

        composeRule.onNodeWithText("1 / 2").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Pen").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Highlighter").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Eraser").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Lasso Select").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Table").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Ruler").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Stylus & Finger Settings").assertIsDisplayed()

        // Verify Quick Switcher lists both open notes cleanly
        composeRule.onNodeWithContentDescription("Quick Switcher").performClick()
        composeRule.waitForIdle()
        ShadowLooper.idleMainLooper()
        composeRule.onNodeWithText("Calculus III — Vector Fields").assertIsDisplayed()
        composeRule.onNodeWithText("Organic Chemistry Lab").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Close").performClick()
        composeRule.waitForIdle()
        ShadowLooper.idleMainLooper()

        val rootBoundsBefore = composeRule.onRoot().getUnclippedBoundsInRoot()
        saveCompositeWindowScreenshot("05_editor_tablet_light.png")

        composeRule.onNodeWithContentDescription("Pen").performClick()
        composeRule.waitForIdle()
        ShadowLooper.idleMainLooper()

        composeRule.onNodeWithText("Pen & Handwriting Optimizer").assertIsDisplayed()
        composeRule.onNodeWithText("Hold-to-Draw Shapes").assertIsDisplayed()
        composeRule.onNodeWithText("Scribble-to-Erase").assertIsDisplayed()
        composeRule.onNodeWithText("Circle-to-Lasso").assertIsDisplayed()

        val rootBoundsAfter = composeRule.onRoot().getUnclippedBoundsInRoot()
        assertEquals(rootBoundsBefore, rootBoundsAfter)

        saveCompositeWindowScreenshot("06_editor_pen_popover.png")
    }

    @Test
    @Config(qualifiers = "w1024dp-h700dp-xhdpi")
    fun editorTabletOledDark_autoInvertRulerAndFloatingSelectionPill() {
        val (note1Id, note2Id) = runBlocking { seedRichEditorNotes() }
        runBlocking { prefsRepository.setOpenTabIds(listOf(note2Id, note1Id)) }
        val viewModel = EditorViewModel(repository, prefsRepository, pdfManager)

        composeRule.setContent {
            SaberTheme(darkTheme = true, oledDark = true) {
                EditorScreen(
                    noteId = note1Id,
                    isDarkTheme = true,
                    onNavigateBack = {},
                    viewModel = viewModel,
                )
            }
        }

        waitUntilSettled {
            viewModel.uiState.value.isLoaded && viewModel.uiState.value.document.id == note1Id
        }

        viewModel.toggleRuler(RulerMode.STRAIGHT_EDGE)
        viewModel.updateRuler { it.copy(centerX = 520f, centerY = 390f, angleDegrees = 15f) }
        viewModel.completeLasso(
            listOf(
                StrokePoint(50f, 120f),
                StrokePoint(920f, 120f),
                StrokePoint(920f, 520f),
                StrokePoint(50f, 520f),
            ),
        )
        waitUntilSettled {
            viewModel.uiState.value.rulerState.visible && viewModel.uiState.value.selectedStrokeIds.isNotEmpty()
        }

        composeRule.onNodeWithText("15.0°").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Straighten Handwriting").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Copy / Duplicate").assertIsDisplayed()

        saveCompositeWindowScreenshot("07_editor_tablet_oled_ruler_selection.png")
    }

    @Test
    @Config(qualifiers = "w412dp-h892dp-xxhdpi")
    fun editorPhoneCompact_zoomboxMagnifierRendersCleanly() {
        val (note1Id, _) = runBlocking { seedRichEditorNotes() }
        runBlocking { prefsRepository.setOpenTabIds(listOf(note1Id)) }
        val viewModel = EditorViewModel(repository, prefsRepository, pdfManager)

        composeRule.setContent {
            SaberTheme(darkTheme = false, oledDark = false) {
                EditorScreen(
                    noteId = note1Id,
                    isDarkTheme = false,
                    onNavigateBack = {},
                    viewModel = viewModel,
                )
            }
        }

        waitUntilSettled {
            viewModel.uiState.value.isLoaded && viewModel.uiState.value.document.id == note1Id
        }
        viewModel.toggleZoombox()
        waitUntilSettled { viewModel.uiState.value.zoomboxVisible }

        composeRule.onNodeWithText("Zoombox • Page 1").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Next Line").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Advance Right").assertIsDisplayed()

        saveCompositeWindowScreenshot("08_editor_phone_zoombox.png")
    }

    // ---- Test Fixtures & Native Skia Screenshot Capture ----

    private fun waitUntilSettled(timeoutMs: Long = 8_000L, condition: () -> Boolean) {
        composeRule.waitUntil(timeoutMs) {
            ShadowLooper.idleMainLooper()
            condition()
        }
        composeRule.waitForIdle()
        ShadowLooper.idleMainLooper()
        composeRule.waitForIdle()
    }

    private fun saveCompositeWindowScreenshot(filename: String) {
        composeRule.waitForIdle()
        ShadowLooper.idleMainLooper()
        composeRule.waitForIdle()

        val decor = composeRule.activity.window.decorView
        val width = decor.width.coerceAtLeast(1)
        val height = decor.height.coerceAtLeast(1)
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)

        // Draw base activity decor view
        decor.draw(canvas)

        // Composite any overlay dialog / bottom-sheet windows on top
        val windowViews = findAllWindowViews()
        for (view in windowViews) {
            if (view === decor || view.visibility != View.VISIBLE || view.width <= 0 || view.height <= 0) continue
            val loc = IntArray(2)
            view.getLocationOnScreen(loc)
            canvas.save()
            canvas.translate(loc[0].toFloat(), loc[1].toFloat())
            view.draw(canvas)
            canvas.restore()
        }

        writePng(bitmap, filename)
    }

    @Suppress("UNCHECKED_CAST")
    private fun findAllWindowViews(): List<View> = runCatching {
        val wmgClass = Class.forName("android.view.WindowManagerGlobal")
        val instance = wmgClass.getMethod("getInstance").invoke(null)
        val viewsField = wmgClass.getDeclaredField("mViews").apply { isAccessible = true }
        (viewsField.get(instance) as? List<View>).orEmpty()
    }.getOrDefault(emptyList())

    private fun writePng(bitmap: Bitmap, filename: String) {
        assertTrue("Screenshot bitmap width must be > 0", bitmap.width > 0)
        assertTrue("Screenshot bitmap height must be > 0", bitmap.height > 0)
        val outFile = File(screenshotDir, filename)
        FileOutputStream(outFile).use { fos ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, fos)
        }
        assertTrue("Expected screenshot file to be written: ${outFile.absolutePath}", outFile.exists() && outFile.length() > 1000)
    }

    private suspend fun seedRichWorkspace(): Pair<String, String> {
        val mathFolder = repository.createFolder("Mathematics", color = FolderColor.BLUE)
        val chemFolder = repository.createFolder("Chemistry", color = FolderColor.GREEN)
        repository.createFolder("Design & Sketches", color = FolderColor.PURPLE)

        val examTag = repository.createTag("Midterm", 0xFFE53838)
        val labTag = repository.createTag("Lab", 0xFF2FA84F)
        val ideaTag = repository.createTag("Idea", 0xFF9C4DF4)

        val (note1Id, note2Id) = seedRichEditorNotes(mathFolder, chemFolder)

        val infiniteId = repository.createNote(
            title = "Architecture Mindmap",
            canvasMode = CanvasMode.INFINITE,
            paperTemplate = PaperTemplate.DOT,
        )
        val pdfNoteId = repository.createNote(
            title = "Linear Algebra Textbook",
            folderId = mathFolder,
            canvasMode = CanvasMode.PAGED_VERTICAL,
            paperTemplate = PaperTemplate.CORNELL_A,
            pageCount = 14,
        )

        repository.setFavorite(note1Id, true)
        repository.setFavorite(infiniteId, true)
        repository.toggleNoteTag(note1Id, examTag, currentlyAttached = false)
        repository.toggleNoteTag(note2Id, labTag, currentlyAttached = false)
        repository.toggleNoteTag(infiniteId, ideaTag, currentlyAttached = false)
        repository.toggleNoteTag(pdfNoteId, examTag, currentlyAttached = false)

        return note1Id to note2Id
    }

    private suspend fun seedRichEditorNotes(
        mathFolderId: String? = null,
        chemFolderId: String? = null,
    ): Pair<String, String> {
        val note1Id = repository.createNote(
            title = "Calculus III — Vector Fields",
            folderId = mathFolderId,
            canvasMode = CanvasMode.PAGED_VERTICAL,
            paperTemplate = PaperTemplate.GRID,
            pageCount = 2,
        )
        val doc1 = repository.loadDocument(note1Id)

        val sinePoints = (0..45).map { i ->
            val x = 110f + i * 16f
            val y = 260f + (sin(i * 2.0 * PI / 18.0) * 58.0).toFloat()
            StrokePoint(x, y, pressure = 0.35f + (i % 7) * 0.09f)
        }
        val fountainStroke = InkStroke(
            id = "s-wave",
            pageIndex = 0,
            toolType = ToolType.FOUNTAIN_PEN,
            colorArgb = 0xFF1B1B1F,
            size = 5f,
            points = sinePoints,
        )
        val highlightStroke = InkStroke(
            id = "s-hl",
            pageIndex = 0,
            toolType = ToolType.HIGHLIGHTER,
            colorArgb = 0xFFFFE047,
            size = 28f,
            opacity = 0.38f,
            pressureEnabled = false,
            points = listOf(StrokePoint(100f, 260f), StrokePoint(830f, 260f)),
        )
        val circleStroke = InkStroke(
            id = "s-circle",
            pageIndex = 0,
            toolType = ToolType.SHAPES,
            colorArgb = 0xFF358DF1,
            size = 4.5f,
            pressureEnabled = false,
            shapeKind = ShapeKind.CIRCLE,
            points = HoldToDrawRecognizer.generateShapePoints(
                ShapeKind.CIRCLE,
                StrokePoint(130f, 410f),
                StrokePoint(340f, 620f),
            ),
        )
        val arrowStroke = InkStroke(
            id = "s-arrow",
            pageIndex = 0,
            toolType = ToolType.SHAPES,
            colorArgb = 0xFFE53838,
            size = 4.5f,
            pressureEnabled = false,
            shapeKind = ShapeKind.ARROW,
            points = HoldToDrawRecognizer.generateShapePoints(
                ShapeKind.ARROW,
                StrokePoint(370f, 515f),
                StrokePoint(560f, 515f),
            ),
        )
        val studyTape = StudyTapeItem(
            id = "tape-1",
            pageIndex = 0,
            x = 120f,
            y = 700f,
            width = 360f,
            height = 46f,
            colorArgb = 0xFF358DF1,
            isRevealed = false,
        )
        val stickyNote = FloatingTextBox(
            id = "sticky-1",
            pageIndex = 0,
            x = 580f,
            y = 420f,
            width = 310f,
            height = 190f,
            text = "Stokes' Theorem\n∬ (∇ × F) · dS = ∮ F · dr\nRemember orientation!",
            fontSizeSp = 15f,
            textColorArgb = 0xFF1B1B1F,
            backgroundColorArgb = 0xFFFFF3B0,
            isStickyNote = true,
        )

        val updatedPage0 = doc1.pages[0].copy(
            isBookmarked = true,
            strokes = listOf(highlightStroke, fountainStroke, circleStroke, arrowStroke),
            studyTapes = listOf(studyTape),
            textBoxes = listOf(stickyNote),
        )
        repository.saveDocument(doc1.copy(pages = listOf(updatedPage0, doc1.pages[1])))

        val note2Id = repository.createNote(
            title = "Organic Chemistry Lab",
            folderId = chemFolderId,
            canvasMode = CanvasMode.PAGED_VERTICAL,
            paperTemplate = PaperTemplate.HEXAGONAL_GRID,
            pageCount = 3,
        )
        return note1Id to note2Id
    }
}
