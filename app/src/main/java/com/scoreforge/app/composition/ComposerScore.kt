package com.scoreforge.app.composition

import com.scoreforge.app.music.ScoreEditState
import com.scoreforge.app.music.ScoreEvent
import com.scoreforge.app.music.ScoreKeySignature
import com.scoreforge.app.music.ScoreNote
import com.scoreforge.app.music.ScoreProjectSnapshot
import com.scoreforge.app.music.ScoreTempoChange
import com.scoreforge.app.music.ScoreTempos
import com.scoreforge.app.music.ScoreTimeSignature
import com.scoreforge.app.music.ScoreTimeSignatures
import com.scoreforge.app.music.ScoreTimeline
import com.scoreforge.app.music.ScoreTrack
import com.scoreforge.app.music.ScoreTracks

enum class ComposerMode(val label: String) {
    NEW_PARTS("New arrangement or parts"),
    REPLACE("Replace selected measures"),
    FILL("Fill empty measures"),
    CONTINUE("Continue the score"),
}

data class ComposerTarget(
    val part: ComposerPart,
    val trackId: Int? = null,
    val bank: Int? = null,
    val program: Int? = null,
) {
    init {
        require((bank == null) == (program == null))
        require(bank == null || bank in 0..16383 && program in 0..127)
    }
}

data class ComposerProtection(
    val trackIds: Set<Int> = emptySet(),
    val measures: Set<Int> = emptySet(),
    val events: Map<Int, Set<Int>> = emptyMap(),
)

object ComposerScore {
    private const val EPSILON = .0001f

    class Work internal constructor(
        val base: ScoreProjectSnapshot,
        val input: ComposerInput,
        val targets: List<ComposerTarget>,
        val referenceIds: Set<Int>,
        val mode: ComposerMode,
    ) {
        fun matches(snapshot: ScoreProjectSnapshot): Boolean =
            base.tracks == snapshot.tracks && base.projectName == snapshot.projectName &&
                base.effectiveKeySignatures() == snapshot.effectiveKeySignatures() &&
                base.effectiveTimeSignatures() == snapshot.effectiveTimeSignatures() &&
                base.effectiveTempoChanges() == snapshot.effectiveTempoChanges()
    }

    data class Audition(
        val tracks: List<ScoreTrack>,
        val tempo: List<ScoreTempoChange>,
        val meters: List<ScoreTimeSignature>,
        val length: Float,
    )

    fun continuationMeasure(snapshot: ScoreProjectSnapshot): Int {
        val end = snapshot.tracks.maxOfOrNull { ScoreTimeline.endBeat(it.events) } ?: 0f
        return ScoreTimeSignatures.measureBoundaries(snapshot.effectiveTimeSignatures(), end).size
    }

    fun measureRange(text: String, minimum: Int, maximum: Int): Set<Int> = buildSet {
        for (token in text.replace('–', '-').split(',').map(String::trim).filter(String::isNotEmpty)) {
            val bounds = token.split('-').map(String::trim)
            val first = bounds.firstOrNull()?.toIntOrNull()
            val last = if (bounds.size == 1) first else bounds.lastOrNull()?.toIntOrNull()
            require(bounds.size <= 2 && first != null && last != null &&
                first in minimum..maximum && last in first..maximum) {
                "Use measure numbers or ranges from $minimum to $maximum."
            }
            addAll(first..last)
        }
    }

