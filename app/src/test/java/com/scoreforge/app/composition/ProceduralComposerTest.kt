package com.scoreforge.app.composition

import com.scoreforge.app.music.MidiExporter
import com.scoreforge.app.music.MidiImporter
import com.scoreforge.app.music.NoteDuration
import com.scoreforge.app.music.ScoreEditHistory
import com.scoreforge.app.music.ScoreEditState
import com.scoreforge.app.music.ScoreKeySignature
import com.scoreforge.app.music.ScoreNote
import com.scoreforge.app.music.ScoreProjectCodec
import com.scoreforge.app.music.ScoreProjectSnapshot
import com.scoreforge.app.music.ScoreRest
import com.scoreforge.app.music.ScoreTempoChange
import com.scoreforge.app.music.ScoreTimeSignature
import com.scoreforge.app.music.ScoreTrack
import com.scoreforge.app.ui.ComposerPreset
import com.scoreforge.app.ui.ComposerPresetStorage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.File
import java.util.concurrent.CancellationException
import kotlin.system.measureNanoTime
import javax.sound.midi.MidiSystem
import javax.sound.midi.ShortMessage

class ProceduralComposerTest {
    private val settings = ComposerSettings(quality = ComposerQuality.QUICK, alternatives = 1)
    private val blank = ScoreProjectSnapshot(emptyList(), bpm = 78)
    private val ensemble = listOf(
        ComposerTarget(ComposerPart(ComposerRole.MELODY), bank = 0, program = 0),
        ComposerTarget(ComposerPart(ComposerRole.ARPEGGIO), bank = 0, program = 0),
        ComposerTarget(ComposerPart(ComposerRole.BASS), bank = 0, program = 32),
    )

    @Test
    fun seededAlternativesAreReproducibleAndDifferent() {
        val work = ComposerScore.prepare(blank, ComposerMode.NEW_PARTS, 1, 16,
            settings.copy(alternatives = 3, quality = ComposerQuality.BALANCED, form = ComposerForm.TERNARY), ensemble)
        val a = ProceduralComposer.generate(work.input)
        val b = ProceduralComposer.generate(work.input)
        assertEquals(a, b)
        assertEquals(3, a.candidates.size)
        assertEquals(3, a.candidates.map { it.parts }.distinct().size)
        assertTrue(a.candidates.zipWithNext().all { (first, second) -> first.metrics.overall >= second.metrics.overall })
        val best = a.candidates.first()
        assertEquals(listOf("A", "B", "A"), best.plan.sections.map(ComposerSection::theme))
        val first = best.plan.phrases.first()
        val reprise = best.plan.phrases.first { it.section.occurrence == 2 }
        assertEquals(first.motif, reprise.motif)
        assertNotEquals(first.variation, reprise.variation)
        assertTrue(best.parts.all(List<ScoreNote>::isNotEmpty))
    }

    @Test
    fun explicitChordsModesAndInversionsStayFixed() {
        val mode = ComposerKey(9, ComposerScale.DORIAN)
        val work = ComposerScore.prepare(blank, ComposerMode.NEW_PARTS, 1, 8, settings.copy(key = mode), ensemble,
            chords = "Am9, D7/F#, -, Gsus4, A7/C#")
        val result = ProceduralComposer.generate(work.input).candidates.single()
        assertEquals(Chord.parse("Am9"), result.harmony[0].chord)
        assertEquals(Chord.parse("D7/F#"), result.harmony[1].chord)
        assertEquals(Chord.parse("Gsus4"), result.harmony[3].chord)
        assertEquals(Chord.parse("A7/C#"), result.harmony[4].chord)
        assertTrue(result.harmony.all { it.key == mode })
        val bassAtMeasureTwo = result.parts[2].first { it.startBeat in 4f..<8f }
        assertEquals(6, pitchClass(bassAtMeasureTwo.midiPitch))
        assertEquals("D7/F♯", result.harmony[1].chord.label)
        expectInvalid { ComposerScore.prepare(blank, ComposerMode.NEW_PARTS, 1, 1, settings, ensemble, chords = "Unicorn") }
        expectInvalid { ComposerScore.prepare(blank, ComposerMode.NEW_PARTS, 1, 1, settings, ensemble, chords = "-, Cm") }
    }

