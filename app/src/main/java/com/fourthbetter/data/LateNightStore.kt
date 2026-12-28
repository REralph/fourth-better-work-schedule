package com.fourthbetter.data

import android.content.Context
import com.fourthbetter.engine.LateNight
import com.fourthbetter.model.RoutineSettings
import com.fourthbetter.model.Shift
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.time.LocalDate
import java.time.ZonedDateTime

/** The bedtimes that turned out later than planned: start of the next shift → when the app was last opened that night (epoch ms). */
class LateNightStore(context: Context) {
    private val prefs = context.getSharedPreferences("latenights", Context.MODE_PRIVATE)
    private val _beds = MutableStateFlow(decode(prefs.getString("beds", null)))
    val beds: StateFlow<Map<Long, Long>> = _beds

    /** The app has been opened: if that's past the planned bedtime, the night is worked out again from now. */
    @Synchronized
    fun appOpened(now: ZonedDateTime, shifts: List<Shift>, covered: Set<LocalDate>, s: RoutineSettings) {
        val shift = LateNight.shiftStayedUpFor(now, shifts, covered, s, _beds.value) ?: return
        val next = (_beds.value + (LateNight.key(shift) to now.toInstant().toEpochMilli())).toSortedMap().entries.toList().takeLast(KEEP).associate { it.key to it.value }
        prefs.edit().putString("beds", encode(next)).apply()
        _beds.value = next
    }

    companion object {
        private const val KEEP = 60

        fun encode(beds: Map<Long, Long>) = beds.entries.joinToString(",") { "${it.key}=${it.value}" }

        fun decode(text: String?): Map<Long, Long> = text.orEmpty().split(',').mapNotNull { pair ->
            val (start, bed) = pair.split('=').map { it.toLongOrNull() }.takeIf { it.size == 2 } ?: return@mapNotNull null
            if (start != null && bed != null) start to bed else null
        }.toMap()
    }
}
