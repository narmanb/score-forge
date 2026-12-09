package com.scoreforge.app.composition

import com.scoreforge.app.music.MidiExporter
import com.scoreforge.app.music.NoteDuration
import com.scoreforge.app.music.ScoreNote
import com.scoreforge.app.music.ScoreProjectCodec
import com.scoreforge.app.music.ScoreProjectSnapshot
import com.scoreforge.app.music.ScoreTempoChange
import com.scoreforge.app.music.ScoreTrack
import org.junit.Test
import java.io.File
import kotlin.math.abs

/** The same original scores and measurements can run against a previous Composer revision. */
class ComposerListeningTest {
    private val cMajor = ComposerKey(0, ComposerScale.MAJOR)
    private val settings = ComposerSettings(key = cMajor, quality = ComposerQuality.BALANCED,
        alternatives = 1, phraseBars = 4, form = ComposerForm.CUSTOM, customSections = listOf("A"))

    @Test
    fun sampleShortPhrasesAndWrittenMelody() {
        val output = System.getenv("SCOREFORGE_LISTENING_FIXTURES")?.let(::File) ?: return
        check(output.isDirectory || output.mkdirs())
        val seed = 5531
        var matchingRhythm = 0
        var supportedAnswers = 0
        var lengthContrast = 0.0
        var melodyCoverage = 0.0
        var correctPivots = 0
        var voicingMotion = 0.0
        val runCount = 24
        repeat(runCount) { index ->
            val testSeed = seed + index * 191
            val (original, phraseWork) = exploration(testSeed)
            val phrase = ProceduralComposer.generate(phraseWork.input).candidates.single()
            val question = phrase.parts.first().filter { it.startBeat < 16f && !isTiedContinuation(phrase.parts.first(), it) }
            val answer = phrase.parts.first().filter { it.startBeat >= 16f && !isTiedContinuation(phrase.parts.first(), it) }
            val firstRhythm = question.filter { it.startBeat < 4f }.map(ScoreNote::startBeat)
            val secondRhythm = answer.filter { it.startBeat < 20f }.map { it.startBeat - 16f }
            if (firstRhythm == secondRhythm) matchingRhythm++
            if (pitchClass(question.last().midiPitch) != cMajor.tonic && pitchClass(answer.last().midiPitch) == cMajor.tonic) {
                supportedAnswers++
            }
            lengthContrast += soundingLength(phrase.parts.first(), answer.last()) - soundingLength(phrase.parts.first(), question.last())

            val (written, melodyWork) = writtenMelody(testSeed)
            val accompaniment = ProceduralComposer.generate(melodyWork.input).candidates.single()
            val anchorNotes = written.tracks.first().notes.filter { it.effectiveBeats >= .5f }
            melodyCoverage += anchorNotes.count { note ->
                val frame = accompaniment.harmony[(note.startBeat / 4).toInt()]
                pitchClass(note.midiPitch) in frame.at(note.startBeat).tones
            }.toDouble() / anchorNotes.size
            for (measure in listOf(1, 5)) {
                val chord = accompaniment.harmony[measure]
                if (chord.rootPair() == (5 to 7) && chord.changeAt == measure * 4f + 2f) correctPivots++
            }
            val voices = accompaniment.parts.first().groupBy(ScoreNote::startBeat).values
                .map { attack -> attack.map(ScoreNote::midiPitch).sorted() }
            voicingMotion += voices.zipWithNext { a, b ->
                a.zip(b).map { (from, to) -> abs(to - from) }.average()
            }.average()
            if (index == 0) {
                write(output, "exploration", original, phraseWork, phrase)
                write(output, "written-melody", written, melodyWork, accompaniment)
                println("Written-melody chords: ${accompaniment.harmony.joinToString(" | ") {
                    listOfNotNull(it.chord.label, it.secondChord?.label).joinToString(" → ")
                }}")
            }
        }
        println("Listening fixtures: $runCount repeated seeds. Opening rhythm returns $matchingRhythm/$runCount; " +
            "open question with tonic answer $supportedAnswers/$runCount; answer length contrast ${lengthContrast / runCount} beats; " +
            "written anchor coverage ${melodyCoverage / runCount}; F-to-G pivots $correctPivots/${runCount * 2}; " +
            "mean chord voice movement ${voicingMotion / runCount} semitones.")
    }

    private fun exploration(seed: Int): Pair<ScoreProjectSnapshot, ComposerScore.Work> {
        val base = ScoreProjectSnapshot(emptyList(), bpm = 76, projectName = "Evening Steps")
        val parts = listOf(
            ComposerTarget(ComposerPart(ComposerRole.MELODY), bank = 0, program = 0),
            ComposerTarget(ComposerPart(ComposerRole.ARPEGGIO), bank = 0, program = 0),
            ComposerTarget(ComposerPart(ComposerRole.BASS), bank = 0, program = 32),
        )
        return base to ComposerScore.prepare(base, ComposerMode.NEW_PARTS, 1, 8,
            settings.copy(seed = seed, density = .36f), parts)
    }

    private fun writtenMelody(seed: Int): Pair<ScoreProjectSnapshot, ComposerScore.Work> {
        fun note(pitch: Int, beat: Float, length: NoteDuration, dotted: Boolean = false) =
            ScoreNote(pitch, length, beat, velocity = 77, dotted = dotted)
        val events = listOf(
            note(72, 0f, NoteDuration.QUARTER), note(74, 1f, NoteDuration.SIXTEENTH),
            note(76, 1.25f, NoteDuration.QUARTER, true), note(79, 3f, NoteDuration.QUARTER),
            note(77, 4f, NoteDuration.EIGHTH, true), note(81, 4.75f, NoteDuration.EIGHTH),
            note(84, 5.25f, NoteDuration.EIGHTH, true), note(79, 6f, NoteDuration.EIGHTH, true),
            note(83, 6.75f, NoteDuration.EIGHTH), note(86, 7.25f, NoteDuration.EIGHTH, true),
            note(84, 8f, NoteDuration.HALF), note(81, 10f, NoteDuration.QUARTER), note(79, 11f, NoteDuration.QUARTER),
            note(77, 12f, NoteDuration.QUARTER), note(74, 13f, NoteDuration.HALF),
            note(72, 16f, NoteDuration.QUARTER), note(74, 17f, NoteDuration.SIXTEENTH),
            note(76, 17.25f, NoteDuration.QUARTER, true), note(79, 19f, NoteDuration.QUARTER),
            note(77, 20f, NoteDuration.EIGHTH, true), note(81, 20.75f, NoteDuration.EIGHTH),
            note(84, 21.25f, NoteDuration.EIGHTH, true), note(79, 22f, NoteDuration.EIGHTH, true),
            note(83, 22.75f, NoteDuration.EIGHTH), note(86, 23.25f, NoteDuration.EIGHTH, true),
            note(84, 24f, NoteDuration.QUARTER), note(83, 25f, NoteDuration.QUARTER),
            note(79, 26f, NoteDuration.QUARTER), note(74, 27f, NoteDuration.QUARTER),
            note(72, 28f, NoteDuration.WHOLE),
        )
        val base = ScoreProjectSnapshot(events, projectName = "Window Melody",
            tempoChanges = listOf(ScoreTempoChange(0f, 92)),
            tracks = listOf(ScoreTrack(1, "Written melody", events, presetBank = 0, presetProgram = 0)))
        val targets = listOf(
            ComposerTarget(ComposerPart(ComposerRole.CHORDS), bank = 0, program = 0),
            ComposerTarget(ComposerPart(ComposerRole.BASS), bank = 0, program = 32),
        )
        return base to ComposerScore.prepare(base, ComposerMode.NEW_PARTS, 1, 8,
            settings.copy(style = ComposerStyle.CLASSICAL, seed = seed, harmonicRhythm = .62f, similarity = 1f),
            targets, referenceIds = setOf(1))
    }

    private fun HarmonicBar.rootPair() = chord.root to secondChord?.root

    private fun isTiedContinuation(notes: List<ScoreNote>, note: ScoreNote): Boolean = notes.any {
        it.tieToNext && it.midiPitch == note.midiPitch && abs(it.startBeat + it.effectiveBeats - note.startBeat) < .001f
    }

    private fun soundingLength(notes: List<ScoreNote>, note: ScoreNote): Float {
        var current = note
        var sum = note.effectiveBeats
        while (current.tieToNext) {
            val nextBeat = current.startBeat + current.effectiveBeats
            val next = notes.firstOrNull { it.midiPitch == current.midiPitch && abs(it.startBeat - nextBeat) < .001f } ?: break
            sum += next.effectiveBeats
            current = next
        }
        return sum
    }

    private fun write(directory: File, file: String, base: ScoreProjectSnapshot, work: ComposerScore.Work,
        candidate: ComposerCandidate) {
        val edit = ComposerScore.accept(base, work, candidate)
        val tracks = edit.tracks.filter { it.notes.isNotEmpty() }
        val score = base.copy(events = tracks.first().events, tracks = tracks,
            activeTrackIndex = 0, cursorBeat = tracks.first().cursorBeat)
        File(directory, "$file.sfp").writeText(ScoreProjectCodec.encode(score))
        File(directory, "$file.mid").writeBytes(MidiExporter.export(score).bytes)
    }
}
