package com.tx24.spicyplayer.wear.proto

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WearCodecTest {
    private val lyrics = WearLyrics(
        key = "song\u001fartist",
        status = WearStatus.READY,
        type = WearSyncType.SYLLABLE,
        lines = listOf(
            WearLine(
                1_000, 3_000,
                listOf(
                    WearWord("Hel", 1_000, 1_400, false),
                    WearWord("lo", 1_400, 1_800, true, "ro"),
                    WearWord(
                        "world", 2_000, 3_000, false,
                        letters = listOf(WearLetter("w", 2_000, 2_200), WearLetter("o", 2_200, 2_600), WearLetter("rld", 2_600, 3_000)),
                    ),
                ),
                groupId = 3, translation = "Hallo Welt",
            ),
            WearLine(1_200, 2_800, listOf(WearWord("(ooh)", 1_200, 2_800, false)), background = true, groupId = 3, opposite = true),
            WearLine(500, 900, emptyList(), lineTimed = true),
        ),
        credit = WearCredit("Spicy Lyrics", "spicy_lyrics", maker = "gc", uploader = "spikerko", songwriters = listOf("A", "B")),
    )

    @Test fun lyricsRoundTrip() {
        assertEquals(lyrics, WearCodec.decodeLyrics(WearCodec.encodeLyrics(lyrics)))
    }

    @Test fun lyricsArePacked() {
        val words = List(400) { WearWord("word$it", it * 500L, it * 500L + 400, false) }
        val big = lyrics.copy(lines = words.chunked(8).map { WearLine(it.first().startMs, it.last().endMs, it) })
        val bytes = WearCodec.encodeLyrics(big)
        assertTrue("${bytes.size} bytes", bytes.size < 8_000)
        assertEquals(big, WearCodec.decodeLyrics(bytes))
    }

    @Test fun otherRoundTrips() {
        val track = WearTrack("k", "Title", "Artist", "Album", 200_000, "com.spotify.music", "Spotify", listOf(1, -2, 3))
        assertEquals(track, WearCodec.decodeTrack(WearCodec.encodeTrack(track)))
        val clock = WearClock("k", 12_345, 99_000, 1_700_000_000_000, 1f, true, true, 7)
        assertEquals(clock, WearCodec.decodeClock(WearCodec.encodeClock(clock)))
        val command = WearCommand(WearCommandType.SEEK, 42_000, WearCommand.WANTS_ROMANIZATION)
        assertEquals(command, WearCodec.decodeCommand(WearCodec.encodeCommand(command)))
        // A ping's answer carries the phone's clock; appended last, so old ordinals don't shift.
        val pong = WearCommand(WearCommandType.PONG, 1_234_567L)
        assertEquals(pong, WearCodec.decodeCommand(WearCodec.encodeCommand(pong)))
        assertEquals(WearCommandType.PING.ordinal, 8)
        assertEquals(WearCommandType.PONG.ordinal, 10)
    }

    @Test fun otherVersionReadsAsNull() {
        val bytes = WearCodec.encodeTrack(WearTrack("k", "", "", "", 0, "", "", emptyList()))
        bytes[0] = 99
        assertNull(WearCodec.decodeTrack(bytes))
        assertNull(WearCodec.decodeLyrics(byteArrayOf(99, 1, 2)))
        assertNull(WearCodec.decodeClock(ByteArray(0)))
    }

    @Test fun letterTimesSurviveTheWire() {
        val round = WearCodec.decodeLyrics(WearCodec.encodeLyrics(lyrics))!!
        val world = round.lines[0].words[2]
        assertEquals(listOf(WearLetter("w", 2_000, 2_200), WearLetter("o", 2_200, 2_600), WearLetter("rld", 2_600, 3_000)), world.letters)
    }

    @Test fun lettersCostBytesOnlyWhenThereAreLetters() {
        val plain = WearLyrics("k", WearStatus.READY, WearSyncType.SYLLABLE, listOf(WearLine(0, 4_000, listOf(WearWord("world", 0, 4_000, false)))))
        val withLetters = plain.copy(lines = listOf(plain.lines[0].copy(words = listOf(
            WearWord("world", 0, 4_000, false, letters = listOf(WearLetter("w", 0, 1_000), WearLetter("orld", 1_000, 4_000))),
        ))))
        assertTrue(WearCodec.encodeLyrics(withLetters).size > WearCodec.encodeLyrics(plain).size)
        assertEquals(withLetters, WearCodec.decodeLyrics(WearCodec.encodeLyrics(withLetters)))
    }

    @Test fun credit() {
        assertEquals("Lyrics from spicy_lyrics · uploaded by spikerko, made by gc", lyrics.credit!!.text())
        assertEquals("Lyrics from LRCLIB", WearCredit("LRCLIB").text())
    }
}
