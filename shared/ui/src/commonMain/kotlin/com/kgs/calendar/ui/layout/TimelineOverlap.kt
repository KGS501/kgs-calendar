package com.kgs.calendar.ui.layout

/** Coordinates are in rendered dp, including the minimum height of a tappable short item. */
data class TimelineCard<T>(
    val item: T,
    val key: String,
    val top: Float,
    val bottom: Float,
    val contentHeight: Float,
) {
    val contentBottom: Float get() = minOf(bottom, top + contentHeight)
}

data class TimelineLane(val index: Int, val count: Int, val depth: Int = 0) {
    // Leave an exposed strip for the underlying card, and keep at least 64% for the innermost row.
    private val inset: Float get() = depth * 0.12f
    val left: Float get() = inset + (1f - inset) * index / count
    val right: Float get() = inset + (1f - inset) * (index + 1) / count
}

/**
 * Split adjacent time ranges first. Within a range, only cards whose *content* intersects
 * need parallel columns. Once all their labels have cleared, lay out the remaining cards
 * over the empty tails. Splitting again at each level lets successive short tasks reuse
 * the same inset. At the depth limit, use conventional columns for the remaining conflicts.
 * The output is in paint order, also used for hit testing by Android widget hosts.
 */
fun <T> placeTimelineCards(cards: List<TimelineCard<T>>): List<Pair<TimelineCard<T>, TimelineLane>> {
    val sorted = cards.sortedWith(
        compareBy<TimelineCard<T>> { it.top }.thenByDescending { it.bottom }.thenBy { it.key },
    )
    val result = ArrayList<Pair<TimelineCard<T>, TimelineLane>>(cards.size)

    fun place(start: Int, end: Int, depth: Int) {
        var first = start
        while (first < end) {
            var limit = first + 1
            var bottom = sorted[first].bottom
            while (limit < end && sorted[limit].top < bottom) {
                bottom = maxOf(bottom, sorted[limit++].bottom)
            }
            if (limit == first + 1) {
                result += sorted[first] to TimelineLane(0, 1, depth)
                first = limit
                continue
            }
            var split = first + 1
            var protectedBottom = sorted[first].contentBottom
            while (split < limit && (depth == 3 || sorted[split].top < protectedBottom)) {
                protectedBottom = maxOf(protectedBottom, sorted[split++].contentBottom)
            }
            val ends = mutableListOf<Float>()
            val columns = IntArray(split - first)
            for (i in first until split) {
                val card = sorted[i]
                val free = ends.indexOfFirst { it <= card.top }
                val lane = if (free < 0) ends.size else free
                if (free < 0) ends.add(card.bottom) else ends[free] = card.bottom
                columns[i - first] = lane
            }
            for (i in first until split) {
                result += sorted[i] to TimelineLane(columns[i - first], ends.size, depth)
            }
            if (split < limit) place(split, limit, depth + 1)
            first = limit
        }
    }

    place(0, sorted.size, 0)
    return result
}
