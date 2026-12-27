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

/**
 * Horizontal placement as fractions of the day column. [left] and [right] default to the plain
 * lane; an overlay leaves a [TimelinePeek] strip of a card beneath it visible (see [placeTimelineCards]).
 */
data class TimelineLane(
    val index: Int,
    val count: Int,
    val depth: Int = 0,
    val left: Float = index.toFloat() / count,
    val right: Float = (index + 1f) / count,
)

/** How much of a covered card stays visible beside an overlay, as a fraction of the column. */
const val TimelinePeek = 0.08f

/**
 * Split adjacent time ranges first. Within a range, only cards whose *content* intersects
 * need parallel columns. Once all their labels have cleared, lay out the remaining cards
 * over the empty tails. Splitting again at each level lets successive short tasks reuse
 * the same inset. At the depth limit, use conventional columns for the remaining conflicts.
 * The output is in paint order, also used for hit testing by Android widget hosts.
 *
 * Where the day is wide enough for [sideBySideColumns] cards in a row, no card covers another if that
 * many columns are enough.
 */
fun <T> placeTimelineCards(
    cards: List<TimelineCard<T>>,
    sideBySideColumns: Int = 1,
): List<Pair<TimelineCard<T>, TimelineLane>> {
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
                val lane = TimelineLane(0, 1, depth)
                result += sorted[first] to if (depth == 0) lane else lane.besideCovered(sorted[first], result)
                first = limit
                continue
            }
            if (depth == 0 && sideBySideColumns > 1) {
                val lanes = sideBySide(sorted.subList(first, limit))
                if (lanes.first().count <= sideBySideColumns) {
                    lanes.forEachIndexed { i, lane -> result += sorted[first + i] to lane }
                    first = limit
                    continue
                }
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
                val lane = TimelineLane(columns[i - first], ends.size, depth)
                result += sorted[i] to if (depth == 0) lane else lane.besideCovered(sorted[i], result)
            }
            if (split < limit) place(split, limit, depth + 1)
            first = limit
        }
    }

    place(0, sorted.size, 0)
    return result
}

/** Every card in the first column that is free, and as wide as the columns right of it stay free meanwhile. */
private fun sideBySide(cards: List<TimelineCard<*>>): List<TimelineLane> {
    val ends = mutableListOf<Float>()
    val columns = cards.map { card ->
        val free = ends.indexOfFirst { it <= card.top }
        if (free < 0) ends.add(card.bottom) else ends[free] = card.bottom
        if (free < 0) ends.lastIndex else free
    }
    return cards.mapIndexed { i, card ->
        val next = cards.indices
            .filter { columns[it] > columns[i] && cards[it].top < card.bottom && cards[it].bottom > card.top }
            .minOfOrNull { columns[it] } ?: ends.size
        TimelineLane(columns[i], ends.size, right = next.toFloat() / ends.size)
    }
}

/**
 * An overlay never hides a card beneath it completely. Where a covered card shows on neither side,
 * the overlay pulls back a little from the right, so the covered card's right edge stays visible.
 * Only a covered card that shares the overlay's left edge and also ends behind it gets a left
 * indent instead, which keeps its bottom edge in view, as in Google Calendar. An overlay keeps
 * at least half of its lane.
 */
private fun <T> TimelineLane.besideCovered(
    card: TimelineCard<T>,
    placed: List<Pair<TimelineCard<T>, TimelineLane>>,
): TimelineLane {
    val epsilon = 0.001f
    val minimumWidth = (right - left) * 0.5f
    var newLeft = left
    var newRight = right
    for ((under, lane) in placed) {
        if (lane.depth >= depth || under.bottom <= card.top || under.top >= card.bottom) continue
        if (lane.right <= newLeft + epsilon || lane.left >= newRight - epsilon) continue
        val showsLeft = lane.left < newLeft - epsilon
        val showsRight = lane.right > newRight + epsilon
        if (showsLeft || showsRight) continue
        val sharesLeftEdge = lane.left <= newLeft + epsilon
        val endsBehind = under.bottom <= card.bottom
        if (sharesLeftEdge && endsBehind) {
            val indented = lane.left + TimelinePeek
            if (newRight - indented >= minimumWidth) newLeft = indented
        } else {
            val pulledBack = lane.right - TimelinePeek
            if (pulledBack - newLeft >= minimumWidth) newRight = pulledBack
        }
    }
    return if (newLeft == left && newRight == right) this else copy(left = newLeft, right = newRight)
}
