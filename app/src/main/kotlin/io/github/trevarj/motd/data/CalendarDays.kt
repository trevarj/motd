package io.github.trevarj.motd.data

import java.time.LocalDate
import java.time.ZoneId

data class CalendarDays(
    val from: LocalDate? = null,
    val through: LocalDate? = null,
) {
    val isEmpty: Boolean get() = from == null && through == null

    val reversed: Boolean get() = from != null && through != null && from > through

    fun startInclusive(zone: ZoneId): Long? = from?.atStartOfDay(zone)?.toInstant()?.toEpochMilli()

    fun endExclusive(zone: ZoneId): Long? =
        through
            ?.plusDays(1)
            ?.atStartOfDay(zone)
            ?.toInstant()
            ?.toEpochMilli()
}
