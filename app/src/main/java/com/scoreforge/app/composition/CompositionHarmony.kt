package com.scoreforge.app.composition

import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.random.Random

data class Chord(val root: Int, val intervals: List<Int>, val bass: Int = root) {
    init {
        require(root in 0..11 && bass in 0..11 && intervals.isNotEmpty() &&
            intervals.first() == 0 && intervals.all { it in 0..21 } && intervals.distinct() == intervals)
    }

    val tones: Set<Int> = intervals.mapTo(linkedSetOf()) { pitchClass(root + it) }
    val label: String get() = ComposerKey.pitchNames[root] +
        (qualities.entries.firstOrNull { it.value == intervals }?.key ?: " [${intervals.joinToString()}]") +
        (if (bass == root) "" else "/${ComposerKey.pitchNames[bass]}")

    companion object {
        private val qualities = linkedMapOf(
            "" to listOf(0, 4, 7), "m" to listOf(0, 3, 7), "dim" to listOf(0, 3, 6),
            "aug" to listOf(0, 4, 8), "sus2" to listOf(0, 2, 7), "sus4" to listOf(0, 5, 7),
            "7" to listOf(0, 4, 7, 10), "maj7" to listOf(0, 4, 7, 11), "m7" to listOf(0, 3, 7, 10),
            "m7b5" to listOf(0, 3, 6, 10), "dim7" to listOf(0, 3, 6, 9),
            "mMaj7" to listOf(0, 3, 7, 11), "6" to listOf(0, 4, 7, 9), "m6" to listOf(0, 3, 7, 9),
            "add9" to listOf(0, 4, 7, 14), "madd9" to listOf(0, 3, 7, 14),
            "9" to listOf(0, 4, 7, 10, 14), "maj9" to listOf(0, 4, 7, 11, 14),
            "m9" to listOf(0, 3, 7, 10, 14), "m11" to listOf(0, 3, 7, 10, 14, 17),
            "13" to listOf(0, 4, 7, 10, 14, 21),
        )
        private val symbol = Regex("([A-Ga-g][#b♯♭]?)([^/]*)(?:/([A-Ga-g][#b♯♭]?))?")
        private val roots = mapOf('C' to 0, 'D' to 2, 'E' to 4, 'F' to 5, 'G' to 7, 'A' to 9, 'B' to 11)

        fun parse(text: String): Chord? {
            val match = symbol.matchEntire(text.trim()) ?: return null
            val (name, quality, bassName) = match.destructured
            val root = readRoot(name)
            val intervals = qualities[quality.replace('♭', 'b')] ?: return null
            return Chord(root, intervals, if (bassName.isEmpty()) root else readRoot(bassName))
        }

        private fun readRoot(note: String): Int = pitchClass(roots.getValue(note.first().uppercaseChar()) +
            when (note.getOrNull(1)) {
                '#', '♯' -> 1
                'b', '♭' -> -1
                else -> 0
            })
    }
}

internal object CompositionHarmony {
    private data class Option(val chord: Chord, val tension: Float, val preference: Float, val resolvesTo: Int? = null)
    private data class Path(val option: Option, val run: Int, val score: Float, val previous: Path?)

