package com.kgs.calendar.ui.timeline

import com.kgs.calendar.time.*
import kotlinx.datetime.*
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.animate
import androidx.compose.foundation.gestures.ScrollScope
import androidx.compose.foundation.gestures.TargetedFlingBehavior
import androidx.compose.foundation.pager.LazyLayoutScrollScope
import androidx.compose.foundation.pager.PagerState
import com.kgs.calendar.domain.model.WEEK_DAY_COUNT
import com.kgs.calendar.domain.model.coerceMultiDayCount
import com.kgs.calendar.ui.calendar.DayPagerBaseDate
import kotlinx.datetime.DayOfWeek
import kotlin.math.abs
import kotlin.math.sign

private const val GesturePositionEpsilon = 0.001f
private const val LowVelocityThreshold = 1f

fun weekStartPageOffset(firstDayOfWeek: DayOfWeek): Int =
    (firstDayOfWeek.value - DayPagerBaseDate.dayOfWeek.value).mod(WEEK_DAY_COUNT)

fun fullWeekTargetPage(
    stableAnchorPage: Int,
    gestureDirection: Int,
    pageCount: Int,
    weekStartPageOffset: Int,
): Int {
    val anchor = nearestAlignedPage(stableAnchorPage, pageCount, weekStartPageOffset)
    val minimumAlignedPage = minimumAlignedPage(pageCount, weekStartPageOffset)
    val maximumAlignedPage = maximumAlignedPage(pageCount, weekStartPageOffset)
    return (anchor + gestureDirection.sign * WEEK_DAY_COUNT)
        .coerceIn(minimumAlignedPage, maximumAlignedPage)
}

fun fallbackPagerSnapPageLimit(
    isDayMode: Boolean,
    weekViewEnabled: Boolean,
    configuredMultiDayCount: Int,
): Int = if (!isDayMode && weekViewEnabled) {
    WEEK_DAY_COUNT
} else {
    configuredMultiDayCount.coerceMultiDayCount().coerceAtLeast(3)
}

class FullWeekPagerGestureState(
    initialAnchorPage: Int,
    private val pageCount: Int,
    private val weekStartPageOffset: Int,
) {
    private var stableAnchorPage = nearestAlignedPage(
        initialAnchorPage,
        pageCount,
        weekStartPageOffset,
    )
    private var pendingTargetPage: Int? = null
    private var gestureAnchorPage: Int? = null
    private var gestureStartPosition = 0f
    private var previousGesturePosition = 0f
    private var currentGesturePosition = 0f
    private var gestureActive = false
    private var gestureCancelled = false

    fun beginGesture(pagePosition: Float, settledPage: Int) {
        if (pendingTargetPage == null) {
            stableAnchorPage = nearestAlignedPage(settledPage, pageCount, weekStartPageOffset)
        }
        gestureAnchorPage = pendingTargetPage ?: stableAnchorPage
        gestureStartPosition = pagePosition
        previousGesturePosition = pagePosition
        currentGesturePosition = pagePosition
        gestureActive = true
        gestureCancelled = false
    }

    fun recordGesturePosition(pagePosition: Float) {
        if (!gestureActive || gestureCancelled) return
        recordPosition(pagePosition)
    }

    fun cancelGesture() {
        if (gestureAnchorPage != null) gestureCancelled = true
        gestureActive = false
    }

    fun targetPage(
        currentPagePosition: Float,
        settledPage: Int,
        velocity: Float,
    ): Int {
        if (gestureAnchorPage == null) {
            beginGesture(currentPagePosition, settledPage)
        }
        if (!gestureCancelled) {
            recordPosition(currentPagePosition)
        }

        val direction = when {
            gestureCancelled -> 0
            abs(velocity) > LowVelocityThreshold -> velocity.sign.toInt()
            abs(currentGesturePosition - previousGesturePosition) > GesturePositionEpsilon ->
                (currentGesturePosition - previousGesturePosition).sign.toInt()
            abs(currentGesturePosition - gestureStartPosition) > GesturePositionEpsilon ->
                (currentGesturePosition - gestureStartPosition).sign.toInt()
            else -> 0
        }
        val target = fullWeekTargetPage(
            stableAnchorPage = checkNotNull(gestureAnchorPage),
            gestureDirection = direction,
            pageCount = pageCount,
            weekStartPageOffset = weekStartPageOffset,
        )
        pendingTargetPage = target
        clearGesture()
        return target
    }

    fun onSettled(page: Int) {
        if (!isAlignedPage(page, weekStartPageOffset)) return
        if (pendingTargetPage == null || pendingTargetPage == page) {
            stableAnchorPage = page
            pendingTargetPage = null
        }
    }

    fun resetAnchor(page: Int) {
        stableAnchorPage = nearestAlignedPage(page, pageCount, weekStartPageOffset)
        pendingTargetPage = null
        clearGesture()
    }

    private fun recordPosition(pagePosition: Float) {
        if (abs(pagePosition - currentGesturePosition) <= GesturePositionEpsilon) return
        previousGesturePosition = currentGesturePosition
        currentGesturePosition = pagePosition
    }

    private fun clearGesture() {
        gestureAnchorPage = null
        gestureActive = false
        gestureCancelled = false
    }
}

