package com.scoreforge.app.music

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MidiTrackTransferTest {
    private val original = ScoreTrack(4, "Original", listOf(ScoreNote(48, NoteDuration.QUARTER)))
    private val lead = ScoreTrack(4, "Lead", listOf(
        ScoreNote(60, NoteDuration.HALF, 0f, tieToNext = true),
        ScoreNote(60, NoteDuration.EIGHTH, 2f),
    ), presetBank = 0, presetProgram = 80, volume = 88, pan = 12)
    private val bass = ScoreTrack(9, "Bass", listOf(ScoreNote(36, NoteDuration.QUARTER)))
    private val destination = ScoreProjectSnapshot(
        events = original.events, tracks = listOf(original), bpm = 120, projectName = "Original project",
    )
    private val source = ScoreProjectSnapshot(
        events = lead.events, tracks = listOf(lead, bass), bpm = 60, projectName = "Source",
    )

    @Test
    fun appendSelectedTrackKeepsOriginalAndAssignsFreshId() {
        val result = MidiTrackTransfer.append(destination, source, setOf(4)).snapshot
        assertEquals(listOf(4, 5), result.tracks.map { it.id })
        assertEquals(original, result.tracks.first())
        assertEquals(lead.events, result.tracks.last().events)
        assertEquals(80, result.tracks.last().presetProgram)
        assertEquals(88, result.tracks.last().volume)
        assertEquals(12, result.tracks.last().pan)
        assertEquals(1, result.activeTrackIndex)
        assertEquals("Original project", result.projectName)
        assertEquals(destination.effectiveTempoChanges(), result.effectiveTempoChanges())
        val reopened = requireNotNull(ScoreProjectCodec.decode(ScoreProjectCodec.encode(result)))
        // The existing project codec restores editing cursors at or after the
        // end of written music. Import intentionally starts the new cursor at zero.
        assertEquals(0f, result.tracks.last().cursorBeat, 0.001f)
        val expectedTracks = result.effectiveTracks().map { track ->
            track.copy(cursorBeat = maxOf(track.cursorBeat, ScoreTimeline.endBeat(track.events)))
        }
        assertEquals(expectedTracks, reopened.effectiveTracks())
        assertEquals(result.activeTrackIndex, reopened.activeTrackIndex)
        assertEquals(result.effectiveTempoChanges(), reopened.effectiveTempoChanges())
        assertEquals(result.projectName, reopened.projectName)
    }

    @Test
    fun preserveSecondsRetimesWholeTieChain() {
        val result = MidiTrackTransfer.append(destination, source, setOf(4), TrackImportTiming.PRESERVE_SECONDS)
        val notes = result.snapshot.tracks.last().notes
        assertEquals(5f, ScoreTies.chainEndBeat(notes, 0), 0.001f)
        assertEquals(1, notes.indices.count { !ScoreTies.isContinuation(notes, it) })
        assertTrue(result.warnings.any { it.contains("rounded") })
        assertEquals(original, result.snapshot.tracks.first())
    }

    @Test
    fun replacingTempoCanBeUndoneAndRedoneWithTracks() {
        val result = MidiTrackTransfer.append(destination, source, setOf(4, 9), TrackImportTiming.USE_IMPORTED_TEMPO)
        assertEquals(60, result.snapshot.bpm)
        assertEquals(3, result.snapshot.tracks.size)
        assertTrue(result.warnings.any { it.contains("existing tracks") })
        fun state(snapshot: ScoreProjectSnapshot) = ScoreEditState(
            events = snapshot.events, cursorBeat = snapshot.cursorBeat,
            tracks = snapshot.tracks, activeTrackIndex = snapshot.activeTrackIndex,
            tempoChanges = snapshot.effectiveTempoChanges(),
        )
        val history = ScoreEditHistory()
        val before = state(destination)
        val after = state(result.snapshot)
        history.recordBeforeChange(before)
        assertEquals(before.frozen(), history.undo(after))
        assertEquals(after.frozen(), history.redo(before))
    }

    @Test
    fun exportSubsetKeepsTempoAndNotes() {
        val selected = MidiTrackTransfer.subset(source, setOf(4))
        val exported = MidiExporter.export(selected)
        assertEquals(1, exported.exportedTrackCount)
        assertEquals(1, exported.exportedNoteCount)
        val reopened = MidiImporter.import(exported.bytes).snapshot
        assertEquals(60, reopened.bpm)
        assertEquals("Lead", reopened.tracks.single().name)
        assertEquals(2.5f, ScoreTies.chainEndBeat(reopened.tracks.single().notes, 0), 0.001f)
    }

    @Test
    fun exceedingTrackLimitFailsWithoutChangingDestination() {
        val full = destination.copy(tracks = (1..ScoreTracks.MAX_TRACKS).map { original.copy(id = it) })
        val result = runCatching { MidiTrackTransfer.append(full, source, setOf(4)) }
        assertTrue(result.isFailure)
        assertEquals(ScoreTracks.MAX_TRACKS, full.tracks.size)
    }
}