    @Test
    fun accompanimentFitsReferenceAndReportsAmbiguity() {
        val accompaniment = listOf(ComposerTarget(ComposerPart(ComposerRole.CHORDS)))
        val melody = listOf(66, 68, 70, 73, 75, 73, 70, 68, 66, 70, 73, 66).mapIndexed { i, pitch ->
            ScoreNote(pitch, NoteDuration.QUARTER, i.toFloat(), 78)
        }
        val track = ScoreTrack(12, "Written melody", melody)
        val score = blank.copy(events = melody, tracks = listOf(track))
        val related = ComposerScore.prepare(score, ComposerMode.NEW_PARTS, 1, 3, settings.copy(similarity = 1f),
            accompaniment, referenceIds = setOf(12), chords = "Gb, Gb, Gb")
        val result = ProceduralComposer.generate(related.input)
        assertEquals(12, result.context.noteCount)
        assertEquals(78, result.context.averageVelocity)
        assertEquals(6, result.context.keyGuesses.first().key.tonic)
        assertTrue(result.context.keyConfidence > 0f)
        assertTrue(result.context.motif != null)
        assertTrue(result.context.chordGuesses.isNotEmpty())
        assertTrue(result.candidates.single().metrics.context!! > .55f)

        val unlocked = related.input.copy(chordLocks = emptyMap())
        val adapted = ProceduralComposer.generate(unlocked).candidates.single()
        val unconditioned = ProceduralComposer.generate(
            unlocked.copy(settings = unlocked.settings.copy(similarity = 0f)),
        ).candidates.single()
        assertTrue(adapted.metrics.context!! > unconditioned.metrics.context!! + .12f)
        assertTrue(adapted.harmony.all { it.key.tonic == 6 })

        val sparse = score.copy(tracks = listOf(track.copy(events = melody.take(2))))
        val uncertain = ComposerScore.prepare(sparse, ComposerMode.NEW_PARTS, 1, 2, settings, accompaniment, setOf(12))
        assertEquals(0f, ProceduralComposer.generate(uncertain.input).context.keyConfidence, 0f)
        assertEquals(melody, score.tracks.single().events)
    }

    @Test
    fun mixedMeterAndExplicitKeyMapsFollowTheEditorAndPreviewRebasesTempo() {
        val meters = listOf(ScoreTimeSignature(0f, 4, 4), ScoreTimeSignature(8f, 6, 8), ScoreTimeSignature(14f, 5, 4))
        val tempos = listOf(ScoreTempoChange(0f, 92), ScoreTempoChange(5f, 104), ScoreTempoChange(10f, 67))
        val keys = listOf(ScoreKeySignature(0f, -2), ScoreKeySignature(8f, 2, minor = true))
        val score = blank.copy(timeSignatures = meters, tempoChanges = tempos, keySignatures = keys)
        val work = ComposerScore.prepare(score, ComposerMode.NEW_PARTS, 2, 4, settings, ensemble)
        val candidate = ProceduralComposer.generate(work.input).candidates.single()
        assertEquals(listOf(4f, 3f, 3f, 5f), work.input.bars.map(ComposerBar::length))
        assertEquals(listOf(10, 11, 11, 11), candidate.harmony.map { it.key.tonic })
        val audition = ComposerScore.audition(work, candidate, includeReferences = false)
        assertEquals(listOf(0f, 1f, 6f), audition.tempo.map(ScoreTempoChange::startBeat))
        assertEquals(listOf(92, 104, 67), audition.tempo.map(ScoreTempoChange::bpm))
        assertEquals(listOf(0f, 4f, 10f), audition.meters.map(ScoreTimeSignature::startBeat))
        assertEquals(15f, audition.length, 0f)
        assertTrue(audition.tracks.flatMap(ScoreTrack::notes).all { it.startBeat >= 0f })
        val short = ComposerScore.audition(work, candidate, false, throughMeasure = 2)
        assertEquals(4f, short.length, 0f)
        assertTrue(short.tracks.flatMap(ScoreTrack::notes).none { it.startBeat + it.effectiveBeats > short.length })
        val timed = ComposerScore.audition(work, candidate, false, maxSeconds = 2.0)
        assertTrue(com.scoreforge.app.music.ScoreTempos.secondsAtBeat(timed.tempo, timed.length) <= 2.0)
        assertTrue(timed.tracks.flatMap(ScoreTrack::notes).none { it.startBeat + it.effectiveBeats > timed.length })
    }

