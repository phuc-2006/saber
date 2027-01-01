package com.saber.android.feature.home

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.RestoreFromTrash
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.Tag
import androidx.compose.material.icons.rounded.ViewAgenda
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDrawerState
import androidx.compose.material3.windowsizeclass.WindowWidthSizeClass
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.saber.android.core.designsystem.FloatingPillSurface
import com.saber.android.core.designsystem.PillIconButton
import com.saber.android.core.designsystem.SaberMotion
import com.saber.android.core.designsystem.SaberRadius
import com.saber.android.core.model.Folder
import com.saber.android.core.model.Tag
import kotlinx.coroutines.launch

@Composable
fun HomeScreen(
    windowWidthSizeClass: WindowWidthSizeClass,
    onOpenNote: (String) -> Unit,
    viewModel: HomeViewModel = hiltViewModel(),
    externalUri: Uri? = null,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    val isExpanded = windowWidthSizeClass != WindowWidthSizeClass.Compact
    val drawerState = rememberDrawerState(DrawerValue.Closed)

    var showCreateNoteSheet by remember { mutableStateOf(false) }
    var showCreateFolderDialog by remember { mutableStateOf(false) }
    var showCreateTagDialog by remember { mutableStateOf(false) }
    var showSettingsSheet by remember { mutableStateOf(false) }
    var renameNoteId by remember { mutableStateOf<String?>(null) }

    val currentFolderId = (uiState.section as? HomeSection.FolderSection)?.folderId

    val pdfPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            val name = uri.lastPathSegment?.substringAfterLast('/')?.substringBeforeLast('.') ?: "Imported PDF"
            viewModel.importPdf(uri, name, currentFolderId, onOpenNote)
        }
    }

    val docxPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            val rawName = uri.lastPathSegment?.substringAfterLast('/') ?: "Document.docx"
            val name = if (rawName.endsWith(".docx", ignoreCase = true)) rawName else "$rawName.docx"
            viewModel.importOfficeDocument(uri, name, currentFolderId, onOpenNote)
        }
    }

    val pptxPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            val rawName = uri.lastPathSegment?.substringAfterLast('/') ?: "Presentation.pptx"
            val name = if (rawName.endsWith(".pptx", ignoreCase = true)) rawName else "$rawName.pptx"
            viewModel.importOfficeDocument(uri, name, currentFolderId, onOpenNote)
        }
    }

    val sbnPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            if (bytes != null) {
                val name = uri.lastPathSegment?.substringAfterLast('/')?.substringBeforeLast('.') ?: "Imported Saber Note"
                viewModel.importSbn2Bytes(bytes, name, currentFolderId, onOpenNote)
            }
        }
    }
    // Upstream #1176/#1460: files opened via VIEW intent (Files app,
    // DingTalk, share sheets) arrive as externalUri. Route by mime/extension
    // into the same import paths the pickers above use.
    LaunchedEffect(externalUri) {
        val uri = externalUri ?: return@LaunchedEffect
        val path = uri.lastPathSegment?.substringAfterLast('/') ?: ""
        val isPdf = path.endsWith(".pdf", ignoreCase = true) ||
            context.contentResolver.getType(uri) == "application/pdf"
        val isSaberFile = listOf(".sbn2", ".sba", ".sda").any { path.endsWith(it, ignoreCase = true) }
        when {
            isPdf -> {
                val name = path.substringBeforeLast('.').ifBlank { "Imported PDF" }
                viewModel.importPdf(uri, name, currentFolderId, onOpenNote)
            }
            isSaberFile -> {
                val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                if (bytes != null) {
                    val name = path.substringBeforeLast('.').ifBlank { "Imported Saber Note" }
                    viewModel.importSbn2Bytes(bytes, name, currentFolderId, onOpenNote)
                }
            }
        }
    }

    LaunchedEffect(uiState.statusMessage) {
        uiState.statusMessage?.let { msg ->
            snackbarHostState.showSnackbar(msg)
            viewModel.clearStatusMessage()
        }
    }

    val sidebarContent: @Composable () -> Unit = {
        HomeSidebarContent(
            section = uiState.section,
            folders = uiState.folders,
            tags = uiState.tags,
            trashedCount = uiState.trashedCount,
            onSelectSection = { sec ->
                viewModel.selectSection(sec)
                if (!isExpanded) scope.launch { drawerState.close() }
            },
            onCreateFolder = { showCreateFolderDialog = true },
            onCreateTag = { showCreateTagDialog = true },
            onOpenSettings = {
                if (!isExpanded) scope.launch { drawerState.close() }
                showSettingsSheet = true
            },
        )
    }

    val mainContent: @Composable () -> Unit = {
        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            snackbarHost = { SnackbarHost(snackbarHostState) },
            floatingActionButton = {
                if (uiState.section != HomeSection.Trash && uiState.selectedNoteIds.isEmpty()) {
                    ExtendedFloatingActionButton(
                        onClick = { showCreateNoteSheet = true },
                        shape = CircleShape,
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.padding(bottom = if (isExpanded) 8.dp else 72.dp),
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = "New Note")
                        Spacer(Modifier.width(6.dp))
                        Text("New Note")
                    }
                }
            },
        ) { innerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            ) {
                Column(modifier = Modifier.fillMaxSize()) {
                    // Header + Instant Search Bar
                    HomeTopBar(
                        title = sectionTitle(uiState.section, uiState.folders, uiState.tags),
                        searchQuery = uiState.searchQuery,
                        isGridMode = uiState.isGridMode,
                        showMenuButton = !isExpanded,
                        isTrash = uiState.section == HomeSection.Trash,
                        onMenuClick = { scope.launch { drawerState.open() } },
                        onSearchChange = viewModel::updateSearchQuery,
                        onToggleGrid = viewModel::toggleGridMode,
                        onCycleSort = viewModel::cycleSortOrder,
                        onEmptyTrash = viewModel::emptyTrash,
                    )

                    if (uiState.notes.isEmpty()) {
                        EmptyNotesPlaceholder(
                            isTrash = uiState.section == HomeSection.Trash,
                            isSearching = uiState.searchQuery.isNotBlank(),
                            onCreateClick = { showCreateNoteSheet = true },
                        )
                    } else if (uiState.isGridMode) {
                        LazyVerticalGrid(
                            columns = GridCells.Adaptive(minSize = if (isExpanded) 196.dp else 160.dp),
                            contentPadding = PaddingValues(
                                start = 16.dp,
                                end = 16.dp,
                                top = 8.dp,
                                bottom = 120.dp,
                            ),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier.fillMaxSize(),
                        ) {
                            items(uiState.notes, key = { it.id }) { note ->
                                NotePreviewCard(
                                    note = note,
                                    selected = note.id in uiState.selectedNoteIds,
                                    isGridMode = true,
                                    loadThumbnail = viewModel::loadThumbnail,
                                    onClick = {
                                        if (uiState.selectedNoteIds.isNotEmpty()) {
                                            viewModel.toggleNoteSelection(note.id)
                                        } else if (note.isTrashed) {
                                            viewModel.restoreFromTrash(note.id)
                                        } else {
                                            onOpenNote(note.id)
                                        }
                                    },
                                    onLongClick = { viewModel.toggleNoteSelection(note.id) },
                                    onToggleFavorite = { viewModel.toggleFavorite(note) },
                                )
                            }
                        }
                    } else {
                        LazyColumn(
                            contentPadding = PaddingValues(
                                start = 16.dp,
                                end = 16.dp,
                                top = 8.dp,
                                bottom = 120.dp,
                            ),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.fillMaxSize(),
                        ) {
                            items(uiState.notes, key = { it.id }) { note ->
                                NotePreviewCard(
                                    note = note,
                                    selected = note.id in uiState.selectedNoteIds,
                                    isGridMode = false,
                                    loadThumbnail = viewModel::loadThumbnail,
                                    onClick = {
                                        if (uiState.selectedNoteIds.isNotEmpty()) {
                                            viewModel.toggleNoteSelection(note.id)
                                        } else if (note.isTrashed) {
                                            viewModel.restoreFromTrash(note.id)
                                        } else {
                                            onOpenNote(note.id)
                                        }
                                    },
                                    onLongClick = { viewModel.toggleNoteSelection(note.id) },
                                    onToggleFavorite = { viewModel.toggleFavorite(note) },
                                )
                            }
                        }
                    }
                }

                // Multi-select Floating Batch Action Pill
                AnimatedVisibility(
                    visible = uiState.selectedNoteIds.isNotEmpty(),
                    enter = fadeIn() + slideInVertically(SaberMotion.standardSpring()) { it },
                    exit = fadeOut() + slideOutVertically { it },
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .windowInsetsPadding(WindowInsets.navigationBars)
                        .padding(bottom = if (isExpanded) 20.dp else 82.dp),
                ) {
                    FloatingPillSurface(
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = "${uiState.selectedNoteIds.size} selected",
                                style = MaterialTheme.typography.titleSmall,
                                modifier = Modifier.padding(horizontal = 6.dp),
                            )
                            if (uiState.section == HomeSection.Trash) {
                                PillIconButton(
                                    icon = Icons.Rounded.RestoreFromTrash,
                                    contentDescription = "Restore",
                                    onClick = {
                                        uiState.selectedNoteIds.forEach(viewModel::restoreFromTrash)
                                        viewModel.clearSelection()
                                    },
                                )
                                PillIconButton(
                                    icon = Icons.Rounded.DeleteForever,
                                    contentDescription = "Delete Forever",
                                    tint = MaterialTheme.colorScheme.error,
                                    onClick = {
                                        uiState.selectedNoteIds.forEach(viewModel::deletePermanently)
                                        viewModel.clearSelection()
                                    },
                                )
                            } else {
                                if (uiState.selectedNoteIds.size == 1) {
                                    PillIconButton(
                                        icon = Icons.Rounded.Edit,
                                        contentDescription = "Rename Note",
                                        onClick = { renameNoteId = uiState.selectedNoteIds.first() },
                                    )
                                }
                                PillIconButton(
                                    icon = Icons.Rounded.Delete,
                                    contentDescription = "Move to Trash",
                                    tint = MaterialTheme.colorScheme.error,
                                    onClick = viewModel::trashSelectedNotes,
                                )
                            }
                            PillIconButton(
                                icon = Icons.Rounded.Close,
                                contentDescription = "Clear Selection",
                                onClick = viewModel::clearSelection,
                            )
                        }
                    }
                }

                // Phone Floating Bottom Pill Navigation
                if (!isExpanded) {
                    FloatingPillSurface(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .windowInsetsPadding(WindowInsets.navigationBars)
                            .padding(bottom = 12.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            PillIconButton(
                                icon = Icons.Rounded.Home,
                                contentDescription = "All Notes",
                                selected = uiState.section == HomeSection.AllNotes,
                                onClick = { viewModel.selectSection(HomeSection.AllNotes) },
                            )
                            PillIconButton(
                                icon = Icons.Rounded.Schedule,
                                contentDescription = "Recent",
                                selected = uiState.section == HomeSection.Recent,
                                onClick = { viewModel.selectSection(HomeSection.Recent) },
                            )
                            PillIconButton(
                                icon = Icons.Rounded.Star,
                                contentDescription = "Favorites",
                                selected = uiState.section == HomeSection.Favorites,
                                onClick = { viewModel.selectSection(HomeSection.Favorites) },
                            )
                            PillIconButton(
                                icon = Icons.Rounded.Folder,
                                contentDescription = "Folders",
                                selected = uiState.section is HomeSection.FolderSection,
                                onClick = { scope.launch { drawerState.open() } },
                            )
                            PillIconButton(
                                icon = Icons.Rounded.Settings,
                                contentDescription = "Settings",
                                onClick = { showSettingsSheet = true },
                            )
                        }
                    }
                }
            }
        }
    }

    if (isExpanded) {
        Row(modifier = Modifier.fillMaxSize()) {
            Surface(
                modifier = Modifier
                    .width(268.dp)
                    .fillMaxHeight(),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
            ) {
                sidebarContent()
            }
            Box(modifier = Modifier.weight(1f)) {
                mainContent()
            }
        }
    } else {
        ModalNavigationDrawer(
            drawerState = drawerState,
            drawerContent = {
                ModalDrawerSheet(
                    drawerContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.width(292.dp),
                ) {
                    sidebarContent()
                }
            },
            content = mainContent,
        )
    }

    if (showCreateNoteSheet) {
        QuickCreateNoteSheet(
            onDismiss = { showCreateNoteSheet = false },
            onCreateNote = { title, mode, template, size, paperColorArgb, landscape ->
                viewModel.createNote(title, currentFolderId, mode, template, size, paperColorArgb, landscape, onOpenNote)
            },
            onImportPdfClick = { pdfPicker.launch(arrayOf("application/pdf")) },
            onImportDocxClick = {
                docxPicker.launch(
                    arrayOf(
                        "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                        "application/msword",
                        "*/*",
                    ),
                )
            },
            onImportPptxClick = {
                pptxPicker.launch(
                    arrayOf(
                        "application/vnd.openxmlformats-officedocument.presentationml.presentation",
                        "application/vnd.ms-powerpoint",
                        "*/*",
                    ),
                )
            },
            onImportSbn2Click = { sbnPicker.launch(arrayOf("*/*")) },
        )
    }

    renameNoteId?.let { targetId ->
        val existingTitle = uiState.notes.firstOrNull { it.id == targetId }?.title ?: ""
        var draft by remember(targetId) { mutableStateOf(existingTitle) }
        AlertDialog(
            onDismissRequest = { renameNoteId = null },
            title = { Text("Rename Note") },
            text = {
                OutlinedTextField(
                    value = draft,
                    onValueChange = { draft = it },
                    label = { Text("Note title") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.renameNote(targetId, draft)
                        viewModel.clearSelection()
                        renameNoteId = null
                    },
                ) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { renameNoteId = null }) { Text("Cancel") }
            },
        )
    }

    if (showCreateFolderDialog) {
        CreateFolderDialog(
            onDismiss = { showCreateFolderDialog = false },
            onCreate = viewModel::createFolder,
        )
    }

    if (showCreateTagDialog) {
        CreateTagDialog(
            onDismiss = { showCreateTagDialog = false },
            onCreate = viewModel::createTag,
        )
    }

    if (showSettingsSheet) {
        HomeSettingsSheet(
            preferences = uiState.preferences,
            onDismiss = { showSettingsSheet = false },
            onThemeModeChange = viewModel::setThemeMode,
            onDynamicColorChange = viewModel::setDynamicColor,
        )
    }
}

