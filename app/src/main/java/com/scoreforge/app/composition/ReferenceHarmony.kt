package com.scoreforge.app.composition

import com.scoreforge.app.music.ScoreNote
import kotlin.math.abs
import kotlin.math.roundToInt

data class ReferenceMotion(val previous: ScoreNote?, val following: ScoreNote?)

/** Evidence from the written melody, independent of the accompaniment that will be realized. */
internal object ReferenceHarmony {
    private const val EPSILON = .001f

    fun motion(tracks: List<List<ScoreNote>>): Map<ScoreNote, ReferenceMotion> {
        val melody = tracks.firstOrNull { notes ->
            notes.size >= 3 && notes.zipWithNext().all { (a, b) ->
                a.startBeat < b.startBeat && end(a) <= b.startBeat + .025f
            }
        } ?: return emptyMap()

        return melody.mapIndexed { index, note ->
            note to ReferenceMotion(melody.getOrNull(index - 1), melody.getOrNull(index + 1))
        }.toMap()
    }

    fun fit(
        frame: HarmonicBar,
        notes: List<ScoreNote>,
        bar: ComposerBar,
        motion: Map<ScoreNote, ReferenceMotion>,
    ): Float {
        val pivot = frame.changeAt
        val second = frame.secondChord
        if (pivot == null || second == null) return fit(frame.chord, notes, bar, motion)
        return (fit(frame.chord, notes, bar, motion, bar.start, pivot) * (pivot - bar.start) +
            fit(second, notes, bar, motion, pivot, bar.end) * (bar.end - pivot)) / bar.length
    }

    fun fit(
        chord: Chord,
        notes: List<ScoreNote>,
        bar: ComposerBar,
        motion: Map<ScoreNote, ReferenceMotion>,
        start: Float = bar.start,
        finish: Float = bar.end,
    ): Float {
        var sum = 0f
        var weightSum = 0f
        for (note in notes) {
            val span = minOf(end(note), finish) - maxOf(note.startBeat, start)
            if (span <= 0f) continue
            val onset = abs(note.startBeat - start) < .06f
            val beat = (note.startBeat - bar.start) / bar.pulse
            val metric = abs(beat - beat.roundToInt()) < .025f
            val pitch = pitchClass(note.midiPitch)
            val nearby = motion[note]
            val passing = nearby != null && isPassing(note, nearby, bar)
            val suspension = nearby != null && isSuspension(note, nearby, chord, start, finish, bar.pulse)
            val weight = span * when {
                passing -> .48f
                suspension -> .7f
                onset -> 1.6f
                metric -> 1.17f
                else -> 1f
            }
            val evidence = when {
                pitch in chord.tones -> 1f
                suspension -> .66f
                passing && nearby.following?.let { pitchClass(it.midiPitch) in chord.tones } == true -> .55f
                chord.tones.any {
                    val interval = pitchClass(pitch - it)
                    interval == 1 || interval == 11
                } -> -.54f
                else -> .04f
            }
            sum += weight * evidence
            weightSum += weight
        }
        return if (weightSum > 0f) sum / weightSum else 0f
    }

    internal fun isPassing(note: ScoreNote, motion: ReferenceMotion, bar: ComposerBar): Boolean {
        val before = motion.previous ?: return false
        val after = motion.following ?: return false
        val pulse = bar.pulse.coerceAtLeast(.25f)
        val phase = (note.startBeat - bar.start) / pulse
        if (abs(phase - phase.roundToInt()) < .05f || note.effectiveBeats > pulse * .56f ||
            note.tieToNext || before.tieToNext ||
            note.startBeat - end(before) > pulse * .26f || after.startBeat - end(note) > pulse * .26f
        ) return false

        val approach = note.midiPitch - before.midiPitch
        val departure = after.midiPitch - note.midiPitch
        return abs(approach) in 1..2 && abs(departure) in 1..2 &&
            (approach * departure > 0 || before.midiPitch == after.midiPitch)
    }

    private fun isSuspension(
        note: ScoreNote,
        motion: ReferenceMotion,
        chord: Chord,
        start: Float,
        finish: Float,
        pulse: Float,
    ): Boolean {
        val after = motion.following ?: return false
        val before = motion.previous
        if (after.startBeat >= finish || after.startBeat - start > pulse * 1.5f ||
            after.startBeat - end(note) > .15f || note.midiPitch - after.midiPitch !in 1..2
        ) return false
        val continued = before?.let {
            it.tieToNext && it.midiPitch == note.midiPitch && abs(end(it) - note.startBeat) < EPSILON
        } == true
        return (note.startBeat < start - EPSILON || continued && note.startBeat <= start + EPSILON) &&
            pitchClass(after.midiPitch) in chord.tones
    }

    private fun end(note: ScoreNote): Float = note.startBeat + note.effectiveBeats
}