    @Test
    fun targetedEditsRespectLockedNotesMeasuresTiesAndUnrelatedTracks() {
        val first = ScoreNote(64, NoteDuration.QUARTER, 0f)
        val tie1 = ScoreNote(60, NoteDuration.QUARTER, 7f, tieToNext = true)
        val tie2 = ScoreNote(60, NoteDuration.HALF, 8f)
        val locked = ScoreNote(67, NoteDuration.QUARTER, 12f)
        val replaceable = ScoreNote(34, NoteDuration.QUARTER, 16f)
        val outside = ScoreNote(83, NoteDuration.QUARTER, 28f)
        val events = listOf(first, tie1, tie2, locked, replaceable, outside)
        val target = ScoreTrack(7, "Target", events, volume = 74, pan = -3, presetBank = 413, presetProgram = 5)
        val other = ScoreTrack(8, "Outside", listOf(ScoreNote(80, NoteDuration.HALF, 16f)), muted = true)
        val base = blank.copy(events = events, tracks = listOf(target, other))
        val targetRole = ComposerTarget(ComposerPart(ComposerRole.MELODY), trackId = 7)
        val protection = ComposerProtection(trackIds = setOf(8), measures = setOf(4), events = mapOf(7 to setOf(0)))
        val work = ComposerScore.prepare(base, ComposerMode.REPLACE, 1, 5, settings, listOf(targetRole), protection = protection)
        assertEquals(listOf(setOf(5)), work.input.writableBars)
        val candidate = ProceduralComposer.generate(work.input).candidates.single()
        assertEquals(events, base.tracks.first().events)
        val applied = ComposerScore.accept(base, work, candidate)
        assertEquals(other, applied.tracks[1])
        assertEquals(target.copy(events = target.events - replaceable + candidate.parts.single()), applied.tracks.first())
        assertTrue(candidate.parts.single().all { it.startBeat in 16f..<20f })
        assertTrue(tie1 in applied.events && tie2 in applied.events)
        val history = ScoreEditHistory()
        val before = ScoreEditState(base.events, target.cursorBeat, base.tracks, 0)
        history.recordBeforeChange(before)
        assertEquals(before.frozen(), history.undo(applied))
        assertEquals(applied.frozen(), history.redo(before))
        expectInvalid { ComposerScore.prepare(base, ComposerMode.REPLACE, 1, 5, settings,
            listOf(targetRole.copy(trackId = 8)), protection = protection) }
        expectInvalid { ComposerScore.accept(base.copy(projectName = "Another score"), work, candidate) }
        expectInvalid { ComposerScore.accept(base.copy(tempoChanges = listOf(ScoreTempoChange(0f, 50))), work, candidate) }
    }

    @Test
    fun fillAndContinuationNeverReplaceExistingNotesOrWrittenRests() {
        val written = listOf(ScoreNote(62, NoteDuration.HALF, 0f), ScoreRest(NoteDuration.WHOLE, 8f))
        val track = ScoreTrack(1, "Sketch", written)
        val source = blank.copy(events = written, tracks = listOf(track))
        val target = ComposerTarget(ComposerPart(ComposerRole.MELODY), trackId = 1)
        val fill = ComposerScore.prepare(source, ComposerMode.FILL, 1, 3, settings, listOf(target))
        assertEquals(setOf(2), fill.input.writableBars.single())
        val fillCandidate = ProceduralComposer.generate(fill.input).candidates.single()
        val filled = ComposerScore.accept(source, fill, fillCandidate)
        assertTrue(filled.events.containsAll(written))
        assertTrue(fillCandidate.parts.single().all { it.startBeat in 4f..<8f })
        val continuation = ComposerScore.prepare(source, ComposerMode.CONTINUE, 1, 3, settings, listOf(target), setOf(1))
        assertEquals(4, continuation.input.bars.first().number)
        val extended = ComposerScore.accept(source, continuation, ProceduralComposer.generate(continuation.input).candidates.single())
        assertTrue(extended.events.containsAll(written))
        assertTrue(extended.events.drop(written.size).all { it.startBeat >= 12f })
        assertEquals(setOf(2, 4, 5, 6), ComposerScore.measureRange("2, 4–6", 1, 9))
    }

