package org.openstrap.app.halo

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.util.Log
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.openstrap.app.MainActivity
import org.openstrap.app.R
import org.openstrap.app.data.catching
import org.openstrap.app.device.StrapController

/**
 * Find my phone: taking the strap off and putting it on again twice ([WearGesture]) rings the phone at full alarm
 * volume, which plays on a silenced phone too, until Stopp or [RING_MS]. The alarm volume goes back afterwards.
 */
class PhoneRinger(
    private val app: Application,
    private val settings: HaloSettings,
    private val strap: StrapController,
    private val scope: CoroutineScope,
) {
    private val notifications = requireNotNull(app.getSystemService(NotificationManager::class.java))
    private val audio = requireNotNull(app.getSystemService(AudioManager::class.java))
    private val changes = ArrayDeque<Pair<Long, Boolean>>()
    private var player: MediaPlayer? = null
    private var volumeBefore: Int? = null
    private var stopJob: Job? = null

    fun start() {
        notifications.createNotificationChannel(
            NotificationChannel(CHANNEL, app.getString(R.string.halo_channel_find), NotificationManager.IMPORTANCE_HIGH),
        )
        scope.launch {
            strap.wearState.collect { worn ->
                if (worn == null) return@collect
                changes.addLast(System.currentTimeMillis() / MS to worn)
                if (changes.size > KEPT) changes.removeFirst()
                if (WearGesture.twiceOffAndOn(changes) && settings.findPhone.first()) {
                    changes.clear()
                    catching { ring() }.onFailure { e ->
                        Log.w(TAG, "find phone: ring failed: $e")
                        stop()
                    }
                }
            }
        }
    }

    @Synchronized
    private fun ring() {
        if (player != null) return
        // Do Not Disturb can refuse a volume change: it then rings at the alarm volume set.
        try {
            val before = audio.getStreamVolume(AudioManager.STREAM_ALARM)
            audio.setStreamVolume(AudioManager.STREAM_ALARM, audio.getStreamMaxVolume(AudioManager.STREAM_ALARM), 0)
            volumeBefore = before
        } catch (e: SecurityException) {
            Log.w(TAG, "find phone: volume: $e")
        }
        val sound = RingtoneManager.getActualDefaultRingtoneUri(app, RingtoneManager.TYPE_ALARM)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
        player = MediaPlayer().apply {
            setAudioAttributes(
                AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build(),
            )
            setDataSource(app, sound)
            isLooping = true
            prepare()
            start()
        }
        val stop = PendingIntent.getBroadcast(
            app, 0, Intent(app, HaloReceiver::class.java).setAction(HaloScheduler.ACTION_FIND_STOP), PendingIntent.FLAG_IMMUTABLE,
        )
        val open = PendingIntent.getActivity(app, 0, Intent(app, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        notifications.notify(
            NOTIFICATION_ID,
            NotificationCompat.Builder(app, CHANNEL)
                .setSmallIcon(R.drawable.ic_stat_unstrap)
                .setContentTitle(app.getString(R.string.halo_find_title))
                .setContentText(app.getString(R.string.halo_find_text))
                .setCategory(NotificationCompat.CATEGORY_ALARM)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setContentIntent(open)
                .setDeleteIntent(stop)
                .addAction(0, app.getString(R.string.halo_find_stop), stop)
                .build(),
        )
        stopJob = scope.launch {
            delay(RING_MS)
            stop()
        }
        Log.i(TAG, "find phone: ringing")
    }

    /** Stopp, a swipe or the time running out: silence, and the alarm volume as it was. */
    @Synchronized
    fun stop() {
        stopJob?.cancel()
        stopJob = null
        notifications.cancel(NOTIFICATION_ID)
        player?.let { p ->
            try {
                p.stop()
            } catch (e: IllegalStateException) {
                Log.w(TAG, "find phone: stop: $e")
            }
            p.release()
        }
        player = null
        volumeBefore?.let { v ->
            try {
                audio.setStreamVolume(AudioManager.STREAM_ALARM, v, 0)
            } catch (e: SecurityException) {
                Log.w(TAG, "find phone: volume back: $e")
            }
        }
        volumeBefore = null
    }

    private companion object {
        const val CHANNEL = "halo_find"
        const val NOTIFICATION_ID = 0x4A11
        const val TAG = "halo"
        const val MS = 1000L
        const val KEPT = 4
        const val RING_MS = 60_000L
    }
}
