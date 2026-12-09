package com.scoreforge.app.composition

import kotlin.math.roundToInt
import kotlin.random.Random

internal object CompositionPlanner {
    private val contours = listOf(
        listOf(0, 2, 1, 0), listOf(0, 1, 3, 2), listOf(0, -2, -1, 1),
        listOf(0, 0, 2, 1), listOf(0, 3, 2, 1), listOf(0, 1, -1, 0),
    )

    fun plan(input: ComposerInput, context: ComposerContext, random: Random): CompositionPlan {
        val settings = input.settings
        val count = input.bars.size
        val form = if (settings.form == ComposerForm.CUSTOM) settings.customSections else settings.form.sections
        val supportedCount = when {
            settings.form == ComposerForm.ARC && count in 6..10 -> 2
            count < form.size * 2 && settings.form != ComposerForm.CUSTOM -> (count / 2).coerceIn(1, form.size)
            else -> minOf(count, form.size)
        }
        val themes = if (supportedCount in 2 until form.size && settings.form in
            setOf(ComposerForm.ARC, ComposerForm.TERNARY, ComposerForm.RONDO, ComposerForm.LOOP)
        ) form.take(supportedCount - 1) + form.last() else form.take(supportedCount)
        val occurrences = mutableMapOf<String, Int>()
        val sections = themes.mapIndexed { index, theme ->
            val start = (count * index.toFloat() / themes.size).roundToInt()
            val end = (count * (index + 1f) / themes.size).roundToInt()
            val energy = when (settings.form) {
                ComposerForm.AMBIENT -> .24f + index.toFloat() / themes.size * .29f
                ComposerForm.VERSE_CHORUS -> if (theme == "Chorus") .85f else .39f
                ComposerForm.VARIATIONS, ComposerForm.THROUGH -> .30f + index.toFloat() / themes.size * .62f
                else -> when {
                    themes.size == 1 -> .52f
                    index == 0 -> .32f
                    index == themes.lastIndex && theme == themes.first() -> .43f
                    else -> .48f + .40f * index / (themes.size - 1)
                }
            }
            val occurrence = occurrences.merge(theme, 1, Int::plus) ?: 1
            ComposerSection(theme, start, end, (energy + settings.energy() * .35f).coerceIn(.1f, .98f), occurrence)
        }
        val motives = mutableMapOf<String, Motif>()
        val phrases = buildList {
            for (section in sections) {
                val motif = motives.getOrPut(section.theme) {
                    context.motif?.takeIf { section == sections.first() && settings.similarity >= .50f }
                        ?: Motif(
                            degrees = contours.random(random),
                            syncopated = random.nextFloat() < settings.style.density * .65f,
                            pickup = random.nextFloat() < (.20f + settings.style.density * .3f),
                        )
                }
                val span = section.end - section.start
                val minimum = if (settings.form == ComposerForm.PERIOD && span >= 4) 2 else 1
                val phraseCount = ((span + settings.phraseBars / 2) / settings.phraseBars).coerceAtLeast(minimum)
                for (index in 0 until phraseCount) {
                    val start = section.start + span * index / phraseCount
                    val end = section.start + span * (index + 1) / phraseCount
                    val cadence = when {
                        end == count && settings.form == ComposerForm.LOOP -> Cadence.LOOP
                        end == count -> if (settings.style.functional >= .48f) Cadence.AUTHENTIC else Cadence.PLAGAL
                        end == section.end && section.occurrence > 1 -> Cadence.PLAGAL
                        end == section.end -> if (settings.style.functional >= .60f) Cadence.HALF else Cadence.OPEN
                        index % 2 == 0 -> Cadence.OPEN
                        else -> Cadence.PLAGAL
                    }
                    add(ComposerPhrase(start, end, section, cadence, motif, (index + section.occurrence - 1) % 5))
                }
            }
        }
        return CompositionPlan(sections, pairPhrases(phrases, input))
    }

    private fun pairPhrases(phrases: List<ComposerPhrase>, input: ComposerInput): List<ComposerPhrase> = buildList {
        var index = 0
        val functional = input.settings.style.functional >= .48f
        while (index < phrases.size) {
            val question = phrases[index++]
            val answer = phrases.getOrNull(index)
            if (answer != null && question.section.theme == answer.section.theme &&
                question.end - question.start >= 2 && answer.end - answer.start >= 2 && answer.cadence != Cadence.LOOP
            ) {
                val shorterPhrase = minOf(question.end - question.start, answer.end - answer.start)
                val openingBars = (0 until minOf(2, shorterPhrase / 2)).takeWhile { offset ->
                    val first = input.bars[question.start + offset]
                    val second = input.bars[answer.start + offset]
                    first.length == second.length && first.numerator == second.numerator &&
                        first.denominator == second.denominator
                }.size
                add(question.copy(function = PhraseFunction.QUESTION, sharedOpeningBars = openingBars,
                    cadence = if (functional) Cadence.HALF else Cadence.OPEN))
                add(answer.copy(motif = question.motif, function = PhraseFunction.ANSWER, sharedOpeningBars = openingBars,
                    cadence = if (functional) Cadence.AUTHENTIC else Cadence.PLAGAL))
                index++
            } else {
                add(question)
            }
        }
    }
}
