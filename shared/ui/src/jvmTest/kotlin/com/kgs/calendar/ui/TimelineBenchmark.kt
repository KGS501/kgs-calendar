package com.kgs.calendar.ui

import com.kgs.calendar.domain.model.CalendarViewMode
import com.kgs.calendar.time.*
import kotlinx.datetime.LocalDate

/**
 * How smooth the week/day morph is right after a start: plays it in a fresh JVM at the pace of a
 * 60 Hz display and prints the frame times of each round. Not a test; run it with this module's test
 * classpath, for example to compare JVM options.
 */
object TimelineBenchmark {
    @JvmStatic
    fun main(args: Array<String>) {
        val rounds = args.getOrNull(0)?.toInt() ?: 10
        val monday = LocalDate(2026, 11, 2)
        val colors = listOf(0xFFD81B60, 0xFF00897B, 0xFF7E57C2, 0xFFF57C00, 0xFF43A047)
        val events = (-28..35).flatMap { offset ->
            val day = monday.plusDays(offset.toLong())
            (0..6).map { n ->
                val start = 1 + n * 2 - n % 2
                timedEvent("e$offset-$n", day, start, start + 1 + n % 3, colors[(offset + 30 + n) % 5].toInt(), "Meeting $n with the team")
            } + timedEvent("a$offset", day, 0, 1, colors[(offset + 30) % 5].toInt(), "All day", allDay = true)
        }
        // "warm": after the app's own warm-up, as a user meets it a few seconds after the start.
        if ("warm" in args) {
            val from = System.nanoTime()
            kotlinx.coroutines.runBlocking(kotlinx.coroutines.Dispatchers.Main) {
                com.kgs.calendar.desktop.warmUpAnimations(
                    CalendarUiState(
                        events = events, selectedDate = monday.plusDays(3), weekViewEnabled = true, fullWeekSwipeEnabled = true,
                        loadedDataRange = com.kgs.calendar.domain.model.CalendarRange(monday.minusDays(60), monday.plusDays(60)),
                    ),
                    androidx.compose.ui.unit.Density(1f), surroundings = { it() }, isIdle = { true },
                )
            }
            println("warm-up ${(System.nanoTime() - from) / 1_000_000} ms")
        }
        val started = System.nanoTime()
        val gc = { java.lang.management.ManagementFactory.getGarbageCollectorMXBeans().sumOf { it.collectionTime } }
        val scenes = if ("twice" in args) 2 else 1
        java.awt.EventQueue.invokeAndWait { repeat(scenes) { TimelineScene(events, monday.plusDays(3), width = 1600, height = 900).use { scene ->
            scene.frame().close()
            println("first frame ${(System.nanoTime() - started) / 1_000_000} ms")
            scene.settle(10).close()
            val all = mutableListOf<String>()
            repeat(rounds) { round ->
                val times = mutableListOf<Double>()
                for (view in listOf(CalendarViewMode.Day, CalendarViewMode.ThreeDay)) {
                    scene.state = scene.state.copy(selectedView = view)
                    repeat(34) {
                        val start = System.nanoTime()
                        scene.render()
                        val spent = System.nanoTime() - start
                        times += spent / 1e6
                        val rest = 16_600_000L - spent
                        if (rest > 0) Thread.sleep(rest / 1_000_000)
                    }
                }
                if ("starts" in args) println(times.take(6).joinToString { "%.0f".format(it) } + " … " + times.subList(34, 40).joinToString { "%.0f".format(it) } + " … " + times.takeLast(4).joinToString { "%.0f".format(it) })
                val sorted = times.sorted()
                all += "round %2d  mean %5.1f  p90 %5.1f  max %5.1f  late %2d".format(
                    round + 1, times.average(), sorted[(sorted.size * 9) / 10], sorted.last(), times.count { it > 16.6 },
                )
            }
            all.forEach(::println)
            val still = (1..60).map { val start = System.nanoTime(); scene.render(); (System.nanoTime() - start) / 1e6 }
            println("only drawing, nothing moves: %.1f ms".format(still.average()))
            println("gc ${gc()} ms")
        } } }
    }
}
