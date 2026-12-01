package com.fourthbetter.source

import com.fourthbetter.alarm.WorkAlarmRule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The work-app choice behind Settings → Work schedule and the first-start page: what can be chosen, who starts on what, how far the connection has got. */
class WorkAppTest {
    // JUnit 4 wants the failure message FIRST; these take it last, like the rest of the checks read.
    private fun <T> eq(expected: T, actual: T, message: String? = null) = if (message == null) assertEquals(expected, actual) else assertEquals(message, expected, actual)
    private fun isTrue(condition: Boolean, message: String? = null) = if (message == null) assertTrue(condition) else assertTrue(message, condition)
    private fun isFalse(condition: Boolean, message: String? = null) = if (message == null) assertFalse(condition) else assertFalse(message, condition)
    private fun isNull(value: Any?, message: String? = null) = if (message == null) assertNull(value) else assertNull(message, value)

    // ---- what can be chosen ----

    @Test fun fourthIsTheOnlyAppThatWorksSoFar() {
        eq(listOf(WorkApp.FOURTH), WorkApp.entries.filter { it.supported })
        isTrue(WorkApp.entries.size > 1, "the others are listed so a new user can see what is planned")
        eq("com.fourth.marketplace", WorkApp.FOURTH.packageName)
        isTrue(WorkApp.entries.filter { !it.supported }.all { it.packageName == null && it.about.contains("Coming later") })
    }

    @Test fun everyAppHasItsOwnNameOnTheList() {
        eq(WorkApp.entries.size, WorkApp.entries.map { it.label }.toSet().size)
    }

    @Test fun anAppIsReadBackFromItsSavedNameOnlyIfItCanBeRead() {
        eq(WorkApp.FOURTH, WorkApp.fromName("FOURTH"))
        isNull(WorkApp.fromName(null))
        isNull(WorkApp.fromName(""))
        isNull(WorkApp.fromName("fourth"), "the saved name is the exact one")
        isNull(WorkApp.fromName("NOT_AN_APP"))
        isNull(WorkApp.fromName("DEPUTY"), "a listed app that cannot be read is never what the alarm trusts, even if it somehow got saved")
    }

    // ---- who starts on what ----

    @Test fun aNewUserStartsWithNothingChosenAndIsAsked() {
        isNull(initialWorkApp(null, existingUser = false))
        isNull(initialWorkApp("garbage", existingUser = false))
        isNull(initialWorkApp("DEPUTY", existingUser = false))
    }

    @Test fun someoneWhoAlreadyUsedFourthBetterIsMovedToFourthSoNothingChangesForThem() {
        eq(WorkApp.FOURTH, initialWorkApp(null, existingUser = true))
        eq(WorkApp.FOURTH, initialWorkApp("garbage", existingUser = true))
        eq(WorkApp.FOURTH, initialWorkApp("DEPUTY", existingUser = true), "an app that cannot be read falls back to the one that can")
    }

    @Test fun aSavedChoiceIsKeptWhoeverYouAre() {
        eq(WorkApp.FOURTH, initialWorkApp("FOURTH", existingUser = false))
        eq(WorkApp.FOURTH, initialWorkApp("FOURTH", existingUser = true))
    }

    // ---- how far the connection has got ----

    private fun link(app: WorkApp? = WorkApp.FOURTH, installed: Boolean = true, access: Boolean = true, days: Int = 0) = workConnection(app, installed, access, days)

    @Test fun withNoAppChosenItSaysSo() {
        val c = link(app = null, installed = true, access = true, days = 30)
        eq(WorkLink.NO_APP, c.link)
        eq("No work app chosen", c.headline)
    }

    @Test fun theStepsComeInOrderAppThenScreenReadingThenTheFirstRead() {
        eq(WorkLink.APP_MISSING, link(installed = false, access = false, days = 0).link, "the app comes first, whatever else is off")
        eq(WorkLink.NEEDS_ACCESS, link(access = false, days = 0).link)
        eq(WorkLink.NEEDS_ACCESS, link(access = false, days = 20).link, "access switched off later is noticed even when a schedule was read before")
        eq(WorkLink.NOT_READ_YET, link(days = 0).link)
        eq(WorkLink.CONNECTED, link(days = 1).link)
        eq(WorkLink.CONNECTED, link(days = 40).link)
    }

    @Test fun theWordsNameTheAppAndSayWhatToDoNext() {
        isTrue(link(installed = false).headline.startsWith("Fourth"), link(installed = false).headline)
        isTrue(link(installed = false).detail.contains("Install Fourth"))
        isTrue(link(access = false).detail.contains("Accessibility") && link(access = false).detail.contains("only ever looks at the Fourth app"))
        isTrue(link(days = 0).detail.contains("Read my schedule now"))
        eq("1 day of your Fourth schedule is read. The work alarm follows it.", link(days = 1).detail)
        isTrue(link(days = 23).detail.startsWith("23 days of your Fourth schedule"))
    }

    // ---- the work alarm follows the choice ----

    @Test fun theAlarmRingsOnlyWhenItsSwitchIsOnAndAWorkAppIsChosen() {
        isTrue(WorkAlarmRule.isActive(true, WorkApp.FOURTH))
        isFalse(WorkAlarmRule.isActive(true, null), "a new user who has not connected anything is not woken by a leftover")
        isFalse(WorkAlarmRule.isActive(false, WorkApp.FOURTH), "the switch still turns it off")
        isFalse(WorkAlarmRule.isActive(false, null))
        assertNotNull(WorkApp.fromName(WorkApp.FOURTH.name))
    }
}