@Composable
private fun HomeTopBar(
    title: String,
    searchQuery: String,
    isGridMode: Boolean,
    showMenuButton: Boolean,
    isTrash: Boolean,
    onMenuClick: () -> Unit,
    onSearchChange: (String) -> Unit,
    onToggleGrid: () -> Unit,
    onCycleSort: () -> Unit,
    onEmptyTrash: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (showMenuButton) {
                IconButton(onClick = onMenuClick) {
                    Icon(Icons.Rounded.Menu, contentDescription = "Open Sidebar")
                }
            }
            Text(
                text = title,
                style = MaterialTheme.typography.headlineMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (isTrash) {
                TextButton(onClick = onEmptyTrash) {
                    Text("Empty Trash", color = MaterialTheme.colorScheme.error)
                }
            } else {
                IconButton(onClick = onCycleSort) {
                    Icon(Icons.AutoMirrored.Rounded.Sort, contentDescription = "Sort")
                }
                IconButton(onClick = onToggleGrid) {
                    Icon(
                        imageVector = if (isGridMode) Icons.Rounded.ViewAgenda else Icons.Rounded.GridView,
                        contentDescription = "Toggle Layout",
                    )
                }
            }
        }

        if (!isTrash) {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = onSearchChange,
                placeholder = { Text("Search notes & text…") },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                trailingIcon = {
                    if (searchQuery.isNotEmpty()) {
                        IconButton(onClick = { onSearchChange("") }) {
                            Icon(Icons.Rounded.Close, contentDescription = "Clear search")
                        }
                    }
                },
                singleLine = true,
                shape = CircleShape,
                colors = OutlinedTextFieldDefaults.colors(
                    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                    focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    unfocusedBorderColor = Color.Transparent,
                    focusedBorderColor = MaterialTheme.colorScheme.primary,
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp),
            )
        }
    }
}

