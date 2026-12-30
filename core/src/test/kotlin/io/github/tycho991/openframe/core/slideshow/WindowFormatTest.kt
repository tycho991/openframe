package io.github.tycho991.openframe.core.slideshow

import io.github.tycho991.openframe.core.library.PixelSize
import io.github.tycho991.openframe.core.settings.Orientation
import io.github.tycho991.openframe.core.testing.TestFrame
import io.github.tycho991.openframe.core.testing.waitFor
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

/**
 * Spec `slideshow-display`, "Format the system keeps" (design decision 1 of `render-for-window-size`): the core renders
 * for the format the display reports for its window, on a frame of 1024 × 600.
 */
class WindowFormatTest {
    @TempDir
    lateinit var dir: File

    private val landscape = PixelSize(1024, 600)
    private val portrait = PixelSize(600, 1024)

    private fun TestFrame.orientation(o: Orientation) {
        assertEquals(200, send("PATCH", "/api/v1/settings", """{"orientation":"${o.name.lowercase()}"}""").statusCode())
        waitFor { core.settings.settings.value.orientation == o }
    }

    @Test
    fun `A window kept in the other format renders for the window`() {
        TestFrame(dir).use { frame ->
            frame.orientation(Orientation.PORTRAIT)
            assertEquals(portrait, frame.core.shownScreen(), "the configured orientation without a report")
            frame.core.reportWindow(Orientation.PORTRAIT, Orientation.LANDSCAPE)
            assertEquals(landscape, frame.core.shownScreen())
            waitFor { frame.core.shownOrientation.value == Orientation.LANDSCAPE }
            assertEquals(
                1,
                frame.core.log
                    .recent(1000)
                    .count { it.message.contains("rendering for landscape") },
            )
        }
    }

    @Test
    fun `A change of the setting drops the report`() {
        TestFrame(dir).use { frame ->
            frame.orientation(Orientation.PORTRAIT)
            frame.core.reportWindow(Orientation.PORTRAIT, Orientation.LANDSCAPE)
            assertEquals(landscape, frame.core.shownScreen())
            frame.orientation(Orientation.LANDSCAPE)
            assertEquals(landscape, frame.core.shownScreen())
            frame.orientation(Orientation.PORTRAIT)
            waitFor { frame.core.shownOrientation.value == Orientation.PORTRAIT }
            assertEquals(portrait, frame.core.shownScreen(), "the old report does not come back with the old setting")
        }
    }

    @Test
    fun `A report for another orientation than the configured one counts for nothing`() {
        TestFrame(dir).use { frame ->
            frame.orientation(Orientation.PORTRAIT)
            // A display that has not seen the change yet: it still asks for landscape and has a landscape window.
            frame.core.reportWindow(Orientation.LANDSCAPE, Orientation.LANDSCAPE)
            assertEquals(portrait, frame.core.shownScreen())
            assertEquals(Orientation.PORTRAIT, frame.core.shownOrientation.value)
        }
    }
}
