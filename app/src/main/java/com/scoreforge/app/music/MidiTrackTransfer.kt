package com.scoreforge.app.music

enum class TrackImportTiming {
    KEEP_PROJECT_BEATS,
    PRESERVE_SECONDS,
    USE_IMPORTED_TEMPO,
}

/** Non-destructive MIDI track selection and transfer between project snapshots. */
object MidiTrackTransfer {
    data class Result(val snapshot: ScoreProjectSnapshot, val warnings: List<String>)

    private data class Span(val note: ScoreNote, val start: Float, val end: Float)

    fun append(
        destination: ScoreProjectSnapshot,
        source: ScoreProjectSnapshot,
        selectedIds: Set<Int>,
        timing: TrackImportTiming = TrackImportTiming.KEEP_PROJECT_BEATS,
    ): Result {
        val existing = destination.effectiveTracks()
        val selected = source.effectiveTracks().filter { it.id in selectedIds }
        require(selected.isNotEmpty()) { "Select at least one MIDI track." }
        require(existing.size + selected.size <= ScoreTracks.MAX_TRACKS) {
            "Only ${ScoreTracks.MAX_TRACKS - existing.size} more tracks fit in this project."
        }
        val oldTempo = destination.effectiveTempoChanges()
        val sourceTempo = source.effectiveTempoChanges()
        val tempo = if (timing == TrackImportTiming.USE_IMPORTED_TEMPO) sourceTempo else oldTempo
        val meter = destination.effectiveTimeSignatures()
        val warnings = mutableListOf<String>()
        if (source.effectiveTimeSignatures() != meter) {
            warnings += "Current project time signatures were retained."
        }
        if (source.effectiveKeySignatures() != destination.effectiveKeySignatures()) {
            warnings += "Current project key signatures were retained."
        }
        if (timing == TrackImportTiming.USE_IMPORTED_TEMPO && oldTempo != tempo) {
            warnings += "The imported tempo map also changes playback speed of existing tracks."
        }
        var nextId = ScoreTracks.nextId(existing)
        val appended = selected.map { track ->
            val events = if (timing == TrackImportTiming.PRESERVE_SECONDS && sourceTempo != tempo) {
                retime(track.notes, sourceTempo, tempo, meter, warnings)
            } else track.events.toList()
            track.copy(
                id = nextId++,
                events = events,
                cursorBeat = 0f,
                timeSignatures = meter,
            ).normalized()
        }
        val all = existing + appended
        val first = appended.first()
        return Result(
            destination.copy(
                tracks = all,
                activeTrackIndex = existing.size,
                events = first.events,
                cursorBeat = first.cursorBeat,
                bpm = tempo.first().bpm,
                tempoChanges = tempo,
            ),
            warnings.distinct(),
        )
    }

    /** Keeps source project timing and instrument data when exporting a track subset. */
    fun subset(snapshot: ScoreProjectSnapshot, selectedIds: Set<Int>): ScoreProjectSnapshot {
        val selected = snapshot.effectiveTracks().filter { it.id in selectedIds }
        require(selected.isNotEmpty()) { "Select at least one track." }
        return snapshot.copy(
            tracks = selected,
            activeTrackIndex = 0,
            events = selected.first().events,
            cursorBeat = selected.first().cursorBeat,
        )
    }

    private fun retime(
        notes: List<ScoreNote>,
        sourceTempo: List<ScoreTempoChange>,
        destinationTempo: List<ScoreTempoChange>,
        meter: List<ScoreTimeSignature>,
        warnings: MutableList<String>,
    ): List<ScoreNote> {
        fun map(beat: Float): Float = ScoreTimeline.quantizeBeat(
            ScoreTempos.beatAtSeconds(destinationTempo, ScoreTempos.secondsAtBeat(sourceTempo, beat)),
        )
        val spans = notes.mapIndexedNotNull { index, note ->
            if (ScoreTies.isContinuation(notes, index)) null else {
                val start = map(note.startBeat)
                val end = maxOf(start + 0.25f, map(ScoreTies.chainEndBeat(notes, index)))
                Span(note, start, end)
            }
        }
        if (spans.isEmpty()) return emptyList()
        val barlines = ScoreTimeSignatures.measureBoundaries(meter, spans.maxOf { it.end })
            .filter { kotlin.math.abs(it - ScoreTimeline.quantizeBeat(it)) < 0.001f }
            .map { ScoreTimeline.quantizeBeat(it) }.distinct()
        val written = NoteDuration.entries.flatMap { d ->
            listOf(d to false, d to true)
        }.sortedByDescending { (d, dotted) -> d.effectiveBeats(dotted) }
        var collisions = 0
        val result = spans.groupBy { it.note.midiPitch }.values.flatMap { group ->
            val distinct = group.groupBy { it.start }.values.map { simultaneous ->
                collisions += simultaneous.size - 1
                simultaneous.maxByOrNull { it.end }!!
            }.sortedBy { it.start }
            distinct.flatMapIndexed { index, span ->
                val end = minOf(span.end, distinct.getOrNull(index + 1)?.start ?: span.end)
                if (end < span.end) collisions++
                val cuts = barlines.filter { it > span.start && it < end } + end
                val pieces = mutableListOf<ScoreNote>()
                var position = span.start
                for (cut in cuts) {
                    while (cut - position >= 0.249f) {
                        val (duration, dotted) = written.first { (d, dot) ->
                            d.effectiveBeats(dot) <= cut - position + 0.001f
                        }
                        pieces += span.note.copy(
                            startBeat = position,
                            duration = duration,
                            dotted = dotted,
                            tieToNext = true,
                            eighthTripletSlot = null,
                        )
                        position += duration.effectiveBeats(dotted)
                    }
                }
                pieces.mapIndexed { i, note -> note.copy(tieToNext = i < pieces.lastIndex) }
            }
        }.sortedWith(compareBy<ScoreNote> { it.startBeat }.thenBy { it.midiPitch })
        warnings += "Imported notes were adjusted to the current tempo and rounded to the 1/16-note grid."
        if (collisions > 0) warnings += "$collisions same-pitch overlap(s) or duplicate(s) were resolved while retiming."
        return result
    }
}
