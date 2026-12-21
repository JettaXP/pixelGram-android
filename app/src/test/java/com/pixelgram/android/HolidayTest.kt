package com.pixelgram.android

import com.pixelgram.android.settings.Holiday
import com.pixelgram.android.settings.DrawerEntry
import java.time.LocalDateTime
import org.junit.Assert.assertEquals
import org.junit.Test

class HolidayTest {
    @Test fun onlySeasonalDrawerEntriesChange() {
        val actions = listOf(DrawerEntry.NewGroup, DrawerEntry.Settings, DrawerEntry.Contacts, DrawerEntry.Saved)
        assertEquals(listOf(R.drawable.msg_groups_ny, R.drawable.msg_settings_ny, R.drawable.msg_contacts_ny, R.drawable.msg_saved_ny), actions.map { Holiday.NewYear.icon(it) })
        for (holiday in Holiday.entries) {
            val changed = DrawerEntry.entries.filter { holiday.icon(it) != null }.toSet()
            assertEquals(if (holiday == Holiday.Default || holiday == Holiday.Automatic) emptySet() else actions.toSet(), changed)
        }
    }

    @Test fun followsCalendarBoundaries() {
        fun check(date: String, expected: Holiday) {
            val now = LocalDateTime.parse(date)
            assertEquals(expected, Holiday.Automatic.resolve(now))
            assertEquals(Holiday.Default, Holiday.Default.resolve(now))
            assertEquals(Holiday.Valentine, Holiday.Valentine.resolve(now))
        }
        check("2026-12-23T23:59", Holiday.Default)
        check("2026-12-24T00:00", Holiday.NewYear)
        check("2027-01-01T23:59", Holiday.NewYear)
        check("2027-01-02T00:00", Holiday.Default)
        check("2027-02-14T00:00", Holiday.Valentine)
        check("2027-02-15T00:00", Holiday.Default)
        check("2027-10-29T23:59", Holiday.Default)
        check("2027-10-30T00:00", Holiday.Halloween)
        check("2027-11-01T11:59", Holiday.Halloween)
        check("2027-11-01T12:00", Holiday.Default)
    }
}
