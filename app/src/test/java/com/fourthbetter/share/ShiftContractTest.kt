package com.fourthbetter.share

import com.fourthbetter.data.ShiftEntity
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/** What Fourth Better hands to the a2 calendar: when the user works, and nothing else. */
class ShiftContractTest {
    private val entity = ShiftEntity(
        id = 12,
        startUtc = 1_792_000_000_000,
        endUtc = 1_792_043_200_000,
        zone = "Europe/London",
        label = "Receptionist",
        location = "Riverside Hotel London",
        source = "fourth-screen",
        capturedAt = 1_791_000_000_000,
    )

    @Test fun aSharedShiftIsExactlyItsStartItsEndAndItsZone() {
        assertArrayEquals(arrayOf<Any>(1_792_000_000_000, 1_792_043_200_000, "Europe/London"), ShiftContract.shiftRow(entity))
        assertEquals(listOf("startUtc", "endUtc", "zone"), ShiftContract.SHIFT_COLUMNS.toList())
    }

    @Test fun theRoleTheWorkplaceAndTheBookkeepingAreNeverShared() {
        val shared = ShiftContract.shiftRow(entity).joinToString("|")
        assertFalse(shared, "Receptionist" in shared)
        assertFalse(shared, "Riverside" in shared)
        assertFalse(shared, "fourth-screen" in shared)
        assertEquals("one value per shared column", ShiftContract.SHIFT_COLUMNS.size, ShiftContract.shiftRow(entity).size)
    }

    @Test fun coveredDaysAreJustTheDayNumber() {
        assertEquals(listOf("day"), ShiftContract.COVERED_COLUMNS.toList())
    }

    @Test fun theAuthorityAndPermissionAreTheOnesTheManifestDeclares() {
        assertEquals("com.fourthbetter.shifts", ShiftContract.AUTHORITY)
        assertEquals("com.fourthbetter.permission.READ_SHIFTS", ShiftContract.PERMISSION)
    }
}
