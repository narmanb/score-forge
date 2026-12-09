package com.scoreforge.app.composition

import com.scoreforge.app.music.ScoreNote
import kotlin.math.abs
import kotlin.random.Random

object ProceduralComposer {
    fun generate(
        input: ComposerInput,
        checkpoint: () -> Unit = {},
        progress: (ComposerProgress) -> Unit = {},
    ): ComposerResult {
        checkpoint()
        require(input.writableBars.any { it.isNotEmpty() }) { "The selected range contains no writable measures." }
        val count = input.settings.alternatives
        val total = count * 4 + 1
        progress(ComposerProgress("Analyzing score", 0, total))
        val context = CompositionContext.analyze(input, checkpoint)
        val candidates = buildList<ComposerCandidate> {
            repeat(count) { index ->
                val seed = input.settings.seed + index * 7919
                val random = Random(seed)
                progress(ComposerProgress("Planning form and harmony · ${index + 1}/$count", index * 4 + 1, total))
                val plan = CompositionPlanner.plan(input, context, random)
                val harmony = CompositionHarmony.generate(input, context, plan, random, checkpoint)
                progress(ComposerProgress("Searching melody phrases · ${index + 1}/$count", index * 4 + 2, total))
                val primary = input.parts.indexOfFirst { it.role == ComposerRole.MELODY }
                val melodic = if (primary >= 0) melody(input, context, plan, harmony, primary, random, checkpoint)
                    else MelodyResult(emptyList(), .65f, 0)
                progress(ComposerProgress("Arranging parts · ${index + 1}/$count", index * 4 + 3, total))
                val parts = input.parts.indices.map { part ->
                    if (part == primary) melodic.notes else
                        CompositionArrangement.arrange(input, context, plan, harmony, part, melodic.notes, random, checkpoint)
                }
                progress(ComposerProgress("Evaluating candidate · ${index + 1}/$count", index * 4 + 4, total))
                val metrics = evaluate(input, context, plan, harmony, parts, melodic, checkpoint)
                if (parts.any { it.isNotEmpty() } && none { it.parts == parts }) {
                    add(ComposerCandidate(seed, plan, harmony, parts, metrics, melodic.revisions))
                }
            }
        }.sortedByDescending { it.metrics.overall }
        checkpoint()
        require(candidates.isNotEmpty()) { "No notes fit the selected roles, ranges and writable measures." }
        progress(ComposerProgress("Candidates ready", total, total))
        return ComposerResult(input, context, candidates)
    }

    private data class MelodyResult(val notes: List<ScoreNote>, val retention: Float, val revisions: Int)

    private fun melody(
        input: ComposerInput, context: ComposerContext, plan: CompositionPlan, harmony: List<HarmonicBar>,
        part: Int, random: Random, checkpoint: () -> Unit,
    ): MelodyResult {
        val quality = input.settings.quality
        val results = mutableListOf<CompositionMelody.Realization>()
        val seeds = plan.phrases.map { random.nextInt() }
        fun openingPitches(index: Int): Map<Float, Int> {
            val answer = plan.phrases[index]
            if (answer.function != PhraseFunction.ANSWER || answer.sharedOpeningBars == 0) return emptyMap()
            val question = plan.phrases[index - 1]
            val questionNotes = results[index - 1].notes
            return buildMap {
                for (offset in 0 until answer.sharedOpeningBars) {
                    val from = question.start + offset
                    val to = answer.start + offset
                    val sourceBar = input.bars[from]
                    val targetBar = input.bars[to]
                    val transpose = Math.floorMod(harmony[to].key.tonic - harmony[from].key.tonic + 6, 12) - 6
                    for (note in questionNotes) {
                        if (note.startBeat >= sourceBar.start && note.startBeat < sourceBar.end) {
                            put(targetBar.start + (note.startBeat - sourceBar.start), note.midiPitch + transpose)
                        }
                    }
                }
            }
        }

        fun realize(
            index: Int, variant: Int, previous: Int?, next: Int?, opening: Map<Float, Int>,
        ): CompositionMelody.Realization =
            CompositionMelody.realize(input, context, harmony, plan.phrases[index], input.parts[part],
                input.writableBars[part], previous, next, opening, variant, Random(seeds[index] + variant * 173), checkpoint)

        fun score(value: CompositionMelody.Realization): Float =
            value.fit * .63f + value.retention * (1f - input.settings.variation * .40f) * .37f

        for (i in plan.phrases.indices) {
            checkpoint()
            val previous = results.lastOrNull()?.notes?.lastOrNull()?.midiPitch ?: context.motif?.let {
                input.referenceTracks.firstOrNull()?.lastOrNull { note -> note.startBeat < input.bars.first().start }?.midiPitch
            }
            val opening = openingPitches(i)
            val candidates = (0 until quality.realizations).map { variant ->
                realize(i, variant, previous, null, opening)
            }
            results += candidates.maxBy { score(it) }
        }
        var revisions = 0
        repeat(quality.refinementPasses) { pass ->
            val weakest = results.indices.filter { index ->
                val phrase = plan.phrases[index]
                results[index].notes.isNotEmpty() &&
                    (phrase.function != PhraseFunction.QUESTION || phrase.sharedOpeningBars == 0)
            }
                .sortedBy { score(results[it]) }.take((results.size / 3).coerceAtLeast(1))
            for (i in weakest) {
                checkpoint()
                val previous = results.getOrNull(i - 1)?.notes?.lastOrNull()?.midiPitch
                val following = results.getOrNull(i + 1)?.notes?.firstOrNull()?.midiPitch
                fun joint(value: CompositionMelody.Realization): Float {
                    val gap = if (following == null || value.notes.isEmpty()) 0 else abs(value.notes.last().midiPitch - following)
                    return score(value) - (gap - 5).coerceAtLeast(0) * .018f
                }
                val trialVariant = quality.realizations + pass
                val trial = realize(i, trialVariant, previous, following, openingPitches(i))
                if (joint(trial) > joint(results[i]) + .005f) {
                    results[i] = trial
                    revisions++
                }
            }
        }
        val retention = results.filter { it.notes.size > 1 }.map { it.retention }.average()
        return MelodyResult(results.flatMap { it.notes }, if (retention.isNaN()) .5f else retention.toFloat(), revisions)
    }

