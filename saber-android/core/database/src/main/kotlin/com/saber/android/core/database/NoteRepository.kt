package com.saber.android.core.database

import android.graphics.Bitmap
import com.saber.android.core.model.CanvasMode
import com.saber.android.core.model.FloatingTextBox
import com.saber.android.core.model.Folder
import com.saber.android.core.model.FolderColor
import com.saber.android.core.model.NoteDocument
import com.saber.android.core.model.NotePage
import com.saber.android.core.model.NoteSummary
import com.saber.android.core.model.PaperSize
import com.saber.android.core.model.PaperTemplate
import com.saber.android.core.model.Tag
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import java.io.File
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class NoteRepository @Inject constructor(
    private val noteDao: NoteDao,
    private val folderDao: FolderDao,
    private val tagDao: TagDao,
    private val documentStore: NoteDocumentStore,
) {
    fun observeFolders(): Flow<List<Folder>> = folderDao.observeAllFolders().map { list ->
        list.map { it.toDomain() }
    }

    fun observeTags(): Flow<List<Tag>> = tagDao.observeAllTags().map { list ->
        list.map { it.toDomain() }
    }

    fun observeActiveNotes(): Flow<List<NoteSummary>> = combine(
        noteDao.observeActiveNotes(),
        tagDao.observeAllTags(),
        tagDao.observeAllCrossRefs(),
    ) { notes, tags, refs ->
        val tagMap = tags.associateBy { it.id }
        val refsByNote = refs.groupBy { it.noteId }
        notes.map { entity ->
            val attached = refsByNote[entity.id].orEmpty().mapNotNull { tagMap[it.tagId]?.toDomain() }
            entity.toDomain(attached)
        }
    }

    fun observeTrashedNotes(): Flow<List<NoteSummary>> = noteDao.observeTrashedNotes().map { list ->
        list.map { it.toDomain(emptyList()) }
    }

    fun searchNotes(query: String): Flow<List<NoteSummary>> {
        val sanitized = query.trim().replace("\"", "")
        if (sanitized.isEmpty()) return observeActiveNotes()
        val ftsQuery = sanitized.split(Regex("\\s+")).joinToString(" ") { "$it*" }
        return combine(
            noteDao.searchNotesFts(ftsQuery),
            tagDao.observeAllTags(),
            tagDao.observeAllCrossRefs(),
        ) { notes, tags, refs ->
            val tagMap = tags.associateBy { it.id }
            val refsByNote = refs.groupBy { it.noteId }
            notes.map { entity ->
                val attached = refsByNote[entity.id].orEmpty().mapNotNull { tagMap[it.tagId]?.toDomain() }
                entity.toDomain(attached)
            }
        }
    }

    suspend fun ensureSeedData() {
        if (noteDao.countAll() > 0) return
        val now = System.currentTimeMillis()
        val studyFolderId = "folder_study"
        val workFolderId = "folder_work"
        folderDao.upsert(FolderEntity(studyFolderId, "Study Notes", null, FolderColor.BLUE.name, now, now))
        folderDao.upsert(FolderEntity(workFolderId, "Projects & Ideas", null, FolderColor.PURPLE.name, now, now))
        tagDao.upsert(TagEntity("tag_quick", "Quick Start", 0xFF358DF1))
        tagDao.upsert(TagEntity("tag_math", "Math", 0xFF80DC78))

        val welcomeId = createNote(
            title = "Welcome to Saber Native",
            folderId = studyFolderId,
            canvasMode = CanvasMode.PAGED_VERTICAL,
            paperTemplate = PaperTemplate.DOT,
            paperSize = PaperSize.A4,
            initialTextBoxes = listOf(
                FloatingTextBox(
                    id = UUID.randomUUID().toString(),
                    pageIndex = 0,
                    x = 80f,
                    y = 90f,
                    width = 840f,
                    height = 220f,
                    text = "Welcome to Saber Native Android!\n• 4ms Front-Buffered Stylus Ink (Jetpack Ink 1.0)\n• Floating Pill Toolbox & 1-Tap Quick Control\n• Hold-to-Draw Shapes, Scribble-to-Erase, Ruler, Study Tape & Zoombox",
                    fontSizeSp = 17f,
                    textColorArgb = 0xFF1B1B1F,
                    backgroundColorArgb = 0xFFD4F1FF,
                    isStickyNote = true,
                ),
            ),
        )
        tagDao.attachTag(NoteTagCrossRef(welcomeId, "tag_quick"))
    }

    suspend fun createFolder(name: String, parentId: String? = null, color: FolderColor = FolderColor.BLUE): String {
        val now = System.currentTimeMillis()
        val id = UUID.randomUUID().toString()
        folderDao.upsert(FolderEntity(id, name.trim(), parentId, color.name, now, now))
        return id
    }

    suspend fun updateFolder(id: String, name: String, color: FolderColor) {
        folderDao.updateMeta(id, name.trim(), color.name, System.currentTimeMillis())
    }

    suspend fun deleteFolder(id: String) {
        folderDao.deleteById(id)
    }

    suspend fun createTag(name: String, colorArgb: Long = 0xFF358DF1): String {
        val id = UUID.randomUUID().toString()
        tagDao.upsert(TagEntity(id, name.trim(), colorArgb))
        return id
    }

    suspend fun toggleNoteTag(noteId: String, tagId: String, currentlyAttached: Boolean) {
        if (currentlyAttached) {
            tagDao.detachTag(noteId, tagId)
        } else {
            tagDao.attachTag(NoteTagCrossRef(noteId, tagId))
        }
    }

    suspend fun createNote(
        title: String,
        folderId: String? = null,
        canvasMode: CanvasMode = CanvasMode.PAGED_VERTICAL,
        paperTemplate: PaperTemplate = PaperTemplate.RULED,
        paperSize: PaperSize = PaperSize.A4,
        backgroundColorArgb: Long = 0xFFFFFFFF,
        landscape: Boolean = false,
        pdfSourcePath: String? = null,
        pageCount: Int = 1,
        pageSizes: List<Pair<Float, Float>> = emptyList(),
        initialTextBoxes: List<FloatingTextBox> = emptyList(),
    ): String {
        val now = System.currentTimeMillis()
        val id = UUID.randomUUID().toString()
        val defaultW = if (landscape) paperSize.heightPt else paperSize.widthPt
        val defaultH = if (landscape) paperSize.widthPt else paperSize.heightPt
        val pages = (0 until pageCount.coerceAtLeast(1)).map { idx ->
            val explicitSize = pageSizes.getOrNull(idx)
            NotePage(
                index = idx,
                width = when {
                    explicitSize != null -> explicitSize.first
                    canvasMode == CanvasMode.INFINITE -> 2400f
                    else -> defaultW
                },
                height = when {
                    explicitSize != null -> explicitSize.second
                    canvasMode == CanvasMode.INFINITE -> 2400f
                    else -> defaultH
                },
                paperTemplate = paperTemplate,
                backgroundColorArgb = backgroundColorArgb,
                pdfPageIndex = if (pdfSourcePath != null) idx else null,
                textBoxes = if (idx == 0) initialTextBoxes else emptyList(),
            )
        }
        val doc = NoteDocument(
            id = id,
            title = title.trim().ifEmpty { "Untitled Note" },
            canvasMode = canvasMode,
            pdfSourcePath = pdfSourcePath,
            pages = pages,
        )
        val thumbPath = documentStore.saveDocument(doc)
        val searchable = initialTextBoxes.joinToString(" ") { it.text }
        noteDao.upsert(
            NoteEntity(
                id = id,
                title = doc.title,
                folderId = folderId,
                canvasMode = canvasMode.name,
                paperTemplate = paperTemplate.name,
                pageCount = pages.size,
                thumbnailPath = thumbPath,
                pdfSourcePath = pdfSourcePath,
                searchableText = searchable,
                createdAt = now,
                updatedAt = now,
            ),
        )
        return id
    }

    suspend fun loadDocument(noteId: String): NoteDocument {
        documentStore.loadDocument(noteId)?.let { return it }
        val meta = noteDao.getById(noteId)
        return NoteDocument(
            id = noteId,
            title = meta?.title ?: "Untitled Note",
            canvasMode = meta?.canvasMode?.let { runCatching { CanvasMode.valueOf(it) }.getOrNull() }
                ?: CanvasMode.PAGED_VERTICAL,
            pdfSourcePath = meta?.pdfSourcePath,
        )
    }

    suspend fun saveDocument(document: NoteDocument) {
        val now = System.currentTimeMillis()
        val thumbPath = documentStore.saveDocument(document)
        val textBoxWords = document.pages.flatMap { it.textBoxes }.map { it.text }
        val tableWords = document.pages.flatMap { it.tables }.flatMap { it.cells.flatten() }
        val searchable = (textBoxWords + tableWords).filter { it.isNotBlank() }.joinToString(" ")
        val existing = noteDao.getById(document.id)
        if (existing == null) {
            noteDao.upsert(
                NoteEntity(
                    id = document.id,
                    title = document.title,
                    canvasMode = document.canvasMode.name,
                    paperTemplate = document.pages.firstOrNull()?.paperTemplate?.name ?: PaperTemplate.BLANK.name,
                    pageCount = document.pages.size,
                    thumbnailPath = thumbPath,
                    pdfSourcePath = document.pdfSourcePath,
                    searchableText = searchable,
                    createdAt = now,
                    updatedAt = now,
                ),
            )
        } else {
            noteDao.rename(document.id, document.title, now)
            noteDao.updateContentMetadata(
                id = document.id,
                pageCount = document.pages.size,
                searchableText = searchable,
                thumbnailPath = thumbPath,
                updatedAt = now,
            )
        }
    }

    suspend fun loadThumbnail(noteId: String): Bitmap? = documentStore.loadThumbnailBitmap(noteId)

    suspend fun renameNote(id: String, newTitle: String) {
        val clean = newTitle.trim().ifEmpty { "Untitled Note" }
        noteDao.rename(id, clean, System.currentTimeMillis())
        documentStore.loadDocument(id)?.let { doc ->
            documentStore.saveDocument(doc.copy(title = clean))
        }
    }

    suspend fun moveNote(id: String, folderId: String?) {
        noteDao.moveToFolder(id, folderId, System.currentTimeMillis())
    }

    suspend fun setFavorite(id: String, favorite: Boolean) {
        noteDao.setFavorite(id, favorite)
    }

    suspend fun moveToTrash(id: String) {
        noteDao.moveToTrash(id, System.currentTimeMillis())
    }

    suspend fun restoreFromTrash(id: String) {
        noteDao.restoreFromTrash(id)
    }

    suspend fun deletePermanently(id: String) {
        noteDao.deletePermanently(id)
        documentStore.deleteDocumentFiles(id)
    }

    suspend fun emptyTrash() {
        noteDao.emptyTrash()
    }

    suspend fun exportSbn2(document: NoteDocument): File = documentStore.exportToSbn2File(document)

    suspend fun importSbn2(bytes: ByteArray, title: String, folderId: String? = null): String {
        val id = UUID.randomUUID().toString()
        val now = System.currentTimeMillis()
        val doc = documentStore.importFromSbn2Bytes(bytes, noteId = id, title = title)
        val thumbPath = documentStore.saveDocument(doc)
        noteDao.upsert(
            NoteEntity(
                id = id,
                title = doc.title,
                folderId = folderId,
                canvasMode = doc.canvasMode.name,
                paperTemplate = doc.pages.firstOrNull()?.paperTemplate?.name ?: PaperTemplate.BLANK.name,
                pageCount = doc.pages.size,
                thumbnailPath = thumbPath,
                createdAt = now,
                updatedAt = now,
            ),
        )
        return id
    }

    private fun FolderEntity.toDomain() = Folder(
        id = id,
        name = name,
        parentId = parentId,
        color = runCatching { FolderColor.valueOf(colorName) }.getOrDefault(FolderColor.BLUE),
        createdAt = createdAt,
        updatedAt = updatedAt,
    )

    private fun TagEntity.toDomain() = Tag(id = id, name = name, colorArgb = colorArgb)

    private fun NoteEntity.toDomain(tags: List<Tag>) = NoteSummary(
        id = id,
        title = title,
        folderId = folderId,
        canvasMode = runCatching { CanvasMode.valueOf(canvasMode) }.getOrDefault(CanvasMode.PAGED_VERTICAL),
        paperTemplate = runCatching { PaperTemplate.valueOf(paperTemplate) }.getOrDefault(PaperTemplate.RULED),
        pageCount = pageCount,
        isFavorite = isFavorite,
        isTrashed = isTrashed,
        trashedAt = trashedAt,
        thumbnailPath = thumbnailPath,
        pdfSourcePath = pdfSourcePath,
        searchableText = searchableText,
        tags = tags,
        createdAt = createdAt,
        updatedAt = updatedAt,
    )
}
