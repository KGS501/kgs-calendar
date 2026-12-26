package com.kgs.calendar.domain.trash

/** How much of an event or task a "Recently deleted" item holds. */
enum class TrashScope(val value: String) {
    /** The whole event or task; for a repeating one, its series. */
    All("all"),

    /** A single date of a repeating event, deleted with "only this event". */
    Single("single"),

    /** A date of a repeating event and every later one, deleted with "this and following". */
    Following("following"),
    ;

    companion object {
        /** Unknown values fall back to [All], the column default. */
        fun fromValue(value: String?): TrashScope = entries.firstOrNull { it.value == value } ?: All
    }
}
