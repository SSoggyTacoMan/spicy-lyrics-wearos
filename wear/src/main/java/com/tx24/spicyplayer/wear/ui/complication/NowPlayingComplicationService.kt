package com.tx24.spicyplayer.wear.ui.complication

import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import androidx.wear.watchface.complications.data.ComplicationData
import androidx.wear.watchface.complications.data.ComplicationType
import androidx.wear.watchface.complications.data.LongTextComplicationData
import androidx.wear.watchface.complications.data.MonochromaticImage
import androidx.wear.watchface.complications.data.MonochromaticImageComplicationData
import androidx.wear.watchface.complications.data.PlainComplicationText
import androidx.wear.watchface.complications.data.RangedValueComplicationData
import androidx.wear.watchface.complications.data.ShortTextComplicationData
import androidx.wear.watchface.complications.data.ComplicationDisplayPolicy
import androidx.wear.watchface.complications.datasource.ComplicationDataSourceUpdateRequester
import androidx.wear.watchface.complications.datasource.ComplicationRequest
import androidx.wear.watchface.complications.datasource.SuspendingComplicationDataSourceService
import com.tx24.spicyplayer.wear.R
import com.tx24.spicyplayer.wear.WearActivity
import com.tx24.spicyplayer.wear.data.WatchRepository
import com.tx24.spicyplayer.wear.settings.RomanizationMode
import com.tx24.spicyplayer.wear.settings.TranslationMode
import com.tx24.spicyplayer.wear.proto.displayText
import com.tx24.spicyplayer.wear.settings.WearSettings

/**
 * The song on the watch face: its name, and the line being sung where the watch face has room.
 * A complication repaints on its own schedule, so it shows what the phone last said.
 */
class NowPlayingComplicationService : SuspendingComplicationDataSourceService() {
    override fun getPreviewData(type: ComplicationType): ComplicationData? = build(type, "Spicy Lyrics", "Midnight City", null, 0.35f)

    override suspend fun onComplicationRequest(request: ComplicationRequest): ComplicationData? {
        val repository = WatchRepository.of(this)
        val track = repository.cachedTrack() ?: return build(request.complicationType, "Spicy Lyrics", null, null, null)
        val lyrics = repository.cachedLyrics()?.takeIf { it.key == track.key }
        val clock = repository.cachedClock()?.takeIf { it.key == track.key }
        val position = clock?.let { c ->
            val elapsed = if (c.playing) (System.currentTimeMillis() - c.phoneWallMs).coerceAtLeast(0L) else 0L
            c.positionMs + (elapsed * c.speed).toLong()
        }
        val progress = if (clock != null && track.durationMs > 0L) {
            (position!!.toFloat() / track.durationMs).coerceIn(0f, 1f)
        } else null
        val line = if (lyrics != null && clock != null) {
            val timeline = com.tx24.spicyplayer.wear.proto.WearTimeline(lyrics)
            // Lyrics with no timing have no line being sung: show the song's first line.
            val row = if (timeline.synced) {
                timeline.rows.getOrNull(timeline.activeIndex(position!!)) as? com.tx24.spicyplayer.wear.proto.WearTimeline.Vocal
            } else {
                timeline.rows.filterIsInstance<com.tx24.spicyplayer.wear.proto.WearTimeline.Vocal>().firstOrNull()
            }
            // The same text the lyrics screen draws, translation included when it replaces.
            row?.lead?.let { lead ->
                val s = WearSettings.of(this)
                lead.displayText(
                    replaceTranslation = s.translationMode == TranslationMode.Replace,
                    replaceRomanization = s.romanizationMode == RomanizationMode.Replace,
                )
            }
        } else null
        return build(request.complicationType, track.title, track.artist, line, progress)
    }

    private fun build(type: ComplicationType, title: String, artist: String?, line: String?, progress: Float?): ComplicationData? {
        val tap = PendingIntent.getActivity(
            this,
            0,
            Intent(this, WearActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val text = PlainComplicationText.Builder(title).build()
        return when (type) {
            ComplicationType.SHORT_TEXT -> ShortTextComplicationData.Builder(
                text = text,
                contentDescription = PlainComplicationText.Builder("$title${artist?.let { " by $it" } ?: ""}").build(),
            ).setTapAction(tap).build()
            ComplicationType.LONG_TEXT -> LongTextComplicationData.Builder(
                text = PlainComplicationText.Builder(listOfNotNull(artist, line?.takeIf { it.isNotBlank() }).joinToString(" · ").ifEmpty { title }).build(),
                contentDescription = PlainComplicationText.Builder("$title${artist?.let { " by $it" } ?: ""}").build(),
            ).setTitle(text).setTapAction(tap).build()
            // The app's mark in one tint, for watch faces that draw complications monochrome.
            ComplicationType.MONOCHROMATIC_IMAGE -> MonochromaticImageComplicationData.Builder(
                MonochromaticImage.Builder(Icon.createWithResource(this, R.drawable.tile_icon)).build(),
                PlainComplicationText.Builder("$title${artist?.let { " by $it" } ?: ""}").build(),
            ).setTapAction(tap).build()
            // The song's progress as a ring or arc, where the face has room for a value.
            ComplicationType.RANGED_VALUE -> RangedValueComplicationData.Builder(
                ((progress ?: 0f) * 100f).coerceIn(0f, 100f), 0f, 100f,
                PlainComplicationText.Builder("$title${artist?.let { " by $it" } ?: ""}").build(),
            ).setTapAction(tap).build()
            else -> null
        }
    }

    companion object {
        /** Asks every watch face wearing it to ask again. */
        fun requestRefresh(context: Context) {
            runCatching {
                ComplicationDataSourceUpdateRequester.create(
                    context,
                    ComponentName(context, NowPlayingComplicationService::class.java),
                ).requestUpdateAll()
            }
        }
    }
}
