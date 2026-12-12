package com.tx24.spicyplayer.wear.data

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.wear.ongoing.OngoingActivity
import androidx.wear.ongoing.Status
import com.tx24.spicyplayer.wear.R
import com.tx24.spicyplayer.wear.WearActivity

/**
 * The now-playing ongoing activity: while the watch app is open and a song is playing, the watch
 * face lists the app, so one tap brings the lyrics back after the screen times out. It lives and
 * dies with the app — the phone stops sending once the watch goes quiet, so a stale chip would
 * lie about a song that has moved on.
 */
internal object OngoingSong {
    private const val CHANNEL = "now_playing"
    private const val ID = 4_201

    /** True when the watch may post: the grant is asked for when the app opens. */
    fun allowed(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < 33) return true
        return ContextCompat.checkSelfPermission(context, android.Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
    }

    @Suppress("DEPRECATION")
    fun ask(context: Context) {
        if (Build.VERSION.SDK_INT < 33) return
        if (allowed(context)) return
        val activity = context as? android.app.Activity ?: return
        activity.requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 42)
    }

    /** Shows or updates the chip for [title] by [artist]; [playing] only changes the status line. */
    fun show(context: Context, title: String, artist: String?, playing: Boolean) {
        if (!allowed(context)) return
        val manager = NotificationManagerCompat.from(context)
        if (Build.VERSION.SDK_INT >= 26) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL, "Now playing", NotificationManager.IMPORTANCE_LOW).apply {
                    setShowBadge(false)
                    description = "The song the lyrics are following"
                },
            )
        }
        val tap = PendingIntent.getActivity(
            context,
            0,
            Intent(context, WearActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val builder = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.tile_icon)
            .setContentTitle(title)
            .setContentText(artist?.takeIf { it.isNotBlank() } ?: "Spicy Lyrics")
            .setOngoing(true)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setContentIntent(tap)
        val status = Status.Builder()
            .addTemplate(if (playing) "Playing on your phone" else "Paused")
            .build()
        OngoingActivity.Builder(context, ID, builder)
            .setStaticIcon(R.drawable.tile_icon)
            .setTouchIntent(tap)
            .setStatus(status)
            .build()
            .apply(context)
    }

    fun hide(context: Context) {
        NotificationManagerCompat.from(context).cancel(ID)
    }
}
