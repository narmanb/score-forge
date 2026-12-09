package com.scoreforge.app.composition

import com.scoreforge.app.music.NoteDuration
import com.scoreforge.app.music.ScoreNote
import com.scoreforge.app.music.ScoreTies
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PhraseAccompanimentTest {
    private val cMajor = ComposerKey(0, ComposerScale.MAJOR)
    private val period = ComposerSettings(key = cMajor, alternatives = 1, form = ComposerForm.PERIOD)

    @Test
    fun answeringPhraseRecallsOpeningAndMakesStrongerArrival() {
        val bars = (0..7).map { ComposerBar(it + 1, it * 4f, (it + 1) * 4f, 4, 4) }
        for (form in listOf(ComposerForm.PERIOD, ComposerForm.ARC)) {
            val input = ComposerInput(period.copy(form = form, style = ComposerStyle.CLASSICAL), bars,
                listOf(ComposerPart(ComposerRole.MELODY)))
            val candidate = ProceduralComposer.generate(input).candidates.single()
            val (question, answer) = candidate.plan.phrases
            assertEquals(PhraseFunction.QUESTION, question.function)
            assertEquals(PhraseFunction.ANSWER, answer.function)
            assertEquals(question.motif, answer.motif)
            assertEquals(Cadence.HALF, question.cadence)
            assertEquals(Cadence.AUTHENTIC, answer.cadence)
            assertEquals(7, candidate.harmony[question.end - 1].last.root)
            assertEquals(0, candidate.harmony[answer.end - 1].last.root)

            val noteLine = candidate.parts.single()
            val opening = noteLine.filter { it.startBeat < 4f }.map(ScoreNote::startBeat)
            val reply = noteLine.filter { it.startBeat in 16f..<20f }.map { it.startBeat - 16f }
            assertEquals(opening, reply)
            assertTrue(opening.isNotEmpty())
            val finalQuestion = noteLine.indexOfLast { it.startBeat < 16f }
            val finalAnswer = noteLine.indices.last { noteLine[it].startBeat >= 16f && !ScoreTies.isContinuation(noteLine, it) }
            assertTrue(pitchClass(noteLine[finalQuestion].midiPitch) != 0)
            assertEquals(0, pitchClass(noteLine[finalAnswer].midiPitch))
            val questionDuration = noteLine[finalQuestion].effectiveBeats
            val answerDuration = ScoreTies.chainEndBeat(noteLine, finalAnswer) - noteLine[finalAnswer].startBeat
            assertTrue(answerDuration > questionDuration)
        }
    }

    @Test
    fun twoBarIdeaReturnsWithTheSameRhythmAndCompatiblePitches() {
        val bars = (0..7).map { ComposerBar(it + 1, it * 4f, (it + 1) * 4f, 4, 4) }
        val tonic = checkNotNull(Chord.parse("C"))
        val input = ComposerInput(period.copy(style = ComposerStyle.CLASSICAL, quality = ComposerQuality.HIGH),
            bars, listOf(ComposerPart(ComposerRole.MELODY)),
            chordLocks = listOf(1, 2, 5, 6).associateWith { tonic })
        val candidate = ProceduralComposer.generate(input).candidates.single()
        assertEquals(listOf(2, 2), candidate.plan.phrases.map { it.sharedOpeningBars })
        val notes = candidate.parts.single()
        val opening = notes.filter { it.startBeat < 8f }
        val answer = notes.filter { it.startBeat in 16f..<24f }
        assertTrue(opening.any { it.startBeat >= 4f })
        assertEquals(opening.map { it.startBeat to it.effectiveBeats },
            answer.map { (it.startBeat - 16f) to it.effectiveBeats })
        assertTrue(opening.zip(answer).count { (a, b) -> a.midiPitch == b.midiPitch } >= opening.size * .75)
        assertEquals(7, candidate.harmony[3].last.root)
        assertEquals(0, candidate.harmony[7].last.root)
    }

    @Test
    fun openingAdaptsWhenTheSecondMeasureHasADifferentMeter() {
        val lengths = listOf(4, 4, 4, 4, 4, 3, 4, 4)
        var start = 0f
        val bars = lengths.mapIndexed { index, length ->
            ComposerBar(index + 1, start, start + length, length, 4).also { start = it.end }
        }
        val input = ComposerInput(period, bars, listOf(ComposerPart(ComposerRole.MELODY)))
        val candidate = ProceduralComposer.generate(input).candidates.single()
        assertEquals(listOf(1, 1), candidate.plan.phrases.map { it.sharedOpeningBars })
        val notes = candidate.parts.single()
        assertEquals(notes.filter { it.startBeat < 4f }.map { it.startBeat },
            notes.filter { it.startBeat in 16f..<20f }.map { it.startBeat - 16f })
    }

    @Test
    fun fitsAnInMeasurePivotInCompoundMeterAndHonorsLocks() {
        val bars = listOf(ComposerBar(1, 0f, 3f, 6, 8), ComposerBar(2, 3f, 6f, 6, 8))
        val lead = listOf(65, 69, 72, 67, 71, 74).mapIndexed { i, pitch ->
            ScoreNote(pitch, NoteDuration.EIGHTH, i * .5f)
        } + ScoreNote(72, NoteDuration.HALF, 3f, dotted = true)
        val input = ComposerInput(period.copy(style = ComposerStyle.CLASSICAL, similarity = 1f, harmonicRhythm = .7f),
            bars, listOf(ComposerPart(ComposerRole.CHORDS)), referenceTracks = listOf(lead))
        val result = ProceduralComposer.generate(input).candidates.single()
        val pivot = result.harmony.first()
        assertEquals(1.5f, pivot.changeAt!!, .001f)
        assertEquals(5, pivot.chord.root)
        assertEquals(7, pivot.secondChord?.root)
        assertTrue(result.parts.single().any { it.startBeat in 1.5f..<3f })
        val locked = checkNotNull(Chord.parse("F"))
        val fixed = ProceduralComposer.generate(input.copy(chordLocks = mapOf(1 to locked))).candidates.single()
        assertEquals(locked, fixed.harmony.first().chord)
        assertNull(fixed.harmony.first().changeAt)
        val slow = ProceduralComposer.generate(input.copy(settings = input.settings.copy(harmonicRhythm = 0f))).candidates.single()
        assertNull(slow.harmony.first().changeAt)
    }

    @Test
    fun discountsAResolvingPassingToneOnlyInAGenuineMelodicLine() {
        val bar = ComposerBar(1, 0f, 4f, 4, 4)
        val c = ScoreNote(72, NoteDuration.EIGHTH, 0f)
        val d = ScoreNote(74, NoteDuration.EIGHTH, .5f)
        val e = ScoreNote(76, NoteDuration.QUARTER, 1f)
        val chord = checkNotNull(Chord.parse("C"))
        val melody = listOf(c, d, e)
        val motion = ReferenceHarmony.motion(listOf(melody))
        assertTrue(ReferenceHarmony.isPassing(d, motion.getValue(d), bar))
        val chordalFit = ReferenceHarmony.fit(chord, melody, bar, emptyMap())
        val melodicFit = ReferenceHarmony.fit(chord, melody, bar, motion)
        assertTrue(melodicFit > chordalFit + .10f)

        val strongD = d.copy(startBeat = 1f)
        assertFalse(ReferenceHarmony.isPassing(strongD, ReferenceMotion(c, e.copy(startBeat = 1.5f)), bar))
        val chordalReference = ReferenceHarmony.motion(listOf(listOf(c, c.copy(midiPitch = 76), e)))
        assertTrue(chordalReference.isEmpty())
    }

    @Test
    fun aPreparedSuspensionCanResolveWithoutForcingANewChord() {
        val bar = ComposerBar(2, 4f, 8f, 4, 4)
        val chord = checkNotNull(Chord.parse("C"))
        val f = ScoreNote(77, NoteDuration.QUARTER, 3.5f)
        val resolution = ScoreNote(76, NoteDuration.QUARTER, 4.5f)
        val held = ReferenceHarmony.fit(chord, listOf(f, resolution), bar,
            mapOf(f to ReferenceMotion(null, resolution)))
        val reattacked = f.copy(startBeat = 4f, duration = NoteDuration.EIGHTH)
        val withoutPreparation = ReferenceHarmony.fit(chord, listOf(reattacked, resolution), bar,
            mapOf(reattacked to ReferenceMotion(null, resolution)))
        assertTrue(held > withoutPreparation + .20f)
    }

    @Test
    fun padRetainsCommonTonesAcrossAdjacentWritableMeasures() {
        val bars = listOf(ComposerBar(1, 0f, 4f, 4, 4), ComposerBar(2, 4f, 8f, 4, 4))
        val chord = checkNotNull(Chord.parse("C"))
        val input = ComposerInput(period.copy(style = ComposerStyle.AMBIENT), bars, listOf(ComposerPart(ComposerRole.PAD)),
            chordLocks = mapOf(1 to chord, 2 to chord))
        val notes = ProceduralComposer.generate(input).candidates.single().parts.single()
        val tie = notes.firstOrNull { it.startBeat == 0f && it.tieToNext }
        assertNotNull(tie)
        assertEquals(8f, ScoreTies.chainEndBeat(notes, notes.indexOf(tie)), .001f)
        val protected = ProceduralComposer.generate(input.copy(writableBars = listOf(setOf(1)))).candidates.single()
        assertTrue(protected.parts.single().none { it.tieToNext })
    }
}