    fun generate(
        input: ComposerInput,
        context: ComposerContext,
        plan: CompositionPlan,
        random: Random,
        checkpoint: () -> Unit,
    ): List<HarmonicBar> {
        val settings = input.settings
        val keys = selectKeys(input, context, plan, random)
        val alternatives = input.bars.indices.map { index ->
            val locked = input.chordLocks[input.bars[index].number]
            if (locked != null) listOf(Option(locked, .5f, 1f)) else {
                val key = keys[index]
                val standard = options(key, settings)
                val observed = context.chordGuesses[input.bars[index].number]
                if (observed != null && settings.similarity >= .65f && observed.confidence >= .25f &&
                    observed.chord.tones.count(key::contains) >= observed.chord.tones.size - 1
                ) (standard + Option(observed.chord, .46f, .48f + observed.confidence * settings.similarity))
                    .distinctBy(Option::chord) else standard
            }
        }
        var beam = emptyList<Path>()
        for (phrase in plan.phrases) {
            for (index in phrase.start until phrase.end) {
                checkpoint()
                val bar = input.bars[index]
                val key = keys[index]
                val prior = beam.map<Path, Path?> { it }.ifEmpty { listOf(null) }
                val neighbours = context.byBar[bar.number].orEmpty()
                val position = (index - phrase.start) / (phrase.end - phrase.start - 1f).coerceAtLeast(1f)
                val tension = (.23f + phrase.section.energy * .27f + settings.tension() * .55f +
                    if (position in .25f..0.8f) .23f else 0f).coerceIn(0f, 1f)
                val arrivals = index == phrase.end - 1
                val nearArrival = index == phrase.end - 2
                val rooted = index == 0
                val candidates = alternatives[index].flatMap { option ->
                    val loopFit = if (index == input.bars.lastIndex && settings.form == ComposerForm.LOOP) {
                        val entry = input.chordLocks[input.bars.first().number]
                        val entryRoot = entry?.root ?: keys.first().tonic
                        val distance = pitchClass(entryRoot - option.chord.root)
                        val common = entry?.tones?.intersect(option.chord.tones)?.size ?: 0
                        when (distance) {
                            5 -> 1.25f
                            7, 2 -> .77f
                            0 -> .55f
                            else -> .0f
                        } + common * .11f
                    } else 0f
                    val observed = context.chordGuesses[bar.number]
                    val inferredFit = if (observed != null && observed.chord.tones == option.chord.tones)
                        observed.confidence * settings.similarity * .48f else 0f
                    val local = loopFit + inferredFit + localScore(option, key, phrase.cadence, arrivals, nearArrival, rooted, tension, settings) +
                        ReferenceHarmony.fit(option.chord, neighbours, bar, context.referenceMotion) * settings.similarity * 4.3f +
                        random.nextFloat() * (.32f + settings.variation * .75f)
                    prior.map { path ->
                        val moves = if (path == null) 0f else transition(path, option, key, settings)
                        val run = if (path?.option?.chord?.root == option.chord.root) path.run + 1 else 1
                        Path(option, run, local + moves + (path?.score ?: 0f), path)
                    }
                }
                beam = candidates.sortedByDescending(Path::score)
                    .distinctBy { it.option.chord to it.run.coerceAtMost(5) }.take(settings.quality.width)
            }
        }
        val selected = generateSequence(beam.first()) { it.previous }.map { it.option }.toList().asReversed()
        val phraseEndings = plan.phrases.associate { it.end - 1 to it.cadence }
        var entering: Chord? = null
        return input.bars.mapIndexed { index, bar ->
            checkpoint()
            val option = selected[index]
            val key = keys[index]
            val next = selected.getOrNull(index + 1)?.chord
            val ending = phraseEndings[index]
            val canPass = bar.length >= 3f && settings.complexity + settings.harmonicMotion() > 1.08f &&
                ending == null && input.chordLocks[bar.number] == null && next != null && next.root != option.chord.root &&
                context.byBar[bar.number].isNullOrEmpty() && random.nextFloat() < settings.complexity * .30f
            val locked = input.chordLocks.containsKey(bar.number)
            val split = if (!locked && (ending == null || ending == Cadence.OPEN) &&
                settings.similarity >= .45f && settings.harmonicMotion() >= .34f && context.referenceMotion.isNotEmpty()
            ) melodyPivot(bar, key, context, alternatives[index], entering, next, settings) else null
            val frame = when {
                split != null -> split
                canPass -> {
                    val passing = Chord(pitchClass(next.root + 7), listOf(0, 4, 7, 10))
                    HarmonicBar(option.chord, key, bar.start + (bar.length * 2 / 3 * 4).roundToInt() / 4f, passing)
                }
                else -> HarmonicBar(option.chord, key)
            }
            entering = frame.last
            frame
        }
    }

    private fun selectKeys(
        input: ComposerInput,
        context: ComposerContext,
        plan: CompositionPlan,
        random: Random,
    ): List<ComposerKey> {
        val settings = input.settings
        settings.key?.let { key -> return input.bars.map { key } }
        val declared = input.declaredKeys.sortedBy(DeclaredKey::beat)
        val inferred = context.keyGuesses.firstOrNull()?.key?.takeIf {
            context.keyConfidence >= .22f && settings.similarity >= .36f
        }
        val default = ComposerKey(0, ComposerScale.MAJOR)
        val fallback = declared.firstOrNull()?.key ?: default
        val hasDeclaredKey = declared.size > 1 || fallback != default
        val base = if (hasDeclaredKey) fallback else inferred ?: fallback
        val contrastKeys = plan.sections.associateWith { section ->
            if (section != plan.sections.first() && section.theme != plan.sections.first().theme &&
                context.noteCount == 0 && !hasDeclaredKey && settings.form != ComposerForm.LOOP &&
                section.end - section.start >= 4 && random.nextFloat() < (settings.complexity - .50f) * .8f
            ) {
                val relative = base.steps.contains(3)
                ComposerKey(pitchClass(base.tonic + if (relative) 3 else 9),
                    if (relative) ComposerScale.MAJOR else ComposerScale.NATURAL_MINOR)
            } else base
        }
        var sectionIndex = 0
        return input.bars.mapIndexed { index, bar ->
            if (index >= plan.sections[sectionIndex].end) sectionIndex++
            when {
                hasDeclaredKey -> declared.lastOrNull { it.beat <= bar.start }?.key ?: fallback
                settings.similarity >= .65f && context.localKeys[bar.number] != null -> context.localKeys.getValue(bar.number)
                else -> contrastKeys.getValue(plan.sections[sectionIndex])
            }
        }
    }

