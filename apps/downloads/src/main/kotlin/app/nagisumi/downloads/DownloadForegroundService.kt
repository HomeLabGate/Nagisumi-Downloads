// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Pourya FA
package app.nagisumi.downloads

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/**
 * Keeps multi-connection transfers running reliably in the background with a calm monochrome
 * progress notification and a one-tap Pause All action. Stops itself as soon as no transfers
 * are actively running.
 */
class DownloadForegroundService : Service() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var notificationManager: NotificationManager

    override fun onCreate() {
        super.onCreate()
        notificationManager = getSystemService(NotificationManager::class.java)
        ensureChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val engine = DownloadEngine.getInstance(applicationContext)
        if (intent?.action == ACTION_PAUSE_ALL) {
            engine.pauseAll()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }

        val initial = buildNotification(engine.snapshot.value)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                initial,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
            )
        } else {
            startForeground(NOTIFICATION_ID, initial)
        }

        serviceScope.launch {
            engine.snapshot.collectLatest { snap ->
                val activeCount = snap.items.count { it.status == DownloadStatus.RUNNING }
                if (activeCount == 0) {
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                } else {
                    notificationManager.notify(NOTIFICATION_ID, buildNotification(snap))
                }
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun ensureChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.notif_channel_name),
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = getString(R.string.notif_channel_desc)
            setShowBadge(false)
        }
        notificationManager.createNotificationChannel(channel)
    }

    private fun buildNotification(snapshot: EngineSnapshot): Notification {
        val running = snapshot.items.filter { it.status == DownloadStatus.RUNNING }
        val count = running.size.coerceAtLeast(1)
        val noun = if (count == 1) "file" else "files"
        val total = running.filter { it.totalBytes > 0L }.sumOf { it.totalBytes }
        val downloaded = running.filter { it.totalBytes > 0L }.sumOf { it.downloadedBytes }
        val indeterminate = total <= 0L
        val pct = if (total > 0L) ((downloaded * 100L) / total).toInt().coerceIn(0, 100) else 0

        val openAppIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        val pauseAllIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, DownloadForegroundService::class.java).apply {
                action = ACTION_PAUSE_ALL
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        val contentText = buildString {
            append(DownloadLogic.formatSpeed(snapshot.globalSpeedBps))
            if (!indeterminate) {
                append(" · ")
                append(pct)
                append('%')
            }
        }

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(getString(R.string.notif_active_title, count, noun))
            .setContentText(contentText)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openAppIntent)
            .setProgress(100, pct, indeterminate)
            .addAction(0, getString(R.string.pause_all), pauseAllIntent)
            .build()
    }

    companion object {
        private const val CHANNEL_ID = "nagisumi_active_downloads"
        private const val NOTIFICATION_ID = 4101
        private const val ACTION_PAUSE_ALL = "app.nagisumi.downloads.ACTION_PAUSE_ALL"

        fun start(context: Context) {
            val intent = Intent(context, DownloadForegroundService::class.java)
            runCatching { context.startForegroundService(intent) }
        }
    }
}