class FullWeekPagerFlingBehavior(
    private val pagerState: PagerState,
    private val gestureState: FullWeekPagerGestureState,
    private val animationSpec: AnimationSpec<Float>,
) : TargetedFlingBehavior {
    override suspend fun ScrollScope.performFling(
        initialVelocity: Float,
        onRemainingDistanceUpdated: (Float) -> Unit,
    ): Float {
        val targetPage = gestureState.targetPage(
            currentPagePosition = pagerState.pagePosition(),
            settledPage = pagerState.settledPage,
            velocity = initialVelocity,
        )
        return settleOn(pagerState, targetPage, initialVelocity, animationSpec, onRemainingDistanceUpdated)
    }
}

/**
 * [flings] with one repair: a drag that ends without a throw stays on the nearest day. The pager itself compares
 * the finger's way with a day without the gap beside it, takes a drag by hardly more than a whole day for the start
 * of the next one, and goes back by a day.
 */
class NearestDayFlingBehavior(
    private val pagerState: PagerState,
    private val flings: TargetedFlingBehavior,
    private val animationSpec: AnimationSpec<Float>,
    private val minimumFlingVelocity: Float,
) : TargetedFlingBehavior {
    override suspend fun ScrollScope.performFling(
        initialVelocity: Float,
        onRemainingDistanceUpdated: (Float) -> Unit,
    ): Float = if (abs(initialVelocity) < minimumFlingVelocity) {
        settleOn(pagerState, pagerState.currentPage, initialVelocity, animationSpec, onRemainingDistanceUpdated)
    } else {
        val dayStep = pagerState.dayStepPx()
        val velocityLeft = with(flings) { performFling(initialVelocity, onRemainingDistanceUpdated) }
        // The pager throws by pixels. With another width of the days they end between two of them.
        if (pagerState.dayStepPx() != dayStep) scrollBy(pagerState.distanceToPage(pagerState.currentPage))
        velocityLeft
    }
}

/**
 * Moves by the days that were planned when it started: a pinned pane, a turned screen or another number of days
 * changes their width, and the pixels planned before would then lead to another day.
 */
private class DayStepScrollScope(private val pagerState: PagerState, private val pixels: ScrollScope) : ScrollScope {
    private val planned = pagerState.dayStepPx()

    override fun scrollBy(pixels: Float): Float {
        val now = pagerState.dayStepPx()
        if (now == planned || now == 0f || planned == 0f) return this.pixels.scrollBy(pixels)
        return this.pixels.scrollBy(pixels * now / planned) * planned / now
    }
}

/**
 * [PagerState.animateScrollToPage] that arrives at [page] even when the days get another width on the way. It does
 * the same otherwise: from far away it begins one screen before the day.
 */
