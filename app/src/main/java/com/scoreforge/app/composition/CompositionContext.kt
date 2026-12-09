package com.scoreforge.app.composition

import com.scoreforge.app.music.ScoreNote
import kotlin.math.abs
import kotlin.math.sqrt
import kotlin.math.roundToInt

internal object CompositionContext {
    private val majorProfile = listOf(6.35, 2.23, 3.48, 2.33, 4.38, 4.09, 2.52, 5.19, 2.39, 3.66, 2.29, 2.88)
    private val minorProfile = listOf(6.33, 2.68, 3.52, 5.38, 2.60, 3.53, 2.54, 4.75, 3.98, 2.69, 3.34, 3.17)

    fun analyze(input: ComposerInput, checkpoint: () -> Unit): ComposerContext {
        val first = input.bars.first().start
        val last = input.bars.last().end
        val referenceStart = (first - 16f).coerceAtLeast(0f)
        val tracks = input.referenceTracks.map { track ->
            checkpoint()
            track.filter { it.midiPitch in 0..127 && it.startBeat.isFinite() && it.startBeat < last &&
                it.startBeat + it.effectiveBeats > referenceStart }.sortedBy(ScoreNote::startBeat)
        }
        val focus = tracks.flatten().sortedBy(ScoreNote::startBeat)
        val byBar = notesByBar(input.bars, tracks, checkpoint)
        val guesses = keys(focus, referenceStart, last)
        val confidence = confidence(guesses, focus.size)
        val lead = tracks.firstOrNull { it.size >= 3 }.orEmpty()
        val before = lead.filter { it.startBeat < first }.takeLast(24)
        val motifSource = if (before.size >= 3) before else lead.take(24)
        val local = if (input.declaredKeys.size > 1) emptyMap() else inferLocalKeys(input, byBar, checkpoint)
        val span = if (focus.isEmpty()) null else (focus.last().startBeat + focus.last().effectiveBeats -
            focus.first().startBeat).coerceAtLeast(1f)
        return ComposerContext(
            keyGuesses = guesses.take(3),
            keyConfidence = confidence,
            noteCount = focus.size,
            pitchRange = if (focus.isEmpty()) null else focus.minOf { it.midiPitch }..focus.maxOf { it.midiPitch },
            averageVelocity = focus.takeIf { it.isNotEmpty() }?.map { it.velocity }?.average()?.roundToInt(),
            notesPerBeat = span?.let { focus.size / it },
            motif = extractMotif(motifSource, input.settings.key ?: guesses.firstOrNull()?.key),
            localKeys = local,
            chordGuesses = buildMap {
                for (bar in input.bars) {
                    checkpoint()
                    chordGuess(byBar[bar.number].orEmpty(), bar)?.let { put(bar.number, it) }
                }
            },
            byBar = byBar,
            referenceMotion = ReferenceHarmony.motion(tracks),
        )
    }

    private fun notesByBar(
        bars: List<ComposerBar>,
        tracks: List<List<ScoreNote>>,
        checkpoint: () -> Unit,
    ): Map<Int, List<ScoreNote>> {
        val combined = tracks.flatten().sortedBy(ScoreNote::startBeat)
        var next = 0
        val sounding = mutableListOf<ScoreNote>()
        return bars.associate { bar ->
            checkpoint()
            sounding.removeAll { it.startBeat + it.effectiveBeats <= bar.start }
            while (next < combined.size && combined[next].startBeat < bar.end) {
                val note = combined[next++]
                if (note.startBeat + note.effectiveBeats > bar.start) sounding += note
            }
            bar.number to sounding.toList()
        }
    }

    private val chordShapes = listOf(
        listOf(0, 4, 7), listOf(0, 3, 7), listOf(0, 3, 6), listOf(0, 4, 8),
        listOf(0, 4, 7, 10), listOf(0, 4, 7, 11), listOf(0, 3, 7, 10),
        listOf(0, 3, 6, 10), listOf(0, 5, 7),
    )

