package com.scoreforge.app.composition

import com.scoreforge.app.music.ScoreNote
import kotlin.math.roundToInt

internal fun pitchClass(pitch: Int): Int = Math.floorMod(pitch, 12)

enum class ComposerScale(val label: String, val steps: List<Int>) {
    MAJOR("Major", listOf(0, 2, 4, 5, 7, 9, 11)),
    NATURAL_MINOR("Natural minor", listOf(0, 2, 3, 5, 7, 8, 10)),
    HARMONIC_MINOR("Harmonic minor", listOf(0, 2, 3, 5, 7, 8, 11)),
    MELODIC_MINOR("Melodic minor", listOf(0, 2, 3, 5, 7, 9, 11)),
    DORIAN("Dorian", listOf(0, 2, 3, 5, 7, 9, 10)),
    PHRYGIAN("Phrygian", listOf(0, 1, 3, 5, 7, 8, 10)),
    LYDIAN("Lydian", listOf(0, 2, 4, 6, 7, 9, 11)),
    MIXOLYDIAN("Mixolydian", listOf(0, 2, 4, 5, 7, 9, 10)),
    LOCRIAN("Locrian", listOf(0, 1, 3, 5, 6, 8, 10)),
    MAJOR_PENTATONIC("Major pentatonic", listOf(0, 2, 4, 7, 9)),
    MINOR_PENTATONIC("Minor pentatonic", listOf(0, 3, 5, 7, 10)),
    CUSTOM("Custom intervals", emptyList()),
}

data class ComposerKey(
    val tonic: Int,
    val scale: ComposerScale,
    val customIntervals: List<Int> = emptyList(),
) {
    init {
        require(tonic in 0..11)
        require(scale != ComposerScale.CUSTOM || (
            customIntervals.size in 3..12 && customIntervals.firstOrNull() == 0 &&
                customIntervals == customIntervals.distinct().sorted() && customIntervals.last() <= 11
            )) { "Enter 3–12 distinct semitone intervals beginning with 0." }
    }

    val steps: List<Int> get() = if (scale == ComposerScale.CUSTOM) customIntervals else scale.steps
    val label: String get() = "${pitchNames[tonic]} ${scale.label.lowercase()}"
    fun contains(pitch: Int): Boolean = pitchClass(pitch - tonic) in steps

    companion object {
        val pitchNames = listOf("C", "C♯", "D", "E♭", "E", "F", "F♯", "G", "A♭", "A", "B♭", "B")
    }
}

enum class ComposerStyle(
    val label: String,
    internal val density: Float,
    internal val harmonicMotion: Float,
    internal val colour: Float,
    internal val dynamics: Int,
    internal val register: Int,
    internal val functional: Float,
    internal val partPattern: PartPattern,
) {
    EXPLORATION("Nostalgic exploration", .25f, .34f, .60f, 58, 1, .25f, PartPattern.BROKEN),
    AMBIENT("Ambient", .13f, .18f, .66f, 48, 0, .14f, PartPattern.SUSTAINED),
    PIANO("Atmospheric piano", .40f, .54f, .54f, 66, 2, .61f, PartPattern.BROKEN),
    CLASSICAL("Classical", .53f, .74f, .25f, 77, 0, .94f, PartPattern.ALTERNATING),
    RPG("Fantasy RPG", .51f, .68f, .49f, 75, 2, .63f, PartPattern.BROKEN),
    CHIPTUNE("Chiptune", .72f, .71f, .18f, 88, 4, .61f, PartPattern.PULSE),
    CINEMATIC("Cinematic", .43f, .57f, .62f, 77, -2, .49f, PartPattern.OSTINATO),
    SYNTHWAVE("Synthwave", .62f, .52f, .36f, 86, -1, .39f, PartPattern.PULSE),
    JAZZ("Jazz", .65f, .83f, .90f, 80, 0, .83f, PartPattern.SYNCOPATED),
}

enum class PartPattern { BROKEN, SUSTAINED, ALTERNATING, PULSE, OSTINATO, SYNCOPATED }

