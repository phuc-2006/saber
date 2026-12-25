package com.saber.android.core.database

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.saber.android.core.model.ThemeMode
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
    val fingerDrawingEnabled: Boolean = true,
    val darkModeAutoInvert: Boolean = true,
    val holdToDrawEnabled: Boolean = true,
    val scribbleToEraseEnabled: Boolean = true,
    val twoFingerUndoEnabled: Boolean = true,
    val autoDeselectEraser: Boolean = false,
    val stabilization: Float = 0.35f,
    val openTabIds: List<String> = emptyList(),
)

@Singleton
class PreferencesRepository @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private object Keys {
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val DYNAMIC_COLOR = booleanPreferencesKey("dynamic_color")
        val TOOLBOX_DOCK = stringPreferencesKey("toolbox_dock")
        val FINGER_DRAWING = booleanPreferencesKey("finger_drawing")
        val DARK_AUTO_INVERT = booleanPreferencesKey("dark_auto_invert")
        val HOLD_TO_DRAW = booleanPreferencesKey("hold_to_draw")
        val SCRIBBLE_TO_ERASE = booleanPreferencesKey("scribble_to_erase")
        val TWO_FINGER_UNDO = booleanPreferencesKey("two_finger_undo")
        val AUTO_DESELECT_ERASER = booleanPreferencesKey("auto_deselect_eraser")
        val STABILIZATION = floatPreferencesKey("stabilization")
        val OPEN_TAB_IDS = stringPreferencesKey("open_tab_ids")
    }

    val preferences: Flow<UserPreferences> = context.saberDataStore.data.map { prefs ->
        UserPreferences(
            themeMode = prefs[Keys.THEME_MODE]?.let { runCatching { ThemeMode.valueOf(it) }.getOrNull() } ?: ThemeMode.SYSTEM,
            dynamicColor = prefs[Keys.DYNAMIC_COLOR] ?: false,
            toolboxDockPosition = prefs[Keys.TOOLBOX_DOCK]?.let { runCatching { ToolboxDockPosition.valueOf(it) }.getOrNull() }
                ?: ToolboxDockPosition.TOP,
            fingerDrawingEnabled = prefs[Keys.FINGER_DRAWING] ?: true,
            darkModeAutoInvert = prefs[Keys.DARK_AUTO_INVERT] ?: true,
            holdToDrawEnabled = prefs[Keys.HOLD_TO_DRAW] ?: true,
            scribbleToEraseEnabled = prefs[Keys.SCRIBBLE_TO_ERASE] ?: true,
            twoFingerUndoEnabled = prefs[Keys.TWO_FINGER_UNDO] ?: true,
            autoDeselectEraser = prefs[Keys.AUTO_DESELECT_ERASER] ?: false,
            stabilization = prefs[Keys.STABILIZATION] ?: 0.35f,
            openTabIds = prefs[Keys.OPEN_TAB_IDS]
                ?.split(",")
                ?.filter { it.isNotBlank() }
                ?: emptyList(),
        )
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        context.saberDataStore.edit { it[Keys.THEME_MODE] = mode.name }
    }

    suspend fun setDynamicColor(enabled: Boolean) {
        context.saberDataStore.edit { it[Keys.DYNAMIC_COLOR] = enabled }
    }

    suspend fun setToolboxDock(position: ToolboxDockPosition) {
        context.saberDataStore.edit { it[Keys.TOOLBOX_DOCK] = position.name }
    }

    suspend fun setFingerDrawing(enabled: Boolean) {
        context.saberDataStore.edit { it[Keys.FINGER_DRAWING] = enabled }
    }

    suspend fun setDarkModeAutoInvert(enabled: Boolean) {
        context.saberDataStore.edit { it[Keys.DARK_AUTO_INVERT] = enabled }
    }

    suspend fun setHoldToDraw(enabled: Boolean) {
        context.saberDataStore.edit { it[Keys.HOLD_TO_DRAW] = enabled }
    }

    suspend fun setScribbleToErase(enabled: Boolean) {
        context.saberDataStore.edit { it[Keys.SCRIBBLE_TO_ERASE] = enabled }
    }

    suspend fun setTwoFingerUndo(enabled: Boolean) {
        context.saberDataStore.edit { it[Keys.TWO_FINGER_UNDO] = enabled }
    }

    suspend fun setAutoDeselectEraser(enabled: Boolean) {
        context.saberDataStore.edit { it[Keys.AUTO_DESELECT_ERASER] = enabled }
    }

    suspend fun setStabilization(value: Float) {
        context.saberDataStore.edit { it[Keys.STABILIZATION] = value.coerceIn(0f, 1f) }
    }

    suspend fun setOpenTabIds(tabIds: List<String>) {
        context.saberDataStore.edit { it[Keys.OPEN_TAB_IDS] = tabIds.distinct().take(12).joinToString(",") }
    }
}
