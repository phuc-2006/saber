package com.saber.android.feature.home

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Article
import androidx.compose.material.icons.rounded.AllInclusive
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.saber.android.core.database.UserPreferences
import com.saber.android.core.designsystem.ColorSwatchDot
import com.saber.android.core.designsystem.SaberRadius
import com.saber.android.core.model.CanvasMode
import com.saber.android.core.model.FolderColor
import com.saber.android.core.model.PaperSize
import com.saber.android.core.model.PaperTemplate
import com.saber.android.core.model.ThemeMode

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QuickCreateNoteSheet(
    onDismiss: () -> Unit,
    onCreateNote: (title: String, mode: CanvasMode, template: PaperTemplate, size: PaperSize) -> Unit,
    onImportPdfClick: () -> Unit,
    onImportSbn2Click: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var title by remember { mutableStateOf("") }
    var canvasMode by remember { mutableStateOf(CanvasMode.PAGED_VERTICAL) }
    var selectedTemplate by remember { mutableStateOf(PaperTemplate.RULED) }
    var selectedSize by remember { mutableStateOf(PaperSize.A4) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(
                text = "Create New Note",
                style = MaterialTheme.typography.headlineMedium,
            )

            // Quick Import Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedButton(
                    onClick = {
                        onDismiss()
                        onImportPdfClick()
                    },
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(SaberRadius.Md),
                ) {
                    Icon(Icons.Rounded.PictureAsPdf, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Import PDF")
                }
                OutlinedButton(
                    onClick = {
                        onDismiss()
                        onImportSbn2Click()
                    },
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(SaberRadius.Md),
                ) {
                    Icon(Icons.Rounded.FileUpload, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Import .sbn2")
                }
            }

            OutlinedTextField(
                value = title,
                onValueChange = { title = it },
                label = { Text("Note title") },
                placeholder = { Text("Untitled Note") },
                singleLine = true,
                shape = RoundedCornerShape(SaberRadius.Md),
                modifier = Modifier.fillMaxWidth(),
            )

            // Canvas Mode Selector
            Text("Canvas Layout", style = MaterialTheme.typography.titleSmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = canvasMode == CanvasMode.PAGED_VERTICAL,
                    onClick = { canvasMode = CanvasMode.PAGED_VERTICAL },
                    label = { Text("Vertical") },
                    leadingIcon = { Icon(Icons.Rounded.SwapVert, null, Modifier.size(16.dp)) },
                )
                FilterChip(
                    selected = canvasMode == CanvasMode.PAGED_HORIZONTAL,
                    onClick = { canvasMode = CanvasMode.PAGED_HORIZONTAL },
                    label = { Text("Horizontal") },
                    leadingIcon = { Icon(Icons.Rounded.SwapHoriz, null, Modifier.size(16.dp)) },
                )
                FilterChip(
                    selected = canvasMode == CanvasMode.INFINITE,
                    onClick = { canvasMode = CanvasMode.INFINITE },
                    label = { Text("Infinite") },
                    leadingIcon = { Icon(Icons.Rounded.AllInclusive, null, Modifier.size(16.dp)) },
                )
            }

            // Paper Size Selector (for paged modes)
            if (canvasMode != CanvasMode.INFINITE) {
                Text("Paper Size", style = MaterialTheme.typography.titleSmall)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(PaperSize.entries) { size ->
                        FilterChip(
                            selected = selectedSize == size,
                            onClick = { selectedSize = size },
                            label = { Text(size.displayName) },
                        )
                    }
                }
            }

            // Visual Paper Template Picker (13 templates)
            Text("Paper Template", style = MaterialTheme.typography.titleSmall)
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(vertical = 2.dp),
            ) {
                items(PaperTemplate.entries) { template ->
                    val isSelected = selectedTemplate == template
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            .width(92.dp)
                            .clip(RoundedCornerShape(SaberRadius.Sm))
                            .clickable { selectedTemplate = template }
                            .padding(4.dp),
                    ) {
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(0.75f),
                            shape = RoundedCornerShape(SaberRadius.Sm),
                            color = Color(0xFFFCFCFC),
                            border = BorderStroke(
                                width = if (isSelected) 2.dp else 1.dp,
                                color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                            ),
                        ) {
                            MiniTemplatePreview(template = template)
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = template.displayName,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            Button(
                onClick = {
                    onCreateNote(title.ifBlank { "Untitled Note" }, canvasMode, selectedTemplate, selectedSize)
                    onDismiss()
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp),
                shape = CircleShape,
            ) {
                Icon(Icons.AutoMirrored.Rounded.Article, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Create Note")
            }
        }
    }
}