    @Test
    fun selectiveAcceptanceAndNativeProjectMidiRoundTrip() {
        val base = blank.copy(tempoChanges = listOf(ScoreTempoChange(0f, 78), ScoreTempoChange(4f, 92)),
            keySignatures = listOf(ScoreKeySignature(0f, -3)))
        val parts = ensemble + ComposerTarget(ComposerPart(ComposerRole.PERCUSSION), bank = 128, program = 0)
        val work = ComposerScore.prepare(base, ComposerMode.NEW_PARTS, 1, 8, settings, parts)
        val candidate = ProceduralComposer.generate(work.input).candidates.single()
        val edit = ComposerScore.accept(base, work, candidate, parts = setOf(0, 3), measures = setOf(2, 3))
        assertEquals(3, edit.tracks.size)
        assertEquals(base.tracks.first(), edit.tracks.first())
        assertEquals(listOf("Melody", "Percussion"), edit.tracks.drop(1).map(ScoreTrack::name))
        assertTrue(edit.tracks.drop(1).flatMap(ScoreTrack::notes).all { it.startBeat in 4f..<12f })
        val snapshot = base.copy(events = edit.events, cursorBeat = edit.cursorBeat, tracks = edit.tracks, activeTrackIndex = edit.activeTrackIndex)
        val decoded = checkNotNull(ScoreProjectCodec.decode(ScoreProjectCodec.encode(snapshot)))
        assertEquals(snapshot.effectiveTracks(), decoded.effectiveTracks())
        val midi = MidiExporter.export(decoded)
        val midiImport = MidiImporter.import(midi.bytes)
        assertEquals(midi.exportedNoteCount, midiImport.importedNoteCount)
        val sequence = MidiSystem.getSequence(ByteArrayInputStream(midi.bytes))
        for (midiTrack in sequence.tracks) {
            val sounding = Array(16) { IntArray(128) }
            for (i in 0 until midiTrack.size()) {
                val message = midiTrack[i].message as? ShortMessage ?: continue
                val current = sounding[message.channel]
                if (message.command == ShortMessage.NOTE_ON && message.data2 > 0) current[message.data1]++
                else if (message.command == ShortMessage.NOTE_OFF || message.command == ShortMessage.NOTE_ON) {
                    assertTrue(current[message.data1] > 0)
                    current[message.data1]--
                }
            }
            assertTrue(sounding.all { channel -> channel.all { it == 0 } })
        }
        assertEquals(snapshot.effectiveTempoChanges(), midiImport.snapshot.effectiveTempoChanges())
        assertEquals(128, midiImport.snapshot.tracks.last().presetBank)
    }

    @Test
    fun cancellationIsCooperativeAndDoesNotWriteToTheScore() {
        val work = ComposerScore.prepare(blank, ComposerMode.NEW_PARTS, 1, 120,
            settings.copy(quality = ComposerQuality.MAXIMUM, alternatives = 4), ensemble)
        var checkpoints = 0
        val progress = mutableListOf<ComposerProgress>()
        try {
            ProceduralComposer.generate(work.input, checkpoint = { if (++checkpoints == 735) throw CancellationException() },
                progress = { progress += it })
            fail("The generation should have stopped at the cancellation checkpoint")
        } catch (_: CancellationException) {
            assertEquals(735, checkpoints)
        }
        assertFalse(progress.last().completed == progress.last().total)
        assertTrue(blank.tracks.single().events.isEmpty())
    }

    @Test
    fun styleDensityAndExpressionControlsChangeTheMusic() {
        fun music(custom: ComposerSettings): ComposerCandidate {
            val work = ComposerScore.prepare(blank, ComposerMode.NEW_PARTS, 1, 16, custom, ensemble)
            return ProceduralComposer.generate(work.input).candidates.single()
        }
        val sparse = music(settings.copy(style = ComposerStyle.AMBIENT, density = .12f, expression = 0f))
        val dense = music(settings.copy(style = ComposerStyle.CHIPTUNE, density = .88f))
        assertTrue(dense.parts[0].size > sparse.parts[0].size * 2)
        assertNotEquals(sparse.harmony.map { it.chord }, dense.harmony.map { it.chord })
        val slowHarmony = music(settings.copy(harmonicRhythm = .05f))
        val fastHarmony = music(settings.copy(harmonicRhythm = .95f))
        fun changes(candidate: ComposerCandidate): Int =
            candidate.harmony.zipWithNext().count { (a, b) -> a.last.root != b.chord.root } +
                candidate.harmony.count { it.secondChord != null }
        assertTrue(changes(fastHarmony) > changes(slowHarmony))
        val gentle = music(settings.copy(expression = 0f))
        val shaped = music(settings.copy(expression = 1f))
        assertEquals(gentle.parts[0].map(ScoreNote::startBeat), shaped.parts[0].map(ScoreNote::startBeat))
        assertNotEquals(gentle.parts[0].map(ScoreNote::velocity), shaped.parts[0].map(ScoreNote::velocity))
    }

