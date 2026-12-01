package fr.suivifinances.app.ui

import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val monthFormatter = DateTimeFormatter.ofPattern("LLLL yyyy", Locale.FRENCH)
private val shortDayFormatter = DateTimeFormatter.ofPattern("EEE d MMM", Locale.FRENCH)
private val longDayFormatter = DateTimeFormatter.ofPattern("EEEE d MMMM yyyy", Locale.FRENCH)
private val dateTimeFormatter = DateTimeFormatter.ofPattern("d MMM yyyy 'à' HH:mm", Locale.FRENCH)

fun YearMonth.title(): String = format(monthFormatter).replaceFirstChar { it.uppercase() }
fun LocalDate.short(): String = format(shortDayFormatter)
fun LocalDate.long(): String = format(longDayFormatter).replaceFirstChar { it.uppercase() }
fun Instant.display(): String = atZone(ZoneId.systemDefault()).format(dateTimeFormatter)
