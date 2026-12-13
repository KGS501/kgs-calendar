package com.kgs.calendar.widget.state

import com.kgs.calendar.time.*
import kotlinx.datetime.*
import com.kgs.calendar.widget.KgsWidgetKind
import com.kgs.calendar.widget.WIDGET_MONTH_RENDER_SIGNATURE_VERSION
import com.kgs.calendar.widget.model.WidgetMonthPage
import com.kgs.calendar.widget.model.WidgetRenderSettings
import com.kgs.calendar.widget.model.WidgetRenderKey
import kotlinx.datetime.YearMonth

internal class WidgetMonthPageCache(private val dataGeneration: WidgetDataGeneration) {
    private val pages = LinkedHashMap<Pair<YearMonth, String>, WidgetMonthPage>(MAX_ENTRIES, 0.75f, true)
    private var cachedGeneration = dataGeneration.current()

    // Called with the cache lock held. A late warmer cannot evict newer pages.
    private fun accept(generation: Long): Boolean {
        if (generation != dataGeneration.current()) return false
        if (cachedGeneration != generation) {
            pages.clear()
            cachedGeneration = generation
        }
        return true
    }

    fun get(
        month: YearMonth,
        settings: WidgetRenderSettings,
        zoneId: String,
        generation: Long = dataGeneration.current(),
    ): WidgetMonthPage? {
        val key = month to widgetMonthPageModelNamespace(settings, zoneId)
        return synchronized(pages) { if (accept(generation)) pages[key] else null }
    }

    fun put(
        month: YearMonth,
        settings: WidgetRenderSettings,
        zoneId: String,
        page: WidgetMonthPage,
        generation: Long = dataGeneration.current(),
    ) {
        val key = month to widgetMonthPageModelNamespace(settings, zoneId)
        synchronized(pages) {
            if (!accept(generation)) return
            pages[key] = page
            if (pages.size > MAX_ENTRIES) pages.remove(pages.keys.first())
        }
    }

    private companion object {
        const val MAX_ENTRIES = 32
    }
}

internal fun widgetMonthPageModelNamespace(
    settings: WidgetRenderSettings,
    zoneId: String,
): String = buildString {
    append(WIDGET_MONTH_RENDER_SIGNATURE_VERSION)
    append('|').append(settings.locale.toLanguageTag())
    append('|').append(settings.firstDayOfWeek.name)
    settings.weekWindow?.let { append("|weeks=").append(it.rows).append('@').append(it.start) }
    append('|').append(settings.taskColorMode.name)
    append('|').append(settings.collectionVisibility.signature())
    append('|').append(zoneId)
}

internal class WidgetCollectionUpdateSignatures {
    private val appliedSignatures = mutableMapOf<String, WidgetRenderKey>()

    fun matches(kind: KgsWidgetKind, appWidgetId: Int, signature: WidgetRenderKey): Boolean =
        synchronized(appliedSignatures) { appliedSignatures[key(kind, appWidgetId)] == signature }

    fun markApplied(kind: KgsWidgetKind, appWidgetId: Int, signature: WidgetRenderKey) {
        synchronized(appliedSignatures) {
            appliedSignatures[key(kind, appWidgetId)] = signature
        }
    }

    fun clear(kind: KgsWidgetKind, appWidgetId: Int) {
        synchronized(appliedSignatures) { appliedSignatures.remove(key(kind, appWidgetId)) }
    }

    private fun key(kind: KgsWidgetKind, appWidgetId: Int): String =
        "${kind.name}:$appWidgetId"
}