    @Test
    fun portablePresetRoundTripAndValidation() {
        val preset = ComposerPreset("Lakeside at dusk", settings.copy(form = ComposerForm.CUSTOM,
            customSections = listOf("A", "B", "A"), secondaryMood = ComposerMood.DREAMLIKE, moodBlend = .6f,
            key = ComposerKey(4, ComposerScale.CUSTOM, listOf(0, 2, 3, 7, 10))), 15, "Em9, Cmaj7/E, -",
            ensemble.map(ComposerTarget::part))
        assertEquals(preset, ComposerPresetStorage.decode(ComposerPresetStorage.encode(preset)))
        expectInvalid { ComposerPresetStorage.decode("format=wrong") }
        expectInvalid { ComposerPresetStorage.decode(ComposerPresetStorage.encode(preset).replace("parts=3", "parts=500")) }
    }

    @Test
    fun batchSeedsAndLongFormStayWithinWritableBounds() {
        val styles = ComposerStyle.entries
        val roles = ComposerRole.entries
        var generated = 0
        var notes = 0
        val elapsed = measureNanoTime {
            for (i in 0 until 216) {
                val (numerator, denominator) = listOf(4 to 4, 3 to 4, 6 to 8, 5 to 4, 7 to 8, 11 to 16)[i % 6]
                val key = ComposerKey(i % 12, ComposerScale.entries.filter { it != ComposerScale.CUSTOM }.let { it[i % it.size] })
                val music = blank.copy(timeSignatures = listOf(ScoreTimeSignature(0f, numerator, denominator)))
                val form = ComposerForm.entries.filter { it != ComposerForm.CUSTOM }[(i / 5) % 9]
                val custom = settings.copy(style = styles[i % styles.size], seed = i * 269 + 1,
                    mood = ComposerMood.entries[i % ComposerMood.entries.size], key = key, form = form,
                    complexity = (i % 11) / 10f, density = ((i + 3) % 11) / 10f)
                val targets = listOf(ensemble[0], ComposerTarget(ComposerPart(roles[i % roles.size])))
                val work = ComposerScore.prepare(music, ComposerMode.NEW_PARTS, 1, 5 + i % 12, custom, targets)
                val result = ProceduralComposer.generate(work.input).candidates.single()
                generated++
                notes += result.parts.sumOf { it.size }
                assertMusic(work, result)
            }
        }
        val longSettings = settings.copy(quality = ComposerQuality.MAXIMUM, form = ComposerForm.THROUGH,
            variation = .82f, complexity = .74f, alternatives = 2)
        val longWork = ComposerScore.prepare(blank, ComposerMode.NEW_PARTS, 1, 160, longSettings, ensemble)
        lateinit var long: ComposerResult
        val longTime = measureNanoTime { long = ProceduralComposer.generate(longWork.input) }
        assertEquals(6, long.candidates.first().plan.sections.size)
        assertEquals(2, long.candidates.size)
        long.candidates.forEach { assertMusic(longWork, it) }
        println("Composer batch: $generated candidates / $notes written notes / ${elapsed / 1_000_000} ms. " +
            "160-measure Maximum × 2: ${longTime / 1_000_000} ms.")
        val unusual = ComposerScore.prepare(blank, ComposerMode.NEW_PARTS, 1, 4, settings,
            listOf(ComposerTarget(ComposerPart(ComposerRole.MELODY, 117..117), bank = 413, program = 22)))
        val candidate = ProceduralComposer.generate(unusual.input).candidates.single()
        assertTrue(candidate.parts.single().all { it.midiPitch == 117 })
        assertEquals(413, ComposerScore.accept(blank, unusual, candidate).tracks.last().presetBank)
    }

