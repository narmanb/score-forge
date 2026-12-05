package com.scoreforge.app.music

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ScoreTiesTest {
    @Test
    fun importedSizeTieLookupsAvoidCubicTrackScans() {
        val source = (0 until 700).flatMap { index ->
            val beat = index * 2f
            listOf(
                ScoreNote(60 + index % 12, NoteDuration.QUARTER, beat, tieToNext = true),
                ScoreNote(60 + index % 12, NoteDuration.QUARTER, beat + 1f),
            )
        }
        // Count indexed reads rather than asserting wall-clock timings in CI.
        var reads = 0L
        val events = object : AbstractList<ScoreEvent>() {
            override val size: Int get() = source.size
            override fun get(index: Int): ScoreEvent {
                reads++
                return source[index]
            }
        }
        for (i in events.indices) {
            assertEquals(i % 2 == 1, ScoreTies.isContinuation(events, i))
            if (i % 2 == 0) {
                assertEquals((i + 2).toFloat(), ScoreTies.chainEndBeat(events, i), 0.001f)
            }
        }
        assertTrue("Too many event reads: $reads", reads < 8L * events.size * events.size)
    }

    @Test
    fun duplicateTargetsStillUseFirstMatchingIndex() {
        val events = listOf(
            ScoreNote(60, NoteDuration.QUARTER, 0f, tieToNext = true),
            ScoreNote(60, NoteDuration.QUARTER, 1f),
            ScoreNote(60, NoteDuration.QUARTER, 1f),
        )
        assertEquals(1, ScoreTies.targetIndex(events, 0))
        assertEquals(0, ScoreTies.incomingTieSourceIndex(events, 1))
        assertNull(ScoreTies.incomingTieSourceIndex(events, 2))
    }

    @Test
    fun tieRequiresContiguousSamePitchTarget() {
        val events: List<ScoreEvent> = listOf(
            ScoreNote(60, NoteDuration.QUARTER, startBeat = 0f),
            ScoreNote(60, NoteDuration.QUARTER, startBeat = 1f),
            ScoreNote(62, NoteDuration.QUARTER, startBeat = 1f),
        )

        assertEquals(1, ScoreTies.targetIndex(events, 0))
        assertTrue(ScoreTies.canToggle(events, 0))
        assertNull(ScoreTies.targetIndex(events, 1))
        assertFalse(ScoreTies.canToggle(events, 1))
    }

    @Test
    fun dottedDurationDeterminesTieBoundary() {
        val events: List<ScoreEvent> = listOf(
            ScoreNote(64, NoteDuration.QUARTER, startBeat = 0f, dotted = true),
            ScoreNote(64, NoteDuration.EIGHTH, startBeat = 1.5f),
        )

        assertEquals(1, ScoreTies.targetIndex(events, 0))
    }

    @Test
    fun toggleAddsAndRemovesValidTie() {
        val events: List<ScoreEvent> = listOf(
            ScoreNote(67, NoteDuration.HALF, startBeat = 0f),
            ScoreNote(67, NoteDuration.QUARTER, startBeat = 2f),
        )

        val tied = requireNotNull(ScoreTies.toggle(events, 0))
        assertTrue((tied[0] as ScoreNote).tieToNext)
        assertTrue(ScoreTies.hasValidTie(tied, 0))
        assertEquals(0, ScoreTies.incomingTieSourceIndex(tied, 1))

        val untied = requireNotNull(ScoreTies.toggle(tied, 0))
        assertFalse((untied[0] as ScoreNote).tieToNext)
        assertFalse(ScoreTies.hasValidTie(untied, 0))
    }

    @Test
    fun invalidStoredTieDoesNotCountAsActiveTie() {
        val events: List<ScoreEvent> = listOf(
            ScoreNote(60, NoteDuration.QUARTER, startBeat = 0f, tieToNext = true),
            ScoreNote(62, NoteDuration.QUARTER, startBeat = 1f),
        )

        assertFalse(ScoreTies.hasValidTie(events, 0))
        assertNull(ScoreTies.incomingTieSourceIndex(events, 1))
    }
}
