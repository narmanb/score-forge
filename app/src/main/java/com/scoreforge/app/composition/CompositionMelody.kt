package com.scoreforge.app.composition

import com.scoreforge.app.music.NoteArticulation
import com.scoreforge.app.music.NoteDuration
import com.scoreforge.app.music.ScoreNote
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.random.Random

internal data class WrittenValue(val duration: NoteDuration, val dotted: Boolean) {
    val beats: Float get() = duration.effectiveBeats(dotted)
}

internal val writtenValues = NoteDuration.entries.flatMap { duration ->
    listOf(WrittenValue(duration, false), WrittenValue(duration, true))
}.sortedByDescending(WrittenValue::beats)

internal fun writeNotes(
    pitch: Int,
    start: Float,
    end: Float,
    velocity: Int,
    articulation: NoteArticulation,
    sustain: Boolean = false,
): List<ScoreNote> {
    val first = writtenValues.firstOrNull { it.beats <= end - start + .0001f } ?: return emptyList()
    if (!sustain) return listOf(ScoreNote(pitch, first.duration, start, velocity, first.dotted, articulation = articulation))
    return buildList {
        var beat = start
        var value = first
        while (true) {
            val nextBeat = beat + value.beats
            val next = writtenValues.firstOrNull { it.beats <= end - nextBeat + .0001f }
            add(ScoreNote(pitch, value.duration, beat, velocity, value.dotted,
                tieToNext = next != null, articulation = articulation))
            value = next ?: break
            beat = nextBeat
        }
    }
}

internal fun composerDensity(settings: ComposerSettings): Float =
    (settings.style.density + (settings.density - .5f) * .72f + settings.energy() * .34f).coerceIn(.07f, .93f)

internal fun expression(
    settings: ComposerSettings,
    context: ComposerContext,
    phrase: ComposerPhrase,
    fraction: Float,
    offset: Int,
    accent: Boolean,
    random: Random,
): Pair<Int, NoteArticulation> {
    val styled = settings.style.dynamics + offset + ((phrase.section.energy - .5f) * 21).roundToInt()
    val reference = context.averageVelocity?.plus(offset) ?: styled
    val base = styled + (reference - styled) * settings.similarity * .28f
    val arch = (1f - abs(fraction - .64f) * 2f) * (7 + phrase.section.energy * 6f)
    val gesture = arch + (if (accent) 5f else 0f) + random.nextFloat() * 4f - 2f
    val velocity = (base + gesture * settings.expression).roundToInt().coerceIn(1, 127)
    val articulation = when {
        settings.expression <= .05f -> NoteArticulation.NORMAL
        accent && phrase.section.energy > .74f && settings.expression > .66f -> NoteArticulation.ACCENT
        settings.style.partPattern in listOf(PartPattern.PULSE, PartPattern.OSTINATO) && !accent ->
            NoteArticulation.STACCATO
        settings.style.partPattern in listOf(PartPattern.SUSTAINED, PartPattern.BROKEN) &&
            (accent || fraction > .85f) -> NoteArticulation.TENUTO
        else -> NoteArticulation.NORMAL
    }
    return velocity to articulation
}

internal object CompositionMelody {
    internal data class Realization(val notes: List<ScoreNote>, val fit: Float, val retention: Float)
    private data class Slot(
        val bar: Int,
        val start: Float,
        val end: Float,
        val strong: Boolean,
        val anchor: Int,
        val cadence: Boolean,
    )
    private data class Cell(val pitch: Int, val score: Float, val previous: Cell?)

