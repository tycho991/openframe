package io.github.tycho991.openframe.core.slideshow

import io.github.tycho991.openframe.core.log.AppLog
import io.github.tycho991.openframe.core.settings.Orientation
import io.github.tycho991.openframe.core.settings.Settings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * The format the frame shows in (spec `slideshow-display`, "Format the system keeps"; design decision 1 of
 * `render-for-window-size`): the configured orientation, unless the display reported that the system keeps its window
 * in the other format. A change of the configured orientation drops the report, and a report made for another
 * orientation than the configured one counts for nothing, so a display that has not seen a change yet cannot undo it.
 */
class WindowFormat(
    private val settings: StateFlow<Settings>,
    scope: CoroutineScope,
    private val log: AppLog,
) {
    private data class Report(
        val requested: Orientation,
        val window: Orientation,
    )

    private val report = MutableStateFlow<Report?>(null)

    /** The orientation the frame shows in now, read at once (the render cache asks for it on every rendering). */
    fun current(): Orientation = shown(settings.value.orientation, report.value)

    /** [current] as a flow, for what has to follow a change: the photo on screen and the layout of a video. */
    val shown: StateFlow<Orientation> =
        combine(settings.map { it.orientation }, report, ::shown)
            .distinctUntilChanged()
            .stateIn(scope, SharingStarted.Eagerly, current())

    init {
        // Unconfined: the report is dropped within the change of the setting, before anyone reads the new value.
        scope.launch(Dispatchers.Unconfined) {
            settings
                .map { it.orientation }
                .distinctUntilChanged()
                .drop(1)
                .collect { report.value = null }
        }
    }

    /** The display asked for [requested] and its window has the format [window]. */
    fun report(
        requested: Orientation,
        window: Orientation,
    ) {
        val new = Report(requested, window)
        if (report.value == new) return
        report.value = new
        if (requested != window && requested == settings.value.orientation) {
            log.i(TAG, "The window stays in ${window.api} while ${requested.api} is configured: rendering for ${window.api}")
        }
    }

    private fun shown(
        configured: Orientation,
        report: Report?,
    ): Orientation = report?.takeIf { it.requested == configured }?.window ?: configured

    private val Orientation.api get() = name.lowercase()

    private companion object {
        const val TAG = "WindowFormat"
    }
}