@Composable
private fun MiniTemplatePreview(template: PaperTemplate) {
    Canvas(modifier = Modifier.fillMaxSize().padding(6.dp)) {
        val lineColor = Color(0x55358DF1)
        val marginColor = Color(0x66E53838)
        val step = size.height / 7f
        when (template) {
            PaperTemplate.BLANK -> Unit
            PaperTemplate.RULED -> {
                var y = step
                while (y < size.height) {
                    drawLine(lineColor, Offset(0f, y), Offset(size.width, y), 1f)
                    y += step
                }
            }
            PaperTemplate.COLLEGE_LTR, PaperTemplate.COLLEGE_RTL -> {
                var y = step
                while (y < size.height) {
                    drawLine(lineColor, Offset(0f, y), Offset(size.width, y), 1f)
                    y += step
                }
                val mx = if (template == PaperTemplate.COLLEGE_LTR) size.width * 0.22f else size.width * 0.78f
                drawLine(marginColor, Offset(mx, 0f), Offset(mx, size.height), 1.2f)
            }
            PaperTemplate.GRID, PaperTemplate.ENGINEERING_GRID,
            PaperTemplate.HEXAGONAL_GRID, PaperTemplate.ISOMETRIC_GRID -> {
                var y = step
                while (y < size.height) {
                    drawLine(lineColor, Offset(0f, y), Offset(size.width, y), 0.9f)
                    y += step
                }
                var x = step
                while (x < size.width) {
                    drawLine(lineColor, Offset(x, 0f), Offset(x, size.height), 0.9f)
                    x += step
                }
            }
            PaperTemplate.DOT -> {
                var y = step
                while (y < size.height) {
                    var x = step
                    while (x < size.width) {
                        drawCircle(lineColor, 1.4f, Offset(x, y))
                        x += step
                    }
                    y += step
                }
            }
            PaperTemplate.CORNELL_A, PaperTemplate.CORNELL_B -> {
                drawLine(marginColor, Offset(0f, size.height * 0.18f), Offset(size.width, size.height * 0.18f), 1.2f)
                drawLine(marginColor, Offset(size.width * 0.32f, size.height * 0.18f), Offset(size.width * 0.32f, size.height * 0.78f), 1.2f)
                drawLine(marginColor, Offset(0f, size.height * 0.78f), Offset(size.width, size.height * 0.78f), 1.2f)
                var y = size.height * 0.28f
                while (y < size.height * 0.76f) {
                    drawLine(lineColor, Offset(size.width * 0.34f, y), Offset(size.width, y), 0.9f)
                    y += step * 0.85f
                }
            }
            PaperTemplate.MUSIC_SCORE, PaperTemplate.GUITAR_TABLATURE -> {
                val lines = if (template == PaperTemplate.MUSIC_SCORE) 5 else 6
                for (block in 0..1) {
                    val top = size.height * (0.15f + block * 0.45f)
                    for (i in 0 until lines) {
                        val y = top + i * 5f
                        drawLine(lineColor, Offset(2f, y), Offset(size.width - 2f, y), 0.9f)
                    }
                }
            }
        }
    }
}

@Composable
fun CreateFolderDialog(
    onDismiss: () -> Unit,
    onCreate: (name: String, color: FolderColor) -> Unit,
) {
    var name by remember { mutableStateOf("") }
    var selectedColor by remember { mutableStateOf(FolderColor.BLUE) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("New Folder", style = MaterialTheme.typography.headlineSmall) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Folder name") },
                    singleLine = true,
                    shape = RoundedCornerShape(SaberRadius.Sm),
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    FolderColor.entries.forEach { color ->
                        ColorSwatchDot(
                            color = Color(color.hexLight),
                            selected = selectedColor == color,
                            onClick = { selectedColor = color },
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (name.isNotBlank()) {
                        onCreate(name, selectedColor)
                        onDismiss()
                    }
                },
            ) {
                Text("Create")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}

@Composable
fun CreateTagDialog(
    onDismiss: () -> Unit,
    onCreate: (name: String, colorArgb: Long) -> Unit,
) {
    var name by remember { mutableStateOf("") }
    val palette = listOf(0xFF358DF1L, 0xFF80DC78L, 0xFFFF9200L, 0xFFE371FFL, 0xFFFF6A61L)
    var selectedColor by remember { mutableStateOf(palette.first()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("New Tag", style = MaterialTheme.typography.headlineSmall) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Tag name") },
                    singleLine = true,
                    shape = RoundedCornerShape(SaberRadius.Sm),
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                ) {
                    palette.forEach { argb ->
                        ColorSwatchDot(
                            color = Color(argb),
                            selected = selectedColor == argb,
                            onClick = { selectedColor = argb },
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (name.isNotBlank()) {
                        onCreate(name, selectedColor)
                        onDismiss()
                    }
                },
            ) {
                Text("Create")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeSettingsSheet(
    preferences: UserPreferences,
    onDismiss: () -> Unit,
    onThemeModeChange: (ThemeMode) -> Unit,
    onDynamicColorChange: (Boolean) -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text("Appearance & Workspace", style = MaterialTheme.typography.headlineMedium)

            Text("Theme Mode", style = MaterialTheme.typography.titleSmall)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                listOf(
                    ThemeMode.SYSTEM to "System",
                    ThemeMode.LIGHT to "Light",
                    ThemeMode.DARK to "Dark",
                    ThemeMode.TRUE_OLED to "OLED",
                ).forEach { (mode, label) ->
                    FilterChip(
                        selected = preferences.themeMode == mode,
                        onClick = { onThemeModeChange(mode) },
                        label = { Text(label) },
                    )
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(SaberRadius.Md))
                    .background(MaterialTheme.colorScheme.surfaceContainerLow)
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Material You Dynamic Color", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Adapt palette from wallpaper (Android 12+)",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = preferences.dynamicColor,
                    onCheckedChange = onDynamicColorChange,
                )
            }
        }
    }
}
