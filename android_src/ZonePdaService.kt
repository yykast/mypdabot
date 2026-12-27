package com.example.stalkerpda

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.net.wifi.WifiManager
import android.os.Binder
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import androidx.core.app.NotificationCompat

class ZonePdaService : Service() {

    inner class LocalBinder : Binder() {
        fun getService(): ZonePdaService = this@ZonePdaService
    }

    private val binder = LocalBinder()
    lateinit var nostr: NostrZoneClient
    lateinit var mesh: MeshZoneClient
    lateinit var sound: PdaSoundEngine
    lateinit var radio: PdaWalkieTalkie
    lateinit var tgBridge: TelegramBotBridge
    lateinit var zone: ZoneEngine
    lateinit var localRelay: LocalNostrRelayServer
    @Volatile var isAppInForeground: Boolean = false
    var onUiRefreshRequested: (() -> Unit)? = null

    private val mainHandler = Handler(Looper.getMainLooper())
    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null
    private var pulseRunning = false
    private var notifSeq = 100

    companion object {
        const val CH_SERVICE = "pda_service_channel"
        const val CH_ALERTS = "pda_alerts_channel_v2"
        const val NOTIF_ID = 4195
    }

    override fun onCreate() {
        super.onCreate()
        createChannels()
        startForegroundCompat(buildServiceNotification("Инициализация КПК..."))

        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "StalkerPDA::RadioWakeLock")