    fun prepare(
        snapshot: ScoreProjectSnapshot,
        mode: ComposerMode,
        firstMeasure: Int,
        measureCount: Int,
        settings: ComposerSettings,
        targets: List<ComposerTarget>,
        referenceIds: Set<Int> = emptySet(),
        protection: ComposerProtection = ComposerProtection(),
        chords: String = "",
    ): Work {
        require(measureCount in 1..160) { "Choose 1–160 measures." }
        require(targets.isNotEmpty()) { "Choose at least one instrument part." }
        val start = if (mode == ComposerMode.CONTINUE) continuationMeasure(snapshot) else firstMeasure
        require(start in 1..10000) { "Start measure must be between 1 and 10,000." }
        val meters = snapshot.effectiveTimeSignatures()
        val through = ScoreTimeSignatures.endBeatAfterMeasures(meters, start + measureCount - 1)
        val boundaries = ScoreTimeSignatures.measureBoundaries(meters, through)
        require(boundaries.size >= start + measureCount) { "The score’s meter map does not reach that measure." }
        val bars = (start until start + measureCount).map { number ->
            val beat = boundaries[number - 1]
            val meter = ScoreTimeSignatures.atBeat(meters, beat)
            ComposerBar(number, beat, boundaries[number], meter.numerator, meter.denominator)
        }
        require(bars.last().end - bars.first().start <= 1536f) { "Choose a shorter range for this meter." }
        val tracks = snapshot.tracks.associateBy(ScoreTrack::id)
        val existing = targets.mapNotNull(ComposerTarget::trackId)
        require(existing.size == existing.distinct().size && existing.all(tracks::containsKey)) { "Choose distinct existing tracks." }
        require(existing.none { it in protection.trackIds }) { "Unlock the target track before generating into it." }
        require(mode != ComposerMode.NEW_PARTS || existing.isEmpty()) { "New parts require new tracks." }
        require(mode !in listOf(ComposerMode.REPLACE, ComposerMode.FILL) || existing.size == targets.size) {
            "Choose an existing track for the selected edit mode."
        }
        require(snapshot.tracks.size + targets.size - existing.size <= ScoreTracks.MAX_TRACKS) {
            "The score has room for ${ScoreTracks.MAX_TRACKS - snapshot.tracks.size} new tracks."
        }
        val locked = protectedBars(bars, targets, tracks, protection, mode)
        val selections = targets.indices.map { i ->
            bars.filter { it.number !in locked[i] && it.length >= .25f - EPSILON }.mapTo(linkedSetOf(), ComposerBar::number)
        }
        require(selections.any { it.isNotEmpty() }) { "All selected measures are protected, occupied, or too short for written notes." }
        val chordLocks = chords.split(',').map(String::trim).mapIndexedNotNull { index, symbol ->
            if (symbol.isBlank() || symbol == "-") return@mapIndexedNotNull null
            require(index < bars.size) { "Chord ${index + 1} falls outside the generation range." }
            val chord = requireNotNull(Chord.parse(symbol)) { "Unrecognized chord “$symbol” in measure ${bars[index].number}." }
            bars[index].number to chord
        }.toMap()
        val keys = snapshot.effectiveKeySignatures().map { DeclaredKey(it.startBeat, scoreKey(it)) }
        return Work(snapshot, ComposerInput(
            settings = settings,
            bars = bars,
            parts = targets.map(ComposerTarget::part),
            referenceTracks = snapshot.tracks.filter { it.id in referenceIds && it.presetBank != 128 }.map(ScoreTrack::notes),
            declaredKeys = keys,
            chordLocks = chordLocks,
            writableBars = selections,
        ), targets, referenceIds, mode)
    }

    fun accept(
        current: ScoreProjectSnapshot,
        work: Work,
        candidate: ComposerCandidate,
        parts: Set<Int> = work.targets.indices.toSet(),
        measures: Set<Int> = work.input.bars.mapTo(linkedSetOf(), ComposerBar::number),
    ): ScoreEditState {
        require(work.matches(current)) { "The score changed while the candidate was open. Generate again from the current score." }
        validateCandidate(work, candidate)
        require(parts.all { it in work.targets.indices } && measures.all { number -> work.input.bars.any { it.number == number } })
        val tracks = current.tracks.toMutableList()
        var active = current.activeTrackIndex
        var changed = false
        for (index in parts.sorted()) {
            val target = work.targets[index]
            val selectedBars = work.input.bars.filter { it.number in measures && it.number in work.input.writableBars[index] }
            if (selectedBars.isEmpty() || candidate.parts[index].isEmpty()) continue
            val notes = candidate.parts[index].filter { note -> selectedBars.any { contains(it, note) } }
            if (target.trackId == null) {
                if (notes.isEmpty()) continue
                val track = ScoreTracks.newTrack(tracks).copy(
                    name = target.part.role.label,
                    events = notes,
                    cursorBeat = selectedBars.last().end,
                    presetBank = target.bank,
                    presetProgram = target.program,
                    timeSignatures = current.effectiveTimeSignatures(),
                ).normalized()
                active = tracks.size
                tracks.add(track)
                changed = true
            } else {
                val trackIndex = tracks.indexOfFirst { it.id == target.trackId }
                val track = tracks[trackIndex]
                val kept = if (work.mode == ComposerMode.REPLACE) track.events.filterNot { event ->
                    selectedBars.any { contains(it, event) }
                } else track.events
                // Existing indices are used to address note protection. Keep the relative order of retained events.
                val events = kept + notes
                if (events != track.events) {
                    tracks[trackIndex] = track.copy(events = events)
                    active = trackIndex
                    changed = true
                }
            }
        }
        require(changed) { "The selected candidate parts and measures contain no changes." }
        val track = tracks[active]
        return ScoreEditState(track.events, track.cursorBeat, tracks, active)
    }

