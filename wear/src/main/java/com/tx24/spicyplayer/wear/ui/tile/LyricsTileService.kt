package com.tx24.spicyplayer.wear.ui.tile

import android.content.ComponentName
import android.content.Context
import androidx.concurrent.futures.CallbackToFutureAdapter
import androidx.wear.protolayout.ActionBuilders
import androidx.wear.protolayout.ColorBuilders
import androidx.wear.protolayout.DimensionBuilders
import androidx.wear.protolayout.LayoutElementBuilders
import androidx.wear.protolayout.ModifiersBuilders
import androidx.wear.protolayout.ResourceBuilders
import androidx.wear.protolayout.TimelineBuilders
import androidx.wear.tiles.RequestBuilders
import androidx.wear.tiles.TileBuilders
import androidx.wear.tiles.TileService
import com.google.common.util.concurrent.ListenableFuture
import com.tx24.spicyplayer.wear.R
import com.tx24.spicyplayer.wear.WearActivity
import com.tx24.spicyplayer.wear.data.WatchRepository
import com.tx24.spicyplayer.wear.proto.WearTimeline
import com.tx24.spicyplayer.wear.proto.displayText
import com.tx24.spicyplayer.wear.settings.RomanizationMode
import com.tx24.spicyplayer.wear.settings.TranslationMode
import com.tx24.spicyplayer.wear.settings.WearSettings

/**
 * A tile with the line being sung: the one thing worth a glance from the watch face.
 *
 * A tile repaints on its own schedule and a line changes far more often, so each build reads the
 * phone's last position through the watch's clock and shows where the song is then.
 */
class LyricsTileService : TileService() {
    override fun onTileRequest(requestParams: RequestBuilders.TileRequest): ListenableFuture<TileBuilders.Tile> {
        val repository = WatchRepository.of(this)
        val track = repository.cachedTrack()
        val line = lineNow(repository)
        val playing = repository.cachedClock()?.takeIf { it.key == track?.key }?.playing == true
        return CallbackToFutureAdapter.getFuture { completer ->
            completer.set(
                TileBuilders.Tile.Builder()
                    .setResourcesVersion(RESOURCES)
                    .setTileTimeline(
                        TimelineBuilders.Timeline.Builder().addTimelineEntry(
                            TimelineBuilders.TimelineEntry.Builder()
                                .setLayout(
                                    LayoutElementBuilders.Layout.Builder()
                                        .setRoot(layout(line, track?.title, track?.artist, playing))
                                        .build(),
                                )
                                .build(),
                        ).build(),
                    )
                    .build(),
            )
            "spicy-tile"
        }
    }

    override fun onTileResourcesRequest(requestParams: RequestBuilders.ResourcesRequest): ListenableFuture<ResourceBuilders.Resources> =
        CallbackToFutureAdapter.getFuture { completer ->
            completer.set(
                ResourceBuilders.Resources.Builder()
                    .addIdToImageMapping(
                        "icon",
                        ResourceBuilders.ImageResource.Builder()
                            .setAndroidResourceByResId(
                                ResourceBuilders.AndroidImageResourceByResId.Builder()
                                    .setResourceId(R.drawable.tile_icon)
                                    .build(),
                            )
                            .build(),
                    )
                    .setVersion(RESOURCES)
                    .build(),
            )
            "spicy-resources"
        }

