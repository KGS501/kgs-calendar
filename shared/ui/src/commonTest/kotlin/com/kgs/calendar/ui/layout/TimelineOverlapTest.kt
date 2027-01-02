package com.kgs.calendar.ui.layout

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class TimelineOverlapTest {
    private fun layoutById(cards: List<TimelineCard<String>>) =
        placeTimelineCards(cards).associate { (card, lane) -> card.key to lane }

    private fun card(id: String, start: Int, end: Int, content: Int = 34) =
        TimelineCard(id, id, start.toFloat(), end.toFloat(), content.toFloat())

    @Test
    fun matchingStartsAndCrowdedHeadersUseColumnsInStableOrder() {
        for (next in listOf(card("b", 0, 120), card("b", 0, 60), card("b", 20, 90))) {
            val a = card("a", 0, 120)
            val layout = placeTimelineCards(listOf(next, a))
            assertEquals(placeTimelineCards(listOf(a, next)), layout)
            assertEquals(listOf(TimelineLane(0, 2), TimelineLane(1, 2)), layout.map { it.second })
        }
    }

    @Test
    fun touchingTasksReuseAnInsetAndCrossingTheEndDoesNotSqueezeTheParent() {
        val placed = layoutById(listOf(
            card("meeting", 0, 140), card("one", 45, 80), card("two", 80, 110),
            card("crossing", 130, 170), card("next", 170, 190),
        ))
        assertEquals(TimelineLane(0, 1), placed["meeting"])
        // The meeting continues below both tasks: they leave its right edge in view.
        for (key in listOf("one", "two")) {
            assertEquals(TimelineLane(0, 1, 1, right = 1f - TimelinePeek), placed[key])
        }
        // The meeting ends behind this one: an indent keeps its bottom edge in view.
        assertEquals(TimelineLane(0, 1, 1, left = TimelinePeek), placed["crossing"])
        assertEquals(TimelineLane(0, 1), placed["next"])
    }

    @Test
    fun anOverlayAboveARightLaneKeepsItsLeftEdgeAndPullsBackFromTheRight() {
        val placed = layoutById(listOf(card("lesson", 0, 60), card("birthday", 20, 200), card("band", 150, 250)))
        assertEquals(TimelineLane(1, 2), placed["birthday"])
        // An indent would not reveal the birthday in the right lane. Its right edge stays in view.
        assertEquals(TimelineLane(0, 1, 1, right = 1f - TimelinePeek), placed["band"])
    }

    @Test
    fun nestedSiblingsAndProtectedFooters() {
        val a = card("a", 0, 180)
        val b = card("b", 50, 140)
        val c = card("c", 100, 120)
        val d = card("d", 100, 120)
        val layout = layoutById(listOf(a, b, c, d))
        assertEquals(TimelineLane(0, 2, 2), layout["c"])
        assertEquals(TimelineLane(1, 2, 2), layout["d"])
        assertEquals(2, placeTimelineCards(listOf(a.copy(contentHeight = 180f), b)).first().second.count)
    }

    @Test
    fun aWideDayPutsOverlappingCardsSideBySide() {
        val cards = listOf(card("meeting", 0, 200), card("call", 60, 120), card("lunch", 100, 180), card("walk", 130, 170), card("alone", 210, 260))
        val wide = placeTimelineCards(cards, sideBySideColumns = 3).associate { (card, lane) -> card.key to lane }
        assertEquals(TimelineLane(0, 3), wide["meeting"])
        assertEquals(TimelineLane(1, 3), wide["call"])
        assertEquals(TimelineLane(2, 3), wide["lunch"])
        assertEquals(TimelineLane(1, 3), wide["walk"])
        assertEquals(TimelineLane(0, 1), wide["alone"])
        // Without room for three cards in a row they lie over each other as in the other views.
        assertEquals(placeTimelineCards(cards), placeTimelineCards(cards, sideBySideColumns = 2))
    }

    @Test
    fun sideBySideCardsUseTheRoomNextToThem() {
        val wide = placeTimelineCards(
            listOf(card("a", 0, 100), card("b", 10, 60), card("c", 20, 60), card("d", 70, 200), card("e", 110, 160)),
            sideBySideColumns = 4,
        ).associate { (card, lane) -> card.key to lane }
        // "d" reaches the edge of the day, while "b" has "c" next to it.
        assertEquals(TimelineLane(1, 3), wide["b"])
        assertEquals(TimelineLane(1, 3, right = 1f), wide["d"])
        assertEquals(TimelineLane(0, 3), wide["e"])
    }

    @Test
    fun noCardCoversAnotherWithEnoughRoom() {
        val random = Random(211)
        repeat(100) {
            val cards = List(25) { i ->
                val y = random.nextInt(0, 1300)
                card(i.toString(), y, y + random.nextInt(4, 240), random.nextInt(18, 88))
            }
            val placed = placeTimelineCards(cards, sideBySideColumns = 25)
            assertEquals(cards.size, placed.size)
            for ((a, laneA) in placed) for ((b, laneB) in placed) {
                assertTrue(laneA.left >= 0f && laneA.left < laneA.right && laneA.right <= 1.00001f)
                if (a.key == b.key || a.top >= b.bottom || b.top >= a.bottom) continue
                assertTrue(laneA.right <= laneB.left + 0.0001f || laneB.right <= laneA.left + 0.0001f, "$a $laneA, $b $laneB")
            }
        }
    }

    @Test
    fun denseTimelinesNeverCoverAHeaderOrLeaveTheColumn() {
        val random = Random(501)
        repeat(250) {
            val cards = List(35) { i ->
                val y = random.nextInt(0, 1300)
                card(i.toString(), y, y + random.nextInt(4, 240), random.nextInt(18, 88))
            }
            val result = layoutById(cards)
            assertEquals(cards.size, result.size)
            for (earlier in cards) {
                val a = result.getValue(earlier.key)
                assertTrue(a.left >= 0f && a.left < a.right && a.right <= 1.00001f)
                for (later in cards) {
                    if (earlier === later || later.top < earlier.top || later.top >= earlier.contentBottom) continue
                    val b = result.getValue(later.key)
                    assertTrue(a.right <= b.left || b.right <= a.left)
                }
            }
        }
    }
}