    private fun options(key: ComposerKey, settings: ComposerSettings): List<Option> {
        val scale = when (key.scale) {
            ComposerScale.MAJOR_PENTATONIC -> ComposerScale.MAJOR.steps
            ComposerScale.MINOR_PENTATONIC -> ComposerScale.NATURAL_MINOR.steps
            else -> key.steps
        }
        val color = settings.style.colour * .60f + settings.complexity * .40f
        val output = mutableListOf<Option>()
        for ((degree, step) in scale.withIndex()) {
            val root = pitchClass(key.tonic + step)
            fun interval(offset: Int): Int {
                val index = degree + offset
                return scale[index % scale.size] + (index / scale.size) * 12 - step
            }
            val intervals = listOf(0, interval(2), interval(4)).filter { it <= 21 }
            val tension = when (step) {
                0 -> .08f
                5, 9 -> .35f
                7 -> .71f
                11, 1 -> .82f
                else -> .49f
            }
            val chord = Chord(root, intervals)
            output += Option(chord, tension, .49f)
            if (scale.size >= 5 && color >= .29f) {
                val seventh = interval(6)
                if (seventh <= 21) output += Option(Chord(root, (intervals + seventh).distinct()), tension + .05f, color - .04f)
                if (intervals.last() == 7 && color >= .46f && step in listOf(0, 5, 7, 9)) {
                    output += Option(Chord(root, intervals + 14), tension + .11f, color + .10f)
                    if (color > .62f && seventh in 9..11) {
                        output += Option(Chord(root, intervals + listOf(seventh, 14)), tension + .16f, color + .09f)
                    }
                }
            }
            if (intervals.size >= 3 && (degree == 1 || step in listOf(0, 5, 7, 9)) && color >= .42f) {
                output += Option(chord.copy(bass = pitchClass(root + intervals[1])), tension + .02f, .30f)
            }
        }
        val dominant = pitchClass(key.tonic + 7)
        if (settings.style.functional > .49f) {
            output += Option(Chord(dominant, listOf(0, 4, 7, 10)), .82f, .35f, key.tonic)
        }
        if (color >= .47f) {
            output += Option(Chord(dominant, listOf(0, 5, 7)), .65f, .35f, key.tonic)
            output += Option(Chord(pitchClass(key.tonic + 5), listOf(0, 3, 7)), .58f, .19f + settings.tension(), key.tonic)
            output += Option(Chord(pitchClass(key.tonic + 10), listOf(0, 4, 7), key.tonic), .50f, .22f + color * .3f)
        }
        if (settings.complexity >= .55f && settings.style.functional > .47f) {
            for (destination in listOf(2, 5, 7, 9).filter { it in scale }) {
                val target = pitchClass(key.tonic + destination)
                output += Option(Chord(pitchClass(target + 7), listOf(0, 4, 7, 10)), .90f, .21f, target)
            }
        }
        return output.distinctBy { it.chord }
    }

    private fun localScore(
        option: Option, key: ComposerKey, cadence: Cadence, arrival: Boolean, nearArrival: Boolean,
        first: Boolean, tension: Float, settings: ComposerSettings,
    ): Float {
        val degree = pitchClass(option.chord.root - key.tonic)
        val root = option.chord.bass == option.chord.root
        val stability = if (degree == 0 && root) 1f else 0f
        var score = option.preference - abs(option.tension - tension) * (1f + settings.style.functional * .35f)
        if (first) score += stability * 2.2f
        if (arrival) score += when (cadence) {
            Cadence.AUTHENTIC, Cadence.PLAGAL -> stability * 4.1f
            Cadence.HALF -> if (degree == 7 && root) 2.7f else 0f
            Cadence.LOOP -> if (degree in listOf(0, 5, 7, 9, 10)) 1.2f else 0f
            Cadence.OPEN -> if (degree in listOf(2, 5, 7, 9)) .70f else 0f
        }
        if (nearArrival) score += when (cadence) {
            Cadence.AUTHENTIC -> if (degree == 7) 2.2f else 0f
            Cadence.PLAGAL -> if (degree == 5) 2.2f else 0f
            Cadence.HALF -> if (degree in listOf(2, 5)) 1.1f else 0f
            else -> 0f
        }
        return score
    }

