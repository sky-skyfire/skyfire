package com.skyfire.piano

import com.skyfire.piano.ui.previewGridTopFraction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PreviewLayoutTest {

    @Test
    fun portraitGridTopShrinksFromOldFixedFraction() {
        val fraction = previewGridTopFraction(width = 360f, height = 500f, rows = 3)
        assertTrue("expected compact lane, got $fraction", fraction < 0.58f)
        assertTrue(fraction >= 0.38f)
    }

    @Test
    fun tallCardGetsLessTopSpaceThanShortCard() {
        val tall = previewGridTopFraction(width = 360f, height = 800f, rows = 3)
        val short = previewGridTopFraction(width = 360f, height = 420f, rows = 3)
        assertTrue("tall=$tall short=$short", tall <= short)
    }

    @Test
    fun moreRowsNeedMoreGridSpace() {
        val twoRows = previewGridTopFraction(width = 360f, height = 500f, rows = 2)
        val threeRows = previewGridTopFraction(width = 360f, height = 500f, rows = 3)
        assertTrue("two=$twoRows three=$threeRows", threeRows <= twoRows)
    }

    @Test
    fun landscapeKeepsExistingFraction() {
        assertEquals(0.56f, previewGridTopFraction(width = 900f, height = 500f, rows = 3), 0.0001f)
    }
}
