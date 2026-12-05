package com.scoreforge.app.ui

import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Checkbox
import androidx.compose.material3.RadioButton
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.scoreforge.app.ExternalFileTypes
import com.scoreforge.app.audio.WavAudioExporter
import com.scoreforge.app.music.MidiExporter
import com.scoreforge.app.music.MidiImporter
import com.scoreforge.app.music.MidiImportResult
import com.scoreforge.app.music.MidiTrackTransfer
import com.scoreforge.app.music.TrackImportTiming
import com.scoreforge.app.music.ScoreTracks
import com.scoreforge.app.music.ScoreProjectCodec
import com.scoreforge.app.music.ScoreProjectSnapshot
import java.io.File
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private data class PendingWavExport(
    val tempFile: File,
    val result: WavAudioExporter.Result,
    val suggestedName: String,
)

@Composable
fun ProjectFileControls(
    projectName: String,
    activeTrackName: String,
    canClearTrack: Boolean,
    snapshotProvider: () -> ScoreProjectSnapshot,
    onNewProject: () -> Unit,
    onClearTrack: () -> Unit,
    onRenameProject: (String) -> Unit,
    onOpenProject: (ScoreProjectSnapshot) -> Unit,
    onAppendMidiTracks: (ScoreProjectSnapshot) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var renameDialogOpen by remember { mutableStateOf(false) }
    var newProjectDialogOpen by remember { mutableStateOf(false) }
    var renameText by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("Autosave on") }
    var importChoiceOpen by remember { mutableStateOf(false) }
    var appendImport by remember { mutableStateOf(false) }
    var pendingMidiImport by remember { mutableStateOf<MidiImportResult?>(null) }
    var importSelectedIds by remember { mutableStateOf<Set<Int>>(emptySet()) }
    var importTiming by remember { mutableStateOf(TrackImportTiming.KEEP_PROJECT_BEATS) }
    var exportChoiceOpen by remember { mutableStateOf(false) }
    var exportSelectedIds by remember { mutableStateOf<Set<Int>>(emptySet()) }
    var pendingMidiExport by remember { mutableStateOf<ScoreProjectSnapshot?>(null) }
    var midiImportWarnings by remember { mutableStateOf<List<String>>(emptyList()) }
    var midiExportWarnings by remember { mutableStateOf<List<String>>(emptyList()) }
    var wavExportWarnings by remember { mutableStateOf<List<String>>(emptyList()) }
    var wavRenderProgress by remember { mutableStateOf<Float?>(null) }
    var pendingWavExport by remember { mutableStateOf<PendingWavExport?>(null) }

    val saveLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument(ExternalFileTypes.SCORE_FORGE_PROJECT_MIME),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val snapshot = snapshotProvider()
        scope.launch {
            status = "Saving…"
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val safeUri = DocumentFileExtensions.ensure(context, uri, ".sfp")
                    context.contentResolver.openOutputStream(safeUri, "w").use { output ->
                        requireNotNull(output) { "Could not open the selected file for writing." }
                        output.bufferedWriter().use { writer ->
                            writer.write(ScoreProjectCodec.encode(snapshot))
                        }
                    }
                }
            }
            status = if (result.isSuccess) {
                "Saved ${snapshot.safeProjectName()}"
            } else {
                result.exceptionOrNull()?.message ?: "Save failed"
            }
        }
    }

    val openLauncher = rememberLauncherForActivityResult(
        contract = ExactMimeOpenDocument(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            status = "Opening…"
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val displayName = queryDisplayNameLocal(context, uri).orEmpty()
                    require(displayName.endsWith(".sfp", ignoreCase = true)) {
                        "Choose a Score Forge .sfp project file."
                    }
                    val raw = context.contentResolver.openInputStream(uri).use { input ->
                        requireNotNull(input) { "Could not open the selected file." }
                        input.bufferedReader().use { it.readText() }
                    }
                    val decoded = requireNotNull(ScoreProjectCodec.decode(raw)) {
                        "That .sfp file is not a valid Score Forge project."
                    }
                    if (decoded.projectName == "Untitled") {
                        val projectNameFromFile = displayName
                            .removeSuffix(".sfp")
                            .trim()
                        if (projectNameFromFile.isNotBlank()) {
                            decoded.copy(projectName = ScoreProjectSnapshot.sanitizeProjectName(projectNameFromFile))
                        } else {
                            decoded
                        }
                    } else {
                        decoded
                    }
                }
            }

            result.onSuccess { snapshot ->
                onOpenProject(snapshot)
                status = "Opened ${snapshot.safeProjectName()}"
            }.onFailure { error ->
                status = error.message ?: "Open failed"
            }
        }
    }

    val midiImportLauncher = rememberLauncherForActivityResult(
        contract = ExactMimeOpenDocument(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            status = "Importing MIDI…"
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val displayName = queryDisplayNameLocal(context, uri).orEmpty()
                    require(
                        displayName.endsWith(".mid", ignoreCase = true) ||
                            displayName.endsWith(".midi", ignoreCase = true)
                    ) {
                        "Choose a MIDI .mid or .midi file."
                    }
                    val projectNameFromFile = displayName
                        .replace(Regex("(?i)\\.(mid|midi)$"), "")
                        .trim()
                        .ifBlank { "Imported MIDI" }
                    val bytes = context.contentResolver.openInputStream(uri).use { input ->
                        requireNotNull(input) { "Could not open the selected MIDI file." }
                        input.readBytes()
                    }
                    MidiImporter.import(bytes, projectNameFromFile)
                }
            }

            result.onSuccess { imported ->
                if (appendImport) {
                    pendingMidiImport = imported
                    importSelectedIds = imported.snapshot.effectiveTracks().map { it.id }.toSet()
                    importTiming = TrackImportTiming.KEEP_PROJECT_BEATS
                    status = "Choose tracks to import"
                } else {
                    onOpenProject(imported.snapshot)
                    status = imported.statusText()
                    midiImportWarnings = imported.warnings
                }
            }.onFailure { error ->
                status = error.message ?: "MIDI import failed"
            }
        }
    }

    val midiExportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("audio/midi"),
    ) { uri ->
        val snapshot = pendingMidiExport ?: snapshotProvider()
        pendingMidiExport = null
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            status = "Exporting MIDI…"
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val safeUri = DocumentFileExtensions.ensure(context, uri, ".mid")
                    val exported = MidiExporter.export(snapshot)
                    context.contentResolver.openOutputStream(safeUri, "w").use { output ->
                        requireNotNull(output) { "Could not open the selected MIDI file for writing." }
                        output.write(exported.bytes)
                        output.flush()
                    }
                    exported
                }
            }

            result.onSuccess { exported ->
                status = buildString {
                    append("Exported ")
                    append(exported.exportedTrackCount)
                    append(if (exported.exportedTrackCount == 1) " track" else " tracks")
                    append(" • ")
                    append(exported.exportedNoteCount)
                    append(if (exported.exportedNoteCount == 1) " note" else " notes")
                }
                midiExportWarnings = exported.warnings
            }.onFailure { error ->
                status = error.message ?: "MIDI export failed"
            }
        }
    }

    val wavExportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("audio/wav"),
    ) { uri ->
        val pending = pendingWavExport ?: return@rememberLauncherForActivityResult
        if (uri == null) {
            pending.tempFile.delete()
            pendingWavExport = null
            status = "WAV export canceled"
            return@rememberLauncherForActivityResult
        }

        scope.launch {
            status = "Saving WAV…"
            val saveResult = withContext(Dispatchers.IO) {
                runCatching {
                    val safeUri = DocumentFileExtensions.ensure(context, uri, ".wav")
                    pending.tempFile.inputStream().buffered().use { input ->
                        context.contentResolver.openOutputStream(safeUri, "w").use { output ->
                            requireNotNull(output) { "Could not open the selected WAV file for writing." }
                            input.copyTo(output, bufferSize = 64 * 1024)
                            output.flush()
                        }
                    }
                }
            }
            pending.tempFile.delete()
            pendingWavExport = null

            saveResult.onSuccess {
                val exported = pending.result
                status = buildString {
                    append("Exported WAV • ")
                    append(String.format(Locale.US, "%.1f s", exported.durationSeconds))
                    append(" • ")
                    append(exported.exportedTrackCount)
                    append(if (exported.exportedTrackCount == 1) " track" else " tracks")
                }
                wavExportWarnings = exported.warnings
            }.onFailure { error ->
                status = error.message ?: "WAV save failed"
            }
        }
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 12.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        ScoreForgeOutlinedButton(onClick = { newProjectDialogOpen = true }) {
            Text("New")
        }

        ScoreForgeOutlinedButton(
            onClick = {
                onClearTrack()
                status = "Cleared $activeTrackName"
            },
            enabled = canClearTrack,
            haptic = UiHapticFeedback.STRONG,
        ) {
            Text("Clear Track")
        }

        ScoreForgeOutlinedButton(
            onClick = {
                renameText = projectName
                renameDialogOpen = true
            },
        ) {
            Text("Rename")
        }

        ScoreForgeOutlinedButton(
            onClick = {
                val safeName = ScoreProjectSnapshot.sanitizeProjectName(projectName)
                    .replace(Regex("[\\/:*?\"<>|]"), "_")
                    .ifBlank { "Untitled" }
                saveLauncher.launch("$safeName.sfp")
            },
        ) {
            Text("Save As")
        }

        ScoreForgeOutlinedButton(
            onClick = {
                openLauncher.launch(ExternalFileTypes.SCORE_FORGE_PROJECT_MIME)
            },
        ) {
            Text("Open")
        }

        ScoreForgeOutlinedButton(
            onClick = {
                midiImportWarnings = emptyList()
                importChoiceOpen = true
            },
        ) {
            Text("Import MIDI")
        }

        ScoreForgeOutlinedButton(
            onClick = {
                midiExportWarnings = emptyList()
                val snapshot = snapshotProvider()
                exportSelectedIds = snapshot.effectiveTracks().map { it.id }.toSet()
                exportChoiceOpen = true
            },
        ) {
            Text("Export MIDI")
        }

        ScoreForgeOutlinedButton(
            onClick = {
                wavExportWarnings = emptyList()
                val snapshot = snapshotProvider()
                val safeName = ScoreProjectSnapshot.sanitizeProjectName(projectName)
                    .replace(Regex("[\\/:*?\"<>|]"), "_")
                    .ifBlank { "Untitled" }
                scope.launch {
                    wavRenderProgress = 0f
                    status = "Rendering WAV…"
                    val renderResult = withContext(Dispatchers.IO) {
                        var tempFile: File? = null
                        runCatching {
                            tempFile = File.createTempFile("score-forge-wav-", ".wav", context.cacheDir)
                            val exported = tempFile!!.outputStream().buffered().use { output ->
                                WavAudioExporter.export(
                                    context = context,
                                    snapshot = snapshot,
                                    output = output,
                                    onProgress = { progress ->
                                        scope.launch {
                                            if (importChoiceOpen) {
        AlertDialog(
            onDismissRequest = { importChoiceOpen = false },
            title = { Text("Import MIDI") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ScoreForgeOutlinedButton(onClick = {
                        appendImport = false
                        importChoiceOpen = false
                        midiImportLauncher.launch("audio/midi")
                    }) { Text("Open as New Project") }
                    Text("Replaces the current composition. Save a copy first if needed.")
                    ScoreForgeOutlinedButton(onClick = {
                        appendImport = true
                        importChoiceOpen = false
                        midiImportLauncher.launch("audio/midi")
                    }) { Text("Add Tracks to Current Project") }
                    Text("Choose all or individual tracks without replacing existing notes.")
                }
            },
            confirmButton = {},
            dismissButton = {
                ScoreForgeTextButton(onClick = { importChoiceOpen = false }) { Text("Cancel") }
            },
        )
    }

    pendingMidiImport?.let { imported ->
        val incoming = imported.snapshot.effectiveTracks()
        val available = ScoreTracks.MAX_TRACKS - snapshotProvider().effectiveTracks().size
        AlertDialog(
            onDismissRequest = { pendingMidiImport = null },
            title = { Text("Import tracks") },
            text = {
                Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                    Text("${importSelectedIds.size} selected • $available track slots available")
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ScoreForgeTextButton(onClick = { importSelectedIds = incoming.map { it.id }.toSet() }) { Text("All") }
                        ScoreForgeTextButton(onClick = { importSelectedIds = emptySet() }) { Text("None") }
                    }
                    incoming.forEach { track ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(
                                checked = track.id in importSelectedIds,
                                onCheckedChange = { checked ->
                                    importSelectedIds = if (checked) importSelectedIds + track.id else importSelectedIds - track.id
                                },
                            )
                            Text(track.name)
                        }
                    }
                    Text("Tempo handling", style = MaterialTheme.typography.titleSmall)
                    listOf(
                        TrackImportTiming.KEEP_PROJECT_BEATS to "Keep project tempo and align beats",
                        TrackImportTiming.PRESERVE_SECONDS to "Adjust imported notes to preserve playback timing",
                        TrackImportTiming.USE_IMPORTED_TEMPO to "Use MIDI tempo (also changes existing playback speed)",
                    ).forEach { (option, label) ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(selected = importTiming == option, onClick = { importTiming = option })
                            Text(label)
                        }
                    }
                }
            },
            confirmButton = {
                ScoreForgeTextButton(
                    enabled = importSelectedIds.isNotEmpty() && importSelectedIds.size <= available,
                    onClick = {
                        val result = runCatching {
                            MidiTrackTransfer.append(snapshotProvider(), imported.snapshot, importSelectedIds, importTiming)
                        }
                        result.onSuccess { transfer ->
                            onAppendMidiTracks(transfer.snapshot)
                            status = "Added ${importSelectedIds.size} MIDI track(s)"
                            midiImportWarnings = (imported.warnings + transfer.warnings).distinct()
                            pendingMidiImport = null
                        }.onFailure { status = it.message ?: "Could not add tracks" }
                    },
                ) { Text("Import") }
            },
            dismissButton = {
                ScoreForgeTextButton(onClick = { pendingMidiImport = null }) { Text("Cancel") }
            },
        )
    }

    if (exportChoiceOpen) {
        val snapshot = snapshotProvider()
        val tracks = snapshot.effectiveTracks()
        val activeId = tracks[snapshot.activeTrackIndex.coerceIn(0, tracks.lastIndex)].id
        AlertDialog(
            onDismissRequest = { exportChoiceOpen = false },
            title = { Text("Export MIDI tracks") },
            text = {
                Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        ScoreForgeTextButton(onClick = { exportSelectedIds = tracks.map { it.id }.toSet() }) { Text("All") }
                        ScoreForgeTextButton(onClick = { exportSelectedIds = setOf(activeId) }) { Text("Active track") }
                        ScoreForgeTextButton(onClick = { exportSelectedIds = emptySet() }) { Text("None") }
                    }
                    tracks.forEach { track ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(
                                checked = track.id in exportSelectedIds,
                                onCheckedChange = { checked ->
                                    exportSelectedIds = if (checked) exportSelectedIds + track.id else exportSelectedIds - track.id
                                },
                            )
                            Text(track.name)
                        }
                    }
                    Text("Selected tracks retain project tempo and meter. Muted tracks are included if selected.")
                }
            },
            confirmButton = {
                ScoreForgeTextButton(
                    enabled = exportSelectedIds.isNotEmpty(),
                    onClick = {
                        val selected = MidiTrackTransfer.subset(snapshot, exportSelectedIds)
                        pendingMidiExport = selected
                        exportChoiceOpen = false
                        val name = if (selected.tracks.size == 1) selected.tracks.single().name else projectName
                        val safeName = name.map { if (it.code in listOf(47, 92, 58, 42, 63, 34, 60, 62, 124)) '_' else it }.joinToString("").ifBlank { "Untitled" }
                        midiExportLauncher.launch("$safeName.mid")
                    },
                ) { Text("Export") }
            },
            dismissButton = {
                ScoreForgeTextButton(onClick = { exportChoiceOpen = false }) { Text("Cancel") }
            },
        )
    }

    if (wavRenderProgress != null) {
                                                wavRenderProgress = progress.coerceIn(0f, 1f)
                                            }
                                        }
                                    },
                                )
                            }
                            PendingWavExport(
                                tempFile = tempFile!!,
                                result = exported,
                                suggestedName = "$safeName.wav",
                            )
                        }.onFailure {
                            tempFile?.delete()
                        }
                    }
                    wavRenderProgress = null
                    renderResult.onSuccess { pending ->
                        pendingWavExport = pending
                        status = "WAV rendered • choose save location"
                        wavExportLauncher.launch(pending.suggestedName)
                    }.onFailure { error ->
                        status = error.message ?: "WAV export failed"
                    }
                }
            },
            enabled = wavRenderProgress == null && pendingWavExport == null,
        ) {
            Text("Export WAV")
        }

        Text(
            status,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }

    if (wavRenderProgress != null) {
        val progress = wavRenderProgress!!.coerceIn(0f, 1f)
        val percent = (progress * 100f).toInt().coerceIn(0, 100)
        AlertDialog(
            onDismissRequest = {},
            title = { Text("Exporting WAV") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Rendering audio… $percent%")
                    LinearProgressIndicator(
                        progress = { progress },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text(
                        "The save location will open after rendering is complete.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            },
            confirmButton = {},
        )
    }

    if (newProjectDialogOpen) {
        AlertDialog(
            onDismissRequest = { newProjectDialogOpen = false },
            title = { Text("Start a new project?") },
            text = {
                Text("The current composition will be replaced by a blank project. Use Save As first if you want a separate .sfp copy.")
            },
            confirmButton = {
                ScoreForgeTextButton(
                    onClick = {
                        onNewProject()
                        status = "New project"
                        newProjectDialogOpen = false
                    },
                    haptic = UiHapticFeedback.CONFIRM,
                ) {
                    Text("New Project")
                }
            },
            dismissButton = {
                ScoreForgeTextButton(onClick = { newProjectDialogOpen = false }) {
                    Text("Cancel")
                }
            },
        )
    }

    if (renameDialogOpen) {
        AlertDialog(
            onDismissRequest = { renameDialogOpen = false },
            title = { Text("Rename project") },
            text = {
                OutlinedTextField(
                    value = renameText,
                    onValueChange = { renameText = it.take(120) },
                    singleLine = true,
                    label = { Text("Project name") },
                )
            },
            confirmButton = {
                ScoreForgeTextButton(
                    onClick = {
                        onRenameProject(ScoreProjectSnapshot.sanitizeProjectName(renameText))
                        renameDialogOpen = false
                    },
                    enabled = renameText.isNotBlank(),
                ) {
                    Text("Rename")
                }
            },
            dismissButton = {
                ScoreForgeTextButton(onClick = { renameDialogOpen = false }) {
                    Text("Cancel")
                }
            },
        )
    }

    if (midiImportWarnings.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = { midiImportWarnings = emptyList() },
            title = { Text("MIDI import notes") },
            text = {
                Text(midiImportWarnings.joinToString(separator = "\n\n") { "• $it" })
            },
            confirmButton = {
                ScoreForgeTextButton(onClick = { midiImportWarnings = emptyList() }) {
                    Text("OK")
                }
            },
        )
    }

    if (midiExportWarnings.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = { midiExportWarnings = emptyList() },
            title = { Text("MIDI export notes") },
            text = {
                Text(midiExportWarnings.joinToString(separator = "\n\n") { "• $it" })
            },
            confirmButton = {
                ScoreForgeTextButton(onClick = { midiExportWarnings = emptyList() }) {
                    Text("OK")
                }
            },
        )
    }

    if (wavExportWarnings.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = { wavExportWarnings = emptyList() },
            title = { Text("WAV export notes") },
            text = {
                Text(wavExportWarnings.joinToString(separator = "\n\n") { "• $it" })
            },
            confirmButton = {
                ScoreForgeTextButton(onClick = { wavExportWarnings = emptyList() }) {
                    Text("OK")
                }
            },
        )
    }
}

private fun queryDisplayNameLocal(context: android.content.Context, uri: android.net.Uri): String? =
    context.contentResolver.query(
        uri,
        arrayOf(OpenableColumns.DISPLAY_NAME),
        null,
        null,
        null,
    )?.use { cursor ->
        if (!cursor.moveToFirst()) return@use null
        val column = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
        if (column < 0) null else cursor.getString(column)
    }
