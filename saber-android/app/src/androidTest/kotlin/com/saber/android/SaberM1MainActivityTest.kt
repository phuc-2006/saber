package com.saber.android

import android.content.Intent
import android.content.pm.ActivityInfo
import android.net.Uri
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performScrollTo
import androidx.core.net.toUri
import androidx.core.content.FileProvider
import androidx.test.espresso.intent.Intents
import androidx.test.espresso.intent.matcher.IntentMatchers.hasAction
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.saber.android.core.model.NoteDocument
import com.saber.android.core.model.OneFingerMode
import com.saber.android.engine.ink.LowLatencyInkCanvasView
import com.saber.android.harness.CleanAppDataRule
import com.saber.android.harness.TestSeed
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * M1 instrumented journeys — launched through the real [MainActivity]
 * + NavHost (`home -> editor/{noteId}`) on a real emulator, unlike the
 * Robolectric suites which mount `EditorScreen` directly.
 *
 * Structure: [CleanAppDataRule] wipes files, [HiltAndroidRule] builds
 * the isolated test graph (in-memory Room + isolated DataStore, see
 * harness/TestDatabaseModule), each test seeds via [TestSeed] through
 * the same singleton repository the app uses, then launches
 * [MainActivity] via [composeRule].
 */
@HiltAndroidTest
@RunWith(AndroidJUnit4::class)
class SaberM1MainActivityTest {

    @get:Rule(order = 0)
    val cleanRule = CleanAppDataRule()

    @get:Rule(order = 1)
    val hiltRule = HiltAndroidRule(this)

    // Single activity owner: createAndroidComposeRule launches MainActivity
    // and exposes composeRule.activityRule.scenario for recreate()/onActivity{}.
    // A second ActivityScenarioRule would race the same activity.
    @get:Rule(order = 2)
    val composeRule = createAndroidComposeRule<MainActivity>()

    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private val ctx get() = instrumentation.targetContext

    @Before
    fun setUp() {
        hiltRule.inject()
    }

    @After
    fun tearDown() {
        runCatching { Intents.release() }
    }

    // ------------------------------------------------------------------
    // Journey 1: cold start -> Home lists seeded notes -> search filters
    // ------------------------------------------------------------------
    @Test
    fun journey01_coldStartHomeListsSeededNotesAndSearchFilters() {
        TestSeed.seedNote(ctx, "Calculus III — Vector Fields")
        TestSeed.seedNote(ctx, "Organic Chemistry Lab")
        launch()
        composeRule.onNodeWithText("Calculus III — Vector Fields").assertIsDisplayed()
        composeRule.onNodeWithText("Organic Chemistry Lab").assertIsDisplayed()

        composeRule.onNodeWithText("Search notes & text…").performTextInput("Calculus")
        composeRule.onNodeWithText("Calculus III — Vector Fields").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Clear search").performClick()
        composeRule.onNodeWithText("Organic Chemistry Lab").assertIsDisplayed()
    }

    // ------------------------------------------------------------------
    // Journey 2: Home -> create note via Quick Create -> Editor -> draw -> Back -> persists
    // ------------------------------------------------------------------
    @Test
    fun journey02_createNoteDrawStrokeBackAndStrokePersists() {
        // Allow finger drawing on the emulator (no stylus attached).
        runBlocking { TestSeed.preferences(ctx).setOneFingerMode(OneFingerMode.DRAW) }
        launch()

        composeRule.onNodeWithText("New Note").performClick()
        composeRule.onNodeWithText("Create or Import Note").assertIsDisplayed()
        // "Untitled Note" is only a placeholder; target the editable field.
        // Two SetText nodes exist (Home search + sheet title); the sheet's
        // field is the last editable node in the semantics tree.
        composeRule
            .onAllNodes(androidx.compose.ui.test.hasSetTextAction())
            .onLast()
            .performTextInput("M1 Journey Note")
        // Create button sits at the bottom of a scrollable sheet column;
        // scroll it into view before clicking (off-screen nodes fail clicks).
        composeRule.onNodeWithText("Create Note").performScrollTo()
        composeRule.onNodeWithText("Create Note").performClick()

        // Editor composes asynchronously after navigation; wait for editor
        // chrome (Back button / page indicator) before asserting Pen, which
        // may appear one frame later than the navigation destination.
        waitUntil(description = "editorChromeDisplayed") {
            runCatching {
                composeRule.onNodeWithContentDescription("Back").assertIsDisplayed()
                true
            }.getOrDefault(false)
        }
        composeRule.onNodeWithContentDescription("Pen").assertIsDisplayed()

        drawFingerStroke()

        // Back returns home; the note (with its stroke) must be persisted.
        composeRule.onNodeWithContentDescription("Back").performClick()
        composeRule.onNodeWithText("M1 Journey Note").assertIsDisplayed()

        waitUntil(description = "stroke persisted to document store") {
            val id = runBlocking {
                val notes = withTimeoutOrNull(3_000) {
                    TestSeed.repository(ctx).observeActiveNotes().first()
                }.orEmpty()
                notes.firstOrNull { it.title == "M1 Journey Note" }?.id
            }
            id != null && runCatching {
                TestSeed.loadDocument(ctx, id).pages.first().strokes.isNotEmpty()
            }.getOrDefault(false)
        }
    }

