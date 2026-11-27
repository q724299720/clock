package com.smartclock.ui.component

import org.junit.Assert.assertEquals
import org.junit.Test

class SwipeRevealMotionTest {
    @Test
    fun `visual offset is clamped to reveal bounds`() {
        val revealWidthPx = 88f

        assertEquals(0f, SwipeRevealMotion.visualOffset(24f, revealWidthPx), 0.001f)
        assertEquals(-44f, SwipeRevealMotion.visualOffset(-44f, revealWidthPx), 0.001f)
        assertEquals(-88f, SwipeRevealMotion.visualOffset(-240f, revealWidthPx), 0.001f)
    }

    @Test
    fun `reveal progress stays between zero and one`() {
        val revealWidthPx = 88f

        assertEquals(0f, SwipeRevealMotion.revealProgress(0f, revealWidthPx), 0.001f)
        assertEquals(0.5f, SwipeRevealMotion.revealProgress(-44f, revealWidthPx), 0.001f)
        assertEquals(1f, SwipeRevealMotion.revealProgress(-88f, revealWidthPx), 0.001f)
        assertEquals(0f, SwipeRevealMotion.revealProgress(-10f, 0f), 0.001f)
    }

    @Test
    fun `delete visuals interpolate from restrained preview to final state`() {
        assertVisuals(1f, 0.35f, 0.92f, SwipeRevealMotion.deleteActionVisuals(0f))
        assertVisuals(0.5f, 0.675f, 0.96f, SwipeRevealMotion.deleteActionVisuals(0.5f))
        assertVisuals(0f, 1f, 1f, SwipeRevealMotion.deleteActionVisuals(1f))
    }

    @Test
    fun `parent synchronization only requests close`() {
        assertEquals(
            false,
            SwipeRevealMotion.shouldForceClose(
                isRevealed = true,
                enabled = true,
                isDeleting = false,
                isClosed = true
            )
        )
        assertEquals(
            true,
            SwipeRevealMotion.shouldForceClose(
                isRevealed = false,
                enabled = true,
                isDeleting = false,
                isClosed = false
            )
        )
        assertEquals(
            true,
            SwipeRevealMotion.shouldForceClose(
                isRevealed = true,
                enabled = true,
                isDeleting = true,
                isClosed = false
            )
        )
    }

    private fun assertVisuals(
        translationFraction: Float,
        alpha: Float,
        scale: Float,
        actual: DeleteActionVisuals
    ) {
        assertEquals(translationFraction, actual.translationFraction, 0.001f)
        assertEquals(alpha, actual.alpha, 0.001f)
        assertEquals(scale, actual.scale, 0.001f)
    }
}
