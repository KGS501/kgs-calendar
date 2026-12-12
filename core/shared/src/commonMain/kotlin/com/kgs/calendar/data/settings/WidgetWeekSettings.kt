package com.kgs.calendar.data.settings

enum class WidgetWeekSpan(val weeks: Int?) {
    FullMonth(null), Two(2), Three(3), Four(4);

    companion object {
        fun fromWeeks(weeks: Int?): WidgetWeekSpan = entries.firstOrNull { it.weeks == weeks } ?: FullMonth
    }
}

data class WidgetWeekSettings(
    val month: WidgetWeekSpan = WidgetWeekSpan.FullMonth,
    val multi: WidgetWeekSpan = WidgetWeekSpan.FullMonth,
)