suspend fun PagerState.animateToDay(page: Int, animationSpec: AnimationSpec<Float>) {
    if (page == currentPage && currentPageOffsetFraction == 0f) return
    scroll {
        val pager = LazyLayoutScrollScope(this@animateToDay, this)
        updateTargetPage(page)
        val first = pager.firstVisibleItemIndex
        val last = pager.lastVisibleItemIndex
        if (page !in first..last && abs(page - first) >= FarPages) {
            val screen = last - first + 1
            pager.snapToItem(if (page > first) (page - screen).coerceAtLeast(first) else (page + screen).coerceAtMost(first), 0)
        }
        val days = DayStepScrollScope(this@animateToDay, this)
        var covered = 0f
        animate(0f, pager.calculateDistanceTo(page).toFloat(), animationSpec = animationSpec) { value, _ ->
            covered += days.scrollBy(value - covered)
        }
        distanceToPage(page).let { if (it != 0f) scrollBy(it) }
    }
}

/** As in Compose. */
private const val FarPages = 3

/** Animates to exactly [targetPage]; returns the velocity that is left. */
private suspend fun ScrollScope.settleOn(
    pagerState: PagerState,
    targetPage: Int,
    initialVelocity: Float,
    animationSpec: AnimationSpec<Float>,
    onRemainingDistanceUpdated: (Float) -> Unit,
): Float {
    val initialDistance = pagerState.distanceToPage(targetPage)
    if (initialDistance == 0f) {
        onRemainingDistanceUpdated(0f)
        return 0f
    }

    val days = DayStepScrollScope(pagerState, this)
    var consumedDistance = 0f
    var velocityLeft = initialVelocity
    onRemainingDistanceUpdated(initialDistance)
    animate(
        initialValue = 0f,
        targetValue = initialDistance,
        initialVelocity = initialVelocity,
        animationSpec = animationSpec,
    ) { value, velocity ->
        val consumed = days.scrollBy(value - consumedDistance)
        consumedDistance += consumed
        velocityLeft = velocity
        onRemainingDistanceUpdated(pagerState.distanceToPage(targetPage))
    }

    val correction = pagerState.distanceToPage(targetPage)
    val remaining = correction - scrollBy(correction)
    onRemainingDistanceUpdated(remaining)
    return if (abs(remaining) <= GesturePositionEpsilon) 0f else velocityLeft
}

fun PagerState.pagePosition(): Float = currentPage + currentPageOffsetFraction

private fun PagerState.dayStepPx(): Float = (layoutInfo.pageSize + layoutInfo.pageSpacing).toFloat()

private fun PagerState.distanceToPage(targetPage: Int): Float {
    val pageSizeWithSpacing = dayStepPx()
    if (pageSizeWithSpacing == 0f) return 0f
    return (targetPage - currentPage) * pageSizeWithSpacing -
        currentPageOffsetFraction * pageSizeWithSpacing
}

private fun nearestAlignedPage(
    page: Int,
    pageCount: Int,
    weekStartPageOffset: Int,
): Int {
    require(weekStartPageOffset in 0 until WEEK_DAY_COUNT)
    require(pageCount >= weekStartPageOffset + WEEK_DAY_COUNT)
    val minimum = minimumAlignedPage(pageCount, weekStartPageOffset)
    val maximum = maximumAlignedPage(pageCount, weekStartPageOffset)
    val boundedPage = page.coerceIn(0, pageCount - 1)
    val lower = (boundedPage - (boundedPage - weekStartPageOffset).mod(WEEK_DAY_COUNT))
        .coerceIn(minimum, maximum)
    val upper = (lower + WEEK_DAY_COUNT).coerceAtMost(maximum)
    return if (boundedPage - lower <= upper - boundedPage) lower else upper
}

private fun minimumAlignedPage(pageCount: Int, weekStartPageOffset: Int): Int =
    weekStartPageOffset.coerceIn(0, pageCount - 1)

private fun maximumAlignedPage(pageCount: Int, weekStartPageOffset: Int): Int {
    val lastCompleteWeekStart = pageCount - WEEK_DAY_COUNT
    return lastCompleteWeekStart -
        (lastCompleteWeekStart - weekStartPageOffset).mod(WEEK_DAY_COUNT)
}

private fun isAlignedPage(page: Int, weekStartPageOffset: Int): Boolean =
    (page - weekStartPageOffset).mod(WEEK_DAY_COUNT) == 0
