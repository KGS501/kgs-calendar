package com.kgs.calendar.widget.theme

import android.text.SpannableString
import android.text.Spanned
import android.text.style.StrikethroughSpan
import com.kgs.calendar.domain.model.EventStatus

/**
 * How a widget card shows an event's iCalendar STATUS. Mirrors `EventEntity.cardVisuals` in the
 * app: a tentative event is a transparent card with a dashed border in its calendar colour, a
 * cancelled one a faint greyed card with struck-through, dimmed text.
 */
internal enum class WidgetEventLook {
    Normal,
    Tentative,
    Cancelled,
    ;

    companion object {
        fun of(status: String?): WidgetEventLook = when (EventStatus.from(status)) {
            EventStatus.Tentative -> Tentative
            EventStatus.Cancelled -> Cancelled
            else -> Normal
        }
    }
}

/** The app greys a cancelled card by 58 % and draws it at 34 % opacity. */
internal const val WIDGET_CANCELLED_GREY = 0.58f
internal const val WIDGET_CANCELLED_IMAGE_ALPHA = 87 // 0.34 * 255
/** Completed tasks in the month grid: greyed by 58 % at 46 % opacity, like MonthPillChip. */
internal const val WIDGET_COMPLETED_IMAGE_ALPHA = 117 // 0.46 * 255
internal const val WIDGET_CANCELLED_TEXT_ALPHA = 0.54f
/** A tentative card in front of another gets an opaque 18 % tint instead of staying transparent. */
internal const val WIDGET_TENTATIVE_OVERLAY_TINT = 0.18f

internal fun CharSequence.struckThrough(enabled: Boolean): CharSequence {
    if (!enabled || isEmpty()) return this
    return SpannableString(this).apply {
        setSpan(StrikethroughSpan(), 0, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
    }
}
