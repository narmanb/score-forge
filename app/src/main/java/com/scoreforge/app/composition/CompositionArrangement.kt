package com.scoreforge.app.composition

import com.scoreforge.app.music.NoteArticulation
import com.scoreforge.app.music.ScoreNote
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.random.Random

internal object CompositionArrangement {
    fun arrange(
        input: ComposerInput,
        context: ComposerContext,
        plan: CompositionPlan,
        harmonic: List<HarmonicBar>,
        partIndex: Int,
        melody: List<ScoreNote>,
        random: Random,
        checkpoint: () -> Unit,
    ): List<ScoreNote> {
        val part = input.parts[partIndex]
        val writable = input.writableBars[partIndex]
        val settings = input.settings
        var previousVoicing = emptyList<Int>()
        var previousTone: Int? = null
        var melodyIndex = 0
        val notes = buildList {
            for (phrase in plan.phrases) {
                for (index in phrase.start until phrase.end) {
                    checkpoint()
                    val bar = input.bars[index]
                    if (bar.number !in writable || bar.length < .25f) continue
                    val ordinal = index - phrase.start
                    if (!participates(part.role, phrase, ordinal, input.parts.size, settings)) continue
                    val frame = harmonic[index]
                    while (melodyIndex < melody.size && melody[melodyIndex].startBeat + melody[melodyIndex].effectiveBeats <=
                        bar.start) melodyIndex++
                    val lead = melody.subList(melodyIndex, melody.size).takeWhile { it.startBeat < bar.end }
                    val references = if (lead.isNotEmpty()) lead else context.byBar[bar.number].orEmpty()
                    val (velocity, articulation) = expression(settings, context, phrase,
                        ordinal.toFloat() / (phrase.end - phrase.start), roleVelocity(part.role), ordinal == 0, random)
                    val regions = if (frame.changeAt != null && frame.secondChord != null) {
                        listOf(ChordRegion(bar.start, frame.changeAt, frame.chord), ChordRegion(frame.changeAt, bar.end, frame.secondChord))
                    } else listOf(ChordRegion(bar.start, bar.end, frame.chord))
                    for (region in regions) {
                        val chord = region.chord
                        val start = region.start
                        val end = region.end
                        val length = end - start
                        val pattern = settings.style.partPattern
                        val finalBar = index == input.bars.lastIndex
                        val loop = settings.form == ComposerForm.LOOP
                        val sparse = settings.style in setOf(ComposerStyle.EXPLORATION, ComposerStyle.AMBIENT)
                        val questionRelease = sparse && phrase.function == PhraseFunction.QUESTION &&
                            index == phrase.end - 1 && end == bar.end
                        val last = if ((finalBar && loop || questionRelease) && length >= 1f &&
                            part.role != ComposerRole.DRONE
                        ) end - .25f else end
                        val localLead = references.filter { it.startBeat < last && it.startBeat + it.effectiveBeats > start }
                        when (part.role) {
                            ComposerRole.BASS, ComposerRole.DRONE -> {
                                val pc = if (part.role == ComposerRole.DRONE) frame.key.tonic else chord.bass
                                val target = previousTone ?: (part.range.first + part.range.last) / 2
                                val root = closest(part.range, pc, target) ?: closestTone(part.range, chord, target)
                                val movement = part.role == ComposerRole.BASS && length >= 2f && !finalBar &&
                                    frame.secondChord == null && !questionRelease &&
                                    (pattern in listOf(PartPattern.OSTINATO, PartPattern.PULSE, PartPattern.SYNCOPATED) ||
                                        random.nextFloat() < composerDensity(settings) * .57f)
                                if (movement) {
                                    val split = start + floorGrid(length * .57f).coerceIn(.5f, length - .5f)
                                    addAll(writeNotes(root, start, split, velocity, articulation, sustain = true))
                                    val fifth = closest(part.range, pitchClass(chord.root + 7), root) ?: root
                                    val second = if (pattern == PartPattern.SYNCOPATED) {
                                        val nextRoot = harmonic.getOrNull(index + 1)?.chord?.bass ?: pc
                                        closest(part.range, pitchClass(nextRoot - 1), root) ?: fifth
                                    } else fifth
                                    addAll(writeNotes(second, split, last, (velocity - 5).coerceAtLeast(1), articulation))
                                    previousTone = second
                                } else {
                                    addAll(writeNotes(root, start, last, velocity, articulation, sustain = true))
                                    previousTone = root
                                }
                            }
                            ComposerRole.CHORDS, ComposerRole.PAD, ComposerRole.ACCOMPANIMENT,
                            ComposerRole.ARPEGGIO, ComposerRole.TEXTURE -> {
                                val numVoices = if (part.role == ComposerRole.CHORDS || part.role == ComposerRole.PAD) {
                                    if (settings.complexity >= .54f) 4 else 3
                                } else if (part.role == ComposerRole.TEXTURE) 2 else 3
                                val voicingLead = if (part.role == ComposerRole.TEXTURE) emptyList() else localLead
                                val voicing = voice(chord, part.range, previousVoicing, numVoices, voicingLead, start, last)
                                previousVoicing = voicing
                                when {
                                    part.role == ComposerRole.PAD || part.role == ComposerRole.CHORDS && pattern == PartPattern.SUSTAINED -> {
                                        for (pitch in voicing) addAll(writeNotes(pitch, start, last, velocity, articulation, sustain = true))
                                    }
                                    part.role == ComposerRole.TEXTURE -> {
                                        val entrance = if (length >= 1f) start + floorGrid(length * .35f) else start
                                        for (pitch in voicing.takeLast(2)) addAll(writeNotes(pitch, entrance, last, velocity, NoteArticulation.TENUTO))
                                    }
                                    part.role == ComposerRole.ARPEGGIO || part.role == ComposerRole.ACCOMPANIMENT &&
                                        pattern in listOf(PartPattern.BROKEN, PartPattern.ALTERNATING, PartPattern.OSTINATO) -> {
                                        val rate = if (pattern == PartPattern.PULSE) .5f else if (pattern == PartPattern.BROKEN) {
                                            if (settings.density < .6f) 1f else .75f
                                        } else bar.pulse / 2
                                        val withLead = sparse && localLead.any { abs(it.startBeat - start) < .20f }
                                        val delay = if (withLead && last - start >= 1.5f) .5f else 0f
                                        val entrance = start + delay
                                        val step = floorGrid(rate).coerceAtLeast(.25f)
                                        val count = ((last - entrance) / step).toInt().coerceIn(1, 12)
                                        val order = if (ordinal % 2 == 0 || voicing.size < 3) voicing else
                                            listOf(voicing.first()) + voicing.drop(1).asReversed()
                                        for (i in 0 until count) {
                                            val at = entrance + i * step
                                            val pitch = order[i % order.size]
                                            val gate = if (pattern in listOf(PartPattern.PULSE, PartPattern.OSTINATO)) step else
                                                if (i == count - 1) (last - at).coerceAtMost(step * 1.5f) else step
                                            addAll(writeNotes(pitch, at, minOf(last, at + gate),
                                                (velocity - (i % 3) * 3).coerceAtLeast(1), articulation))
                                        }
                                    }
                                    else -> {
                                        val step = bar.pulse.coerceAtLeast(.5f)
                                        val offbeat = if (pattern in listOf(PartPattern.SYNCOPATED, PartPattern.PULSE)) step / 2 else 0f
                                        val count = if (part.role == ComposerRole.CHORDS && settings.style.harmonicMotion < .56f) 1
                                            else (length / step).toInt().coerceIn(1, 8)
                                        for (i in 0 until count) {
                                            val at = start + floorGrid(i * step + offbeat)
                                            val gate = if (count == 1) last else minOf(last, at + step * .78f)
                                            for (pitch in voicing) addAll(writeNotes(pitch, at, gate, velocity, articulation))
                                        }
                                    }
                                }
                            }
                            ComposerRole.SECONDARY, ComposerRole.COUNTERMELODY, ComposerRole.HARMONY,
                            ComposerRole.ACCENTS, ComposerRole.MELODY -> {
                                val gestures = when (part.role) {
                                    ComposerRole.HARMONY -> references.filter { it.startBeat in start..<last }.take(4)
                                        .map { it.startBeat }.distinct().ifEmpty { listOf(start) }
                                    ComposerRole.SECONDARY -> listOf(start, start + floorGrid(length * .55f)).distinct()
                                    ComposerRole.MELODY -> listOf(start, start + floorGrid(length * .5f)).distinct()
                                    else -> listOf(answerAttack(localLead, start, last) ?: (start + floorGrid(length * .5f)))
                                }
                                for ((i, at) in gestures.withIndex()) {
                                    val leadNote = references.filter { it.startBeat <= at && it.startBeat + it.effectiveBeats > at }
                                        .maxByOrNull(ScoreNote::midiPitch)
                                    val ceiling = minOf(gestures.getOrNull(i + 1) ?: last, at + 1.5f)
                                    if (leadNote != null && part.role in listOf(ComposerRole.COUNTERMELODY, ComposerRole.ACCENTS) &&
                                        (leadNote.startBeat >= at - .25f || (leadNote.startBeat + leadNote.effectiveBeats - at) > .75f)
                                    ) continue
                                    val target = when {
                                        leadNote != null && part.role == ComposerRole.HARMONY -> leadNote.midiPitch - 4
                                        part.role == ComposerRole.ACCENTS -> part.range.last - 3
                                        else -> (previousTone ?: (part.range.first + part.range.last) / 2) +
                                            (if ((ordinal + i) % 3 == 0) 3 else -2)
                                    }
                                    val pitch = part.range.filter { pitchClass(it) in chord.tones }.minByOrNull { p ->
                                        val clash = leadNote?.let { pitchClass(p - it.midiPitch) in listOf(0, 1, 11) } == true
                                        abs(p - target) + (if (clash) 10 else 0) + (if (p == previousTone) 2 else 0)
                                    } ?: target.coerceIn(part.range)
                                    val written = writeNotes(pitch, at, ceiling, velocity, articulation)
                                    addAll(written)
                                    if (written.isNotEmpty()) previousTone = pitch
                                }
                            }
                            ComposerRole.PERCUSSION -> {
                                val pulse = bar.pulse.coerceAtLeast(.5f)
                                val count = (length / pulse).roundToInt().coerceIn(1, 12)
                                for (i in 0 until count) {
                                    val at = start + floorGrid(i * pulse)
                                    val pitch = if (i % 2 == 0) 36 else 38
                                    if (i == 0 || phrase.section.energy > .46f || i % 2 == 0) {
                                        addAll(writeNotes(pitch.coerceIn(part.range), at, minOf(last, at + .25f), velocity, NoteArticulation.NORMAL))
                                    }
                                    val off = at + floorGrid(pulse / 2f)
                                    if (settings.density + phrase.section.energy > .95f && off > at && off + .25f <= last) {
                                        addAll(writeNotes(42.coerceIn(part.range), off, off + .25f,
                                            (velocity - 16).coerceAtLeast(1), NoteArticulation.NORMAL))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }.sortedWith(compareBy(ScoreNote::startBeat, ScoreNote::midiPitch))
        return if (part.role == ComposerRole.PAD ||
            part.role == ComposerRole.CHORDS && settings.style.partPattern == PartPattern.SUSTAINED
        ) tieCommonTones(notes) else notes
    }

    private fun answerAttack(lead: List<ScoreNote>, start: Float, end: Float): Float? {
        if (lead.isEmpty()) return null
        var release = start
        for (note in lead) {
            val gap = note.startBeat - release
            if (gap >= .75f && release > start) {
                return start + kotlin.math.ceil((release - start) * 4f) / 4f
            }
            release = maxOf(release, note.startBeat + note.effectiveBeats)
        }
        return if (release > start && end - release >= .75f)
            start + kotlin.math.ceil((release - start) * 4f) / 4f else null
    }

    private fun tieCommonTones(notes: List<ScoreNote>): List<ScoreNote> {
        val starts = notes.mapTo(hashSetOf()) { it.midiPitch to it.startBeat }
        return notes.map { note ->
            if ((note.midiPitch to (note.startBeat + note.effectiveBeats)) in starts) note.copy(tieToNext = true)
            else note
        }
    }

    private data class ChordRegion(val start: Float, val end: Float, val chord: Chord)

    private fun participates(role: ComposerRole, phrase: ComposerPhrase, bar: Int, parts: Int, settings: ComposerSettings): Boolean {
        if (parts == 1) return true
        return when (role) {
            ComposerRole.COUNTERMELODY, ComposerRole.SECONDARY -> phrase.section.energy > .53f || bar % 3 == 2
            ComposerRole.PERCUSSION -> phrase.section.energy > .38f || settings.style == ComposerStyle.CHIPTUNE ||
                (bar > 0 && phrase.function == PhraseFunction.QUESTION && bar == phrase.end - phrase.start - 2)
            ComposerRole.TEXTURE -> phrase.section.energy < .61f || bar % 3 == 0
            ComposerRole.ACCENTS -> bar >= 1 && (bar % 3 == 1 || phrase.section.energy > .70f)
            ComposerRole.PAD -> bar > 0 || phrase.section.energy > .39f || settings.style == ComposerStyle.AMBIENT
            ComposerRole.BASS -> bar > 0 || phrase.section.energy > .38f || settings.style.functional > .5f
            else -> true
        }
    }

    private fun roleVelocity(role: ComposerRole): Int = when (role) {
        ComposerRole.BASS -> -9
        ComposerRole.CHORDS, ComposerRole.ARPEGGIO, ComposerRole.ACCOMPANIMENT -> -13
        ComposerRole.DRONE, ComposerRole.PAD, ComposerRole.TEXTURE -> -22
        ComposerRole.ACCENTS, ComposerRole.COUNTERMELODY, ComposerRole.SECONDARY, ComposerRole.HARMONY -> -13
        ComposerRole.PERCUSSION -> -8
        ComposerRole.MELODY -> 2
    }

    private fun floorGrid(value: Float): Float = (value * 4).toInt() / 4f

    private fun closest(range: IntRange, pc: Int, target: Int): Int? =
        range.filter { pitchClass(it) == pc }.minByOrNull { abs(it - target) }

    private fun closestTone(range: IntRange, chord: Chord, target: Int): Int =
        range.filter { pitchClass(it) in chord.tones }.minByOrNull { abs(it - target) } ?: target.coerceIn(range)

    private fun voice(
        chord: Chord, range: IntRange, prior: List<Int>, count: Int,
        lead: List<ScoreNote>, start: Float, end: Float,
    ): List<Int> {
        val available = range.filter { pitchClass(it) in chord.tones }
        if (available.isEmpty()) return listOf((range.first + range.last) / 2)
        val center = (range.first + range.last) / 2
        val desired = chord.tones.toList().let { tones ->
            if (tones.size > count && count >= 3) (listOf(tones[0], tones[1]) + tones.takeLast(count - 2)).distinct()
            else tones.take(count)
        }.toSet()
        val preferred = available.filter { pitchClass(it) in desired || pitchClass(it) == chord.bass }
        val options = preferred.flatMap { bass ->
            val ordered = preferred.filter { it >= bass && it - bass <= 19 }
            listOf(2, 4).map { spacing ->
                buildList<Int> {
                    for (pitch in ordered) {
                        if (none { pitchClass(it) == pitchClass(pitch) } &&
                            lastOrNull()?.let { pitch - it >= if (it < 50) spacing + 1 else spacing } != false
                        ) add(pitch)
                        if (size >= count) break
                    }
                }
            }
        }.distinct()
        return options.minBy { pitches ->
            val motion = if (prior.isEmpty()) abs(pitches.average() - center) * .62 else
                pitches.mapIndexed { i, p ->
                    val distance = abs(p - prior[i.coerceAtMost(prior.lastIndex)])
                    distance.toDouble() + (distance - 5).coerceAtLeast(0) * .46
                }.average()
            val common = pitches.count { it in prior } * .48
            val rootPenalty = if (pitchClass(pitches.first()) == chord.bass) 0.0 else if (chord.bass != chord.root) 3.5 else .4
            val crowding = pitches.sumOf { pitch ->
                lead.sumOf { note ->
                    val overlap = minOf(note.startBeat + note.effectiveBeats, end) - maxOf(start, note.startBeat)
                    val gap = note.midiPitch - pitch
                    val separation = when {
                        gap in -1..1 -> 4.2
                        gap < 0 -> 2.3
                        gap < 4 -> 1.45
                        else -> 0.0
                    }
                    separation * (overlap / (end - start).coerceAtLeast(.25f)).coerceIn(0f, 1f)
                }
            }
            val gap = (count.coerceAtMost(chord.tones.size) - pitches.size) * 5.4
            val color = (desired - pitches.map(::pitchClass).toSet()).size * 1.4
            gap + motion + rootPenalty + crowding + color - common
        }
    }
}
