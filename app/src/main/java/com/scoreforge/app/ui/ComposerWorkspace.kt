package com.scoreforge.app.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.scoreforge.app.audio.ImportedSoundFont
import com.scoreforge.app.audio.ScorePlaybackEngine
import com.scoreforge.app.audio.SoundFontEngine
import com.scoreforge.app.audio.SoundFontPreset
import com.scoreforge.app.composition.ComposerCandidate
import com.scoreforge.app.composition.ComposerForm
import com.scoreforge.app.composition.ComposerKey
import com.scoreforge.app.composition.ComposerMode
import com.scoreforge.app.composition.ComposerMood
import com.scoreforge.app.composition.ComposerPart
import com.scoreforge.app.composition.ComposerProgress
import com.scoreforge.app.composition.ComposerProtection
import com.scoreforge.app.composition.ComposerQuality
import com.scoreforge.app.composition.ComposerResult
import com.scoreforge.app.composition.ComposerRole
import com.scoreforge.app.composition.ComposerScale
import com.scoreforge.app.composition.ComposerScore
import com.scoreforge.app.composition.ComposerSettings
import com.scoreforge.app.composition.ComposerStyle
import com.scoreforge.app.composition.ComposerTarget
import com.scoreforge.app.composition.ProceduralComposer
import com.scoreforge.app.music.NoteDuration
import com.scoreforge.app.music.ScoreNote
import com.scoreforge.app.music.ScoreProjectSnapshot
import com.scoreforge.app.music.ScoreTempos
import com.scoreforge.app.music.ScoreTrack
import com.scoreforge.app.music.ScoreTracks
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt
import kotlin.random.Random

private data class DraftPart(
    val role: ComposerRole,
    val preset: SoundFontPreset?,
    val low: String = role.defaultRange.first.toString(),
    val high: String = role.defaultRange.last.toString(),
) {
    fun toPart(): ComposerPart {
        val start = requireNotNull(low.toIntOrNull()) { "Enter a low MIDI note for ${role.label}." }
        val end = requireNotNull(high.toIntOrNull()) { "Enter a high MIDI note for ${role.label}." }
        return ComposerPart(role, start..end)
    }
}

private data class CandidateRun(
    val id: Int,
    val work: ComposerScore.Work,
    val result: ComposerResult,
    val kept: Boolean = false,
)

