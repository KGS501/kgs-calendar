package com.kgs.calendar.data.ical

import com.kgs.calendar.data.local.entity.EventEntity

data class IcsEvent(val event: EventEntity, val rawIcs: String)

/** Splits a calendar by UID, keeping each series with its exceptions and time zones. */
class IcsEventReader(private val codec: IcalCodec) {
    fun read(rawIcs: String, collectionHref: String = "", color: Int = 0): List<IcsEvent> {
        val lines = unfoldedLines(rawIcs.removePrefix("\uFEFF"))
        require(lines.firstOrNull().equals("BEGIN:VCALENDAR", true) && lines.lastOrNull().equals("END:VCALENDAR", true))
        val stack = mutableListOf("VCALENDAR")
        val properties = mutableListOf<String>()
        val timezones = mutableListOf<List<String>>()
        val events = linkedMapOf<String, MutableList<List<String>>>()
        var block = mutableListOf<String>()
        for (line in lines.drop(1).dropLast(1)) {
            val upper = line.uppercase()
            when {
                upper.startsWith("BEGIN:") -> {
                    require(upper != "BEGIN:VCALENDAR")
                    if (stack.size == 1) block = mutableListOf()
                    stack += upper.substringAfter(':')
                    block += line
                }
                upper.startsWith("END:") -> {
                    require(stack.size > 1 && stack.last() == upper.substringAfter(':'))
                    val name = stack.removeAt(stack.lastIndex)
                    block += line
                    if (stack.size == 1) {
                        when (name) {
                            "VTIMEZONE" -> timezones += block.toList()
                            "VEVENT" -> {
                                val uid = eventProperty(block, "UID")?.substringAfter(':')?.takeIf { it.isNotBlank() }
                                    ?: throw IllegalArgumentException("Event UID is missing")
                                events.getOrPut(uid) { mutableListOf() } += block.toList()
                            }
                            else -> throw IllegalArgumentException("Only event calendars can be imported")
                        }
                    }
                }
                stack.size == 1 -> {
                    // METHOD describes the incoming scheduling message, rather than the stored resource.
                    if (!upper.startsWith("METHOD:")) properties += line
                }
                else -> block += line
            }
        }
        require(stack.size == 1 && events.isNotEmpty())
        require(events.values.sumOf { it.size } <= MAX_EVENTS)
        try {
            IcalPlatform.validateCalendar(lines.joinToString("\r\n", postfix = "\r\n"))
        } catch (error: Exception) {
            throw IllegalArgumentException("Invalid calendar data", error)
        }
        // Bound total VTIMEZONE input size and parse definitions once instead of per VEVENT.
        val timezoneBlocks = timezones.map { tzBlock ->
            val tzid = eventProperty(tzBlock, "TZID")
                ?.substringAfter(':')
                ?.trim()
                ?.removeSurrounding("\"")
                ?.lowercase()
            tzid to tzBlock
        }
        val allTimezoneChars = timezones.sumOf { tz -> tz.sumOf { it.length.toLong() + 2L } }
        require(allTimezoneChars <= MAX_TIMEZONE_CHARS) { "Time zone definitions are too large" }
        val allTimezoneText = buildString(allTimezoneChars.toInt()) {
            timezones.forEach { tz -> tz.forEach { append(it).append("\r\n") } }
        }
        // An unknown TZID would otherwise fall back to the device zone and shift the event.
        val zones = TimeZoneResolver.forCalendar(allTimezoneText)
        var totalResourceChars = 0L
        return events.map { (uid, blocks) ->
            require(blocks.count { eventProperty(it, "RECURRENCE-ID") == null } == 1)
            val referencedTzids = hashSetOf<String>()
            var singleBlockEvent: EventEntity? = null
            // Validate every occurrence, rather than allowing the codec to skip a malformed exception.
            blocks.forEach { eventBlock ->
                eventBlock.mapNotNull(::tzidParameter).forEach { tzid ->
                    require(zones.resolve(tzid) != null) { "Unsupported time zone" }
                    referencedTzids += tzid.trim().removeSurrounding("\"").lowercase()
                }
                val blockIcs = buildCalendarIcs(emptyList(), emptyList(), listOf(eventBlock))
                val parsed = codec.parse(blockIcs, collectionHref, uid, color, zones)?.event
                // Equal is fine: a timed event without DTEND or DURATION takes up no time.
                require(parsed != null && parsed.endsAtMillis >= parsed.startsAtMillis)
                if (blocks.size == 1) singleBlockEvent = parsed
            }
            val relevantTimezones = timezoneBlocks
                .filter { (tzid, _) -> tzid != null && tzid in referencedTzids }
                .map { it.second }
            val rawLength = estimateCalendarLength(properties, relevantTimezones, blocks)
            totalResourceChars += rawLength
            require(totalResourceChars <= MAX_TOTAL_RESOURCE_CHARS)
            val raw = buildCalendarIcs(properties, relevantTimezones, blocks)
            val event = singleBlockEvent ?: requireNotNull(
                codec.parse(
                    buildCalendarIcs(emptyList(), emptyList(), blocks),
                    collectionHref,
                    uid,
                    color,
                    zones,
                )?.event,
            )
            IcsEvent(event, raw)
        }
    }

