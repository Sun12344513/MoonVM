package com.example.moonvm.service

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
import android.widget.RemoteViews
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R

/**
 * Foreground keep-alive service with a custom dark Apple-glass styled notification
 * (both collapsed and expanded views) instead of a plain white default system notification.
 */
class MoonVmKeepAliveService : Service() {

    override fun onCreate() {
        super.onCreate()
        ensureChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }
        val statusText = intent?.getStringExtra(EXTRA_STATUS)
            ?: "Keeping MoonVM connections active in background"
        val notification = buildNotification(statusText)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val mgr = getSystemService(NotificationManager::class.java)
            if (mgr.getNotificationChannel(CHANNEL_ID) == null) {
                val ch = NotificationChannel(
                    CHANNEL_ID,
                    "MoonVM Background Service",
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = "Keeps active VM remote display, SSH, and audio sessions running"
                    setShowBadge(false)
                }
                mgr.createNotificationChannel(ch)
            }
        }
    }

    private fun buildNotification(text: String): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openPi = PendingIntent.getActivity(
            this,
            0,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stopIntent = Intent(this, MoonVmKeepAliveService::class.java).apply {
            action = ACTION_STOP
        }
        val stopPi = PendingIntent.getService(
            this,
            1,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val collapsed = RemoteViews(packageName, R.layout.notification_moonvm_collapsed).apply {
            setTextViewText(R.id.notif_title, "MoonVM Active")
            setTextViewText(R.id.notif_text, text)
            setOnClickPendingIntent(R.id.notif_stop_btn, stopPi)
        }
        val expanded = RemoteViews(packageName, R.layout.notification_moonvm_expanded).apply {
            setTextViewText(R.id.notif_title_exp, "MoonVM Background")
            setTextViewText(R.id.notif_text_exp, text)
            setOnClickPendingIntent(R.id.notif_open_btn_exp, openPi)
            setOnClickPendingIntent(R.id.notif_stop_btn_exp, stopPi)
        }

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("MoonVM Active")
            .setContentText(text)
            .setColor(0xFF0E1520.toInt())
            .setColorized(true)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(openPi)
            .setCustomContentView(collapsed)
            .setCustomBigContentView(expanded)
            .setStyle(NotificationCompat.DecoratedCustomViewStyle())
            .build()
    }

    companion object {
        const val CHANNEL_ID = "moonvm_keep_alive"
        const val NOTIFICATION_ID = 4788
        const val ACTION_STOP = "com.example.moonvm.ACTION_STOP_KEEP_ALIVE"
        const val EXTRA_STATUS = "extra_status"

        fun start(context: Context, status: String = "Background VM session active") {
            val intent = Intent(context, MoonVmKeepAliveService::class.java).apply {
                putExtra(EXTRA_STATUS, status)
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            runCatching {
                context.stopService(Intent(context, MoonVmKeepAliveService::class.java))
            }
        }
    }
}
