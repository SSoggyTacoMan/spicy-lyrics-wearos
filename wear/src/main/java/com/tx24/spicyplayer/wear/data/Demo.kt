package com.tx24.spicyplayer.wear.data

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader

import com.tx24.spicyplayer.wear.proto.WearClock
import com.tx24.spicyplayer.wear.proto.WearCredit
import com.tx24.spicyplayer.wear.proto.WearLine
import com.tx24.spicyplayer.wear.proto.WearLetter
import com.tx24.spicyplayer.wear.proto.WearLyrics
import com.tx24.spicyplayer.wear.proto.WearStatus
import com.tx24.spicyplayer.wear.proto.WearSyncType
import com.tx24.spicyplayer.wear.proto.WearTrack
import com.tx24.spicyplayer.wear.proto.WearWord

/**
 * A song made up for looking at the screen on a watch with no phone: word-synced lines, a duet,
 * background vocals, a break and a held word. Debug builds only (see [WatchRepository.startDemo]).
 */
internal object Demo {
    private const val SONG = "Midnight City (Demo)"

    private data class Spec(val startMs: Long, val text: String, val background: String? = null, val opposite: Boolean = false, val translation: String? = null)

    private val specs = listOf(
        Spec(2_400, "Waiting in a car, waiting for a ride in the dark"),
        Spec(6_200, "The night city grows, look and see her eyes, they glow"),
        Spec(10_600, "Waiting in a car, waiting for a ride in the dark"),
        Spec(15_400, "Drinking in the lights, the shadows start to bite"),
        Spec(19_200, "Midnight city", background = "(the city, the city)", opposite = true),
        Spec(24_000, "Where the streets all seem to glow", translation = "Où les rues semblent briller"),
        Spec(29_500, "I've been waiting", background = "(ooh, ooh)"),
        Spec(36_000, "for the night to take me home"),
        Spec(42_500, "Midnight city, don't you let me go"),
        Spec(48_000, "Every light a promise, every promise", background = "(hold on)"),
        Spec(54_000, "keeps me walking on"),
        Spec(61_000, "Midni-i-i-ight", opposite = false, translation = "Mi-nui-i-i-t"),
        Spec(68_000, "City lights are calling out my name", translation = "Les lumières m'appellent"),
        Spec(74_000, "and I'm still here", background = "(still here, still here)", opposite = true),
    )

    /** The duration of the demo song, in lyric ms. */
    val durationMs: Long = 82_000

    /** A cover made of the song's colours, so the demo shows the background shader too. */
    val cover: Bitmap by lazy { art(300) }

    /** The blurred texture the watch's Kawarp shader samples; made soft, not warped. */
    val backdrop: Bitmap by lazy { art(128) }

    private fun art(size: Int): Bitmap {
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.shader = LinearGradient(
            0f, 0f, size.toFloat(), size.toFloat(),
            intArrayOf(0xFF101A2B.toInt(), 0xFF2FB5A8.toInt(), 0xFFF0A35E.toInt()),
            floatArrayOf(0f, 0.55f, 1f),
            Shader.TileMode.CLAMP,
        )
        canvas.drawRect(0f, 0f, size.toFloat(), size.toFloat(), paint)
        paint.shader = RadialGradient(
            size * 0.72f, size * 0.26f, size * 0.5f,
            intArrayOf(0x99FFFFFF.toInt(), Color.TRANSPARENT),
            null,
            Shader.TileMode.CLAMP,
        )
        canvas.drawCircle(size * 0.72f, size * 0.26f, size * 0.5f, paint)
        paint.shader = RadialGradient(
            size * 0.22f, size * 0.78f, size * 0.55f,
            intArrayOf(0x66000000, Color.TRANSPARENT),
            null,
            Shader.TileMode.CLAMP,
        )
        canvas.drawCircle(size * 0.22f, size * 0.78f, size * 0.55f, paint)
        return bitmap
    }

    /**
     * The same words with no timing at all, for looking at the static-lyrics page: every word is
     * untimed, and one line carries a pronunciation to show the under-line.
     */
    fun staticLyrics(track: WearTrack): WearLyrics = WearLyrics(
        key = track.key,
        status = WearStatus.READY,
        type = WearSyncType.STATIC,
        lines = specs.map { spec ->
            WearLine(
                startMs = 0,
                endMs = 0,
                words = spec.text.split(' ').filter(String::isNotBlank).mapIndexed { i, word ->
                    val romanized = if (spec.text.startsWith("Midni")) when (word) {
                        "Midni-i-i-ight" -> "mid-nai-i-i-t"
                        else -> null
                    } else null
                    WearWord(word, 0, 0, attached = false, romanized = romanized)
                },
                background = false,
                opposite = spec.opposite,
                translation = spec.translation ?: if (spec.text.startsWith("Midnight city")) "La ville de minuit" else null,
            )
        },
        credit = WearCredit(provider = "Spicy Lyrics", source = "Spicy Lyrics", maker = "demo", uploader = "demo"),
    )

