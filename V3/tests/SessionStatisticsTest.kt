package com.kamandar.app.analytics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SessionStatisticsTest {
    @Test
    fun medianHandlesOddAndEvenLists() {
        assertEquals(20.0, SessionStatistics.median(listOf(10, 20, 30))!!, 0.0001)
        assertEquals(25.0, SessionStatistics.median(listOf(10, 40))!!, 0.0001)
    }

    @Test
    fun p95UsesNearestRankAndSortsInput() {
        assertEquals(50L, SessionStatistics.percentile(listOf(50, 10, 40, 20, 30), 0.95)!!)
    }

    @Test
    fun jitterIsMeanAbsoluteDifferenceBetweenSequentialSamples() {
        assertEquals(10.0, SessionStatistics.meanAbsoluteJitter(listOf(20, 30, 20))!!, 0.0001)
    }

    @Test
    fun emptyAndSingleValueListsDoNotInventStatistics() {
        assertNull(SessionStatistics.median(emptyList()))
        assertNull(SessionStatistics.percentile(emptyList(), 0.95))
        assertNull(SessionStatistics.meanAbsoluteJitter(listOf(42)))
    }
}