    private fun chordGuess(notes: List<ScoreNote>, bar: ComposerBar): ChordGuess? {
        val weights = FloatArray(12)
        for (note in notes) {
            val span = minOf(note.startBeat + note.effectiveBeats, bar.end) - maxOf(note.startBeat, bar.start)
            if (span > 0f) weights[pitchClass(note.midiPitch)] += span
        }
        val present = weights.indices.filter { weights[it] >= bar.length * .09f }.toSet()
        if (present.size < 3) return null
        val onsets = notes.groupBy { maxOf(it.startBeat, bar.start) }.values
        val simultaneity = onsets.maxOf { group -> group.map { pitchClass(it.midiPitch) }.distinct().size }
        val bass = notes.filter { it.startBeat <= bar.start + bar.pulse * .25f }.minOfOrNull(ScoreNote::midiPitch)
            ?.let(::pitchClass)
        val total = weights.sum()
        val ranked = present.flatMap { root ->
            chordShapes.map { shape ->
                val voicedBass = if (bass != null && shape.any { pitchClass(root + it) == bass }) bass else root
                val chord = Chord(root, shape, voicedBass)
                val coverage = chord.tones.sumOf { weights[it].toDouble() }.toFloat() / total
                val precision = chord.tones.count { it in present } / chord.tones.size.toFloat()
                val preference = if (root == bass) .04f else 0f
                chord to (coverage * .74f + precision * .22f + preference)
            }
        }.sortedByDescending { it.second }
        val (chord, score) = ranked.first()
        val margin = (score - ranked[1].second) / .18f
        val confidence = (margin * if (simultaneity >= 3) 1f else .62f).coerceIn(0f, 1f)
        return ChordGuess(chord, score.coerceIn(0f, 1f), confidence)
    }

    private fun inferLocalKeys(
        input: ComposerInput,
        notes: Map<Int, List<ScoreNote>>,
        checkpoint: () -> Unit,
    ): Map<Int, ComposerKey> = buildMap {
        for (window in input.bars.chunked(4)) {
            checkpoint()
            if (window.size < 3) continue
            val evidence = window.flatMap { notes[it.number].orEmpty() }.distinct()
            val guesses = keys(evidence, window.first().start, window.last().end)
            if (confidence(guesses, evidence.size) >= .50f) {
                for (bar in window) put(bar.number, guesses.first().key)
            }
        }
    }

    private fun confidence(guesses: List<KeyGuess>, count: Int): Float {
        if (guesses.size < 2 || count < 4) return 0f
        val margin = guesses[0].score - guesses[1].score
        return ((margin / .24) * (count / 12f).coerceAtMost(1f)).toFloat().coerceIn(0f, 1f)
    }

    private fun keys(notes: List<ScoreNote>, start: Float, end: Float): List<KeyGuess> {
        val weights = DoubleArray(12)
        for (note in notes) {
            val duration = minOf(end, note.startBeat + note.effectiveBeats) - maxOf(start, note.startBeat)
            if (duration > 0f) weights[pitchClass(note.midiPitch)] += duration.toDouble().coerceAtMost(3.0)
        }
        if (weights.count { it > 0 } < 3) return emptyList()
        val mean = weights.average()
        val strength = sqrt(weights.sumOf { (it - mean) * (it - mean) })
        if (strength == 0.0) return emptyList()
        val last = notes.maxByOrNull(ScoreNote::startBeat)?.midiPitch ?: 0
        return buildList {
            for ((scale, profile) in listOf(ComposerScale.MAJOR to majorProfile, ComposerScale.NATURAL_MINOR to minorProfile)) {
                val average = profile.average()
                val deviation = sqrt(profile.sumOf { (it - average) * (it - average) })
                for (tonic in 0..11) {
                    val covariance = weights.indices.sumOf { i ->
                        (weights[pitchClass(tonic + i)] - mean) * (profile[i] - average)
                    }
                    val endingWeight = if (pitchClass(last) == tonic) .055 else 0.0
                    add(KeyGuess(ComposerKey(tonic, scale), covariance / (strength * deviation) + endingWeight))
                }
            }
        }.sortedByDescending(KeyGuess::score)
    }

    private fun extractMotif(source: List<ScoreNote>, key: ComposerKey?): Motif? {
        val skyline = source.groupBy(ScoreNote::startBeat).values.map { it.maxBy(ScoreNote::midiPitch) }
        if (skyline.size < 3 || key == null) return null
        val shapes = skyline.windowed(minOf(4, skyline.size)).map { notes ->
            val origin = closestDegree(notes.first().midiPitch, key)
            val degrees = notes.map { (closestDegree(it.midiPitch, key) - origin).coerceIn(-6, 6) }
            val syncopated = notes.drop(1).any { abs(it.startBeat % 1f - .5f) < .05f }
            Motif(degrees, syncopated, notes.first().startBeat % 1f > .1f)
        }
        return shapes.groupingBy { it.degrees }.eachCount().entries
            .maxWithOrNull(compareBy<Map.Entry<List<Int>, Int>> { it.value }.thenBy { it.key.distinct().size })
            ?.let { best -> shapes.first { it.degrees == best.key } }
    }

    private fun closestDegree(pitch: Int, key: ComposerKey): Int {
        val distance = pitch - key.tonic
        val octave = Math.floorDiv(distance, 12)
        val step = key.steps.indices.minBy { abs(key.steps[it] - pitchClass(distance)) }
        return octave * key.steps.size + step
    }
}