    fun audition(
        work: Work,
        candidate: ComposerCandidate,
        includeReferences: Boolean,
        throughMeasure: Int? = null,
        maxSeconds: Double? = null,
    ): Audition {
        validateCandidate(work, candidate)
        val start = work.input.bars.first().start
        val selectedEnd = work.input.bars.last { throughMeasure == null || it.number <= throughMeasure }.end
        val base = work.base
        val tempo = base.effectiveTempoChanges()
        val end = maxSeconds?.let { seconds ->
            require(seconds >= 1.0)
            val cap = ScoreTempos.beatAtSeconds(tempo, ScoreTempos.secondsAtBeat(tempo, start) + seconds)
            minOf(selectedEnd, start + kotlin.math.floor((cap - start) * 4f) / 4f)
        } ?: selectedEnd
        fun clipped(notes: List<ScoreNote>): List<ScoreNote> = notes.flatMap { note ->
            val from = maxOf(start, note.startBeat)
            val to = minOf(end, note.startBeat + note.effectiveBeats)
            if (to <= from) emptyList()
            else if (from == note.startBeat && to == note.startBeat + note.effectiveBeats) {
                listOf(note.copy(startBeat = from - start))
            } else writeNotes(note.midiPitch, from - start, to - start, note.velocity, note.articulation, sustain = true)
        }
        val notesByTrack = work.targets.mapIndexedNotNull { index, target ->
            val notes = clipped(candidate.parts[index])
            if (notes.isEmpty()) return@mapIndexedNotNull null
            val existing = base.tracks.firstOrNull { it.id == target.trackId }
            (existing ?: ScoreTrack(index + 1, target.part.role.label, presetBank = target.bank, presetProgram = target.program))
                .copy(id = index + 1, events = notes, muted = false, solo = false)
        }
        val references = if (includeReferences) {
            val targeted = work.targets.mapNotNull(ComposerTarget::trackId).toSet()
            base.tracks.filter { it.id in work.referenceIds && it.id !in targeted }.mapIndexedNotNull { i, track ->
                val notes = clipped(track.notes)
                if (notes.isEmpty()) null else track.copy(id = work.targets.size + i + 1, events = notes, solo = false, muted = false)
            }.take((ScoreTracks.MAX_TRACKS - notesByTrack.size).coerceAtLeast(0))
        } else emptyList()
        val shiftedTempo = listOf(ScoreTempos.atBeat(tempo, start).copy(startBeat = 0f)) +
            tempo.filter { it.startBeat > start && it.startBeat < end }.map { it.copy(startBeat = it.startBeat - start) }
        val meters = base.effectiveTimeSignatures()
        val shiftedMeter = listOf(ScoreTimeSignatures.atBeat(meters, start).copy(startBeat = 0f)) +
            meters.filter { it.startBeat > start && it.startBeat < end }.map { it.copy(startBeat = it.startBeat - start) }
        return Audition(notesByTrack + references, shiftedTempo, shiftedMeter, end - start)
    }

    private fun validateCandidate(work: Work, candidate: ComposerCandidate) {
        require(candidate.parts.size == work.targets.size && candidate.harmony.size == work.input.bars.size)
        for ((index, notes) in candidate.parts.withIndex()) {
            val allowed = work.input.bars.filter { it.number in work.input.writableBars[index] }
            require(notes.all { note ->
                note.midiPitch in work.targets[index].part.range && note.velocity in 1..127 &&
                    allowed.any { contains(it, note) }
            }) { "The candidate contains a note outside the writable score." }
        }
    }

    private fun scoreKey(signature: ScoreKeySignature): ComposerKey =
        ComposerKey(pitchClass(signature.fifths * 7 + if (signature.minor) 9 else 0),
            if (signature.minor) ComposerScale.NATURAL_MINOR else ComposerScale.MAJOR)

    private fun contains(bar: ComposerBar, event: ScoreEvent): Boolean =
        event.startBeat >= bar.start && event.startBeat + event.effectiveBeats <= bar.end + EPSILON

    private fun overlaps(bar: ComposerBar, event: ScoreEvent): Boolean =
        event.startBeat < bar.end && event.startBeat + event.effectiveBeats > bar.start + EPSILON

    private fun protectedBars(
        bars: List<ComposerBar>,
        targets: List<ComposerTarget>,
        tracks: Map<Int, ScoreTrack>,
        protection: ComposerProtection,
        mode: ComposerMode,
    ): List<Set<Int>> = targets.map { target ->
        val track = tracks[target.trackId]
        buildSet {
            addAll(protection.measures)
            if (track == null) return@buildSet
            val protectedIndices = protection.events[track.id].orEmpty()
            val tieResolution = .001f
            val notesByStart = track.notes.groupBy { it.midiPitch to (it.startBeat / tieResolution).toInt() }
            for ((index, event) in track.events.withIndex()) {
                val touched = bars.filter { overlaps(it, event) }
                val tieEnd = event.startBeat + event.effectiveBeats
                val next = if (event is ScoreNote && event.tieToNext) {
                    val tick = (tieEnd / tieResolution).toInt()
                    (tick - 1..tick + 1).asSequence().flatMap { notesByStart[event.midiPitch to it].orEmpty().asSequence() }
                        .firstOrNull { kotlin.math.abs(it.startBeat - tieEnd) <= tieResolution }
                } else null
                if (next != null && touched.none { contains(it, event) && contains(it, next) }) {
                    addAll(touched.map(ComposerBar::number))
                    addAll(bars.filter { overlaps(it, next) }.map(ComposerBar::number))
                }
                if (mode == ComposerMode.FILL || index in protectedIndices ||
                    touched.any { !contains(it, event) }) addAll(touched.map(ComposerBar::number))
            }
        }
    }
}
