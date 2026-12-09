package com.scoreforge.app.music

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import javax.sound.midi.MetaMessage
import javax.sound.midi.MidiEvent
import javax.sound.midi.MidiSystem
import javax.sound.midi.Sequence
import javax.sound.midi.ShortMessage

class MidiImporterTripletsTest {
    @Test
    fun recognizesHumanizedTripletsAlongsideASustainedVoice() {
        val source = midi(
            Attack(48, 10, 340), Attack(53, 370, 665), Attack(50, 694, 1001),
            Attack(76, 10, 1920), Attack(65, 1920, 2400), Attack(67, 2400, 2880),
        )
        val result = MidiImporter.import(source)
        val notes = result.snapshot.tracks.single().notes
        val triplets = notes.filter { it.tripletGroupStart != null }
        assertEquals(6, result.importedNoteCount)
        assertTripletOf(triplets, 0f)
        val upper = notes.first { it.midiPitch == 76 }
        assertNull(upper.tripletSlot)
        assertEquals(2f, upper.effectiveBeats, .0001f)
        assertTrue(result.warnings.any { it.contains("Imported 3 notes as eighth-note triplets") })

        for (note in triplets) {
            val playbackEnd = ScoreArticulations.playbackEndBeat(notes, notes.indexOf(note))
            assertEquals(1f / 3f, playbackEnd - note.startBeat, .0001f)
        }
    }

    @Test
    fun distinguishesStraightSixteenthsSwingAndTernaryRhythms() {
        val source = midi(
            Attack(65, 10, 215), Attack(66, 260, 485), Attack(67, 500, 710), Attack(68, 731, 930),
            Attack(74, 963, 1515), Attack(76, 1603, 1880),
            Attack(55, 1924, 2220), Attack(57, 2240, 2540), Attack(61, 2564, 2860),
        )
        val notes = MidiImporter.import(source).snapshot.tracks.single().notes
        assertEquals(9, notes.size)
        assertEquals(listOf(0f, .25f, .5f, .75f), notes.take(4).map { it.startBeat })
        assertFalse(notes.take(6).any { it.tripletSlot != null })
        assertTripletOf(notes.drop(6), 2f)
    }

    @Test
    fun detectsHalfBeatStartInCompoundMeterWithoutRelabelingStraightEighths() {
        val source = midi(
            Attack(55, 0, 460), Attack(57, 480, 940), Attack(58, 960, 1430),
            Attack(60, 1440, 1730), Attack(64, 1760, 2060), Attack(62, 2080, 2380),
            meter = 6 to 8,
        )
        val notes = MidiImporter.import(source).snapshot.tracks.single().notes
        assertFalse(notes.take(3).any { it.tripletSlot != null })
        assertTripletOf(notes.drop(3), 1.5f)
    }

    @Test
    fun importsAnEighthTripletRestWithStraightQuartersInTheSameTrack() {
        val source = midi(
            Attack(48, 0, 960), Attack(73, 320, 640), Attack(76, 640, 960),
            Attack(50, 960, 1920), Attack(75, 960, 1280), Attack(78, 1600, 1920),
            Attack(52, 1920, 2880), Attack(77, 1920, 2240), Attack(80, 2240, 2560),
        )
        val result = MidiImporter.import(source)
        val notes = result.snapshot.tracks.single().notes
        val groups = ScoreTriplets.groups(notes)
        assertEquals(9, result.importedNoteCount)
        assertEquals(3, groups.size)
        groups.forEachIndexed { measure, group -> assertEquals(measure.toFloat(), group.startBeat, .0001f) }
        assertEquals(listOf(listOf(0), listOf(1), listOf(2)), groups.map { it.restSlots })
        assertTrue(groups.all { it.duration == NoteDuration.EIGHTH })
        assertTrue(notes.filter { it.midiPitch < 60 }.all { it.tripletSlot == null && it.effectiveBeats == 1f })
        for (group in groups) for (note in group.notes) {
            assertEquals(group.startBeat + checkNotNull(note.tripletSlot) / 3f, note.startBeat, .0001f)
            assertEquals(1f / 3f, note.effectiveBeats, .0001f)
        }
    }

    @Test
    fun quarterTripletsWithAndWithoutRestsKeepTimingThroughExportAndProjectStorage() {
        val source = midi(
            Attack(48, 0, 1920), Attack(61, 0, 640), Attack(63, 640, 1280), Attack(65, 1280, 1920),
            Attack(50, 1920, 2880), Attack(52, 2880, 3840), Attack(62, 2560, 3200), Attack(64, 3200, 3840),
        )
        val imported = MidiImporter.import(source)
        val snapshot = imported.snapshot
        assertTrue(imported.warnings.any { it.contains("Imported 5 notes as quarter-note triplets") })
        val notes = snapshot.tracks.single().notes
        val groups = ScoreTriplets.groups(notes)
        assertEquals(listOf(0f, 2f), groups.map { it.startBeat })
        assertEquals(listOf(emptyList<Int>(), listOf(0)), groups.map { it.restSlots })
        for (group in groups) for (note in group.notes) {
            assertEquals(NoteDuration.QUARTER, note.duration)
            assertEquals(group.startBeat + checkNotNull(note.tripletSlot) * 2f / 3f, note.startBeat, .0001f)
            assertEquals(2f / 3f, note.effectiveBeats, .0001f)
            assertEquals(note.startBeat + 2f / 3f,
                ScoreArticulations.playbackEndBeat(notes, notes.indexOf(note)), .0001f)
        }
        val saved = checkNotNull(ScoreProjectCodec.decode(ScoreProjectCodec.encode(snapshot)))
        assertEquals(notes, saved.tracks.single().notes)
        val reopened = MidiImporter.import(MidiExporter.export(saved).bytes)
        assertEquals(notes, reopened.snapshot.tracks.single().notes)
        val moved = groups.last().notes.first()
        val newStart = ScoreTriplets.snapNoteStart(moved, 5.31f, 8f)
        assertEquals(4f + 4f / 3f, newStart, .0001f)
        assertEquals(2, ScoreTriplets.slotAtNewStart(moved, newStart))
    }