@Composable
internal fun ComposerWorkspace(
    snapshot: ScoreProjectSnapshot,
    cursorMeasure: Int,
    selectedEventIndex: Int,
    library: ImportedSoundFont?,
    presets: List<SoundFontPreset>,
    defaultPreset: SoundFontPreset?,
    onDismiss: () -> Unit,
    onAccept: (ComposerScore.Work, ComposerCandidate, Set<Int>, Set<Int>, String?) -> String?,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val preview = remember { ScorePlaybackEngine(transport = null) }
    val active = snapshot.tracks[snapshot.activeTrackIndex]
    val capacity = ScoreTracks.MAX_TRACKS - snapshot.tracks.size
    var mode by remember { mutableStateOf(if (capacity > 0) ComposerMode.NEW_PARTS else ComposerMode.REPLACE) }
    var settings by remember { mutableStateOf(ComposerSettings()) }
    var start by remember { mutableStateOf(cursorMeasure.toString()) }
    var length by remember { mutableStateOf("16") }
    var newParts by remember { mutableStateOf(listOf(DraftPart(ComposerRole.MELODY, defaultPreset))) }
    var existingPart by remember { mutableStateOf(DraftPart(ComposerRole.MELODY, null)) }
    var targetId by remember { mutableIntStateOf(active.id) }
    var references by remember {
        mutableStateOf(snapshot.tracks.filter { it.notes.isNotEmpty() }.mapTo(linkedSetOf(), ScoreTrack::id).toSet())
    }
    var lockedTracks by remember { mutableStateOf(setOf<Int>()) }
    var lockedMeasures by remember { mutableStateOf("") }
    var protectNote by remember { mutableStateOf(selectedEventIndex >= 0) }
    var chords by remember { mutableStateOf("") }
    var keyRoot by remember { mutableStateOf<Int?>(null) }
    var keyScale by remember { mutableStateOf(ComposerScale.MAJOR) }
    var customScale by remember { mutableStateOf("0, 2, 4, 7, 9") }
    var customForm by remember { mutableStateOf("A, B, A") }
    var seed by remember { mutableStateOf(settings.seed.toString()) }
    var advanced by remember { mutableStateOf(false) }
    var instrumentDetails by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf<ComposerProgress?>(null) }
    var job by remember { mutableStateOf<Job?>(null) }
    var notice by remember { mutableStateOf<String?>(null) }
    var candidatesOpen by remember { mutableStateOf(false) }
    var runs by remember { mutableStateOf(listOf<CandidateRun>()) }
    var runSerial by remember { mutableIntStateOf(0) }
    var currentRun by remember { mutableIntStateOf(0) }
    var currentSeed by remember { mutableIntStateOf(0) }
    var auditionVersion by remember { mutableIntStateOf(0) }
    var auditioning by remember { mutableStateOf(false) }
    var synthReady by remember { mutableStateOf(false) }
    var synthHasLibrary by remember { mutableStateOf(false) }
    var presetName by remember { mutableStateOf("Exploration") }
    var savedPresets by remember { mutableStateOf(ComposerPresetStorage.list(context)) }
    val running = job != null
    val run = runs.firstOrNull { it.id == currentRun }
    val candidate = run?.result?.candidates?.firstOrNull { it.seed == currentSeed }
    var acceptedParts by remember(run?.id, candidate?.seed) {
        mutableStateOf(candidate?.parts?.indices?.filter { candidate.parts[it].isNotEmpty() }?.toSet().orEmpty())
    }
    var acceptedMeasures by remember(run?.id, candidate?.seed) { mutableStateOf("") }
    var includeReferences by remember { mutableStateOf(true) }

    fun stopAudition() {
        auditionVersion++
        preview.stop()
        auditioning = false
    }

    LaunchedEffect(library?.localPath) {
        var owned: SoundFontEngine? = null
        try {
            withContext(Dispatchers.IO) {
                if (library != null) {
                    owned = SoundFontEngine.createOrNull()
                    if (owned?.loadSoundFont(library.localPath) != true) {
                        owned?.close()
                        owned = null
                    } else if (defaultPreset != null) {
                        owned.selectPreset(defaultPreset)
                    }
                }
            }
            preview.setSoundFontEngine(owned)
            synthHasLibrary = owned != null
            synthReady = true
            awaitCancellation()
        } finally {
            preview.release()
            preview.setSoundFontEngine(null)
            withContext(NonCancellable + Dispatchers.IO) { owned?.close() }
        }
    }

    fun checkedSettings(): ComposerSettings {
        val scale = keyRoot?.let { root ->
            val intervals = if (keyScale == ComposerScale.CUSTOM) customScale.split(',').map {
                requireNotNull(it.trim().toIntOrNull()) { "Enter custom semitone intervals separated by commas." }
            } else emptyList()
            ComposerKey(root, keyScale, intervals)
        }
        return settings.copy(
            key = scale,
            customSections = if (settings.form == ComposerForm.CUSTOM) customForm.split(',').map(String::trim) else emptyList(),
            seed = requireNotNull(seed.toIntOrNull()) { "Enter a whole-number seed between −2147483648 and 2147483647." },
        )
    }

    fun inputPreset(): ComposerPreset = ComposerPreset(presetName, checkedSettings(),
        requireNotNull(length.toIntOrNull()) { "Enter the number of measures." }, chords,
        newParts.map(DraftPart::toPart))

    fun showPreset(preset: ComposerPreset) {
        presetName = preset.name
        settings = preset.settings
        seed = settings.seed.toString()
        keyRoot = settings.key?.tonic
        keyScale = settings.key?.scale ?: ComposerScale.MAJOR
        customScale = settings.key?.customIntervals?.takeIf { it.isNotEmpty() }?.joinToString(", ") ?: "0, 2, 4, 7, 9"
        customForm = settings.customSections.joinToString(", ").ifBlank { "A, B, A" }
        length = preset.measures.toString()
        chords = preset.chords
        if (capacity > 0) newParts = preset.parts.take(capacity).map {
            DraftPart(it.role, defaultPreset, it.range.first.toString(), it.range.last.toString())
        }
        notice = "Loaded ${preset.name}"
    }

    var pendingPreset by remember { mutableStateOf<ComposerPreset?>(null) }
    val exportPreset = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        val preset = pendingPreset
        pendingPreset = null
        if (uri != null && preset != null) scope.launch {
            notice = runCatching {
                withContext(Dispatchers.IO) {
                    checkNotNull(context.contentResolver.openOutputStream(uri)).bufferedWriter().use {
                        it.write(ComposerPresetStorage.encode(preset))
                    }
                }
                "Exported ${preset.name}"
            }.getOrElse { it.message ?: "The preset could not be exported." }
        }
    }
    val importPreset = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            val parsed = runCatching {
                withContext(Dispatchers.IO) {
                    val data = checkNotNull(context.contentResolver.openInputStream(uri)).bufferedReader().use {
                        val chars = CharArray(32768)
                        var count = 0
                        while (count < chars.size) {
                            val read = it.read(chars, count, chars.size - count)
                            if (read < 0) break
                            count += read
                        }
                        require(count in 1 until chars.size) { "The preset file is empty or too large." }
                        String(chars, 0, count)
                    }
                    ComposerPresetStorage.decode(data)
                }
            }
            parsed.onSuccess(::showPreset).onFailure { notice = it.message ?: "This file is not a Score Forge preset." }
        }
    }

    fun playTracks(tracks: List<ScoreTrack>, tempo: List<com.scoreforge.app.music.ScoreTempoChange>,
        meters: List<com.scoreforge.app.music.ScoreTimeSignature>, through: Float) {
        stopAudition()
        val missing = tracks.firstOrNull { track ->
            track.presetProgram != null && (!synthHasLibrary ||
                presets.none { it.bank == track.presetBank && it.program == track.presetProgram })
        }
        if (missing != null) {
            notice = "${missing.name} requires a preset unavailable in the preview SoundFont."
            return
        }
        notice = null
        val version = ++auditionVersion
        auditioning = true
        preview.playTracks(
            tracks, tempo.first().bpm, tempo, through,
            timeSignatures = meters,
            onFinished = { if (auditionVersion == version) auditioning = false },
        )
    }

    fun generate() {
        if (running) return
        stopAudition()
        val work = try {
            val count = requireNotNull(length.toIntOrNull()) { "Enter the number of measures." }
            val first = if (mode == ComposerMode.CONTINUE) ComposerScore.continuationMeasure(snapshot)
                else requireNotNull(start.toIntOrNull()) { "Enter the first measure." }
            val targets = if (mode == ComposerMode.NEW_PARTS) newParts.map {
                val preset = it.preset
                require(preset == null || preset in presets) { "The preset for ${it.role.label} is unavailable." }
                ComposerTarget(it.toPart(), bank = preset?.bank, program = preset?.program)
            } else listOf(ComposerTarget(existingPart.toPart(), targetId))
            val locked = ComposerScore.measureRange(lockedMeasures, 1, 10160)
            val protected = if (protectNote && selectedEventIndex >= 0) mapOf(active.id to setOf(selectedEventIndex))
                else emptyMap()
            ComposerScore.prepare(snapshot, mode, first, count, checkedSettings(), targets, references,
                ComposerProtection(lockedTracks, locked, protected), chords)
        } catch (failure: IllegalArgumentException) {
            notice = failure.message ?: "Check the generation settings."
            return
        }
        notice = null
        progress = ComposerProgress("Preparing generation", 0, 1)
        job = scope.launch {
            try {
                val result = withContext(Dispatchers.Default) {
                    val computation = coroutineContext
                    ProceduralComposer.generate(work.input, computation::ensureActive) { progress = it }
                }
                val added = CandidateRun(++runSerial, work, result)
                runs = (listOf(added) + runs).let { all ->
                    all.filter(CandidateRun::kept) + all.filterNot(CandidateRun::kept).take(6)
                }.sortedByDescending(CandidateRun::id)
                currentRun = added.id
                currentSeed = result.candidates.first().seed
                candidatesOpen = true
            } catch (cancelled: CancellationException) {
                notice = "Generation cancelled."
                throw cancelled
            } catch (failure: Exception) {
                notice = failure.message ?: "Generation failed."
            } finally {
                progress = null
                job = null
            }
        }
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false,
        decorFitsSystemWindows = false)) {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize().safeDrawingPadding()) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Composer", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                    TextButton(onClick = onDismiss) { Text("Back to score") }
                }
                Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ScoreForgeOutlinedButton(onClick = { stopAudition(); candidatesOpen = false }) { Text("Settings") }
                    ScoreForgeOutlinedButton(onClick = { candidatesOpen = true }, enabled = runs.isNotEmpty()) {
                        Text("Candidates")
                    }
                }
                val stage = progress
                if (stage != null) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(stage.label, style = MaterialTheme.typography.bodySmall)
                            LinearProgressIndicator(progress = { stage.completed.toFloat() / stage.total }, modifier = Modifier.fillMaxWidth())
                        }
                        TextButton(onClick = { job?.cancel() }) { Text("Cancel") }
                    }
                }
                notice?.let {
                    Text(it, Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                        color = MaterialTheme.colorScheme.tertiary, style = MaterialTheme.typography.bodyMedium)
                }
                val scroll = rememberScrollState()
                LaunchedEffect(candidatesOpen, currentRun) { scroll.scrollTo(0) }
                Column(Modifier.weight(1f).verticalScroll(scroll).padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (candidatesOpen && run != null && candidate != null) {
                        ComposerChoice("Generation", run, runs, {
                            stopAudition()
                            currentRun = it.id
                            currentSeed = it.result.candidates.first().seed
                        }) { "${it.work.input.settings.style.label} · seed ${it.result.input.settings.seed}${if (it.kept) " · kept" else ""}" }
                        ComposerChoice("Candidate", candidate, run.result.candidates, {
                            stopAudition()
                            currentSeed = it.seed
                        }) { "Seed ${it.seed} · ${percent(it.metrics.overall)} evaluation" }
                        CandidateSummary(run, candidate)
                        if (run.work.referenceIds.isNotEmpty()) {
                            ComposerCheck("Include reference tracks in audition", includeReferences) { includeReferences = it }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ScoreForgeButton(enabled = synthReady, onClick = {
                                if (auditioning) stopAudition() else {
                                    val fallbackEnd = if (synthHasLibrary) null else
                                        minOf(run.work.input.bars.last().number, run.work.input.bars.first().number + 7)
                                    val audio = ComposerScore.audition(run.work, candidate, includeReferences, fallbackEnd,
                                        maxSeconds = if (synthHasLibrary) null else 30.0)
                                    if (audio.tracks.isEmpty()) {
                                        notice = "The audition range contains no audible notes."
                                    } else {
                                        playTracks(audio.tracks, audio.tempo, audio.meters, audio.length)
                                        val bars = run.work.input.bars
                                        if (!synthHasLibrary && notice == null && audio.length < bars.last().end - bars.first().start) {
                                            notice = "Built-in synth auditions up to eight measures or 30 seconds."
                                        }
                                    }
                                }
                            }) { Text(if (auditioning) "Stop" else "Audition") }
                            ScoreForgeOutlinedButton(onClick = {
                                runs = runs.map { if (it.id == run.id) it.copy(kept = !it.kept) else it }
                            }) { Text(if (run.kept) "Unkeep" else "Keep generation") }
                            TextButton(onClick = {
                                stopAudition()
                                val remaining = run.result.candidates.filterNot { it.seed == candidate.seed }
                                if (remaining.isEmpty()) runs = runs.filterNot { it.id == run.id }
                                else runs = runs.map { if (it.id == run.id) it.copy(result = it.result.copy(candidates = remaining)) else it }
                                val next = runs.firstOrNull { it.id == run.id } ?: runs.firstOrNull()
                                currentRun = next?.id ?: 0
                                currentSeed = next?.result?.candidates?.firstOrNull()?.seed ?: 0
                                candidatesOpen = next != null
                            }) { Text("Reject") }
                        }
                        HorizontalDivider()
                        Text("Apply to score", style = MaterialTheme.typography.titleMedium)
                        for ((index, part) in run.work.targets.withIndex()) {
                            val noteCount = candidate.parts[index].size
                            ComposerCheck("${part.part.role.label} · $noteCount notes", index in acceptedParts,
                                enabled = noteCount > 0) {
                                acceptedParts = if (it) acceptedParts + index else acceptedParts - index
                            }
                        }
                        ComposerField("Measures to accept", acceptedMeasures, { acceptedMeasures = it }, "Blank applies the full range")
                        ScoreForgeButton(enabled = acceptedParts.isNotEmpty(), onClick = {
                            try {
                                val bars = run.work.input.bars
                                val selected = ComposerScore.measureRange(acceptedMeasures, bars.first().number, bars.last().number)
                                    .ifEmpty { bars.mapTo(linkedSetOf()) { it.number } }
                                stopAudition()
                                notice = onAccept(run.work, candidate, acceptedParts, selected, library?.localPath)
                            } catch (failure: IllegalArgumentException) {
                                notice = failure.message
                            }
                        }) { Text("Accept selected music") }
                    } else {
                        ComposerChoice("Generation mode", mode, ComposerMode.entries, { mode = it }, ComposerMode::label)
                        if (mode != ComposerMode.NEW_PARTS) {
                            ComposerChoice("Target track", snapshot.tracks.first { it.id == targetId }, snapshot.tracks,
                                { targetId = it.id }, ScoreTrack::name)
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            ComposerField("First measure", if (mode == ComposerMode.CONTINUE)
                                ComposerScore.continuationMeasure(snapshot).toString() else start, { start = it },
                                modifier = Modifier.weight(1f), enabled = mode != ComposerMode.CONTINUE)
                            ComposerField("Measures", length, { length = it }, modifier = Modifier.weight(1f))
                        }
                        ComposerChoice("Style", settings.style, ComposerStyle.entries, { settings = settings.copy(style = it) },
                            ComposerStyle::label)
                        ComposerChoice("Mood", settings.mood, ComposerMood.entries, { settings = settings.copy(mood = it) },
                            ComposerMood::label)
                        ComposerChoice("Form", settings.form, ComposerForm.entries, { settings = settings.copy(form = it) },
                            ComposerForm::label)
                        if (settings.form == ComposerForm.CUSTOM) {
                            ComposerField("Sections", customForm, { customForm = it }, "Comma-separated, for example A, B, A, C")
                        }
                        ComposerChoice("Quality", settings.quality, ComposerQuality.entries,
                            { settings = settings.copy(quality = it) }, ComposerQuality::label)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            ComposerField("Seed", seed, { seed = it }, modifier = Modifier.weight(1f))
                            TextButton(onClick = { seed = Random.nextInt().toString() }) { Text("New seed") }
                        }
                        HorizontalDivider()
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                            Text("Instruments", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                            TextButton(onClick = { instrumentDetails = !instrumentDetails }) {
                                Text(if (instrumentDetails) "Hide ranges" else "Show ranges")
                            }
                        }
                        if (library != null) Text(library.displayName, style = MaterialTheme.typography.bodySmall)
                        else Text("Built-in synth · load a SoundFont from the score editor to choose presets",
                            style = MaterialTheme.typography.bodySmall)
                        if (mode == ComposerMode.NEW_PARTS) {
                            if (capacity == 0) Text("All 16 track slots are in use.")
                            for ((index, part) in newParts.withIndex()) {
                                if (index > 0) HorizontalDivider()
                                ComposerPartFields(part, presets, instrumentDetails,
                                    onChange = { update -> newParts = newParts.mapIndexed { i, old -> if (i == index) update else old } },
                                    onSample = if (part.preset != null && synthReady) { {
                                        val pitch = if (part.role == ComposerRole.PERCUSSION) 36 else 64
                                        val track = ScoreTrack(1, part.role.label, listOf(ScoreNote(pitch, NoteDuration.QUARTER)),
                                            presetBank = part.preset.bank, presetProgram = part.preset.program)
                                        playTracks(listOf(track), listOf(ScoreTempos.DEFAULT), emptyList(), 1f)
                                    } } else null)
                                if (newParts.size > 1) TextButton(onClick = { newParts = newParts.filterIndexed { i, _ -> i != index } }) {
                                    Text("Remove ${part.role.label} part")
                                }
                            }
                            ScoreForgeOutlinedButton(enabled = newParts.size < capacity, onClick = {
                                val suggested = if (newParts.none { it.role == ComposerRole.ARPEGGIO }) ComposerRole.ARPEGGIO
                                    else if (newParts.none { it.role == ComposerRole.BASS }) ComposerRole.BASS else ComposerRole.PAD
                                newParts += DraftPart(suggested, defaultPreset)
                            }) { Text("Add part") }
                        } else {
                            val targetTrack = snapshot.tracks.first { it.id == targetId }
                            if (targetTrack.presetProgram != null && presets.none {
                                    it.bank == targetTrack.presetBank && it.program == targetTrack.presetProgram
                                }
                            ) {
                                Text("The target track’s bank ${targetTrack.presetBank}, program ${targetTrack.presetProgram} is unavailable.",
                                    color = MaterialTheme.colorScheme.tertiary, style = MaterialTheme.typography.bodySmall)
                            }
                            ComposerPartFields(existingPart, emptyList(), instrumentDetails, { existingPart = it })
                        }
                        HorizontalDivider()
                        TextButton(onClick = { advanced = !advanced }) { Text(if (advanced) "Hide advanced settings" else "Advanced settings") }
                        if (advanced) {
                            ComposerChoice("Key", keyRoot, listOf<Int?>(null) + (0..11), { keyRoot = it }) {
                                it?.let(ComposerKey.pitchNames::get) ?: "Automatic from score"
                            }
                            if (keyRoot != null) {
                                ComposerChoice("Scale", keyScale, ComposerScale.entries, { keyScale = it }, ComposerScale::label)
                                if (keyScale == ComposerScale.CUSTOM) {
                                    ComposerField("Semitone intervals", customScale, { customScale = it }, "Include 0")
                                }
                            }
                            ComposerChoice("Blend mood", settings.secondaryMood, listOf<ComposerMood?>(null) + ComposerMood.entries,
                                { settings = settings.copy(secondaryMood = it) }) { it?.label ?: "Single mood" }
                            if (settings.secondaryMood != null) ComposerSlider("Second mood weight", settings.moodBlend) {
                                settings = settings.copy(moodBlend = it)
                            }
                            ComposerSlider("Note density", settings.density) { settings = settings.copy(density = it) }
                            ComposerSlider("Complexity", settings.complexity) { settings = settings.copy(complexity = it) }
                            ComposerSlider("Chord change frequency", settings.harmonicRhythm) {
                                settings = settings.copy(harmonicRhythm = it)
                            }
                            ComposerSlider("Variation", settings.variation) { settings = settings.copy(variation = it) }
                            ComposerSlider("Expression", settings.expression) { settings = settings.copy(expression = it) }
                            ComposerSlider("Context similarity", settings.similarity) { settings = settings.copy(similarity = it) }
                            ComposerChoice("Phrase length", settings.phraseBars, (2..8).toList(),
                                { settings = settings.copy(phraseBars = it) }) { "$it measures" }
                            ComposerChoice("Alternatives", settings.alternatives, (1..4).toList(),
                                { settings = settings.copy(alternatives = it) }) { "$it" }
                            ComposerField("Chord overrides", chords, { chords = it }, "One per measure: Am7, Fmaj7/A, -, E7")
                            ComposerField("Locked measures", lockedMeasures, { lockedMeasures = it }, "Absolute score measures, for example 2, 5–8")
                            if (selectedEventIndex >= 0) ComposerCheck("Protect the selected score event’s measure", protectNote) { protectNote = it }
                            for (track in snapshot.tracks) {
                                ComposerCheck("Reference · ${track.name}", track.id in references) {
                                    references = if (it) references + track.id else references - track.id
                                }
                                ComposerCheck("Lock · ${track.name}", track.id in lockedTracks) {
                                    lockedTracks = if (it) lockedTracks + track.id else lockedTracks - track.id
                                }
                            }
                            HorizontalDivider()
                            Text("Generation presets", style = MaterialTheme.typography.titleMedium)
                            ComposerField("Preset name", presetName, { presetName = it })
                            if (savedPresets.isNotEmpty()) {
                                ComposerChoice("Saved preset", null, savedPresets.map { it as ComposerPreset? },
                                    { it?.let(::showPreset) }) { it?.name ?: "Select preset" }
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                ScoreForgeOutlinedButton(onClick = {
                                    notice = runCatching {
                                        val preset = inputPreset()
                                        ComposerPresetStorage.save(context, preset)
                                        savedPresets = ComposerPresetStorage.list(context)
                                        "Saved ${preset.name}"
                                    }.getOrElse { it.message }
                                }) { Text("Save") }
                                TextButton(onClick = { importPreset.launch(arrayOf("text/plain", "application/octet-stream")) }) {
                                    Text("Import")
                                }
                                TextButton(onClick = {
                                    runCatching { inputPreset() }.onSuccess {
                                        pendingPreset = it
                                        exportPreset.launch("${it.name.replace('/', '-')}.sfpreset")
                                    }.onFailure { notice = it.message }
                                }) { Text("Export") }
                            }
                            Text("Use a new name and Save to duplicate a preset.", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
                if (!candidatesOpen) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.End) {
                        ScoreForgeButton(onClick = ::generate, enabled = !running && (mode != ComposerMode.NEW_PARTS || capacity > 0)) {
                            Text("Generate")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CandidateSummary(run: CandidateRun, candidate: ComposerCandidate) {
    val result = run.result
    val metrics = candidate.metrics
    val range = run.work.input.bars
    Text("Measures ${range.first().number}–${range.last().number} · ${candidate.parts.sumOf { it.size }} notes",
        style = MaterialTheme.typography.titleMedium)
    Text(candidate.plan.sections.joinToString("  ·  ") { "${it.theme} (${it.end - it.start})" },
        style = MaterialTheme.typography.bodyMedium)
    val keys = candidate.harmony.map { it.key.label }.distinct()
    Text("Tonal centers  ${keys.joinToString(" · ")}")
    if (result.context.noteCount > 0) {
        val guess = result.context.keyGuesses.firstOrNull()?.key?.label ?: "ambiguous key"
        Text("Reference  $guess · ${percent(result.context.keyConfidence)} confidence · ${result.context.noteCount} notes",
            style = MaterialTheme.typography.bodySmall)
        if (result.context.chordGuesses.isNotEmpty()) {
            val inferred = result.context.chordGuesses.entries.take(6).joinToString(" · ") { (number, guess) ->
                "$number ${guess.chord.label} ${percent(guess.confidence)}"
            }
            Text("Reference chords  $inferred", style = MaterialTheme.typography.bodySmall)
        }
    }
    var showChords by remember(run.id, candidate.seed) { mutableStateOf(false) }
    TextButton(onClick = { showChords = !showChords }) { Text(if (showChords) "Hide chords" else "Show chords") }
    if (showChords) {
        Text(candidate.harmony.zip(range).joinToString("  ·  ") { (frame, bar) ->
            "${bar.number} ${frame.chord.label}${frame.secondChord?.let { " → ${it.label}" }.orEmpty()}"
        }, style = MaterialTheme.typography.bodySmall)
    }
    Text("Harmony ${percent(metrics.harmony)} · Voice leading ${percent(metrics.voiceLeading)} · Motif ${percent(metrics.motif)}",
        style = MaterialTheme.typography.bodySmall)
    Text("Rhythm ${percent(metrics.rhythm)} · Form ${percent(metrics.structure)} · Space ${percent(metrics.space)}" +
        (metrics.context?.let { " · Context ${percent(it)}" } ?: "") + " · ${candidate.revisedPhrases} phrase revisions",
        style = MaterialTheme.typography.bodySmall)
}

@Composable
private fun ComposerPartFields(
    part: DraftPart,
    presets: List<SoundFontPreset>,
    ranges: Boolean,
    onChange: (DraftPart) -> Unit,
    onSample: (() -> Unit)? = null,
) {
    ComposerChoice("Role", part.role, ComposerRole.entries, { onChange(DraftPart(it, part.preset)) }, ComposerRole::label)
    if (presets.isNotEmpty()) {
        ComposerChoice("Instrument preset", part.preset, listOf<SoundFontPreset?>(null) + presets,
            { onChange(part.copy(preset = it)) }) { it?.let { "${it.name} · bank ${it.bank}, program ${it.program}" } ?: "Current SoundFont default" }
        if (onSample != null) TextButton(onClick = onSample) { Text("Audition instrument") }
    }
    if (ranges) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            ComposerField("Lowest MIDI pitch", part.low, { onChange(part.copy(low = it)) }, modifier = Modifier.weight(1f))
            ComposerField("Highest MIDI pitch", part.high, { onChange(part.copy(high = it)) }, modifier = Modifier.weight(1f))
        }
    }
}

@Composable
private fun <T> ComposerChoice(label: String, current: T, options: List<T>, update: (T) -> Unit, name: (T) -> String) {
    var expanded by remember { mutableStateOf(false) }
    Column {
        Text(label, style = MaterialTheme.typography.labelMedium)
        Box {
            ScoreForgeOutlinedButton(onClick = { expanded = true }) { Text(name(current)) }
            DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }, modifier = Modifier.heightIn(max = 290.dp)) {
                for (option in options) DropdownMenuItem(text = { Text(name(option)) }, onClick = {
                    update(option)
                    expanded = false
                })
            }
        }
    }
}

@Composable
private fun ComposerField(label: String, value: String, update: (String) -> Unit, hint: String? = null,
    modifier: Modifier = Modifier.fillMaxWidth(), enabled: Boolean = true) {
    OutlinedTextField(value, update, modifier, enabled = enabled, label = { Text(label) },
        supportingText = if (hint == null) null else ({ Text(hint) }), singleLine = true)
}

@Composable
private fun ComposerCheck(label: String, checked: Boolean, enabled: Boolean = true, update: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked, update, enabled = enabled)
        Text(label, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun ComposerSlider(label: String, value: Float, update: (Float) -> Unit) {
    Column {
        Text("$label  ${percent(value)}", style = MaterialTheme.typography.labelMedium)
        Slider(value = value, onValueChange = update)
    }
}

private fun percent(value: Float): String = "${(value * 100).roundToInt()}%"