        val wm = applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
        wifiLock = wm?.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "StalkerPDA::WifiLock")?.apply {
            setReferenceCounted(false)
        }

        sound = PdaSoundEngine(this)
        radio = PdaWalkieTalkie(this, sound)
        nostr = NostrZoneClient(this).apply {
            onStateChanged = { _, _, _ ->
                updateNotification()
                onUiRefreshRequested?.invoke()
            }
            onPacketReceived = { pkt ->
                if (::tgBridge.isInitialized) {
                    if (pkt.type == "TG_PING") tgBridge.onHeartbeatReceived(pkt.senderPubHex)
                    else tgBridge.forwardPacketToTelegram(pkt)
                }
                if (::mesh.isInitialized && mesh.isMeshActive) {
                    mesh.broadcastPacket(pkt, ttl = 2)
                }
                if (::zone.isInitialized) {
                    zone.handleIncomingPacket(pkt)
                }
            }
        }
        tgBridge = TelegramBotBridge(this, nostr).apply {
            onBridgeStateChanged = { onUiRefreshRequested?.invoke() }
            onMessageFromTelegram = { senderName, text, tgMsgId ->
                if (::zone.isInitialized) {
                    val pktId = zone.sendTelegramRelayMessage(senderName, text)
                    if (pktId != null) {
                        tgBridge.trackEchoDelete(pktId, tgMsgId)
                    }
                }
            }
        }
        mesh = MeshZoneClient(this, nostr).apply {
            onMeshStateChanged = {
                updateNotification()
                onUiRefreshRequested?.invoke()
            }
            onPacketReceived = { pkt, fromMesh ->
                val ageMs = System.currentTimeMillis() - pkt.timestampMs
                if (fromMesh && nostr.isConnected && ageMs in -30_000L..600_000L && pkt.type != "TG_PING") {
                    nostr.republishRawPacket(pkt)
                }
                if (::tgBridge.isInitialized && pkt.type != "TG_PING" && ageMs <= 600_000L) {
                    tgBridge.forwardPacketToTelegram(pkt)
                }
                if (::zone.isInitialized) {
                    zone.handleIncomingPacket(pkt)
                }
            }
        }
        zone = ZoneEngine(this, nostr, sound, mesh, radio).apply {
            onLocalPacketDispatched = { pkt ->
                if (::tgBridge.isInitialized) {
                    tgBridge.forwardPacketToTelegram(pkt)
                }
            }
            onWorldUpdated = {
                updateNotification()
                onUiRefreshRequested?.invoke()
            }
            onIncomingAlert = { title, body, isImportant ->
                if (!isAppInForeground) {
                    showAlertNotification(title, body, isImportant)
                }
            }
            onToast = { msg ->
                mainHandler.post {
                    android.widget.Toast.makeText(applicationContext, msg, android.widget.Toast.LENGTH_SHORT).show()
                }
            }
        }

        mesh.start()
        tgBridge.start()
        localRelay = LocalNostrRelayServer(this, 8080) {
            updateNotification()
            onUiRefreshRequested?.invoke()
        }
        startPulseLoop()
    }

    private fun manageWakeLock() {
            val active = nostr.isEnabled || mesh.isMeshActive || (::localRelay.isInitialized && localRelay.isRunning)
        try {
            val wl = wakeLock
            if (wl != null) {
                if (active && !wl.isHeld) wl.acquire(4 * 60 * 60 * 1000L)
                else if (!active && wl.isHeld) wl.release()
            }
            val wfl = wifiLock
            if (wfl != null) {
                if (active && !wfl.isHeld) wfl.acquire()
                else if (!active && wfl.isHeld) wfl.release()
            }
        } catch (_: Exception) { }
    }

    private fun startPulseLoop() {
        pulseRunning = true
        var secTick = 0
        val tick = object : Runnable {
            override fun run() {
                if (!pulseRunning) return
                manageWakeLock()
                secTick++
                if (secTick % 15 == 0 && ::nostr.isInitialized && nostr.isEnabled && !nostr.isConnected && !nostr.isConnecting) {
                    nostr.connect()
                }
                onUiRefreshRequested?.invoke()
                mainHandler.postDelayed(this, 1000L)
            }
        }
        mainHandler.postDelayed(tick, 1000L)

        val beacon = object : Runnable {
            override fun run() {
                if (!pulseRunning) return
                if (::zone.isInitialized && (nostr.isConnected || mesh.isMeshActive)) {
                    zone.sendPresencePing()
                }
                mainHandler.postDelayed(this, 45_000L)
            }
        }
        mainHandler.postDelayed(beacon, 5000L)
    }

    private fun showAlertNotification(title: String, body: String, isImportant: Boolean) {
        if (sound.alertsOnlyImportant && !isImportant) return
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val openIntent = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val n = NotificationCompat.Builder(this, CH_ALERTS)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(if (isImportant) NotificationCompat.PRIORITY_HIGH else NotificationCompat.PRIORITY_DEFAULT)
            .setContentIntent(openIntent)
            .setAutoCancel(true)
            .build()
        nm.notify(++notifSeq, n)
    }

    private fun updateNotification() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(NOTIF_ID, buildServiceNotification(buildStatusLine()))
    }

    private fun buildStatusLine(): String {
        val relayTag = if (::localRelay.isInitialized && localRelay.isRunning) " • СЕРВЕР(${localRelay.connectedClientsCount.get()})" else ""
        val meshTag = if (mesh.isMeshActive) " • MESH:${mesh.nearbyPeersCount}" else ""
        return "NOSTR: ${nostr.connectedRelayCount}/12$meshTag$relayTag"
   }

    private fun buildServiceNotification(text: String): Notification {
        val openIntent = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CH_SERVICE)
            .setSmallIcon(android.R.drawable.ic_menu_compass)
            .setContentTitle("КПК Сталкера")
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openIntent)
            .build()
    }

    private fun createChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val sCh = NotificationChannel(CH_SERVICE, "Фоновая работа КПК", NotificationManager.IMPORTANCE_LOW)
            val aCh = NotificationChannel(CH_ALERTS, "События и радиосигналы", NotificationManager.IMPORTANCE_HIGH).apply {
                val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
                val attrs = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION).build()
                setSound(uri, attrs)
                enableVibration(true)
            }
            nm.createNotificationChannel(sCh)
            nm.createNotificationChannel(aCh)
        }
    }

    private fun startForegroundCompat(notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            try { startForeground(NOTIF_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION or
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC or
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
            ) } catch (_: Throwable) { try { startForeground(NOTIF_ID, notification) } catch (_: Throwable) {} }
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            try { startForeground(NOTIF_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION) } catch (_: Throwable) { try { startForeground(NOTIF_ID, notification) } catch (_: Throwable) {} }
        } else {
            try { startForeground(NOTIF_ID, notification)
        }
    }

    override fun onBind(intent: Intent?): IBinder = binder

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int) } catch (_: Throwable) { try { startForeground(NOTIF_ID, notification)
        }
    }

    override fun onBind(intent: Intent?): IBinder = binder

    override fun onStartCommand(intent: Intent?) } catch (_: Throwable) {} }: Int = START_STICKY

    override fun onDestroy() {
        try { localRelay.stop() } catch (_: Exception) { }
        try { tgBridge.stop() } catch (_: Exception) { }
        try { mesh.stop() } catch (_: Exception) { }
        try { nostr.disconnect() } catch (_: Exception) { }
        try { zone.destroy() } catch (_: Exception) { }
        try { if (wakeLock?.isHeld == true) wakeLock?.release() } catch (_: Exception) { }
        try { if (wifiLock?.isHeld == true) wifiLock?.release() } catch (_: Exception) { }
        super.onDestroy()
    }
}