@Composable
private fun HomeSidebarContent(
    section: HomeSection,
    folders: List<Folder>,
    tags: List<Tag>,
    trashedCount: Int,
    onSelectSection: (HomeSection) -> Unit,
    onCreateFolder: () -> Unit,
    onCreateTag: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .padding(horizontal = 12.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "Saber",
                    style = MaterialTheme.typography.displaySmall,
                    color = MaterialTheme.colorScheme.primary,
                )
                IconButton(onClick = onOpenSettings) {
                    Icon(Icons.Rounded.Settings, contentDescription = "Settings")
                }
            }
        }

        item {
            SidebarNavItem(
                icon = Icons.Rounded.Home,
                label = "All Notes",
                selected = section == HomeSection.AllNotes,
                onClick = { onSelectSection(HomeSection.AllNotes) },
            )
            SidebarNavItem(
                icon = Icons.Rounded.Schedule,
                label = "Recent",
                selected = section == HomeSection.Recent,
                onClick = { onSelectSection(HomeSection.Recent) },
            )
            SidebarNavItem(
                icon = Icons.Rounded.Star,
                label = "Favorites",
                selected = section == HomeSection.Favorites,
                onClick = { onSelectSection(HomeSection.Favorites) },
            )
            SidebarNavItem(
                icon = Icons.Rounded.Delete,
                label = if (trashedCount > 0) "Trash ($trashedCount)" else "Trash",
                selected = section == HomeSection.Trash,
                onClick = { onSelectSection(HomeSection.Trash) },
            )
        }

        item {
            Spacer(Modifier.height(10.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "Folders",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                IconButton(onClick = onCreateFolder, modifier = Modifier.size(30.dp)) {
                    Icon(Icons.Rounded.CreateNewFolder, contentDescription = "Add Folder", modifier = Modifier.size(18.dp))
                }
            }
        }

        items(folders, key = { it.id }) { folder ->
            SidebarNavItem(
                icon = Icons.Rounded.Folder,
                iconTint = Color(folder.color.hexLight),
                label = folder.name,
                selected = section == HomeSection.FolderSection(folder.id),
                onClick = { onSelectSection(HomeSection.FolderSection(folder.id)) },
            )
        }

        item {
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "Tags",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                IconButton(onClick = onCreateTag, modifier = Modifier.size(30.dp)) {
                    Icon(Icons.Rounded.Add, contentDescription = "Add Tag", modifier = Modifier.size(18.dp))
                }
            }
        }

        items(tags, key = { it.id }) { tag ->
            SidebarNavItem(
                icon = Icons.Rounded.Tag,
                iconTint = Color(tag.colorArgb),
                label = tag.name,
                selected = section == HomeSection.TagSection(tag.id),
                onClick = { onSelectSection(HomeSection.TagSection(tag.id)) },
            )
        }
    }
}