    private fun layout(line: String?, title: String?, artist: String?, playing: Boolean): LayoutElementBuilders.LayoutElement {
        fun openClickable(toggle: Boolean = false) = ModifiersBuilders.Clickable.Builder()
            .setOnClick(
                ActionBuilders.LaunchAction.Builder()
                    .setAndroidActivity(
                        ActionBuilders.AndroidActivity.Builder()
                            // The toggle button launches the alias: WearActivity sees the alias as
                            // the component and toggles play instead of just opening.
                            .setClassName(if (toggle) TOGGLE_ALIAS else WearActivity::class.java.name)
                            .setPackageName(packageName)
                            .build(),
                    )
                    .build(),
            )
            .build()
        val main = LayoutElementBuilders.Text.Builder()
            .setText(line ?: if (title != null) "Tap for the lyrics" else "Play something")
            .setFontStyle(
                LayoutElementBuilders.FontStyle.Builder()
                    .setWeight(LayoutElementBuilders.FONT_WEIGHT_BOLD)
                    .setSize(DimensionBuilders.sp(17f))
                    .setColor(ColorBuilders.argb(0xFFFFFFFF.toInt()))
                    .build(),
            )
            .setMaxLines(3)
            .build()
        val sub = LayoutElementBuilders.Text.Builder()
            .setText(listOfNotNull(title, artist).joinToString(" · "))
            .setFontStyle(
                LayoutElementBuilders.FontStyle.Builder()
                    .setSize(DimensionBuilders.sp(11f))
                    .setColor(ColorBuilders.argb(0xFF8D9099.toInt()))
                    .build(),
            )
            .setMaxLines(1)
            .build()
        val column = LayoutElementBuilders.Column.Builder()
            .setHorizontalAlignment(LayoutElementBuilders.HORIZONTAL_ALIGN_CENTER)
            .setModifiers(
                ModifiersBuilders.Modifiers.Builder()
                    .setPadding(
                        ModifiersBuilders.Padding.Builder()
                            .setStart(DimensionBuilders.dp(14f))
                            .setEnd(DimensionBuilders.dp(14f))
                            .setTop(DimensionBuilders.dp(10f))
                            .build(),
                    )
                    .build(),
            )
            .addContent(main)
            .addContent(
                LayoutElementBuilders.Spacer.Builder()
                    .setHeight(DimensionBuilders.dp(4f))
                    .build(),
            )
            .addContent(sub)
        // Play/pause on the tile itself, only when there is a song to control: it opens the app
        // with the toggle action.
        if (title != null) {
            column
                .addContent(
                    LayoutElementBuilders.Spacer.Builder()
                        .setHeight(DimensionBuilders.dp(6f))
                        .build(),
                )
                .addContent(playPauseButton(playing, openClickable(toggle = true)))
        }
        return LayoutElementBuilders.Box.Builder()
            .setWidth(DimensionBuilders.expand())
            .setHeight(DimensionBuilders.expand())
            .setModifiers(
                ModifiersBuilders.Modifiers.Builder()
                    .setClickable(openClickable())
                    .setBackground(
                        ModifiersBuilders.Background.Builder()
                            .setColor(ColorBuilders.argb(0xFF000000.toInt()))
                            .build(),
                    )
                    .build(),
            )
            .addContent(column.build())
            .build()
    }

    /** The tile's play/pause button: a round box that opens the app's toggle alias. */
    private fun playPauseButton(playing: Boolean, clickable: ModifiersBuilders.Clickable): LayoutElementBuilders.Box {
        return LayoutElementBuilders.Box.Builder()
            .setWidth(DimensionBuilders.dp(34f))
            .setHeight(DimensionBuilders.dp(34f))
            .setModifiers(
                ModifiersBuilders.Modifiers.Builder()
                    .setClickable(clickable)
                    .setBackground(
                        ModifiersBuilders.Background.Builder()
                            .setColor(ColorBuilders.argb(0xFF2A2C31.toInt()))
                            .setCorner(ModifiersBuilders.Corner.Builder().setRadius(DimensionBuilders.dp(17f)).build())
                            .build(),
                    )
                    .build(),
            )
            .addContent(
                LayoutElementBuilders.Image.Builder()
                    .setResourceId(if (playing) "action_pause" else "action_play")
                    .setWidth(DimensionBuilders.dp(16f))
                    .setHeight(DimensionBuilders.dp(16f))
                    .build(),
            )
            .build()
    }
    private fun lineNow(repository: WatchRepository): String? {
        val track = repository.cachedTrack() ?: return null
        val lyrics = repository.cachedLyrics() ?: return null
        val clock = repository.cachedClock() ?: return null
        if (lyrics.key != track.key || clock.key != track.key) return null
        // The phone hasn't said anything for a while: the line would be a guess.
        if (System.currentTimeMillis() - clock.phoneWallMs > STALE_MS) return null
        val timeline = WearTimeline(lyrics)
        val elapsed = if (clock.playing) (System.currentTimeMillis() - clock.phoneWallMs).coerceAtLeast(0L) else 0L
        val position = clock.positionMs + (elapsed * clock.speed).toLong()
        // Lyrics with no timing have no line being sung: the tile shows the song's first line.
        val row = if (timeline.synced) {
            timeline.rows.getOrNull(timeline.activeIndex(position)) as? WearTimeline.Vocal
        } else {
            timeline.rows.filterIsInstance<WearTimeline.Vocal>().firstOrNull()
        } ?: return null
        // The same text the lyrics screen draws, translation included when it replaces the words.
        val s = WearSettings.of(this)
        return row.lead.displayText(
            replaceTranslation = s.translationMode == TranslationMode.Replace,
            replaceRomanization = s.romanizationMode == RomanizationMode.Replace,
        ).ifEmpty { null }
    }

    companion object {
        private const val RESOURCES = "1"
        /** The activity-alias the tile's play/pause button launches; WearActivity toggles on it. */
        private const val TOGGLE_ALIAS = "com.tx24.spicyplayer.wear.TileToggle"
        /** Older than this and the tile won't claim to know where the song is. */
        private const val STALE_MS = 10 * 60_000L

        /** Asks the system to build the tile again. */
        fun requestRefresh(context: Context) {
            runCatching { TileService.getUpdater(context).requestUpdate(LyricsTileService::class.java) }
        }
    }
}