    private fun estimateCalendarLength(
        properties: List<String>,
        timezoneBlocks: List<List<String>>,
        eventBlocks: List<List<String>>,
    ): Long {
        var total = 17L + 15L // BEGIN:VCALENDAR\r\n + END:VCALENDAR\r\n
        properties.forEach { total += it.length.toLong() + 2L }
        timezoneBlocks.forEach { tz -> tz.forEach { total += it.length.toLong() + 2L } }
        eventBlocks.forEach { ev -> ev.forEach { total += it.length.toLong() + 2L } }
        return total
    }

    private fun buildCalendarIcs(
        properties: List<String>,
        timezoneBlocks: List<List<String>>,
        eventBlocks: List<List<String>>,
    ): String {
        val capacity = estimateCalendarLength(properties, timezoneBlocks, eventBlocks).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
        return buildString(capacity) {
            append("BEGIN:VCALENDAR\r\n")
            properties.forEach { append(it).append("\r\n") }
            timezoneBlocks.forEach { tz -> tz.forEach { append(it).append("\r\n") } }
            eventBlocks.forEach { ev -> ev.forEach { append(it).append("\r\n") } }
            append("END:VCALENDAR\r\n")
        }
    }

    /** The TZID parameter of a property line; quoted values may contain `:` and `;`. */
    private fun tzidParameter(line: String): String? {
        val parameters = mutableListOf<String>()
        val current = StringBuilder()
        var quoted = false
        for (char in line) {
            when {
                char == '"' -> { quoted = !quoted; current.append(char) }
                !quoted && char == ':' -> break
                !quoted && char == ';' -> { parameters += current.toString(); current.clear() }
                else -> current.append(char)
            }
        }
        parameters += current.toString()
        return parameters.drop(1)
            .firstOrNull { it.startsWith("TZID=", ignoreCase = true) }
            ?.substringAfter('=')
            ?.removeSurrounding("\"")
    }

    private fun eventProperty(block: List<String>, property: String): String? {
        var depth = 0
        return block.firstOrNull { line ->
            when {
                line.startsWith("BEGIN:", true) -> { depth++; false }
                line.startsWith("END:", true) -> { depth--; false }
                else -> depth == 1 && line.substringBefore(':').substringBefore(';').equals(property, true)
            }
        }
    }

    companion object {
        const val MAX_EVENTS = 500
        private const val MAX_TIMEZONE_CHARS = 512L * 1024L
        private const val MAX_TOTAL_RESOURCE_CHARS = 8L * 1024L * 1024L

        /** Non-blank logical lines; one builder per line keeps heavily folded input linear. */
        internal fun unfoldedLines(rawIcs: String): List<String> {
            val lines = mutableListOf<String>()
            val current = StringBuilder()
            rawIcs.replace("\r\n", "\n").replace('\r', '\n').lineSequence().forEach { line ->
                if ((line.startsWith(' ') || line.startsWith('\t')) && current.isNotEmpty()) {
                    current.append(line, 1, line.length)
                } else if (line.isNotBlank()) {
                    if (current.isNotEmpty()) lines += current.toString()
                    current.setLength(0)
                    current.append(line)
                }
            }
            if (current.isNotEmpty()) lines += current.toString()
            return lines
        }
    }
}
