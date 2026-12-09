package com.scoreforge.app.ui

import android.content.Context
import com.scoreforge.app.composition.ComposerForm
import com.scoreforge.app.composition.ComposerKey
import com.scoreforge.app.composition.ComposerMood
import com.scoreforge.app.composition.ComposerPart
import com.scoreforge.app.composition.ComposerQuality
import com.scoreforge.app.composition.ComposerRole
import com.scoreforge.app.composition.ComposerScale
import com.scoreforge.app.composition.ComposerSettings
import com.scoreforge.app.composition.ComposerStyle
import java.io.StringReader
import java.io.StringWriter
import java.util.Properties

internal data class ComposerPreset(
    val name: String,
    val settings: ComposerSettings,
    val measures: Int,
    val chords: String,
    val parts: List<ComposerPart>,
) {
    init {
        require(name.isNotBlank() && name.length <= 80) { "Use a preset name of 1–80 characters." }
        require(measures in 1..160 && parts.size in 1..16) { "The preset has an invalid measure or part count." }
        require(chords.length <= 4096) { "The preset chord progression is too long." }
    }
}

internal object ComposerPresetStorage {
    private const val STORE = "score_forge_composer_presets"
    private const val VERSION = "score-forge-composer-1"

    fun list(context: Context): List<ComposerPreset> =
        context.getSharedPreferences(STORE, Context.MODE_PRIVATE).all.values.filterIsInstance<String>()
            .mapNotNull { runCatching { decode(it) }.getOrNull() }.sortedBy { it.name.lowercase() }

    fun save(context: Context, preset: ComposerPreset) {
        context.getSharedPreferences(STORE, Context.MODE_PRIVATE).edit().putString(preset.name, encode(preset)).apply()
    }

    fun encode(preset: ComposerPreset): String {
        val settings = preset.settings
        val properties = Properties().apply {
            setProperty("format", VERSION)
            setProperty("name", preset.name)
            setProperty("measures", preset.measures.toString())
            setProperty("chords", preset.chords)
            setProperty("style", settings.style.name)
            setProperty("mood", settings.mood.name)
            setProperty("mood.secondary", settings.secondaryMood?.name.orEmpty())
            setProperty("mood.blend", settings.moodBlend.toString())
            setProperty("form", settings.form.name)
            setProperty("form.sections", settings.customSections.size.toString())
            settings.customSections.forEachIndexed { i, label -> setProperty("form.section.$i", label) }
            setProperty("quality", settings.quality.name)
            settings.key?.let { key ->
                setProperty("key.tonic", key.tonic.toString())
                setProperty("key.scale", key.scale.name)
                setProperty("key.intervals", key.customIntervals.joinToString(","))
            }
            setProperty("density", settings.density.toString())
            setProperty("complexity", settings.complexity.toString())
            setProperty("harmonicRhythm", settings.harmonicRhythm.toString())
            setProperty("variation", settings.variation.toString())
            setProperty("expression", settings.expression.toString())
            setProperty("similarity", settings.similarity.toString())
            setProperty("phraseBars", settings.phraseBars.toString())
            setProperty("seed", settings.seed.toString())
            setProperty("alternatives", settings.alternatives.toString())
            setProperty("parts", preset.parts.size.toString())
            preset.parts.forEachIndexed { i, part ->
                setProperty("part.$i.role", part.role.name)
                setProperty("part.$i.low", part.range.first.toString())
                setProperty("part.$i.high", part.range.last.toString())
            }
        }
        return StringWriter().also { properties.store(it, "Score Forge Composer preset") }.toString()
    }

    fun decode(data: String): ComposerPreset {
        require(data.length in 1..32767) { "The preset file is empty or too large." }
        val values = Properties().apply { load(StringReader(data)) }
        require(values.getProperty("format") == VERSION) { "This file uses an unsupported Composer preset format." }
        fun value(key: String): String = requireNotNull(values.getProperty(key)) { "The preset is missing $key." }
        val partCount = value("parts").toInt()
        val sectionCount = value("form.sections").toInt()
        require(partCount in 1..16 && sectionCount in 0..12) { "The preset has an invalid part or section count." }
        val key = values.getProperty("key.tonic")?.let {
            ComposerKey(it.toInt(), ComposerScale.valueOf(value("key.scale")),
                value("key.intervals").takeIf(String::isNotBlank)?.split(',')?.map(String::toInt).orEmpty())
        }
        val settings = ComposerSettings(
            style = ComposerStyle.valueOf(value("style")),
            mood = ComposerMood.valueOf(value("mood")),
            secondaryMood = value("mood.secondary").takeIf(String::isNotBlank)?.let(ComposerMood::valueOf),
            moodBlend = value("mood.blend").toFloat(),
            form = ComposerForm.valueOf(value("form")),
            customSections = (0 until sectionCount).map { value("form.section.$it") },
            quality = ComposerQuality.valueOf(value("quality")),
            key = key,
            density = value("density").toFloat(),
            complexity = value("complexity").toFloat(),
            harmonicRhythm = values.getProperty("harmonicRhythm", "0.5").toFloat(),
            variation = value("variation").toFloat(),
            expression = value("expression").toFloat(),
            similarity = value("similarity").toFloat(),
            phraseBars = value("phraseBars").toInt(),
            seed = value("seed").toInt(),
            alternatives = value("alternatives").toInt(),
        )
        val parts = (0 until partCount).map {
            ComposerPart(ComposerRole.valueOf(value("part.$it.role")), value("part.$it.low").toInt()..value("part.$it.high").toInt())
        }
        return ComposerPreset(value("name"), settings, value("measures").toInt(), value("chords"), parts)
    }
}
