package com.example.lanchat

import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat

/**
 * Layanan latar belakang: menjaga HP tetap bisa menerima chat walaupun aplikasi tidak dibuka.
 * Ditandai notifikasi permanen supaya Android tidak mematikannya.
 */
class ChatService : Service() {

    private var cm: ConnectivityManager? = null
    private val netCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            ChatEngine.onNetworkChanged()
        }

        override fun onLinkPropertiesChanged(network: Network, linkProperties: LinkProperties) {
            ChatEngine.onNetworkChanged()
        }
    }

    override fun onCreate() {
        super.onCreate()
        ChatEngine.init(this)
        ServiceCompat.startForeground(
            this,
            ChatEngine.NOTIF_STATUS_ID,
            buildNotification(),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
        )
        ChatEngine.startListening()
        try {
            cm = getSystemService(ConnectivityManager::class.java)
            cm?.registerDefaultNetworkCallback(netCallback)
        } catch (e: Exception) {
            // tanpa pemantau jaringan, pencarian ulang tetap jalan saat pesan gagal terkirim
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_STICKY

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        try { cm?.unregisterNetworkCallback(netCallback) } catch (e: Exception) { }
        ChatEngine.stopListening()
        super.onDestroy()
    }

    private fun buildNotification(): Notification {
        val pi = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, ChatEngine.CH_STATUS)
            .setSmallIcon(R.drawable.ic_chat)
            .setContentTitle("LAN Chat aktif")
            .setContentText("Siap menerima pesan dari teman di Wi-Fi yang sama")
            .setContentIntent(pi)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }
}
