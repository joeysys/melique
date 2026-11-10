package com.hiwtata.melique

import com.hiwtata.melique.ui.isPlayerLandscape
import com.hiwtata.melique.ui.landscapeCoverSide
import com.hiwtata.melique.ui.portraitCoverSide
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerLayoutTest {
    @Test
    fun wideWindowUsesLandscape() {
        assertTrue(isPlayerLandscape(800f, 360f))
        assertFalse(isPlayerLandscape(360f, 800f))
        assertFalse(isPlayerLandscape(400f, 400f))
    }

    @Test
    fun portraitCoverFitsWidthAndHeightBudget() {
        assertEquals(268.8f, portraitCoverSide(360f, 640f), 0.01f)
        assertEquals(295.2f, portraitCoverSide(360f, 800f), 0.01f)
    }

    @Test
    fun landscapeCoverUsesLeftPaneSquare() {
        assertEquals(270f, landscapeCoverSide(380f, 300f), 0.01f)
        assertEquals(180f, landscapeCoverSide(200f, 200f), 0.01f)
    }

    @Test
    fun landscapeCoverCapsOnLargePanes() {
        assertEquals(480f, landscapeCoverSide(700f, 700f), 0.01f)
        assertEquals(400f, landscapeCoverSide(700f, 700f, cap = 400f), 0.01f)
    }
}
