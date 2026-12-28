package com.fourthbetter.alarm

import com.fourthbetter.ui.toggleMessage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

class AlarmReadinessTest {
    @Test fun allSetUp_noProblems() {
        assertTrue(AlarmReadiness.problems(alarmVolume = 5, notificationsOn = true, fullScreenOn = true).isEmpty())
    }

    @Test fun eachProblemPointsToItsFix() {
        val all = AlarmReadiness.problems(alarmVolume = 0, notificationsOn = false, fullScreenOn = false)
        assertEquals(listOf(AlarmReadiness.Fix.VOLUME, AlarmReadiness.Fix.NOTIFICATIONS, AlarmReadiness.Fix.FULL_SCREEN), all.map { it.fix })
        assertEquals(listOf(AlarmReadiness.Fix.FULL_SCREEN), AlarmReadiness.problems(3, true, false).map { it.fix })
    }

    @Test fun toggleMessages() {
        val next = ZonedDateTime.of(LocalDate.of(2026, 12, 7), LocalTime.of(5, 0), ZoneId.of("Europe/London"))
        assertEquals("Alarm off — it won't ring until you turn it back on", toggleMessage(false, true, next))
        assertTrue(toggleMessage(true, true, next).startsWith("Alarm on — next "))
        assertTrue(toggleMessage(true, true, next).endsWith("05:00"))
        assertEquals("Alarm on — no work shift coming up yet", toggleMessage(true, true, null))
        assertTrue(toggleMessage(true, false, next).contains("choose your work app"))
    }
}
