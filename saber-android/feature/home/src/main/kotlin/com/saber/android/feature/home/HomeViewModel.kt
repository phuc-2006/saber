package com.saber.android.feature.home

import android.graphics.Bitmap
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.saber.android.core.database.NoteRepository
import com.saber.android.core.database.PreferencesRepository
import com.saber.android.core.database.UserPreferences
import com.saber.android.core.model.CanvasMode
import com.saber.android.core.model.Folder
import com.saber.android.core.model.FolderColor
import com.saber.android.core.model.NoteSortOrder
import com.saber.android.core.model.NoteSummary
import com.saber.android.core.model.PaperSize
import com.saber.android.core.model.PaperTemplate
import com.saber.android.core.model.Tag
import com.saber.android.core.model.ThemeMode
import com.saber.android.core.pdf.OfficeDocumentImporter
import com.saber.android.core.pdf.PdfDocumentManager
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

sealed interface HomeSection {
    data object AllNotes : HomeSection
    data object Recent : HomeSection
    data object Favorites : HomeSection
    data object Trash : HomeSection
    data class FolderSection(val folderId: String) : HomeSection
    data class TagSection(val tagId: String) : HomeSection
}

data class HomeUiState(
    val section: HomeSection = HomeSection.AllNotes,
    val searchQuery: String = "",
    val sortOrder: NoteSortOrder = NoteSortOrder.UPDATED_DESC,
    val isGridMode: Boolean = true,
    val folders: List<Folder> = emptyList(),
    val tags: List<Tag> = emptyList(),
    val notes: List<NoteSummary> = emptyList(),
    val trashedCount: Int = 0,
    val selectedNoteIds: Set<String> = emptySet(),
    val preferences: UserPreferences = UserPreferences(),
    val statusMessage: String? = null,
)

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class HomeViewModel @Inject constructor(
    private val repository: NoteRepository,
    private val preferencesRepository: PreferencesRepository,
    private val pdfManager: PdfDocumentManager,
    private val officeImporter: OfficeDocumentImporter,
) : ViewModel() {

    private val selectedSection = MutableStateFlow<HomeSection>(HomeSection.AllNotes)
    private val searchQuery = MutableStateFlow("")
    private val sortOrder = MutableStateFlow(NoteSortOrder.UPDATED_DESC)
    private val isGridMode = MutableStateFlow(true)
    private val selectedNoteIds = MutableStateFlow<Set<String>>(emptySet())
    private val statusMessage = MutableStateFlow<String?>(null)

    private val searchedActiveNotes = searchQuery.flatMapLatest { query ->
        if (query.isBlank()) repository.observeActiveNotes() else repository.searchNotes(query)
    }

    private val workspaceCore = combine(
        selectedSection,
        searchQuery,
        sortOrder,
        isGridMode,
        selectedNoteIds,
    ) { section, query, sort, grid, selected ->
        WorkspaceControls(section, query, sort, grid, selected)
    }

    private val dataCore = combine(
        repository.observeFolders(),
        repository.observeTags(),
        searchedActiveNotes,
        repository.observeTrashedNotes(),
        preferencesRepository.preferences,
    ) { folders, tags, activeNotes, trashedNotes, prefs ->
        WorkspaceData(folders, tags, activeNotes, trashedNotes, prefs)
    }

    val uiState: StateFlow<HomeUiState> = combine(
        workspaceCore,
        dataCore,
        statusMessage,
    ) { controls, data, message ->
        val rawNotes = when (val sec = controls.section) {
            HomeSection.AllNotes -> data.activeNotes
            HomeSection.Recent -> data.activeNotes.take(24)
            HomeSection.Favorites -> data.activeNotes.filter { it.isFavorite }
            HomeSection.Trash -> data.trashedNotes
            is HomeSection.FolderSection -> data.activeNotes.filter { it.folderId == sec.folderId }
            is HomeSection.TagSection -> data.activeNotes.filter { n -> n.tags.any { it.id == sec.tagId } }
        }
        val sorted = when (controls.sort) {
            NoteSortOrder.UPDATED_DESC -> rawNotes.sortedByDescending { it.updatedAt }
            NoteSortOrder.CREATED_DESC -> rawNotes.sortedByDescending { it.createdAt }
            NoteSortOrder.TITLE_ASC -> rawNotes.sortedBy { it.title.lowercase() }
        }
        HomeUiState(
            section = controls.section,
            searchQuery = controls.query,
            sortOrder = controls.sort,
            isGridMode = controls.grid,
            folders = data.folders,
            tags = data.tags,
            notes = sorted,
            trashedCount = data.trashedNotes.size,
            selectedNoteIds = controls.selected,
            preferences = data.prefs,
            statusMessage = message,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = HomeUiState(),
    )

    init {
        viewModelScope.launch {
            repository.ensureSeedData()
        }
    }

    fun selectSection(section: HomeSection) {
        selectedSection.value = section
        selectedNoteIds.value = emptySet()
    }

    fun updateSearchQuery(query: String) {
        searchQuery.value = query
    }

    fun cycleSortOrder() {
        sortOrder.value = when (sortOrder.value) {
            NoteSortOrder.UPDATED_DESC -> NoteSortOrder.TITLE_ASC
            NoteSortOrder.TITLE_ASC -> NoteSortOrder.CREATED_DESC
            NoteSortOrder.CREATED_DESC -> NoteSortOrder.UPDATED_DESC
        }
    }

    fun toggleGridMode() {
        isGridMode.value = !isGridMode.value
    }

    fun toggleNoteSelection(noteId: String) {
        val current = selectedNoteIds.value
        selectedNoteIds.value = if (noteId in current) current - noteId else current + noteId
    }

    fun clearSelection() {
        selectedNoteIds.value = emptySet()
    }

    fun createNote(
        title: String,
        folderId: String?,
        canvasMode: CanvasMode,
        paperTemplate: PaperTemplate,
        paperSize: PaperSize,
        backgroundColorArgb: Long = 0xFFFFFFFF,
        landscape: Boolean = false,
        onCreated: (String) -> Unit,
    ) {
        viewModelScope.launch {
            val id = repository.createNote(
                title = title,
                folderId = folderId,
                canvasMode = canvasMode,
                paperTemplate = paperTemplate,
                paperSize = paperSize,
                backgroundColorArgb = backgroundColorArgb,
                landscape = landscape,
            )
            onCreated(id)
        }
    }

    fun importPdf(uri: Uri, title: String, folderId: String?, onCreated: (String) -> Unit) {
        viewModelScope.launch {
            runCatching {
                val imported = pdfManager.importPdfFromUri(uri)
                val id = repository.createNote(
                    title = title.ifBlank { "PDF Note" },
                    folderId = folderId,
                    canvasMode = CanvasMode.PAGED_VERTICAL,
                    paperTemplate = PaperTemplate.BLANK,
                    pdfSourcePath = imported.localPath,
                    pageCount = imported.pageCount,
                    pageSizes = imported.pageSizes,
                )
                onCreated(id)
            }.onFailure {
                statusMessage.value = "Failed to import PDF: ${it.localizedMessage}"
            }
        }
    }

    fun importOfficeDocument(
        uri: Uri,
        fileName: String,
        folderId: String?,
        onCreated: (String) -> Unit,
    ) {
        viewModelScope.launch {
            runCatching {
                val imported = officeImporter.importOfficeUri(uri, fileName)
                val cleanTitle = fileName.substringBeforeLast('.').ifBlank { "Imported Document" }
                val id = repository.createNote(
                    title = cleanTitle,
                    folderId = folderId,
                    canvasMode = CanvasMode.PAGED_VERTICAL,
                    paperTemplate = PaperTemplate.BLANK,
                    pdfSourcePath = imported.localPath,
                    pageCount = imported.pageCount,
                    pageSizes = imported.pageSizes,
                )
                statusMessage.value = "Imported $cleanTitle (${imported.pageCount} pages)"
                onCreated(id)
            }.onFailure {
                statusMessage.value = "Failed to import Word/PPTX: ${it.localizedMessage}"
            }
        }
    }

    fun importSbn2Bytes(bytes: ByteArray, title: String, folderId: String?, onCreated: (String) -> Unit) {
        viewModelScope.launch {
            runCatching {
                val id = repository.importSbn2(bytes, title, folderId)
                onCreated(id)
            }.onFailure {
                statusMessage.value = "Failed to import .sbn2: ${it.localizedMessage}"
            }
        }
    }

    fun createFolder(name: String, color: FolderColor) {
        if (name.isBlank()) return
        viewModelScope.launch {
            repository.createFolder(name = name, color = color)
        }
    }

    fun deleteFolder(folderId: String) {
        viewModelScope.launch {
            repository.deleteFolder(folderId)
            if (selectedSection.value == HomeSection.FolderSection(folderId)) {
                selectedSection.value = HomeSection.AllNotes
            }
        }
    }

    fun createTag(name: String, colorArgb: Long = 0xFF358DF1) {
        if (name.isBlank()) return
        viewModelScope.launch {
            repository.createTag(name, colorArgb)
        }
    }

    fun toggleFavorite(note: NoteSummary) {
        viewModelScope.launch {
            repository.setFavorite(note.id, !note.isFavorite)
        }
    }

    fun renameNote(noteId: String, newTitle: String) {
        viewModelScope.launch {
            repository.renameNote(noteId, newTitle)
        }
    }

    fun moveSelectedNotesToFolder(folderId: String?) {
        val ids = selectedNoteIds.value.toList()
        viewModelScope.launch {
            ids.forEach { repository.moveNote(it, folderId) }
            selectedNoteIds.value = emptySet()
        }
    }

    fun trashSelectedNotes() {
        val ids = selectedNoteIds.value.toList()
        viewModelScope.launch {
            ids.forEach { repository.moveToTrash(it) }
            selectedNoteIds.value = emptySet()
        }
    }

    fun restoreFromTrash(noteId: String) {
        viewModelScope.launch { repository.restoreFromTrash(noteId) }
    }

    fun deletePermanently(noteId: String) {
        viewModelScope.launch { repository.deletePermanently(noteId) }
    }

    fun emptyTrash() {
        viewModelScope.launch { repository.emptyTrash() }
    }

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch { preferencesRepository.setThemeMode(mode) }
    }

    fun setDynamicColor(enabled: Boolean) {
        viewModelScope.launch { preferencesRepository.setDynamicColor(enabled) }
    }

    fun clearStatusMessage() {
        statusMessage.value = null
    }

    suspend fun loadThumbnail(noteId: String): Bitmap? = repository.loadThumbnail(noteId)

    private data class WorkspaceControls(
        val section: HomeSection,
        val query: String,
        val sort: NoteSortOrder,
        val grid: Boolean,
        val selected: Set<String>,
    )

    private data class WorkspaceData(
        val folders: List<Folder>,
        val tags: List<Tag>,
        val activeNotes: List<NoteSummary>,
        val trashedNotes: List<NoteSummary>,
        val prefs: UserPreferences,
    )
}
