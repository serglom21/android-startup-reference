package dev.sample.startupref

import android.content.Context
import java.io.File

/**
 * Mode is read in Application.onCreate. A launch extra arrives only with the
 * Activity, which is created after onCreate returns, so the source of truth is
 * files/mode written before the process starts. BuildConfig.STARTUP_MODE is the
 * fallback when that file is absent. That fallback is "before".
 */
object RunMode {
    /** No app.startup. ui.load keeps the open http.client spans until the deadline. */
    const val BEFORE = "before"

    /**
     * Bound app.startup. At the Path: reportFullyDisplayed, then
     * startupTx.finish(OK), then finishExtendedAppStart.
     */
    const val AFTER = "after"

    /** Same traffic as [BEFORE], with one SentryOkHttpEventListener on every call. */
    const val CONTROL_SINGLE_LISTENER = "control_single_listener"

    data class Selection(val name: String, val source: String)

    fun read(context: Context): Selection {
        val file = File(context.filesDir, "mode")
        val fromFile = if (file.exists()) file.readText().trim() else ""
        val selection =
            if (fromFile.isNotEmpty()) {
                Selection(fromFile, "file")
            } else {
                Selection(BuildConfig.STARTUP_MODE, "buildconfig")
            }
        require(selection.name in setOf(BEFORE, AFTER, CONTROL_SINGLE_LISTENER)) {
            "Unknown mode '${selection.name}'. Use before, after, or control_single_listener."
        }
        return selection
    }
}
