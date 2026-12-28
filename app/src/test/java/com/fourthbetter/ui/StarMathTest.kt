package com.fourthbetter.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StarMathTest {

    @Test
    fun `no star inside the words box, fading back in outside it`() {
        // Box 100..300 across, 400..600 down, fade 40.
        assertEquals(0f, clearFade(200f, 500f, 100f, 400f, 300f, 600f, 40f), 0f)
        assertEquals(0f, clearFade(100f, 400f, 100f, 400f, 300f, 600f, 40f), 0f)
        assertEquals(0.5f, clearFade(200f, 380f, 100f, 400f, 300f, 600f, 40f), 0.0001f)
        assertEquals(0.5f, clearFade(320f, 500f, 100f, 400f, 300f, 600f, 40f), 0.0001f)
        assertEquals(1f, clearFade(200f, 100f, 100f, 400f, 300f, 600f, 40f), 0f)
        assertEquals(1f, clearFade(0f, 0f, 100f, 400f, 300f, 600f, 40f), 0f)
    }

    @Test
    fun `same sky as Mimi - fixed seed, slow, stays on screen`() {
        val stars = makeStars()
        assertEquals(STAR_MAX, stars.size)
        assertEquals(stars, makeStars())
        for (s in stars) {
            for (t in listOf(0f, 7.3f, 600f)) {
                assertTrue(starX(s, t) in 0f..1f)
                assertTrue(starY(s, t) in 0f..1f)
                assertTrue(starAlpha(s, t) in 0f..1f)
            }
            assertTrue("slow: under 1/30 of the screen a second", s.fall <= 0.03f)
        }
    }
}
