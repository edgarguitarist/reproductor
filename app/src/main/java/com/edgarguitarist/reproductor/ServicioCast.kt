package com.edgarguitarist.reproductor

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.net.wifi.WifiManager
import android.os.PowerManager

/** Mantiene despiertos la app y el Wi-Fi mientras la tele lee del teléfono: sin esto, al bloquear la pantalla se corta. */
class ServicioCast : Service() {
    private var cpu: PowerManager.WakeLock? = null
    private var wifi: WifiManager.WifiLock? = null

    override fun onBind(intent: Intent?) = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel("cast", "Enviar a la tele", NotificationManager.IMPORTANCE_LOW))
        val volver = PendingIntent.getActivity(
            this, 0, Intent(this, PlayerActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE,
        )
        startForeground(
            77,
            Notification.Builder(this, "cast").setSmallIcon(android.R.drawable.stat_sys_upload)
                .setContentTitle("Reproduciendo en ${intent?.getStringExtra("tele") ?: "la tele"}")
                .setContentIntent(volver).setOngoing(true).build(),
        )
        if (cpu == null) {
            cpu = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "reproductor:cast").apply { acquire() }
            @Suppress("DEPRECATION")
            wifi = (applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager)
                .createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "reproductor:cast").apply { acquire() }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        cpu?.release(); wifi?.release()
        super.onDestroy()
    }
}
