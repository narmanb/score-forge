package com.scoreforge.app.ui

import com.scoreforge.app.music.ScoreTempoChange
import com.scoreforge.app.music.ScoreTempos
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PlaybackTimeTest {
    @Test
    fun formatsAndParsesSongTimes() {
        assertEquals("0:00", PlaybackTime.format(0.0))
        assertEquals("1:05", PlaybackTime.format(65.9))
        assertEquals("120:03", PlaybackTime.format(7203.0))
        assertEquals(60.0, PlaybackTime.parse("1:00")!!, 0.0001)
        assertEquals(90.0, PlaybackTime.parse("90")!!, 0.0001)
        assertEquals(75.5, PlaybackTime.parse("1:15.5")!!, 0.0001)
        assertNull(PlaybackTime.parse("1:60"))
        assertNull(PlaybackTime.parse("-1"))
        assertNull(PlaybackTime.parse("NaN"))
        assertNull(PlaybackTime.parse("1:2:3"))
    }

    @Test
    fun timestampConversionAccountsForTempoChanges() {
        val tempo = listOf(ScoreTempoChange(0f, 120), ScoreTempoChange(40f, 60))
        val target = ScoreTempos.beatAtSeconds(tempo, PlaybackTime.parse("1:00")!!)
        assertEquals(80f, target, 0.001f)
        assertEquals(60.0, ScoreTempos.secondsAtBeat(tempo, target), 0.001)
    }
}
