package app.paperdiary.core

import java.time.LocalDate

/** Widget IDs are UUIDs. A suffix scopes ink to a calendar anchor without changing coordinates. */
object CalendarInk {
    fun base(owner: String) = owner.substringBefore('#')
    fun owner(id: String, date: LocalDate?) = if (date == null) id else "$id#$date"
    fun visible(owner: String, date: LocalDate?) = '#' !in owner || owner == owner(base(owner), date)
    fun remap(owner: String, newId: String) = newId + owner.removePrefix(base(owner))
}
