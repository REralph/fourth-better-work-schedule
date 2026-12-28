package com.fourthbetter.source

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ScanEstimateTest {

    @Test
    fun `no timed checks yet uses the default guess`() {
        assertEquals(ScanEstimate.DEFAULT_MS, ScanEstimate.estimateMs(emptyList()))
        assertTrue(ScanEstimate.basisText(emptyList()).startsWith("First timed check"))
    }

    @Test
    fun `estimate is the middle of the timed checks so one slow night doesn't skew it`() {
        assertEquals(12_000L, ScanEstimate.estimateMs(listOf(11_000, 12_000, 40_000)))
        assertEquals(11_500L, ScanEstimate.estimateMs(listOf(10_000, 11_000, 12_000, 44_000)))
        assertEquals("Usually about 12 s, timed from your last 3 checks", ScanEstimate.basisText(listOf(11_000, 12_000, 40_000)))
        assertEquals("Usually about 9 s, timed from your last check", ScanEstimate.basisText(listOf(9_000)))
    }

    @Test
    fun `keeps only the latest ten and leaves out impossible times`() {
        var h = emptyList<Long>()
        for (i in 1..13) h = ScanEstimate.add(h, i * 1_000L + 500)
        assertEquals(ScanEstimate.KEEP, h.size)
        assertEquals(4_500L, h.first())
        assertEquals(h, ScanEstimate.add(h, 200))
        assertEquals(h, ScanEstimate.add(h, SyncCoordinator.TIMEOUT_MS + 1))
        assertEquals(h, ScanEstimate.decode(ScanEstimate.encode(h)))
        assertEquals(listOf(5L, 7L), ScanEstimate.decode("5, x,7,,-3"))
        assertEquals(emptyList<Long>(), ScanEstimate.decode(null))
    }

    @Test
    fun `bar fills evenly to 90 percent at the usual time then creeps but never fills before done`() {
        assertEquals(0f, ScanEstimate.progress(0, 10_000), 0.0001f)
        assertEquals(0.45f, ScanEstimate.progress(5_000, 10_000), 0.0001f)
        assertEquals(0.9f, ScanEstimate.progress(10_000, 10_000), 0.0001f)
        var last = 0f
        for (t in 0..120_000L step 500) {
            val p = ScanEstimate.progress(t, 10_000)
            assertTrue("never goes back", p >= last)
            assertTrue("never full before done", p <= ScanEstimate.BAR_CEILING)
            last = p
        }
        assertTrue(ScanEstimate.progress(20_000, 10_000) > 0.93f)
    }

    @Test
    fun `time left words`() {
        assertEquals("About 10 s left", ScanEstimate.timeLeftText(0, 10_000))
        assertEquals("About 4 s left", ScanEstimate.timeLeftText(6_200, 10_000))
        assertEquals("Almost done…", ScanEstimate.timeLeftText(9_000, 10_000))
        assertEquals("Almost done…", ScanEstimate.timeLeftText(14_000, 10_000))
        assertEquals("Taking a little longer than usual…", ScanEstimate.timeLeftText(16_000, 10_000))
        assertEquals("Done: no changes", ScanEstimate.doneHeadline(0))
        assertEquals("Done: 1 change found", ScanEstimate.doneHeadline(1))
        assertEquals("Done: 3 changes found", ScanEstimate.doneHeadline(3))
        assertEquals("Took 13 s", ScanEstimate.tookText(12_100))
    }
}