    // ------------------------------------------------------------------
    // Journey 3: open note -> draw -> recreate activity -> stroke survives
    // ------------------------------------------------------------------
    @Test
    fun journey03_openNoteDrawRecreateAndStrokeSurvives() {
        val noteId = TestSeed.seedNote(ctx, "Recreate Survival Note")
        runBlocking { TestSeed.preferences(ctx).setOneFingerMode(OneFingerMode.DRAW) }
        launch()

        composeRule.onNodeWithText("Recreate Survival Note").performClick()
        composeRule.onNodeWithContentDescription("Pen").assertIsDisplayed()

        drawFingerStroke()
        composeRule.activityRule.scenario.recreate()

        // After recreate the editor reopens the same note from the back stack.
        composeRule.onNodeWithContentDescription("Pen").assertIsDisplayed()
        waitUntil(description = "recreated editor reloads persisted stroke") {
            runCatching {
                TestSeed.loadDocument(ctx, noteId).pages.first().strokes.isNotEmpty()
            }.getOrDefault(false)
        }
    }

    // ------------------------------------------------------------------
    // Journey 4: Home selection -> Move to Trash -> persisted as trashed
    // ------------------------------------------------------------------
    @Test
    fun journey04_trashThroughSelectionPillPersists() {
        TestSeed.seedNote(ctx, "Trash Me Note")
        launch()
        composeRule.onNodeWithText("Trash Me Note").assertIsDisplayed()

        // Long-press a card selects it; the batch pill offers Move to Trash.
        composeRule.onNodeWithText("Trash Me Note").performTouchInput {
            down(center)
            advanceEventTime(700)
            up()
        }
        composeRule.onNodeWithContentDescription("Move to Trash").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Move to Trash").performClick()

        waitUntil(description = "note moved to trash in repository") {
            runBlocking {
                val trashed = withTimeoutOrNull(3_000) {
                    TestSeed.repository(ctx).observeTrashedNotes().first()
                }.orEmpty()
                trashed.any { it.title == "Trash Me Note" }
            }
        }
        composeRule.onAllNodesWithContentDescription("Move to Trash")
            .fetchSemanticsNodes().isEmpty()
    }

    // ------------------------------------------------------------------
    // Journey 5: import .sbn2 via the real OpenDocument picker contract
    // (intent stubbed — DocumentsUI itself is out of scope for M1)
    // ------------------------------------------------------------------
    @Test
    fun journey05_importSbn2ThroughPickerContractOpensEditor() {
        val noteId = TestSeed.seedNote(ctx, "Export Source Note")
        // Build a real .sbn2 payload with the production store.
        val bytes = runBlocking {
            val repo = TestSeed.repository(ctx)
            val doc: NoteDocument = repo.loadDocument(noteId)
            repo.exportSbn2(doc).readBytes()
        }
        // file_paths.xml only exposes cache/exports/ — keep the fixture there.
        val fixtureDir = File(ctx.cacheDir, "exports").apply { mkdirs() }
        val fixture = File(fixtureDir, "import_fixture.sbn2").apply { writeBytes(bytes) }
        val uri: Uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", fixture)

        Intents.init()
        Intents.intending(hasAction(Intent.ACTION_OPEN_DOCUMENT))
            .respondWith(
                android.app.Instrumentation.ActivityResult(
                    android.app.Activity.RESULT_OK,
                    Intent().setData(uri),
                ),
            )

        launch()
        composeRule.onNodeWithText("New Note").performClick()
        composeRule.onNodeWithText("Saber .sbn2").performClick()

        Intents.intended(hasAction(Intent.ACTION_OPEN_DOCUMENT))
        composeRule.onNodeWithContentDescription("Pen").assertIsDisplayed()

        waitUntil(description = "imported note exists in repository") {
            runBlocking {
                val notes = withTimeoutOrNull(3_000) {
                    TestSeed.repository(ctx).observeActiveNotes().first()
                }.orEmpty()
                notes.any { it.title.contains("Export Source", ignoreCase = true) }
            }
        }
        Intents.release()
    }