enum class ComposerMood(
    val label: String,
    internal val energy: Float,
    internal val tension: Float,
    internal val register: Int,
) {
    PEACEFUL("Peaceful", -.25f, -.2f, 0),
    NOSTALGIC("Nostalgic", -.1f, -.03f, 0),
    LONELY("Lonely", -.32f, .05f, -1),
    MYSTERIOUS("Mysterious", -.12f, .26f, -2),
    MELANCHOLIC("Melancholic", -.18f, .12f, -2),
    HOPEFUL("Hopeful", .08f, -.1f, 2),
    JOYFUL("Joyful", .25f, -.15f, 3),
    OMINOUS("Ominous", -.02f, .30f, -4),
    DRAMATIC("Dramatic", .3f, .19f, -1),
    ENERGETIC("Energetic", .38f, .08f, 1),
    TRIUMPHANT("Triumphant", .28f, -.04f, 3),
    DREAMLIKE("Dreamlike", -.17f, .03f, 2),
}

enum class ComposerRole(val label: String, val defaultRange: IntRange, val maxPolyphony: Int) {
    MELODY("Melody", 59..84, 1),
    SECONDARY("Secondary melody", 55..76, 1),
    COUNTERMELODY("Countermelody", 48..72, 1),
    HARMONY("Harmony voice", 51..71, 1),
    BASS("Bass", 32..53, 1),
    CHORDS("Chords", 45..70, 4),
    ARPEGGIO("Arpeggio", 47..76, 1),
    ACCOMPANIMENT("Rhythmic accompaniment", 45..73, 3),
    TEXTURE("Atmospheric texture", 59..86, 2),
    PAD("Sustained pad", 43..70, 4),
    PERCUSSION("Percussion", 35..51, 2),
    ACCENTS("Decorative accents", 62..87, 1),
    DRONE("Drone", 36..55, 1),
}

enum class ComposerForm(val label: String, internal val sections: List<String>) {
    ARC("Intro · develop · climax · resolve", listOf("A", "B", "C", "A")),
    BINARY("A–B", listOf("A", "B")),
    TERNARY("A–B–A", listOf("A", "B", "A")),
    RONDO("A–B–A–C–A", listOf("A", "B", "A", "C", "A")),
    VERSE_CHORUS("Verse and chorus", listOf("Verse", "Chorus", "Verse", "Chorus")),
    VARIATIONS("Theme and variations", listOf("A", "A", "A", "A")),
    THROUGH("Through-composed", listOf("A", "B", "C", "D", "E", "F")),
    AMBIENT("Gradual evolution", listOf("A", "A", "B", "A")),
    LOOP("Loop", listOf("A", "B", "A")),
    CUSTOM("Custom form", emptyList()),
    PERIOD("Question and answer", listOf("A")),
}

enum class ComposerQuality(
    val label: String,
    internal val width: Int,
    internal val realizations: Int,
    internal val refinementPasses: Int,
) {
    QUICK("Quick", 2, 1, 0),
    BALANCED("Balanced", 4, 2, 1),
    HIGH("High", 7, 3, 1),
    MAXIMUM("Maximum", 10, 4, 2),
}

data class ComposerSettings(
    val style: ComposerStyle = ComposerStyle.EXPLORATION,
    val mood: ComposerMood = ComposerMood.NOSTALGIC,
    val secondaryMood: ComposerMood? = null,
    val moodBlend: Float = 0.35f,
    val form: ComposerForm = ComposerForm.ARC,
    val customSections: List<String> = emptyList(),
    val quality: ComposerQuality = ComposerQuality.BALANCED,
    val key: ComposerKey? = null,
    val density: Float = .5f,
    val complexity: Float = .5f,
    val harmonicRhythm: Float = .5f,
    val variation: Float = .45f,
    val expression: Float = .55f,
    val similarity: Float = .65f,
    val phraseBars: Int = 4,
    val seed: Int = 1403,
    val alternatives: Int = 3,
) {
    init {
        require(listOf(moodBlend, density, complexity, harmonicRhythm, variation, expression, similarity).all { it in 0f..1f })
        require(phraseBars in 2..8 && alternatives in 1..4)
        require(form != ComposerForm.CUSTOM ||
            (customSections.size in 1..12 && customSections.all { it.isNotBlank() && it.length <= 16 }))
    }

    internal fun harmonicMotion(): Float =
        (style.harmonicMotion + (harmonicRhythm - .5f) * .84f).coerceIn(.06f, .96f)

    internal fun energy(): Float = blend(mood.energy, secondaryMood?.energy)
    internal fun tension(): Float = blend(mood.tension, secondaryMood?.tension)
    internal fun register(): Int = blend(mood.register.toFloat(), secondaryMood?.register?.toFloat()).roundToInt()
    private fun blend(primary: Float, secondary: Float?): Float =
        secondary?.let { primary + (it - primary) * moodBlend } ?: primary
}