@Composable
private fun SidebarNavItem(
    icon: ImageVector,
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    iconTint: Color? = null,
) {
    val bg = if (selected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent
    val fg = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(SaberRadius.Md))
            .background(bg)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = iconTint ?: fg,
            modifier = Modifier.size(20.dp),
        )
        Spacer(Modifier.width(12.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.titleMedium,
            color = fg,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun EmptyNotesPlaceholder(
    isTrash: Boolean,
    isSearching: Boolean,
    onCreateClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(32.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = when {
                    isTrash -> "Trash is empty"
                    isSearching -> "No matching notes"
                    else -> "Start your next idea"
                },
                style = MaterialTheme.typography.headlineMedium,
            )
            Text(
                text = when {
                    isTrash -> "Deleted notes appear here so you can restore them anytime."
                    isSearching -> "Try a different title or keyword."
                    else -> "Tap New Note to sketch on fixed pages, infinite canvas, or import a PDF."
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (!isTrash && !isSearching) {
                Spacer(Modifier.height(6.dp))
                TextButton(onClick = onCreateClick) {
                    Text("Create your first note")
                }
            }
        }
    }
}

private fun sectionTitle(section: HomeSection, folders: List<Folder>, tags: List<Tag>): String = when (section) {
    HomeSection.AllNotes -> "All Notes"
    HomeSection.Recent -> "Recent"
    HomeSection.Favorites -> "Favorites"
    HomeSection.Trash -> "Trash"
    is HomeSection.FolderSection -> folders.firstOrNull { it.id == section.folderId }?.name ?: "Folder"
    is HomeSection.TagSection -> "#${tags.firstOrNull { it.id == section.tagId }?.name ?: "Tag"}"
}
