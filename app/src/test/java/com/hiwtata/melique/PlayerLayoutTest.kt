package com.hiwtata.melique

import com.hiwtata.melique.ui.coverLibraryWhileLeavingPlayer
import com.hiwtata.melique.ui.isPlayerLandscape
import com.hiwtata.melique.ui.landscapeCoverSide
import com.hiwtata.melique.ui.orientationLockReliable
import com.hiwtata.melique.ui.portraitCoverSide
import com.hiwtata.melique.ui.restoredQueueSheet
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

    @Test
    fun orientationLockIsUnreliableOnLargeScreensAndMultiWindow() {
        assertTrue(orientationLockReliable(smallestScreenWidthDp = 411, inMultiWindow = false))
        assertFalse(orientationLockReliable(smallestScreenWidthDp = 600, inMultiWindow = false))
        assertFalse(orientationLockReliable(smallestScreenWidthDp = 411, inMultiWindow = true))
    }

    @Test
    fun libraryCoverOnlyRunsWhenLandscapeLockWillActuallyRotate() {
        assertTrue(coverLibraryWhileLeavingPlayer(windowLandscape = true, lockReliable = true))
        assertFalse(coverLibraryWhileLeavingPlayer(windowLandscape = true, lockReliable = false))
        assertFalse(coverLibraryWhileLeavingPlayer(windowLandscape = false, lockReliable = true))
    }

    @Test
    fun queueSheetRestoreKeepsOnlyFullyOpenState() {
        assertEquals(false to false, restoredQueueSheet(shown = false, ready = false))
        assertEquals(false to false, restoredQueueSheet(shown = true, ready = false))
        assertEquals(false to false, restoredQueueSheet(shown = false, ready = true))
        assertEquals(true to true, restoredQueueSheet(shown = true, ready = true))
    }
}
