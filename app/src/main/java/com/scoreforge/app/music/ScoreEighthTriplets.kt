package com.scoreforge.app.music

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

/** Three written eighth notes in the time normally occupied by two. */
internal object ScoreEighthTriplets {
    const val SLOT_BEATS = 1f / 3f
    private const val EPSILON = .001f

    data class Group(val startBeat: Float, val notes: List<ScoreNote>)

    fun groups(events: List<ScoreEvent>): List<Group> {
        val positioned = events.filterIsInstance<ScoreNote>().mapNotNull { note ->
            note.eighthTripletGroupStart?.let { it to note }
        }.sortedBy { it.first }
        val groups = mutableListOf<Group>()
        var anchor = 0f
        var members = mutableListOf<ScoreNote>()
        for ((start, note) in positioned) {
            if (members.isEmpty() || abs(anchor - start) > EPSILON) {
                if (members.isNotEmpty()) groups += Group(anchor, members)
                anchor = start
                members = mutableListOf()
            }
            members += note
        }
        if (members.isNotEmpty()) groups += Group(anchor, members)
        return groups
    }

    fun snapNoteStart(note: ScoreNote, rawBeat: Float, latestStart: Float): Float {
        val origin = note.eighthTripletGroupStart
            ?: return ScoreTimeline.quantizeBeat(rawBeat).coerceIn(0f, latestStart)
        val firstSlot = ceil(-origin - EPSILON).toInt() * 3
        val lastSlot = floor((latestStart - origin + EPSILON) / SLOT_BEATS).toInt()
        if (firstSlot > lastSlot) return note.startBeat
        val slot = ((rawBeat - origin) / SLOT_BEATS).roundToInt().coerceIn(firstSlot, lastSlot)
        val beat = (origin + slot * SLOT_BEATS).coerceAtLeast(0f)
        return if (abs(beat - note.startBeat) <= EPSILON) note.startBeat else beat
    }

    fun slotAtNewStart(note: ScoreNote, startBeat: Float): Int? = note.eighthTripletGroupStart?.let { origin ->
        Math.floorMod(((startBeat - origin) / SLOT_BEATS).roundToInt(), 3)
    }
}