    private fun transition(path: Path, next: Option, key: ComposerKey, settings: ComposerSettings): Float {
        val previous = path.option
        if (previous.chord.root == next.chord.root) {
            val permittedHold = 1.8f - settings.harmonicMotion() * 3f
            return permittedHold - (path.run - 1) * (.28f + settings.harmonicMotion() * .7f) -
                if (previous.chord != next.chord) .24f else 0f
        }
        val function = functionalMovement(previous.chord, next.chord, key)
        val resolution = if (previous.resolvesTo == null) 0f else if (previous.resolvesTo == next.chord.root) .93f else -.65f
        val common = previous.chord.tones.intersect(next.chord.tones).size
        return function * settings.style.functional + common * (1 - settings.style.functional) * .27f + resolution
    }

    private fun functionalMovement(fromChord: Chord, toChord: Chord, key: ComposerKey): Float {
        val from = pitchClass(fromChord.root - key.tonic)
        val to = pitchClass(toChord.root - key.tonic)
        return when {
            from == to -> .08f
            from in listOf(2, 5) && to == 7 -> .90f
            from in listOf(7, 11) && to == 0 -> 1.04f
            from == 0 && to in listOf(2, 5, 9) -> .51f
            from == 7 && to == 9 -> .55f
            from in listOf(3, 8, 10) && to in listOf(0, 5) -> .32f
            else -> -.13f
        }
    }

    private fun melodyPivot(
        bar: ComposerBar,
        key: ComposerKey,
        context: ComposerContext,
        options: List<Option>,
        entering: Chord?,
        exiting: Chord?,
        settings: ComposerSettings,
    ): HarmonicBar? {
        val notes = context.byBar[bar.number].orEmpty()
        val melody = notes.filter(context.referenceMotion::containsKey)
        if (bar.length < 1.5f || melody.size < 3) return null

        val threshold = .13f + (1f - settings.harmonicMotion()) * .11f +
            (1f - settings.style.functional) * .06f
        val singleFit = options.maxOf { ReferenceHarmony.fit(it.chord, notes, bar, context.referenceMotion) }
        val pulse = bar.pulse.coerceAtLeast(.5f)
        val pulses = (bar.length / pulse).roundToInt()
        val pivots = (1 until pulses).sortedBy { abs(it - pulses / 2f) }.take(3)
        var ranked = Float.NEGATIVE_INFINITY
        var best: HarmonicBar? = null

        data class Fit(val option: Option, val score: Float)
        for (division in pivots) {
            val pivot = bar.start + (division * pulse * 4f).roundToInt() / 4f
            if (pivot - bar.start < .65f || bar.end - pivot < .65f) continue
            val closeAttack = melody.any { abs(it.startBeat - pivot) <= .20f }
            val before = melody.any { it.startBeat < pivot && it.effectiveBeats >= .25f }
            val after = melody.any { it.startBeat >= pivot && it.effectiveBeats >= .25f }
            if (!closeAttack || !before || !after) continue

            fun rank(start: Float, end: Float): List<Fit> = options.map {
                Fit(it, ReferenceHarmony.fit(it.chord, notes, bar, context.referenceMotion, start, end))
            }.sortedByDescending { it.score }.distinctBy { it.option.chord.root }.take(4)

            val left = rank(bar.start, pivot)
            val right = rank(pivot, bar.end)
            for (first in left) {
                for (second in right) {
                    if (first.option.chord.root == second.option.chord.root) continue
                    val evidence = (first.score * (pivot - bar.start) + second.score * (bar.end - pivot)) / bar.length
                    if (minOf(first.score, second.score) < .72f || evidence - singleFit < threshold) continue
                    val a = first.option.chord
                    val b = second.option.chord
                    val motion = functionalMovement(a, b, key) + (entering?.let { functionalMovement(it, a, key) } ?: 0f) * .45f +
                        (exiting?.let { functionalMovement(b, it, key) } ?: 0f) * .45f
                    val rank = evidence + motion * settings.style.functional * .15f +
                        (first.option.preference + second.option.preference) * .04f -
                        abs(pivot - (bar.start + bar.length / 2f)) * .025f
                    if (rank > ranked) {
                        ranked = rank
                        best = HarmonicBar(a, key, pivot, b)
                    }
                }
            }
        }
        return best
    }
}
