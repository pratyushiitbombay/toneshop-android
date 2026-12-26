package io.github.pratyushiitbombay.toneshop

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder

/**
 * Keeps Toneshop running while a song downloads, so switching to another app doesn't let the phone stop it.
 * The download itself still runs in the app; this only shows "Downloading… 40%" and holds the app awake until it's done.
 * (No notification permission is asked: without it Android simply hides the notice, the download still keeps going.)
 */
class DownloadService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val n = note(this, intent?.getStringExtra("line") ?: "Getting the song…", intent?.getIntExtra("pct", 0) ?: 0)
        runCatching {
            if (Build.VERSION.SDK_INT >= 29) startForeground(ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC) else startForeground(ID, n)
        }.onFailure { stopSelf() }
        return START_NOT_STICKY
    }

    override fun onTimeout(startId: Int, fgsType: Int) { stopSelf() }   // Android 15's time limit for this kind of work

    companion object {
        private const val ID = 7
        private const val CHANNEL = "downloads"
        @Volatile private var running = false
        private var lastPct = -1

        fun start(ctx: Context) {
            if (running) return
            running = true; lastPct = -1
            runCatching { ctx.startForegroundService(Intent(ctx, DownloadService::class.java)) }.onFailure { running = false }
        }

        /** New progress line; only redrawn when the percent changes. */
        fun update(ctx: Context, line: String, pct: Int) {
            if (!running || pct == lastPct) return
            lastPct = pct
            ctx.getSystemService(NotificationManager::class.java)?.notify(ID, note(ctx, line, pct))
        }

        fun stop(ctx: Context) {
            if (!running) return
            running = false
            ctx.stopService(Intent(ctx, DownloadService::class.java))
        }

        private fun note(ctx: Context, line: String, pct: Int): Notification {
            val nm = ctx.getSystemService(NotificationManager::class.java)
            if (nm?.getNotificationChannel(CHANNEL) == null) {
                nm?.createNotificationChannel(NotificationChannel(CHANNEL, "Downloads", NotificationManager.IMPORTANCE_LOW))
            }
            val open = android.app.PendingIntent.getActivity(ctx, 0, Intent(ctx, MainActivity::class.java),
                android.app.PendingIntent.FLAG_IMMUTABLE or android.app.PendingIntent.FLAG_UPDATE_CURRENT)
            return Notification.Builder(ctx, CHANNEL)
                .setSmallIcon(R.drawable.ic_stat_toneshop)
                .setContentTitle("Toneshop")
                .setContentText(line)
                .setProgress(100, pct.coerceIn(0, 100), pct <= 0)
                .setOngoing(true).setOnlyAlertOnce(true)
                .setContentIntent(open)
                .build()
        }
    }
}
