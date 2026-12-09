package io.github.tycho991.openframe.core.platform

import kotlin.math.max
import kotlin.math.min

/** A rectangle of an image as fractions of its width and height, top left corner [x], [y]. */
data class Region(
    val x: Double,
    val y: Double,
    val width: Double,
    val height: Double,
) {
    val isFull: Boolean get() = this == FULL

    companion object {
        val FULL = Region(0.0, 0.0, 1.0, 1.0)
    }
}

/** EXIF orientations 1 to 8 as pure arithmetic, for engines that decode the stored, unrotated image. */
object ExifOrientation {
    /** Whether the orientation swaps width and height (5 to 8). */
    fun swapsAxes(orientation: Int) = orientation in 5..8

    /**
     * The orientation that shows the stored image as [orientation] does and then turned clockwise by [turn] degrees (0,
     * 90, 180, 270), so an engine can render an item's own rotation like an EXIF orientation (design decision 7 of
     * `rotate-photos`). The eight orientations are the symmetries of a rectangle: a clockwise quarter takes 1 → 6 → 3 →
     * 8 → 1 and the mirrored ones 2 → 7 → 4 → 5 → 2. An unknown orientation counts as 1.
     */
    fun turned(
        orientation: Int,
        turn: Int,
    ): Int {
        var result = if (orientation in 1..8) orientation else 1
        repeat(Math.floorMod(turn, 360) / 90) { result = QUARTER_CLOCKWISE.getValue(result) }
        return result
    }

    /** The orientation of a plain clockwise turn by [turn] degrees: 0, 90, 180, 270 → 1, 6, 3, 8. */
    fun ofTurn(turn: Int): Int = turned(1, turn)

    private val QUARTER_CLOCKWISE = mapOf(1 to 6, 6 to 3, 3 to 8, 8 to 1, 2 to 7, 7 to 4, 4 to 5, 5 to 2)

    /**
     * [region] of the EXIF-rotated image as the region of the stored image that shows the same pixels.
     * An unknown orientation counts as 1, as the engines treat it.
     */
    fun toStored(
        orientation: Int,
        region: Region,
    ): Region {
        val (x1, y1) = pointToStored(orientation, region.x, region.y)
        val (x2, y2) = pointToStored(orientation, region.x + region.width, region.y + region.height)
        return Region(min(x1, x2), min(y1, y2), max(x1, x2) - min(x1, x2), max(y1, y2) - min(y1, y2))
    }

    /** The point [u], [v] of the rotated image in the stored one, the inverse of the orientation's transform. */
    private fun pointToStored(
        orientation: Int,
        u: Double,
        v: Double,
    ): Pair<Double, Double> =
        when (orientation) {
            // Mirrored horizontally.
            2 -> 1 - u to v

            // Rotated by 180°.
            3 -> 1 - u to 1 - v

            // Mirrored vertically.
            4 -> u to 1 - v

            // Transposed: mirrored at the diagonal from top left to bottom right.
            5 -> v to u

            // Rotated by 90° clockwise for display.
            6 -> v to 1 - u

            // Transversed: mirrored at the other diagonal.
            7 -> 1 - v to 1 - u

            // Rotated by 90° counterclockwise for display.
            8 -> 1 - v to u

            else -> u to v
        }
}