    fun track(): WearTrack = WearTrack(
        key = "demo\u001fspicy lyrics",
        title = SONG,
        artist = "M83",
        album = "Hurry Up, We're Dreaming",
        durationMs = durationMs,
        playerPackage = "com.spotify.music",
        playerName = "Spotify",
        colors = listOf(0xFF2FB5A8.toInt(), 0xFF3B2A6B.toInt(), 0xFF120A1F.toInt()),
    )

    fun lyrics(track: WearTrack): WearLyrics = WearLyrics(
        key = track.key,
        status = WearStatus.READY,
        type = WearSyncType.SYLLABLE,
        lines = specs.flatMapIndexed { index, spec ->
            val background = spec.background
            val lead = line(index, spec.startMs, spec.text, background = false, opposite = spec.opposite)
            if (background == null) listOf(lead)
            else listOf(lead, line(index, spec.startMs + 300, background, background = true, opposite = spec.opposite))
        },
        credit = WearCredit(
            provider = "Spicy Lyrics",
            source = "Spicy Lyrics",
            maker = "demo",
            uploader = "demo",
            songwriters = listOf("Anthony Gonzalez", "Justin Meldal-Johnsen"),
        ),
    )

    /**
     * A line word by word: each word takes a share of the line's length, with a short gap after
     * it, and a word in the middle of a line is held, as singers do.
     */
    private fun line(index: Int, startMs: Long, text: String, background: Boolean, opposite: Boolean): WearLine {
        val words = text.split(' ').filter(String::isNotBlank)
        val nextStart = specs.getOrNull(index + 1)?.startMs ?: durationMs
        val endMs = minOf(nextStart - 200, startMs + (if (background) 3_200 else 4_600))
        val span = (endMs - startMs).coerceAtLeast(800)
        val slot = span / words.size.toLong().coerceAtLeast(1)
        var at = startMs
        val timed = words.mapIndexed { wordIndex, word ->
            val length = slot * 0.86f
            val held = !background && wordIndex == words.size / 2 && words.size > 3
            val wordEnd = at + (if (held) length * 1.5f else length).toLong()
            // The held word is sung syllable by syllable: each letter takes its share of the word.
            val letters = if (held && word.length > 2) {
                val each = (wordEnd - at).coerceAtLeast(1L) / word.length
                var letterAt = at
                word.map { ch ->
                    val end = if (ch == word.last()) wordEnd else letterAt + each
                    WearLetter(ch.toString(), letterAt, end).also { letterAt = end }
                }
            } else emptyList()
            WearWord(word, at, wordEnd, attached = false, letters = letters).also { at = wordEnd + (slot * 0.14f).toLong() }
        }
        return WearLine(
            startMs = startMs,
            endMs = maxOf(endMs, timed.lastOrNull()?.endMs ?: endMs),
            words = timed,
            background = background,
            groupId = if (background) index else -1,
            opposite = opposite,
        )
    }

    /** The demo song's clock at [positionMs], stamped at watch time [nowMs]. */
    fun clock(track: WearTrack, positionMs: Long, nowMs: Long, playing: Boolean): WearClock {
        return WearClock(
            key = track.key,
            positionMs = positionMs.coerceIn(0L, durationMs),
            atPhoneMs = nowMs,
            phoneWallMs = System.currentTimeMillis(),
            speed = 1f,
            playing = playing,
            canSeek = true,
            seq = nowMs,
        )
    }

    /** The first lead line starting after [positionMs], for the transport's next. */
    fun nextLineAfter(lyrics: WearLyrics?, positionMs: Long): Long? =
        lyrics?.lines?.filter { !it.background }?.firstOrNull { it.startMs > positionMs }?.startMs

    /** The lead line sung before [positionMs], for the transport's previous. */
    fun previousLineBefore(lyrics: WearLyrics?, positionMs: Long): Long? =
        lyrics?.lines?.filter { !it.background }?.lastOrNull { it.startMs < positionMs - 1_000L }?.startMs
}