    // ------------------------------------------------------------------
    // Journey 6: rotation keeps editor state (Manifest handles configChanges)
    // ------------------------------------------------------------------
    @Test
    fun journey06_rotationPreservesOpenNote() {
        TestSeed.seedNote(ctx, "Rotation Note")
        runBlocking { TestSeed.preferences(ctx).setOneFingerMode(OneFingerMode.DRAW) }
        launch()

        composeRule.onNodeWithText("Rotation Note").performClick()
        composeRule.onNodeWithContentDescription("Pen").assertIsDisplayed()

        setOrientation(ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE)
        composeRule.onNodeWithContentDescription("Pen").assertIsDisplayed()
        setOrientation(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT)
        composeRule.onNodeWithContentDescription("Pen").assertIsDisplayed()

        composeRule.onNodeWithContentDescription("Back").performClick()
        composeRule.onNodeWithText("Rotation Note").assertIsDisplayed()
    }

    // ------------------------------------------------------------------
    // Journey 7: export writes a file to cacheDir/exports
    // ------------------------------------------------------------------
    @Test
    fun journey07_exportCreatesFileOnDisk() {
        val noteId = TestSeed.seedNote(ctx, "Export Me Note")
        val exported: File = runBlocking {
            val repo = TestSeed.repository(ctx)
            repo.exportSbn2(repo.loadDocument(noteId))
        }
        assertTrue(
            "export file must exist: ${exported.absolutePath}",
            exported.exists() && exported.length() > 0,
        )
    }
    // ------------------------------------------------------------------
    // Journey 8 (upstream #1645/#1617/#1209/#1520): real PdfRenderer path —
    // one source file for a multi-page PDF, render width scales with the
    // requested width, and exporting a note backed by that PDF produces
    // a non-empty file instead of blank pages. (Robolectric cannot count
    // pages in these fixtures; the emulator renderer is authoritative.)
    // ------------------------------------------------------------------
    @Test
    fun journey08_upstreamPdfImportRenderExport() {
        val manager = com.saber.android.core.pdf.PdfDocumentManager(ctx)
        // androidTest assets live in the TEST apk: read via test context,
        // not the target app context (FileNotFoundException otherwise).
        val testCtx = instrumentation.context
        val src = File(ctx.cacheDir, "upstream-multipage.pdf").apply {
            testCtx.assets.open("upstream-multipage.pdf").use { input ->
                outputStream().use { input.copyTo(it) }
            }
        }
        val result = runBlocking { manager.importPdfFromUri(src.toUri()) }
        assertTrue("expected 12 pages, got ${result.pageCount}", result.pageCount == 12)
        val pdfs = File(ctx.filesDir, "pdfs").listFiles().orEmpty()
        assertTrue(
            "expected exactly 1 stored PDF, got ${pdfs.map { it.name }}",
            pdfs.count { it.extension == "pdf" } == 1,
        )
        val small = runBlocking { manager.renderPageBitmap(result.localPath, 0, 800) }
        val large = runBlocking { manager.renderPageBitmap(result.localPath, 0, 2400) }
        assertTrue("render at 800px failed", small != null && small.width == 800)
        assertTrue("render at 2400px failed", large != null && large.width == 2400)

        val doc = runBlocking {
            val repo = TestSeed.repository(ctx)
            val id = repo.createNote(
                title = "PDF Export Source",
                canvasMode = com.saber.android.core.model.CanvasMode.PAGED_VERTICAL,
                paperTemplate = com.saber.android.core.model.PaperTemplate.BLANK,
                pdfSourcePath = result.localPath,
                pageCount = result.pageCount,
                pageSizes = result.pageSizes,
            )
            repo.loadDocument(id)
        }
        val exported = runBlocking { manager.exportNoteToPdf(doc) }
        assertTrue("exported PDF missing/empty: ${exported.absolutePath}", exported.exists() && exported.length() > 1000)
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    /**
     * Launches MainActivity. Note: [composeRule]
     * manage the same activity lifecycle; `createAndroidComposeRule`
     * already launches the activity, so this simply waits for Home.
     * Seeding must happen before the first composition reads flows —
     * with JUnit rules the activity is created before `@Test` runs, so
     * recreation after seeding guarantees Home observes the seeded DB.
     */
    private fun launch() {
        composeRule.activityRule.scenario.recreate()
        composeRule.waitForIdle()
    }

    private fun setOrientation(orientation: Int) {
        composeRule.activityRule.scenario.onActivity { it.requestedOrientation = orientation }
        composeRule.waitForIdle()
        Thread.sleep(400)
    }

    private fun waitUntil(
        timeoutMs: Long = 15_000L,
        description: String,
        condition: () -> Boolean,
    ) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (runCatching { condition() }.getOrDefault(false)) return
            Thread.sleep(150L)
        }
        check(condition()) { "Timed out waiting for: $description" }
    }

    private fun decorView(): View {
        var view: View? = null
        composeRule.activityRule.scenario.onActivity { view = it.window.decorView }
        return checkNotNull(view) { "decorView unavailable" }
    }

    private fun findInkCanvas(): LowLatencyInkCanvasView {
        fun search(v: View): LowLatencyInkCanvasView? {
            if (v is LowLatencyInkCanvasView) return v
            if (v is ViewGroup) {
                for (i in 0 until v.childCount) search(v.getChildAt(i))?.let { return it }
            }
            return null
        }
        return checkNotNull(search(decorView())) { "LowLatencyInkCanvasView not in hierarchy" }
    }

    /**
     * Dispatches a finger swipe through the real view hierarchy
     * (same PointerProperties/PointerCoords construction as the
     * Robolectric QA suite — no overlay bypass).
     */
    private fun drawFingerStroke() {
        val canvas = findInkCanvas()
        val loc = IntArray(2)
        canvas.getLocationOnScreen(loc)
        val startX = loc[0] + canvas.width * 0.30f
        val startY = loc[1] + canvas.height * 0.40f
        val endX = loc[0] + canvas.width * 0.70f
        val endY = loc[1] + canvas.height * 0.45f
        val downTime = SystemClock.uptimeMillis()
        val decor = decorView()

        fun event(time: Long, action: Int, x: Float, y: Float): MotionEvent {
            val props = arrayOf(
                MotionEvent.PointerProperties().apply {
                    id = 0
                    toolType = MotionEvent.TOOL_TYPE_FINGER
                },
            )
            val coords = arrayOf(
                MotionEvent.PointerCoords().apply {
                    this.x = x
                    this.y = y
                    pressure = 1.0f
                    size = 0.2f
                },
            )
            return MotionEvent.obtain(
                downTime, time, action, 1, props, coords, 0, 0, 1f, 1f, 0, 0,
                InputDevice.SOURCE_TOUCHSCREEN, 0,
            )
        }

        instrumentation.runOnMainSync {
            decor.dispatchTouchEvent(event(downTime, MotionEvent.ACTION_DOWN, startX, startY))
            for (step in 1..20) {
                val t = step / 20f
                val x = startX + (endX - startX) * t
                val y = startY + (endY - startY) * t + kotlin.math.sin(t * 6.283f) * 12f
                decor.dispatchTouchEvent(
                    event(downTime + step * 16L, MotionEvent.ACTION_MOVE, x, y),
                )
            }
            val up = event(downTime + 340L, MotionEvent.ACTION_UP, endX, endY)
            decor.dispatchTouchEvent(up)
            up.recycle()
        }
        composeRule.waitForIdle()
        // Autosave debounce is 650ms in EditorViewModel.scheduleAutoSave().
        Thread.sleep(1_200)
        composeRule.waitForIdle()
    }
}
