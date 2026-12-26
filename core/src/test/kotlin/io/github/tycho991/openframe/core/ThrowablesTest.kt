package io.github.tycho991.openframe.core

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.io.IOException

/** Spec `kiosk-host`: Errors with a cycle of causes. */
class ThrowablesTest {
    @Test
    fun `A chain of causes ends with the innermost`() {
        val inner = IllegalStateException("inner")
        val outer = IOException("outer", inner)
        assertEquals(listOf(outer, inner), outer.causes().toList())
    }

    @Test
    fun `A cycle of two causes ends`() {
        val first = IOException("first")
        val second = IOException("second", first)
        first.initCause(second)
        // At most 10, so that a sequence without end fails the test instead of the test process.
        assertEquals(listOf(first, second), first.causes().take(10).toList())
    }
}
