package com.saber.android.core.model

import kotlinx.serialization.Serializable

@Serializable
enum class FolderColor(val hexLight: Long, val hexDark: Long) {
    BLUE(0xFF61A0FF, 0xFF7BB1FF),
    GREEN(0xFF80DC78, 0xFF8EE587),
    ORANGE(0xFFFF9200, 0xFFFFA938),
    PURPLE(0xFFE371FF, 0xFFE98FFF),
    RED(0xFFFF6A61, 0xFFFF847D),
    YELLOW(0xFFFFC52F, 0xFFFFD35C),
}

@Serializable
enum class CanvasMode {
    PAGED_VERTICAL,
    PAGED_HORIZONTAL,
    INFINITE,
}

@Serializable
enum class PaperSize(val widthPt: Float, val heightPt: Float, val displayName: String) {
    A4(1000f, 1414f, "A4"),
    A5(707f, 1000f, "A5"),
    A7(500f, 707f, "A7 (Phone)"),
    LETTER(1000f, 1294f, "US Letter"),
    LEGAL(1000f, 1647f, "Legal"),
    SQUARE(1000f, 1000f, "Square"),
}

@Serializable
enum class PaperTemplate(val displayName: String) {
    BLANK("Blank"),
    RULED("Ruled"),
    COLLEGE_LTR("College (LTR)"),
    COLLEGE_RTL("College (RTL)"),
    GRID("Grid"),
    ENGINEERING_GRID("Engineering Grid"),
    HEXAGONAL_GRID("Hexagonal Grid"),
    ISOMETRIC_GRID("Isometric Grid"),
    DOT("Dot Grid"),
    CORNELL_A("Cornell Notes A"),
    CORNELL_B("Cornell Notes B"),
    MUSIC_SCORE("Music Score"),
    GUITAR_TABLATURE("Guitar Tab"),
}

@Serializable
enum class ThemeMode {
    SYSTEM,
    LIGHT,
    DARK,
    TRUE_OLED,
}

@Serializable
enum class ToolboxDockPosition {
    TOP,
    BOTTOM,
    LEFT,
    RIGHT,
}

@Serializable
enum class NoteSortOrder {
    UPDATED_DESC,
    CREATED_DESC,
    TITLE_ASC,
}

@Serializable
data class Folder(
    val id: String,
    val name: String,
    val parentId: String? = null,
    val color: FolderColor = FolderColor.BLUE,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
)

@Serializable
data class Tag(
    val id: String,
    val name: String,
    val colorArgb: Long = 0xFF358DF1,
)

@Serializable
data class NoteSummary(
    val id: String,
    val title: String,
    val folderId: String? = null,
    val canvasMode: CanvasMode = CanvasMode.PAGED_VERTICAL,
    val paperTemplate: PaperTemplate = PaperTemplate.RULED,
    val pageCount: Int = 1,
    val isFavorite: Boolean = false,
    val isTrashed: Boolean = false,
    val trashedAt: Long? = null,
    val thumbnailPath: String? = null,
    val pdfSourcePath: String? = null,
    val searchableText: String = "",
    val tags: List<Tag> = emptyList(),
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
)
