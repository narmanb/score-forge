package com.scoreforge.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.scoreforge.app.audio.ScoreTransportBus
import com.scoreforge.app.music.ScoreTempoChange
import com.scoreforge.app.music.ScoreTempos
import kotlin.math.floor

internal object PlaybackTime {
    fun format(seconds: Double): String {
        val whole = floor(seconds.coerceAtLeast(0.0)).toLong()
        return "${whole / 60}:${(whole % 60).toString().padStart(2, '0')}"
    }

    /** Accept seconds or minutes:seconds. Do not silently accept malformed fields. */
    fun parse(text: String): Double? {
        val parts = text.trim().split(':')
        if (parts.size == 1) return parts[0].toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0.0 }
        if (parts.size != 2) return null
        val minutes = parts[0].toLongOrNull()?.takeIf { it >= 0 } ?: return null
        val seconds = parts[1].toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0.0 && it < 60.0 } ?: return null
        return minutes * 60.0 + seconds
    }
}

@Composable
internal fun PlaybackTimeControls(
    tempoChanges: List<ScoreTempoChange>,
    endBeat: Float,
    isPlaying: Boolean,
    canPlay: Boolean,
    canSeek: Boolean,
    onPlay: () -> Unit,
    onStop: () -> Unit,
) {
    val transport by ScoreTransportBus.state.collectAsState()
    val duration = remember(tempoChanges, endBeat) { ScoreTempos.secondsAtBeat(tempoChanges, endBeat) }
    val elapsed = ScoreTempos.secondsAtBeat(tempoChanges, transport.beat.coerceIn(0f, endBeat.coerceAtLeast(0f)))
    var preview by remember { mutableStateOf<Float?>(null) }
    var jumpOpen by remember { mutableStateOf(false) }
    var jumpText by remember { mutableStateOf("") }
    val seekEnabled = canSeek && !isPlaying && !transport.isPlaying && duration > 0.0

    fun seek(seconds: Double) {
        if (!seekEnabled) return
        ScoreTransportBus.seek(
            ScoreTempos.beatAtSeconds(tempoChanges, seconds.coerceIn(0.0, duration)).coerceIn(0f, endBeat),
        )
    }

    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (isPlaying) ScoreForgeButton(onClick = onStop) { Text("Stop") }
            else ScoreForgeButton(onClick = onPlay, enabled = canPlay) { Text("Play") }
            Text(
                "${PlaybackTime.format(preview?.toDouble() ?: elapsed)} / ${PlaybackTime.format(duration)}",
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.titleMedium,
            )
            ScoreForgeOutlinedButton(
                enabled = seekEnabled,
                onClick = {
                    jumpText = PlaybackTime.format(elapsed)
                    jumpOpen = true
                },
            ) { Text("Go to time") }
        }
        Slider(
            value = (preview ?: elapsed.toFloat()).coerceIn(0f, duration.toFloat().takeIf { it > 0f } ?: 1f),
            onValueChange = { preview = it },
            onValueChangeFinished = {
                preview?.let { seek(it.toDouble()) }
                preview = null
            },
            valueRange = 0f..duration.toFloat().takeIf { it > 0f } ?: 1f,
            enabled = seekEnabled,
        )
        if (isPlaying && canSeek) {
            Text("Stop playback to seek.", style = MaterialTheme.typography.bodySmall)
        }
    }
    if (jumpOpen) {
        val parsed = PlaybackTime.parse(jumpText)
        val valid = parsed != null && parsed <= duration && seekEnabled
        AlertDialog(
            onDismissRequest = { jumpOpen = false },
            title = { Text("Go to time") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Enter minutes:seconds or total seconds (for example 1:00).")
                    OutlinedTextField(
                        value = jumpText,
                        onValueChange = { jumpText = it },
                        label = { Text("Song time") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text),
                        isError = jumpText.isNotBlank() && !valid,
                    )
                    Text("Song duration: ${PlaybackTime.format(duration)}")
                }
            },
            confirmButton = {
                ScoreForgeTextButton(
                    enabled = valid,
                    onClick = {
                        parsed?.let { seek(it) }
                        jumpOpen = false
                    },
                ) { Text("Go") }
            },
            dismissButton = {
                ScoreForgeTextButton(onClick = { jumpOpen = false }) { Text("Cancel") }
            },
        )
    }
}
