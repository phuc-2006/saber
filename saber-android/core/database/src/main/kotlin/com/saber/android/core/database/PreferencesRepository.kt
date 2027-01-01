package com.saber.android.core.database

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.saber.android.core.model.OneFingerMode
import com.saber.android.core.model.StylusButtonAction
import com.saber.android.core.model.StylusHoldAction
import com.saber.android.core.model.StylusTailAction
import com.saber.android.core.model.ThemeMode
import com.saber.android.core.model.ToolType
import com.saber.android.core.model.ToolboxDockPosition
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

private val Context.saberDataStore: DataStore<Preferences> by preferencesDataStore(name = "saber_preferences")

data class UserPreferences(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val dynamicColor: Boolean = false,
    val toolboxDockPosition: ToolboxDockPosition = ToolboxDockPosition.TOP,
    val oneFingerMode: OneFingerMode = OneFingerMode.SCROLL,
    val autoDetectStylus: Boolean = true,
    val palmRejectionEnabled: Boolean = true,
    val stylusHoverCursorEnabled: Boolean = true,
    val fastLatencyMode: Boolean = true,
    val stylusPrimaryAction: StylusButtonAction = StylusButtonAction.SWITCH_ERASER,
    val stylusSecondaryAction: StylusButtonAction = StylusButtonAction.LAST_TOOL,
    val stylusHoldAction: StylusHoldAction = StylusHoldAction.TEMP_ERASER,
    val stylusTailAction: StylusTailAction = StylusTailAction.ERASER,
    val darkModeAutoInvert: Boolean = true,
    val holdToDrawEnabled: Boolean = true,
    val scribbleToEraseEnabled: Boolean = true,
    val circleToLassoEnabled: Boolean = true,
    val twoFingerUndoEnabled: Boolean = true,
    val autoDeselectEraser: Boolean = false,
    val stabilization: Float = 0.35f,
    val hiddenTools: Set<ToolType> = emptySet(),
    val openTabIds: List<String> = emptyList(),
    val colorArgb: Long = 0xFF1B1B1F.toLong(),
    val highlighterColorArgb: Long = 0xFFFFE047.toLong(),
) {
    val fingerDrawingEnabled: Boolean get() = oneFingerMode == OneFingerMode.DRAW
}