data class ComposerPart(val role: ComposerRole, val range: IntRange = role.defaultRange) {
    init {
        require(!range.isEmpty() && range.first >= 0 && range.last <= 127) { "MIDI range must be between 0 and 127." }
    }
}

data class ComposerBar(val number: Int, val start: Float, val end: Float, val numerator: Int, val denominator: Int) {
    val length: Float get() = end - start
    internal val pulse: Float
        get() = if (denominator >= 8 && numerator > 3 && numerator % 3 == 0) 12f / denominator else 4f / denominator
}

data class DeclaredKey(val beat: Float, val key: ComposerKey)

data class ComposerInput(
    val settings: ComposerSettings,
    val bars: List<ComposerBar>,
    val parts: List<ComposerPart>,
    val referenceTracks: List<List<ScoreNote>> = emptyList(),
    val declaredKeys: List<DeclaredKey> = emptyList(),
    val chordLocks: Map<Int, Chord> = emptyMap(),
    val writableBars: List<Set<Int>> = parts.map { bars.mapTo(linkedSetOf(), ComposerBar::number) },
) {
    init {
        require(bars.size in 1..160 && parts.size in 1..16)
        require(bars.all { it.start.isFinite() && it.end.isFinite() && it.start >= 0 && it.length > 0 &&
            it.numerator in 1..32 && it.denominator in setOf(1, 2, 4, 8, 16, 32, 64, 128) })
        require(bars.zipWithNext().all { (a, b) -> a.number + 1 == b.number && a.end == b.start })
        val numbers = bars.map(ComposerBar::number).toSet()
        require(chordLocks.keys.all { it in numbers })
        require(writableBars.size == parts.size && writableBars.all { numbers.containsAll(it) })
    }
}

enum class Cadence { OPEN, HALF, AUTHENTIC, PLAGAL, LOOP }

enum class PhraseFunction { INDEPENDENT, QUESTION, ANSWER }

data class Motif(val degrees: List<Int>, val syncopated: Boolean, val pickup: Boolean)
data class ComposerSection(val theme: String, val start: Int, val end: Int, val energy: Float, val occurrence: Int)
data class ComposerPhrase(
    val start: Int,
    val end: Int,
    val section: ComposerSection,
    val cadence: Cadence,
    val motif: Motif,
    val variation: Int,
    val function: PhraseFunction = PhraseFunction.INDEPENDENT,
    val sharedOpeningBars: Int = 0,
)
data class CompositionPlan(val sections: List<ComposerSection>, val phrases: List<ComposerPhrase>)
data class HarmonicBar(val chord: Chord, val key: ComposerKey, val changeAt: Float? = null, val secondChord: Chord? = null) {
    internal fun at(beat: Float): Chord = if (changeAt != null && beat >= changeAt) secondChord ?: chord else chord
    internal val last: Chord get() = secondChord ?: chord
}

data class KeyGuess(val key: ComposerKey, val score: Double)
data class ChordGuess(val chord: Chord, val fit: Float, val confidence: Float)
data class ComposerContext(
    val keyGuesses: List<KeyGuess>,
    val keyConfidence: Float,
    val noteCount: Int,
    val pitchRange: IntRange?,
    val averageVelocity: Int?,
    val notesPerBeat: Float?,
    val motif: Motif?,
    val localKeys: Map<Int, ComposerKey>,
    val chordGuesses: Map<Int, ChordGuess>,
    internal val byBar: Map<Int, List<ScoreNote>>,
    internal val referenceMotion: Map<ScoreNote, ReferenceMotion> = emptyMap(),
)

data class ComposerMetrics(
    val harmony: Float,
    val voiceLeading: Float,
    val motif: Float,
    val rhythm: Float,
    val structure: Float,
    val space: Float,
    val context: Float?,
    val overall: Float,
)

data class ComposerCandidate(
    val seed: Int,
    val plan: CompositionPlan,
    val harmony: List<HarmonicBar>,
    val parts: List<List<ScoreNote>>,
    val metrics: ComposerMetrics,
    val revisedPhrases: Int,
)

data class ComposerResult(val input: ComposerInput, val context: ComposerContext, val candidates: List<ComposerCandidate>)
data class ComposerProgress(val label: String, val completed: Int, val total: Int)
