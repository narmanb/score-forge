package com.scoreforge.app.music

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

internal object ScoreTriplets {
    val writtenDurations = listOf(NoteDuration.EIGHTH, NoteDuration.QUARTER)
    private const val EPSILON = .001f

    fun slotBeats(duration: NoteDuration): Float = duration.effectiveBeats(false) * 2f / 3f

    data class Group(val startBeat: Float, val duration: NoteDuration, val notes: List<ScoreNote>) {
        val slotBeats: Float get() = ScoreTriplets.slotBeats(duration)
        val restSlots: List<Int> get() = (0..2).filter { slot -> notes.none { it.tripletSlot == slot } }
    }

    fun groups(events: List<ScoreEvent>): List<Group> {
        val positioned = events.filterIsInstance<ScoreNote>().mapNotNull { note ->
            note.tripletGroupStart?.let { it to note }
        }.groupBy { (_, note) -> note.duration }
        return positioned.flatMap { (duration, members) ->
            val groups = mutableListOf<Group>()
            var anchor = 0f
            var notes = mutableListOf<ScoreNote>()
            for ((start, note) in members.sortedBy { it.first }) {
                if (notes.isEmpty() || abs(anchor - start) > EPSILON) {
                    if (notes.isNotEmpty()) groups += Group(anchor, duration, notes)
                    anchor = start
                    notes = mutableListOf()
                }
                notes += note
            }
            if (notes.isNotEmpty()) groups += Group(anchor, duration, notes)
            groups
        }.sortedBy { it.startBeat }
    }

    fun snapNoteStart(note: ScoreNote, rawBeat: Float, latestStart: Float): Float {
        val origin = note.tripletGroupStart
            ?: return ScoreTimeline.quantizeBeat(rawBeat).coerceIn(0f, latestStart)
        val slotBeats = slotBeats(note.duration)
        val groupBeats = slotBeats * 3
        val firstSlot = ceil((-origin - EPSILON) / groupBeats).toInt() * 3
        val lastSlot = floor((latestStart - origin + EPSILON) / slotBeats).toInt()
        if (firstSlot > lastSlot) return note.startBeat
        val slot = ((rawBeat - origin) / slotBeats).roundToInt().coerceIn(firstSlot, lastSlot)
        val beat = (origin + slot * slotBeats).coerceAtLeast(0f)
        return if (abs(beat - note.startBeat) <= EPSILON) note.startBeat else beat
    }

    fun slotAtNewStart(note: ScoreNote, startBeat: Float): Int? = note.tripletGroupStart?.let { origin ->
        Math.floorMod(((startBeat - origin) / slotBeats(note.duration)).roundToInt(), 3)
    }
}