    fun realize(
        input: ComposerInput,
        context: ComposerContext,
        harmonic: List<HarmonicBar>,
        phrase: ComposerPhrase,
        part: ComposerPart,
        writable: Set<Int>,
        previousPitch: Int?,
        followingPitch: Int?,
        openingPitches: Map<Float, Int>,
        variant: Int,
        random: Random,
        checkpoint: () -> Unit,
    ): Realization {
        val settings = input.settings
        val slots = rhythm(input, context, phrase, writable, variant, random)
        if (slots.isEmpty()) return Realization(emptyList(), 0f, 0f)
        val range = part.range
        val center = ((range.first + range.last) / 2 + settings.style.register + settings.register() +
            ((phrase.section.energy - .5f) * 8).roundToInt()).coerceIn(range)
        val motif = develop(phrase.motif.degrees, phrase.variation, settings.variation, variant)
        fun outline(slot: Slot): Int {
            val figure = if (slot.bar < phrase.start + phrase.sharedOpeningBars)
                phrase.motif.degrees else motif
            return figure[slot.anchor % figure.size]
        }
        var beam = emptyList<Cell>()
        for ((index, slot) in slots.withIndex()) {
            checkpoint()
            val bar = input.bars[slot.bar]
            val frame = harmonic[slot.bar]
            val chord = frame.at(slot.start)
            val progress = index / (slots.size - 1f).coerceAtLeast(1f)
            val opening = slot.bar < phrase.start + phrase.sharedOpeningBars
            val arch = if (opening) 0 else ((1f - abs(progress - .63f) * 2f) *
                (1f + settings.complexity * 3f)).roundToInt()
            val degreeOffset = outline(slot)
            val target = transposedDegree(frame.key, center + arch, degreeOffset).coerceIn(range)
            val expectedMotion = if (index > 0 && slot.anchor % motif.size != 0) {
                transposedDegree(frame.key, center, degreeOffset) -
                    transposedDegree(frame.key, center, outline(slots[index - 1]))
            } else null
            val prior = beam.map<Cell, Cell?> { it }.ifEmpty { listOf(null) }
            val inScale = range.filter { frame.key.contains(it) || pitchClass(it) in chord.tones }
            val pitches = inScale.ifEmpty { range.toList() }
            val references = context.byBar[bar.number].orEmpty().filter {
                it.startBeat <= slot.start + .05f && it.startBeat + it.effectiveBeats > slot.start
            }
            val returningPitch = openingPitches[slot.start]?.takeIf { pitch ->
                pitch in pitches && (!slot.strong || pitchClass(pitch) in chord.tones)
            }
            val candidates = pitches.map { pitch ->
                val pc = pitchClass(pitch)
                val inChord = pc in chord.tones
                val tone = when {
                    slot.cadence && inChord && pc == frame.key.tonic &&
                        phrase.cadence in listOf(Cadence.AUTHENTIC, Cadence.PLAGAL) ->
                        if (phrase.function == PhraseFunction.ANSWER) 4.15f else 2.95f
                    slot.cadence && inChord && phrase.function == PhraseFunction.QUESTION ->
                        if (pc == frame.key.tonic) .05f else 2.30f
                    slot.cadence && inChord -> 1.60f
                    slot.strong && inChord -> 1.42f
                    slot.strong -> -.55f
                    inChord -> .38f
                    else -> .19f
                }
                val contrast = references.sumOf { note ->
                    val interval = pitchClass(pitch - note.midiPitch)
                    if (interval in listOf(1, 11)) -.48 else if (interval == 0) -.15 else 0.0
                }.toFloat().coerceAtLeast(-1.4f) * settings.similarity
                val jitter = if (opening) 0f else (random.nextFloat() - .5f) * (.44f + settings.variation * .55f)
                val contourWeight = when {
                    opening -> .45f
                    slot.strong -> .24f
                    else -> .16f
                }
                val figure = tone + contrast + jitter - abs(pitch - target) * contourWeight +
                    if (pitch == returningPitch) 4f else 0f
                fun motion(cell: Cell?): Float {
                    val outline = if (cell == null || expectedMotion == null) 0f else
                        .66f - abs(pitch - cell.pitch - expectedMotion).coerceAtMost(9) *
                            (.14f + (1f - settings.variation) * .06f)
                    return outline + startOrMotion(cell, previousPitch, pitch, settings, harmonic, slots, index)
                }
                prior.maxBy { cell -> motion(cell) + (cell?.score ?: 0f) }.let { chosen ->
                    val exit = if (index == slots.lastIndex && followingPitch != null)
                        abs(followingPitch - pitch).coerceAtMost(15) * settings.similarity * .065f else 0f
                    Cell(pitch, figure - exit + (chosen?.score ?: 0f) +
                        motion(chosen), chosen)
                }
            }
            beam = candidates.sortedByDescending(Cell::score).take(settings.quality.width)
        }
        val pitches = generateSequence(beam.first()) { it.previous }.map(Cell::pitch).toList().asReversed()
        val notes = slots.mapIndexed { index, slot ->
            val (velocity, articulation) = expression(
                settings, context, phrase, index / slots.size.toFloat(), 4, slot.strong, random,
            )
            writeNotes(pitches[index], slot.start, slot.end, velocity, articulation,
                sustain = slot.cadence && phrase.function == PhraseFunction.ANSWER)
        }.flatten()
        val retained = slots.indices.drop(1).filter { slots[it].anchor % motif.size != 0 }.map { i ->
            val desired = outline(slots[i]) - outline(slots[i - 1])
            val actual = pitches[i] - pitches[i - 1]
            if (Integer.signum(desired) == Integer.signum(actual)) 1f else if (abs(actual) <= 2) .48f else .12f
        }.average().takeUnless(Double::isNaN)?.toFloat() ?: .5f
        val fit = (beam.first().score / slots.size / 3f + .39f).coerceIn(0f, 1f)
        return Realization(notes, fit, retained)
    }

    private fun transposedDegree(key: ComposerKey, pitch: Int, offset: Int): Int {
        val relative = pitch - key.tonic
        val octave = Math.floorDiv(relative, 12)
        val step = key.steps.indices.minBy { abs(key.steps[it] - pitchClass(relative)) }
        val target = step + offset
        return key.tonic + (octave + Math.floorDiv(target, key.steps.size)) * 12 +
            key.steps[Math.floorMod(target, key.steps.size)]
    }