    @Test
    fun ambiguousOverlappingAttackKeepsOriginalSnapPolicyWithoutDroppingNotes() {
        val source = midi(
            Attack(52, 0, 290), Attack(48, 320, 460), Attack(49, 640, 940),
            Attack(48, 480, 630),
        )
        val result = MidiImporter.import(source)
        assertEquals(4, result.importedNoteCount)
        assertTrue(result.snapshot.tracks.single().notes.none { it.tripletSlot != null })
    }

    @Test
    fun tripletsSurviveProjectStorageMidiExportAndMeasureCopy() {
        val input = midi(Attack(56, 0, 320), Attack(53, 320, 640), Attack(54, 640, 960))
        val snapshot = MidiImporter.import(input).snapshot
        val clip = ScoreMeasureEdits.copyMeasure(snapshot.events, snapshot.timeSignatures, 0f)
        val pasted = ScoreMeasureEdits.pasteReplace(snapshot.events, snapshot.timeSignatures, 4f, clip)
            .filterIsInstance<ScoreNote>()
        assertTripletOf(pasted.drop(3), 4f)
        val decoded = checkNotNull(ScoreProjectCodec.decode(ScoreProjectCodec.encode(snapshot)))
        assertEquals(snapshot.tracks.single().notes, decoded.tracks.single().notes)
        val midiAgain = MidiImporter.import(MidiExporter.export(decoded).bytes)
        assertTripletOf(midiAgain.snapshot.tracks.single().notes, 0f)
    }

    @Test
    fun movingATripletNoteUsesThirdsAndUpdatesItsPositionInTheGroup() {
        val origin = ScoreNote(60, NoteDuration.EIGHTH, 2f + 1f / 3f, tripletSlot = 1)
        val start = ScoreTriplets.snapNoteStart(origin, 3.71f, 8f)
        assertEquals(3f + 2f / 3f, start, .0001f)
        val moved = origin.copy(startBeat = start, tripletSlot = ScoreTriplets.slotAtNewStart(origin, start))
        assertEquals(3f, moved.tripletGroupStart!!, .0001f)
        assertEquals(2, moved.tripletSlot)
        assertEquals(1f / 3f, moved.effectiveBeats, .0001f)
    }

    @Test
    fun staffGroupsUseTripletSlotsAndKeepSimultaneousStraightNotesSeparate() {
        val origin = 4.5f
        val note = ScoreNote(55, NoteDuration.EIGHTH, origin, tripletSlot = 0)
        val chordTone = note.copy(midiPitch = 59)
        val third = note.copy(startBeat = origin + 2f / 3f, tripletSlot = 2)
        val straight = ScoreNote(74, NoteDuration.HALF, origin)
        val following = note.copy(startBeat = origin + 1f)
        val groups = ScoreTriplets.groups(listOf(note, straight, third, chordTone, following))
        assertEquals(2, groups.size)
        assertEquals(origin, groups.first().startBeat, .0001f)
        assertEquals(setOf(note, chordTone, third), groups.first().notes.toSet())
        assertEquals(listOf(following), groups.last().notes)
    }

    private fun assertTripletOf(notes: List<ScoreNote>, start: Float) {
        assertEquals(3, notes.size)
        assertEquals(listOf(0, 1, 2), notes.map(ScoreNote::tripletSlot))
        for ((i, note) in notes.withIndex()) {
            assertEquals(NoteDuration.EIGHTH, note.duration)
            assertEquals(start + i / 3f, note.startBeat, .0001f)
            assertEquals(1f / 3f, note.effectiveBeats, .0001f)
        }
    }

    private data class Attack(val pitch: Int, val on: Long, val off: Long)

    private fun midi(vararg attacks: Attack, meter: Pair<Int, Int> = 4 to 4): ByteArray {
        val sequence = Sequence(Sequence.PPQ, 960)
        val track = sequence.createTrack()
        val denominatorPower = Integer.numberOfTrailingZeros(meter.second)
        val meterData = byteArrayOf(meter.first.toByte(), denominatorPower.toByte(), 24, 8)
        track.add(MidiEvent(MetaMessage(0x58, meterData, meterData.size), 0))
        for (attack in attacks) {
            track.add(MidiEvent(ShortMessage(ShortMessage.NOTE_ON, 0, attack.pitch, 90), attack.on))
            track.add(MidiEvent(ShortMessage(ShortMessage.NOTE_OFF, 0, attack.pitch, 0), attack.off))
        }
        return ByteArrayOutputStream().also { MidiSystem.write(sequence, 0, it) }.toByteArray()
    }
}
