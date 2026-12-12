package io.github.wifidating.huelle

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

/** Vordergrunddienst: nur aktiv, solange der Radar läuft. Eine Benachrichtigung zeigt das an und hat "Beenden". */
class FunkDienst : Service() {
    companion object {
        private const val KANAL = "funk"
        fun an(c: Context) { try { c.startForegroundService(Intent(c, FunkDienst::class.java)) } catch (e: Exception) { } }
        fun aus(c: Context) { try { c.stopService(Intent(c, FunkDienst::class.java)) } catch (e: Exception) { } }
    }

    override fun onBind(i: Intent?): IBinder? = null

    override fun onStartCommand(i: Intent?, f: Int, id: Int): Int {
        if (i?.getBooleanExtra("beenden", false) == true) { (application as HuelleApp).funk.stop(); stopSelf(); return START_NOT_STICKY }
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(KANAL, "Radar und Chat", NotificationManager.IMPORTANCE_LOW))
        val offen = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE)
        val ende = PendingIntent.getService(this, 1, Intent(this, FunkDienst::class.java).putExtra("beenden", true), PendingIntent.FLAG_IMMUTABLE)
        val n = Notification.Builder(this, KANAL)
            .setSmallIcon(android.R.drawable.ic_menu_compass)
            .setContentTitle("WiFiDating Vorab")
            .setContentText("Radar und Chat laufen. Es geht nichts ins Internet.")
            .setContentIntent(offen).setOngoing(true)
            .addAction(Notification.Action.Builder(null, "Beenden", ende).build())
            .build()
        if (Build.VERSION.SDK_INT >= 29) startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE) else startForeground(1, n)
        return START_NOT_STICKY
    }
}
