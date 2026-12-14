package com.tx24.spicyplayer.wear.data

import com.google.android.gms.wearable.DataEvent
import com.google.android.gms.wearable.DataEventBuffer
import com.google.android.gms.wearable.DataMapItem
import com.google.android.gms.wearable.MessageEvent
import com.google.android.gms.wearable.WearableListenerService
import com.tx24.spicyplayer.wear.proto.WearCodec
import com.tx24.spicyplayer.wear.proto.WearPaths
import com.tx24.spicyplayer.wear.ui.complication.NowPlayingComplicationService
import com.tx24.spicyplayer.wear.ui.tile.LyricsTileService

/**
 * Keeps the watch's copy of the song current while the app isn't open: the tile, the complication
 * and the next launch open on what was playing. The screen itself reads the same Data Layer when
 * it starts, so this only has to remember it.
 */
class WatchDataService : WearableListenerService() {
    override fun onDataChanged(events: DataEventBuffer) {
        val repository = WatchRepository.of(this)
        // Only a new song or new lyrics change what these show. A clock update every few seconds
        // used to rebuild both, which is a lot of work for a line that hasn't changed.
        var shownChanged = false
        for (event in events) {
            if (event.type != DataEvent.TYPE_CHANGED) continue
            val path = event.dataItem.uri.path ?: continue
            val payload = DataMapItem.fromDataItem(event.dataItem).dataMap.getByteArray(WearPaths.KEY_PAYLOAD) ?: continue
            when (path) {
                WearPaths.TRACK -> {
                    repository.cache(WearPaths.TRACK, payload)
                    shownChanged = true
                }
                WearPaths.LYRICS -> {
                    repository.cache(WearPaths.LYRICS, payload)
                    shownChanged = true
                }
                WearPaths.CLOCK -> repository.cache(WearPaths.CLOCK, payload)
            }
        }
        if (shownChanged && repository.cachedTrack() != null) {
            LyricsTileService.requestRefresh(this)
            NowPlayingComplicationService.requestRefresh(this)
        }
    }

    override fun onMessageReceived(event: MessageEvent) {
        if (event.path != WearPaths.CLOCK) return
        val repository = WatchRepository.of(this)
        val before = repository.cachedClock()
        // Which line is on the tile is read when the tile asks; nothing to push, nothing to log.
        repository.cache(WearPaths.CLOCK, event.data)
        val after = repository.cachedClock()
        // Play/pause flips the tile's button, so it counts as a change; a steady tick doesn't.
        // While the song plays, every so many ticks the complication's progress ring creeps on.
        if (after != null && repository.cachedTrack() != null &&
            (after.playing != before?.playing || after.key != before?.key ||
                (after.playing == true && ++clockPings % CLOCK_REFRESH_EVERY == 0))
        ) {
            LyricsTileService.requestRefresh(this)
            NowPlayingComplicationService.requestRefresh(this)
        }
    }

    private var clockPings = 0

    companion object {
        /** While the song plays, every this many clock messages the tile and complication rebuild. */
        private const val CLOCK_REFRESH_EVERY = 15
    }
}
