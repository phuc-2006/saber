package com.saber.android.harness

import android.app.Application
import android.content.Context
import androidx.test.runner.AndroidJUnitRunner
import dagger.hilt.android.testing.HiltTestApplication

/**
 * Runner used only by `:app:connectedDebugAndroidTest`.
 *
 * Swaps the production [com.saber.android.SaberApplication] for
 * [HiltTestApplication] so [TestDatabaseModule] (in-memory Room +
 * isolated DataStore) replaces the on-disk production bindings.
 *
 * Wired via `testInstrumentationRunnerArguments` in app/build.gradle.kts.
 */
class HiltTestRunner : AndroidJUnitRunner() {
    override fun newApplication(
        cl: ClassLoader,
        className: String,
        context: Context,
    ): Application = super.newApplication(cl, HiltTestApplication::class.java.name, context)
}
