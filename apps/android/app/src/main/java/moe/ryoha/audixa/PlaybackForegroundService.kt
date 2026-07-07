package moe.ryoha.audixa

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat

class PlaybackForegroundService : Service() {
    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        createNotificationChannel()
        acquirePlaybackLocks()
        val notification = buildNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NotificationId,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
            )
        } else {
            startForeground(NotificationId, notification)
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        releasePlaybackLocks()
        super.onDestroy()
    }

    private fun buildNotification(): Notification {
        val contentIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
        }
        val pendingIntent = PendingIntent.getActivity(
            this,
            0,
            contentIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, ChannelId)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(getString(R.string.app_name))
            .setContentText("再生中")
            .setContentIntent(pendingIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_TRANSPORT)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return

        val notificationManager = getSystemService(NotificationManager::class.java)
        if (notificationManager.getNotificationChannel(ChannelId) != null) return

        notificationManager.createNotificationChannel(
            NotificationChannel(
                ChannelId,
                "Audixa playback",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Keeps Audixa playback active."
                setShowBadge(false)
            }
        )
    }

    @SuppressLint("WakelockTimeout")
    private fun acquirePlaybackLocks() {
        if (wakeLock?.isHeld != true) {
            wakeLock = (getSystemService(POWER_SERVICE) as PowerManager)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "$packageName:playback")
                .apply {
                    setReferenceCounted(false)
                    acquire()
                    Log.i(TAG, "Acquired playback wake lock")
                }
        }
        if (wifiLock?.isHeld != true) {
            wifiLock = (applicationContext.getSystemService(WIFI_SERVICE) as WifiManager)
                .createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "$packageName:playback")
                .apply {
                    setReferenceCounted(false)
                    acquire()
                    Log.i(TAG, "Acquired playback Wi-Fi lock")
                }
        }
    }

    private fun releasePlaybackLocks() {
        wifiLock?.takeIf { it.isHeld }?.let {
            it.release()
            Log.i(TAG, "Released playback Wi-Fi lock")
        }
        wifiLock = null
        wakeLock?.takeIf { it.isHeld }?.let {
            it.release()
            Log.i(TAG, "Released playback wake lock")
        }
        wakeLock = null
    }

    companion object {
        private const val TAG = "AudixaPlaybackService"
        private const val ChannelId = "audixa_playback"
        private const val NotificationId = 1001

        fun start(context: Context) {
            ContextCompat.startForegroundService(
                context,
                Intent(context, PlaybackForegroundService::class.java)
            )
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, PlaybackForegroundService::class.java))
        }
    }
}
