package com.saber.android

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.windowsizeclass.ExperimentalMaterial3WindowSizeClassApi
import androidx.compose.material3.windowsizeclass.calculateWindowSizeClass
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.collectAsState
import kotlinx.coroutines.flow.MutableStateFlow
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.saber.android.core.database.PreferencesRepository
import com.saber.android.core.database.UserPreferences
import com.saber.android.core.designsystem.SaberMotion
import com.saber.android.core.designsystem.SaberTheme
import com.saber.android.core.model.ThemeMode
import com.saber.android.feature.editor.EditorScreen
import com.saber.android.feature.home.HomeScreen
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject
    lateinit var preferencesRepository: PreferencesRepository
    // Upstream #1176/#1460: file opened via VIEW (Files app, DingTalk,
    // share targets). Manifest already filters pdf/sbn2/sba/sda; the
    // Uri must actually reach HomeScreen's import paths.
    private val externalUri = MutableStateFlow<Uri?>(null)

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.action == Intent.ACTION_VIEW) {
            externalUri.value = intent.data
        }
    }

    @OptIn(ExperimentalMaterial3WindowSizeClassApi::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (intent.action == Intent.ACTION_VIEW) {
            externalUri.value = intent.data
        }
        setContent {
            val prefs by preferencesRepository.preferences.collectAsStateWithLifecycle(
                initialValue = UserPreferences(),
            )
            val windowSizeClass = calculateWindowSizeClass(this)
            val systemDark = isSystemInDarkTheme()
            val darkTheme = when (prefs.themeMode) {
                ThemeMode.SYSTEM -> systemDark
                ThemeMode.LIGHT -> false
                ThemeMode.DARK, ThemeMode.TRUE_OLED -> true
            }
            val oledDark = prefs.themeMode == ThemeMode.TRUE_OLED

            SaberTheme(
                darkTheme = darkTheme,
                oledDark = oledDark,
                dynamicColor = prefs.dynamicColor,
            ) {
                val navController = rememberNavController()
                NavHost(
                    navController = navController,
                    startDestination = "home",
                    enterTransition = {
                        fadeIn(SaberMotion.quickSnapSpring()) + slideIntoContainer(
                            AnimatedContentTransitionScope.SlideDirection.Start,
                            animationSpec = SaberMotion.standardSpring(),
                        )
                    },
                    exitTransition = { fadeOut(SaberMotion.quickSnapSpring()) },
                    popEnterTransition = { fadeIn(SaberMotion.quickSnapSpring()) },
                    popExitTransition = {
                        fadeOut(SaberMotion.quickSnapSpring()) + slideOutOfContainer(
                            AnimatedContentTransitionScope.SlideDirection.End,
                            animationSpec = SaberMotion.standardSpring(),
                        )
                    },
                ) {
                    composable("home") {
                        HomeScreen(
                            windowWidthSizeClass = windowSizeClass.widthSizeClass,
                            onOpenNote = { noteId ->
                                navController.navigate("editor/$noteId")
                            },
                            externalUri = externalUri.collectAsState().value,
                        )
                    }
                    composable(
                        route = "editor/{noteId}",
                        arguments = listOf(navArgument("noteId") { type = NavType.StringType }),
                    ) { backStackEntry ->
                        val noteId = backStackEntry.arguments?.getString("noteId") ?: return@composable
                        EditorScreen(
                            noteId = noteId,
                            isDarkTheme = darkTheme,
                            onNavigateBack = { navController.popBackStack() },
                        )
                    }
                }
            }
        }
    }
}
