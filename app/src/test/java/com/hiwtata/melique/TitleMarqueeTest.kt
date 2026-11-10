package com.hiwtata.melique

import com.hiwtata.melique.ui.TitleMarquee
import org.junit.Assert.assertEquals
import org.junit.Test

class TitleMarqueeTest {
    @Test
    fun shortTitleStaysCentered() {
        val layout = TitleMarquee(viewportPx = 200f, textPx = 80f)
        assertEquals(0f, layout.overflowPx, 0.001f)
        assertEquals(60f, layout.startOffset, 0.001f)
        assertEquals(60f, layout.endOffset, 0.001f)
        assertEquals(0, layout.durationMs(50f))
    }

    @Test
    fun longTitleScrollsFromStartToEnd() {
        val layout = TitleMarquee(viewportPx = 200f, textPx = 500f)
        assertEquals(300f, layout.overflowPx, 0.001f)
        assertEquals(0f, layout.startOffset, 0.001f)
        assertEquals(-300f, layout.endOffset, 0.001f)
        assertEquals(6_000, layout.durationMs(50f))
    }

    @Test
    fun tinyOverflowDoesNotScroll() {
        val layout = TitleMarquee(viewportPx = 200f, textPx = 204f, thresholdPx = 8f)
        assertEquals(0f, layout.overflowPx, 0.001f)
        assertEquals(-2f, layout.startOffset, 0.001f)
        assertEquals(-2f, layout.endOffset, 0.001f)
        assertEquals(0, layout.durationMs(50f))
    }

    @Test
    fun unmeasuredLayoutDoesNotScroll() {
        val emptyViewport = TitleMarquee(viewportPx = 0f, textPx = 400f)
        assertEquals(0f, emptyViewport.overflowPx, 0.001f)
        assertEquals(0f, emptyViewport.startOffset, 0.001f)
        assertEquals(0f, emptyViewport.endOffset, 0.001f)

        val emptyText = TitleMarquee(viewportPx = 200f, textPx = 0f)
        assertEquals(0f, emptyText.overflowPx, 0.001f)
        assertEquals(0f, emptyText.startOffset, 0.001f)
        assertEquals(0f, emptyText.endOffset, 0.001f)
    }
}
