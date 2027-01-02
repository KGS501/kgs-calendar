package com.kgs.calendar.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ImageComposeScene
import java.awt.EventQueue
import kotlin.test.Test
import kotlin.test.assertEquals

class RememberHandlerTest {
    @Test
    fun aHandlerStaysTheSameAndGoesByTheLatestState() = EventQueue.invokeAndWait {
        var view by mutableStateOf("Day")
        val handlers = mutableListOf<(Int) -> Unit>()
        val handled = mutableListOf<String>()
        val scene = ImageComposeScene(10, 10) {
            val shown = view
            handlers += rememberHandler { day: Int -> handled += "$shown $day" }
        }
        scene.render(0).close()
        view = "Agenda"
        scene.render(16_000_000).close()
        assertEquals(2, handlers.size)
        assertEquals(1, handlers.distinctBy { System.identityHashCode(it) }.size, "a new handler composes everything that gets it anew")
        handlers.first()(28)
        assertEquals(listOf("Agenda 28"), handled)
        scene.close()
    }
}