    private fun startOrMotion(
        previous: Cell?, initial: Int?, pitch: Int, settings: ComposerSettings,
        harmonic: List<HarmonicBar>, slots: List<Slot>, index: Int,
    ): Float {
        val from = previous?.pitch ?: initial ?: return 0f
        val leap = abs(pitch - from)
        val limit = 5f + settings.complexity * 5
        var score = when {
            leap in 1..2 -> .67f
            leap == 0 -> -.22f
            leap <= 5 -> .30f
            else -> -(leap - limit).coerceAtLeast(0f) * .22f
        }
        if (index > 0) {
            val old = slots[index - 1]
            val oldChord = harmonic[old.bar].at(old.start)
            if (pitchClass(from) !in oldChord.tones) score += if (leap in 1..2) .37f else -.32f
        }
        val before = previous?.previous?.pitch
        if (before != null && abs(from - before) >= 5 && leap in 1..3 &&
            Integer.signum(from - before) != Integer.signum(pitch - from)
        ) score += .39f
        return score
    }

    private fun develop(base: List<Int>, variation: Int, amount: Float, choice: Int): List<Int> {
        if (amount < .14f) return base
        return when ((variation + choice) % 5) {
            1 -> if (amount > .38f) base.map { -it } else base.map { it + 1 }
            2 -> base.map { it + 1 }
            3 -> if (amount > .32f) base.take(3).let { it + it.last() } else base
            4 -> if (amount > .64f) base.asReversed().map { it - base.last() } else base
            else -> base
        }
    }

    private fun rhythm(
        input: ComposerInput, context: ComposerContext, phrase: ComposerPhrase,
        writable: Set<Int>, variant: Int, random: Random,
    ): List<Slot> = buildList {
        val settings = input.settings
        val density = composerDensity(settings)
        val referenceDensity = context.notesPerBeat?.coerceIn(.1f, 2f)
        val referenceWeight = if (referenceDensity != null) settings.similarity * .13f else 0f
        val rate = density * (1f - referenceWeight) + (referenceDensity ?: density) * .4f * referenceWeight
        var anchor = 0
        for (index in phrase.start until phrase.end) {
            val bar = input.bars[index]
            if (bar.number !in writable || bar.length < .25f) continue
            val lastBar = index == phrase.end - 1
            val firstBar = index == phrase.start
            val pairedOpening = index < phrase.start + phrase.sharedOpeningBars
            val questionEnding = lastBar && phrase.function == PhraseFunction.QUESTION
            val answerEnding = lastBar && phrase.function == PhraseFunction.ANSWER
            if (!firstBar && !pairedOpening && !lastBar && rate < .51f && random.nextFloat() < (.55f - rate) * .82f) continue
            val isLoopEnding = lastBar && phrase.cadence == Cadence.LOOP
            val pulse = bar.pulse.coerceAtLeast(.25f)
            val release = if ((isLoopEnding || questionEnding) && bar.length >= 2f) minOf(.5f, pulse / 2f) else 0f
            val usableEnd = bar.end - release
            val count = (bar.length * (.27f + rate * 1.6f)).roundToInt().coerceIn(1, 9)
            val augmented = !pairedOpening && rate < .52f && phrase.variation == 1
            val diminished = !pairedOpening && rate > .32f && phrase.variation == 3
            val onsets = when {
                answerEnding -> minOf(count, 2)
                lastBar -> minOf(count, if (rate > .65f) 3 else 2)
                else -> (count + (if (diminished) 1 else 0) - (if (augmented) 1 else 0)).coerceAtLeast(1)
            }
            val pickup = firstBar && phrase.motif.pickup && rate < .70f && bar.length >= 1f
            val offsets = (0 until onsets).map { position ->
                val compound = bar.denominator >= 8 && bar.numerator % 3 == 0 && bar.numerator > 3
                val initial = when {
                    answerEnding && position > 0 -> minOf(pulse, bar.length / 2f)
                    compound && onsets <= 3 && usableEnd - bar.start >= pulse * 2 && position > 0 ->
                        pulse + (position - 1) * pulse * (2f / 3f)
                    else -> (usableEnd - bar.start) * position / onsets
                }
                val sync = (phrase.motif.syncopated || settings.style == ComposerStyle.JAZZ ||
                    (!pairedOpening && variant % 2 == 1)) &&
                    !lastBar && position % 2 == 1 && pulse >= .5f
                val offset = initial + (if (pickup && position == 0) minOf(.5f, pulse / 2f) else 0f) +
                    (if (sync) minOf(.5f, pulse / 3f) else 0f)
                (offset * 4).roundToInt() / 4f
            }.distinct().filter { bar.start + it + .2499f <= usableEnd }
            val points = offsets.ifEmpty { listOf(0f) }
            for ((i, offset) in points.withIndex()) {
                val start = bar.start + offset
                val next = points.getOrNull(i + 1)?.let { bar.start + it } ?: usableEnd
                val cadence = lastBar && i == points.lastIndex
                val breathe = !cadence && (i == points.lastIndex || (!pairedOpening && random.nextFloat() < .20f))
                val available = next - start
                val duration = if (breathe && available >= 1f) available - minOf(.5f, available * .25f) else available
                val strong = offset < .01f || abs(offset / pulse - floor(offset / pulse + .5f)) < .01f
                add(Slot(index, start, start + duration, strong, anchor++, cadence))
            }
        }
    }
}