@Singleton
class PreferencesRepository(
    private val dataStore: DataStore<Preferences>,
) {
    @Inject
    constructor(@ApplicationContext context: Context) : this(context.saberDataStore)

    private object Keys {
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val DYNAMIC_COLOR = booleanPreferencesKey("dynamic_color")
        val TOOLBOX_DOCK = stringPreferencesKey("toolbox_dock")
        val ONE_FINGER_MODE = stringPreferencesKey("one_finger_mode")
        val FINGER_DRAWING = booleanPreferencesKey("finger_drawing")
        val AUTO_DETECT_STYLUS = booleanPreferencesKey("auto_detect_stylus")
        val PALM_REJECTION = booleanPreferencesKey("palm_rejection")
        val STYLUS_HOVER_CURSOR = booleanPreferencesKey("stylus_hover_cursor")
        val FAST_LATENCY = booleanPreferencesKey("fast_latency")
        val STYLUS_PRIMARY_ACTION = stringPreferencesKey("stylus_primary_action")
        val STYLUS_SECONDARY_ACTION = stringPreferencesKey("stylus_secondary_action")
        val STYLUS_HOLD_ACTION = stringPreferencesKey("stylus_hold_action")
        val STYLUS_TAIL_ACTION = stringPreferencesKey("stylus_tail_action")
        val DARK_AUTO_INVERT = booleanPreferencesKey("dark_auto_invert")
        val HOLD_TO_DRAW = booleanPreferencesKey("hold_to_draw")
        val SCRIBBLE_TO_ERASE = booleanPreferencesKey("scribble_to_erase")
        val CIRCLE_TO_LASSO = booleanPreferencesKey("circle_to_lasso")
        val TWO_FINGER_UNDO = booleanPreferencesKey("two_finger_undo")
        val AUTO_DESELECT_ERASER = booleanPreferencesKey("auto_deselect_eraser")
        val STABILIZATION = floatPreferencesKey("stabilization")
        val HIDDEN_TOOLS = stringPreferencesKey("hidden_tools")
        val OPEN_TAB_IDS = stringPreferencesKey("open_tab_ids")
        val COLOR_ARGB = stringPreferencesKey("color_argb")
        val HIGHLIGHTER_COLOR_ARGB = stringPreferencesKey("highlighter_color_argb")
    }

    val preferences: Flow<UserPreferences> = dataStore.data.map { prefs ->
        val resolvedOneFinger = prefs[Keys.ONE_FINGER_MODE]
            ?.let { runCatching { OneFingerMode.valueOf(it) }.getOrNull() }
            ?: OneFingerMode.SCROLL


        UserPreferences(
            themeMode = prefs[Keys.THEME_MODE]?.let { runCatching { ThemeMode.valueOf(it) }.getOrNull() } ?: ThemeMode.SYSTEM,
            dynamicColor = prefs[Keys.DYNAMIC_COLOR] ?: false,
            toolboxDockPosition = prefs[Keys.TOOLBOX_DOCK]?.let { runCatching { ToolboxDockPosition.valueOf(it) }.getOrNull() }
                ?: ToolboxDockPosition.TOP,
            oneFingerMode = resolvedOneFinger,
            autoDetectStylus = prefs[Keys.AUTO_DETECT_STYLUS] ?: true,
            palmRejectionEnabled = prefs[Keys.PALM_REJECTION] ?: true,
            stylusHoverCursorEnabled = prefs[Keys.STYLUS_HOVER_CURSOR] ?: true,
            fastLatencyMode = prefs[Keys.FAST_LATENCY] ?: true,
            stylusPrimaryAction = prefs[Keys.STYLUS_PRIMARY_ACTION]
                ?.let { runCatching { StylusButtonAction.valueOf(it) }.getOrNull() }
                ?: StylusButtonAction.SWITCH_ERASER,
            stylusSecondaryAction = prefs[Keys.STYLUS_SECONDARY_ACTION]
                ?.let { runCatching { StylusButtonAction.valueOf(it) }.getOrNull() }
                ?: StylusButtonAction.LAST_TOOL,
            stylusHoldAction = prefs[Keys.STYLUS_HOLD_ACTION]
                ?.let { runCatching { StylusHoldAction.valueOf(it) }.getOrNull() }
                ?: StylusHoldAction.TEMP_ERASER,
            stylusTailAction = prefs[Keys.STYLUS_TAIL_ACTION]
                ?.let { runCatching { StylusTailAction.valueOf(it) }.getOrNull() }
                ?: StylusTailAction.ERASER,
            darkModeAutoInvert = prefs[Keys.DARK_AUTO_INVERT] ?: true,
            holdToDrawEnabled = prefs[Keys.HOLD_TO_DRAW] ?: true,
            scribbleToEraseEnabled = prefs[Keys.SCRIBBLE_TO_ERASE] ?: true,
            circleToLassoEnabled = prefs[Keys.CIRCLE_TO_LASSO] ?: true,
            twoFingerUndoEnabled = prefs[Keys.TWO_FINGER_UNDO] ?: true,
            autoDeselectEraser = prefs[Keys.AUTO_DESELECT_ERASER] ?: false,
            stabilization = prefs[Keys.STABILIZATION] ?: 0.35f,
            hiddenTools = prefs[Keys.HIDDEN_TOOLS]
                ?.split(",")
                ?.mapNotNull { token -> runCatching { ToolType.valueOf(token) }.getOrNull() }
                ?.toSet()
                ?: emptySet(),
            openTabIds = prefs[Keys.OPEN_TAB_IDS]
                ?.split(",")
                ?.filter { it.isNotBlank() }
                ?: emptyList(),
            colorArgb = prefs[Keys.COLOR_ARGB]?.toLongOrNull() ?: 0xFF1B1B1F.toLong(),
            highlighterColorArgb = prefs[Keys.HIGHLIGHTER_COLOR_ARGB]?.toLongOrNull() ?: 0xFFFFE047.toLong(),
        )
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        dataStore.edit { it[Keys.THEME_MODE] = mode.name }
    }

    suspend fun setDynamicColor(enabled: Boolean) {
        dataStore.edit { it[Keys.DYNAMIC_COLOR] = enabled }
    }

    suspend fun setToolboxDock(position: ToolboxDockPosition) {
        dataStore.edit { it[Keys.TOOLBOX_DOCK] = position.name }
    }

    suspend fun setOneFingerMode(mode: OneFingerMode) {
        dataStore.edit {
            it[Keys.ONE_FINGER_MODE] = mode.name
            it[Keys.FINGER_DRAWING] = mode == OneFingerMode.DRAW
        }
    }

    suspend fun setFingerDrawing(enabled: Boolean) {
        setOneFingerMode(if (enabled) OneFingerMode.DRAW else OneFingerMode.SCROLL)
    }

    suspend fun setAutoDetectStylus(enabled: Boolean) {
        dataStore.edit { it[Keys.AUTO_DETECT_STYLUS] = enabled }
    }

    suspend fun setPalmRejection(enabled: Boolean) {
        dataStore.edit { it[Keys.PALM_REJECTION] = enabled }
    }

    suspend fun setStylusHoverCursor(enabled: Boolean) {
        dataStore.edit { it[Keys.STYLUS_HOVER_CURSOR] = enabled }
    }

    suspend fun setFastLatencyMode(enabled: Boolean) {
        dataStore.edit { it[Keys.FAST_LATENCY] = enabled }
    }

    suspend fun setStylusPrimaryAction(action: StylusButtonAction) {
        dataStore.edit { it[Keys.STYLUS_PRIMARY_ACTION] = action.name }
    }

    suspend fun setStylusSecondaryAction(action: StylusButtonAction) {
        dataStore.edit { it[Keys.STYLUS_SECONDARY_ACTION] = action.name }
    }

    suspend fun setStylusHoldAction(action: StylusHoldAction) {
        dataStore.edit { it[Keys.STYLUS_HOLD_ACTION] = action.name }
    }

    suspend fun setStylusTailAction(action: StylusTailAction) {
        dataStore.edit { it[Keys.STYLUS_TAIL_ACTION] = action.name }
    }

    suspend fun setDarkModeAutoInvert(enabled: Boolean) {
        dataStore.edit { it[Keys.DARK_AUTO_INVERT] = enabled }
    }

    suspend fun setHoldToDraw(enabled: Boolean) {
        dataStore.edit { it[Keys.HOLD_TO_DRAW] = enabled }
    }

    suspend fun setScribbleToErase(enabled: Boolean) {
        dataStore.edit { it[Keys.SCRIBBLE_TO_ERASE] = enabled }
    }

    suspend fun setCircleToLasso(enabled: Boolean) {
        dataStore.edit { it[Keys.CIRCLE_TO_LASSO] = enabled }
    }

    suspend fun setTwoFingerUndo(enabled: Boolean) {
        dataStore.edit { it[Keys.TWO_FINGER_UNDO] = enabled }
    }

    suspend fun setAutoDeselectEraser(enabled: Boolean) {
        dataStore.edit { it[Keys.AUTO_DESELECT_ERASER] = enabled }
    }

    suspend fun setStabilization(value: Float) {
        dataStore.edit { it[Keys.STABILIZATION] = value.coerceIn(0f, 1f) }
    }

    suspend fun setHiddenTools(tools: Set<ToolType>) {
        dataStore.edit { it[Keys.HIDDEN_TOOLS] = tools.joinToString(",") { t -> t.name } }
    }

    suspend fun setOpenTabIds(tabIds: List<String>) {
        dataStore.edit { it[Keys.OPEN_TAB_IDS] = tabIds.distinct().take(12).joinToString(",") }
    }
    suspend fun setColorArgb(argb: Long) {
        dataStore.edit { it[Keys.COLOR_ARGB] = argb.toString() }
    }

    suspend fun setHighlighterColorArgb(argb: Long) {
        dataStore.edit { it[Keys.HIGHLIGHTER_COLOR_ARGB] = argb.toString() }
    }

    companion object {
        fun createIsolatedForTest(cacheDir: java.io.File): PreferencesRepository {
            val file = java.io.File(cacheDir, "saber_test_prefs_${java.util.UUID.randomUUID()}.preferences_pb")
            val ds = androidx.datastore.preferences.core.PreferenceDataStoreFactory.create(
                scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO + kotlinx.coroutines.SupervisorJob()),
                produceFile = { file },
            )
            return PreferencesRepository(ds)
        }
    }
}