    @Test
    fun loopPlanAndQualityExperiment() {
        val timings = mutableListOf<String>()
        for (quality in ComposerQuality.entries) {
            var score = 0f
            var revisions = 0
            val duration = measureNanoTime {
                repeat(8) { index ->
                    val work = ComposerScore.prepare(blank, ComposerMode.NEW_PARTS, 1, 16, settings.copy(
                        quality = quality, form = ComposerForm.LOOP, seed = index + 111, variation = .64f), ensemble)
                    val result = ProceduralComposer.generate(work.input).candidates.single()
                    assertEquals(Cadence.LOOP, result.plan.phrases.last().cadence)
                    assertMusic(work, result)
                    assertTrue(result.parts[0].last().startBeat + result.parts[0].last().effectiveBeats <= 63.5f)
                    score += result.metrics.overall
                    revisions += result.revisedPhrases
                }
            }
            timings += "${quality.label}: mean=${score / 8}, ms=${duration / 1_000_000}, revisions=$revisions"
        }
        println("Composer quality experiment, 8 seeds each · ${timings.joinToString(" · ")}")
    }

    @Test
    fun writeRepresentativeExamplesWhenRequested() {
        val directory = System.getenv("SCOREFORGE_COMPOSER_EXAMPLES")?.let(::File) ?: return
        check(directory.isDirectory || directory.mkdirs())
        val examples = listOf(
            Triple("stillwater", settings.copy(style = ComposerStyle.EXPLORATION, quality = ComposerQuality.HIGH,
                form = ComposerForm.TERNARY, seed = 5531, alternatives = 3, complexity = .47f), ensemble),
            Triple("lantern-route", settings.copy(style = ComposerStyle.CHIPTUNE, quality = ComposerQuality.BALANCED,
                mood = ComposerMood.HOPEFUL, form = ComposerForm.LOOP, seed = 2424, density = .64f, alternatives = 3),
                listOf(ComposerTarget(ComposerPart(ComposerRole.MELODY), bank = 0, program = 80),
                    ComposerTarget(ComposerPart(ComposerRole.BASS), bank = 0, program = 81),
                    ComposerTarget(ComposerPart(ComposerRole.PERCUSSION), bank = 128, program = 0))),
        )
        for ((name, options, targets) in examples) {
            val source = blank.copy(projectName = if (name == "stillwater") "Stillwater" else "Lantern Route",
                tempoChanges = listOf(ScoreTempoChange(0f, if (name == "stillwater") 76 else 136)))
            val work = ComposerScore.prepare(source, ComposerMode.NEW_PARTS, 1, 16, options, targets)
            val candidate = ProceduralComposer.generate(work.input).candidates.first()
            val edit = ComposerScore.accept(source, work, candidate)
            val generated = edit.tracks.filter { it.notes.isNotEmpty() }
            val snapshot = source.copy(events = generated.first().events, tracks = generated, activeTrackIndex = 0,
                cursorBeat = generated.first().cursorBeat)
            File(directory, "$name.sfp").writeText(ScoreProjectCodec.encode(snapshot))
            File(directory, "$name.mid").writeBytes(MidiExporter.export(snapshot).bytes)
        }
    }

    private fun assertMusic(work: ComposerScore.Work, candidate: ComposerCandidate) {
        assertTrue(candidate.metrics.overall in 0f..1f)
        assertEquals(work.input.bars.size, candidate.harmony.size)
        for ((index, notes) in candidate.parts.withIndex()) {
            val part = work.targets[index].part
            assertTrue(notes.zipWithNext().all { (a, b) -> a.startBeat <= b.startBeat })
            for (note in notes) {
                assertTrue(note.midiPitch in part.range && note.velocity in 1..127)
                assertTrue(note.startBeat.isFinite() && note.effectiveBeats > 0)
                assertTrue(work.input.bars.any { it.number in work.input.writableBars[index] &&
                    note.startBeat >= it.start && note.startBeat + note.effectiveBeats <= it.end + .0001f })
            }
            val boundaries = notes.flatMap { listOf(it.startBeat to 1, (it.startBeat + it.effectiveBeats) to -1) }
                .sortedWith(compareBy<Pair<Float, Int>> { it.first }.thenBy { it.second })
            var sounding = 0
            for ((_, change) in boundaries) {
                sounding += change
                assertTrue(sounding in 0..part.role.maxPolyphony)
            }
            assertEquals(0, sounding)
        }
    }

    private fun expectInvalid(action: () -> Unit) {
        try {
            action()
            fail("Expected a rejected generation request")
        } catch (_: IllegalArgumentException) {
            // A rejected request leaves the live score intact.
        }
    }
}