    private fun evaluate(
        input: ComposerInput, context: ComposerContext, plan: CompositionPlan,
        harmony: List<HarmonicBar>, parts: List<List<ScoreNote>>, melodic: MelodyResult, checkpoint: () -> Unit,
    ): ComposerMetrics {
        var count = 0
        var weightedHarmony = 0f
        var harmonicWeight = 0f
        var regular = 0
        var silence = 0
        var fit = 0f
        var contextBars = 0
        var variation = 0
        var voiceCost = 0f
        var crowded = 0
        val positions = IntArray(parts.size)
        for ((index, bar) in input.bars.withIndex()) {
            checkpoint()
            val frame = harmony[index]
            val pitches = mutableMapOf<Int, MutableList<Int>>()
            var hits = 0
            for ((part, notes) in parts.withIndex()) {
                val range = input.parts[part].range
                while (positions[part] < notes.size && notes[positions[part]].startBeat < bar.end) {
                    val note = notes[positions[part]++]
                    check(bar.number in input.writableBars[part] && note.startBeat >= bar.start &&
                        note.startBeat + note.effectiveBeats <= bar.end + .0001f &&
                        note.midiPitch in range && note.velocity in 1..127)
                    count++
                    hits++
                    val beat = note.startBeat - bar.start
                    if (abs(beat * 4f - kotlin.math.round(beat * 4f)) < .01f) regular++
                    if (input.parts[part].role == ComposerRole.PERCUSSION) continue
                    val chord = frame.at(note.startBeat)
                    val weight = if (beat < .01f) 1.8f else 1f
                    harmonicWeight += weight
                    weightedHarmony += weight * when {
                        pitchClass(note.midiPitch) in chord.tones -> 1f
                        frame.key.contains(note.midiPitch) -> .58f
                        else -> .21f
                    }
                    pitches.getOrPut((beat * 4f).toInt()) { mutableListOf() }.add(note.midiPitch)
                }
            }
            for (cluster in pitches.values) {
                val close = cluster.sorted().zipWithNext().count { (a, b) -> b - a <= 1 }
                if (close >= 2 || cluster.size > 10) crowded++
            }
            if (hits == 0) silence++
            val reference = context.byBar[bar.number].orEmpty()
            if (reference.isNotEmpty()) {
                fit += ReferenceHarmony.fit(frame, reference, bar, context.referenceMotion)
                contextBars++
            }
            if (frame.secondChord?.root?.let { it != frame.chord.root } == true) variation++
            if (index > 0) {
                val previous = harmony[index - 1].last
                if (previous.root != frame.chord.root) variation++
                val distances = previous.tones.map { from -> frame.chord.tones.minOf { to ->
                    val d = abs(from - to)
                    minOf(d, 12 - d)
                } }
                voiceCost += distances.average().toFloat()
            }
        }
        val bars = input.bars.size
        val musical = if (harmonicWeight == 0f) .75f else weightedHarmony / harmonicWeight
        val voice = (1f - voiceCost / (bars * 4f)).coerceIn(0f, 1f)
        val density = composerDensity(input.settings)
        val intendedMotion = input.settings.harmonicMotion()
        val observedMotion = (variation.toFloat() / (bars - 1).coerceAtLeast(1)).coerceAtMost(1f)
        val cadenceFit = plan.phrases.map { phrase ->
            val last = harmony[phrase.end - 1]
            val degree = pitchClass(last.last.root - last.key.tonic)
            when (phrase.cadence) {
                Cadence.AUTHENTIC, Cadence.PLAGAL -> if (degree == 0) 1f else .35f
                Cadence.HALF -> if (degree == 7) 1f else .45f
                Cadence.LOOP -> if (degree in listOf(0, 5, 7, 9, 10)) .95f else .43f
                Cadence.OPEN -> .76f
            }
        }.average().toFloat()
        val structure = (1f - abs(observedMotion - intendedMotion)) * .36f + cadenceFit * .64f
        val regularity = if (count == 0) 0f else regular.toFloat() / count
        val rhythmContrast = if (count == 0) 0f else
            (parts.flatMap { it }.map { it.effectiveBeats }.distinct().size / 5f).coerceIn(.2f, 1f)
        val rhythm = regularity * .54f + rhythmContrast * .46f
        val space = (1f - crowded.toFloat() / (count / 3f).coerceAtLeast(1f) -
            (silence / bars.toFloat() - (1f - density) * .25f).coerceAtLeast(0f) * .45f).coerceIn(0f, 1f)
        val contextual = if (contextBars == 0) null else (fit / contextBars).coerceIn(0f, 1f)
        val contextWeight = if (contextual != null) input.settings.similarity * .20f else 0f
        val functional = input.settings.style.functional
        val base = musical * (.19f + .08f * functional) + voice * .16f + melodic.retention * .17f +
            rhythm * (.18f - .08f * functional) + structure * .17f + space * .13f
        val overall = base * (1f - contextWeight) + (contextual ?: 0f) * contextWeight
        return ComposerMetrics(musical, voice, melodic.retention, rhythm, structure, space, contextual, overall)
    }
}
