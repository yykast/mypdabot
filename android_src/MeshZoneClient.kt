package com.example.stalkerpda

import android.content.Context
import android.net.wifi.WifiManager
import org.json.JSONObject
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.nio.charset.StandardCharsets
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

class MeshZoneClient(
    private val context: Context,
    private val nostr: NostrZoneClient
) {
    companion object {
        private const val UDP_PORT = 41955
        private const val MAX_TTL = 4
    }

    private val running = AtomicBoolean(false)
    @Volatile var isMeshActive: Boolean = false
        private set
    @Volatile var nearbyPeersCount: Int = 0
        private set

    var onPacketReceived: ((ZonePacket, Boolean) -> Unit)? = null
    var onMeshStateChanged: (() -> Unit)? = null

    private val seenMeshIds = ConcurrentHashMap<String, Long>()
    private val seenPeersMs = ConcurrentHashMap<String, Long>()
    private val knownUdpPeers = ConcurrentHashMap<InetAddress, Long>()
    private val udpOutQueue = LinkedBlockingQueue<String>()

    private var udpSocket: DatagramSocket? = null
    private var multicastLock: WifiManager.MulticastLock? = null

    fun start() {
        if (!running.compareAndSet(false, true)) return
        isMeshActive = true
        acquireMulticastLock()
        startUdpWorkers()
        onMeshStateChanged?.invoke()
    }

    fun stop() {
        if (!running.compareAndSet(true, false)) return
        isMeshActive = false
        try { udpSocket?.close() } catch (_: Exception) { }
        udpSocket = null
        udpOutQueue.clear()
        knownUdpPeers.clear()
        try { if (multicastLock?.isHeld == true) multicastLock?.release() } catch (_: Exception) { }
        seenPeersMs.clear()
        nearbyPeersCount = 0
        onMeshStateChanged?.invoke()
    }

    fun broadcastPacket(pkt: ZonePacket, ttl: Int = MAX_TTL) {
        if (!running.get()) return
        seenMeshIds[pkt.id] = System.currentTimeMillis()
        val wire = wrapWireJson(pkt, ttl)
        if (udpOutQueue.size < 60) udpOutQueue.offer(wire)
    }

    private fun wrapWireJson(pkt: ZonePacket, ttl: Int): String {
        return JSONObject().apply {
            put("ttl", ttl)
            put("pub", pkt.senderPubHex.ifEmpty { nostr.pubKeyHex })
            put("adm", pkt.isAdminSigned || nostr.isAdminPubKey(pkt.senderPubHex))
            put("pkt", pkt.toJson())
        }.toString()
    }

    private fun handleRawWire(raw: String) {
        try {
            val env = JSONObject(raw)
            val ttl = env.optInt("ttl", 1)
            val authorPub = env.optString("pub").trim().lowercase()
            val pktJson = env.optString("pkt")
            if (authorPub.length != 64 || pktJson.isEmpty()) return

            val isAdm = nostr.isAdminPubKey(authorPub)
            val pkt = ZonePacket.fromJson(pktJson, authorPub, isAdm) ?: return
            val now = System.currentTimeMillis()
            if (seenMeshIds.putIfAbsent(pkt.id, now) != null) return

            if (seenMeshIds.size > 600) {
                seenMeshIds.entries.removeIf { now - it.value > 3_600_000L }
            }

            if (authorPub != nostr.pubKeyHex) {
                seenPeersMs[authorPub] = now
                refreshPeersCount()
                onPacketReceived?.invoke(pkt, true)
            }

            if (ttl > 1 && running.get()) {
                val nextWire = wrapWireJson(pkt, ttl - 1)
                if (udpOutQueue.size < 60) udpOutQueue.offer(nextWire)
            }
        } catch (_: Exception) { }
    }

    private fun refreshPeersCount() {
        val now = System.currentTimeMillis()
        seenPeersMs.entries.removeIf { now - it.value > 240_000L }
        knownUdpPeers.entries.removeIf { now - it.value > 300_000L }
        val count = seenPeersMs.size
        if (count != nearbyPeersCount) {
            nearbyPeersCount = count
            onMeshStateChanged?.invoke()
        }
    }

    private fun acquireMulticastLock() {
        try {
            val wm = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            multicastLock = wm?.createMulticastLock("StalkerPdaMeshLock")?.apply {
                setReferenceCounted(false)
                acquire()
            }
        } catch (_: Exception) { }
    }

    private fun startUdpWorkers() {
        Thread {
            val buf = ByteArray(65535)
            while (running.get()) {
                var sock: DatagramSocket? = null
                try {
                    if (multicastLock?.isHeld != true) acquireMulticastLock()
                    sock = DatagramSocket(UDP_PORT).apply {
                        broadcast = true
                        reuseAddress = true
                        receiveBufferSize = 131072
                        soTimeout = 3000
                    }
                    udpSocket = sock
                    while (running.get() && !sock.isClosed) {
                        try {
                            val dp = DatagramPacket(buf, buf.size)
                            sock.receive(dp)
                            val senderIp = dp.address
                            if (senderIp != null && !senderIp.isLoopbackAddress) {
                                knownUdpPeers[senderIp] = System.currentTimeMillis()
                            }
                            val text = String(dp.data, 0, dp.length, StandardCharsets.UTF_8)
                            handleRawWire(text)
                        } catch (_: java.net.SocketTimeoutException) {
                            refreshPeersCount()
                        } catch (_: Exception) {
                            break
                        }
                    }
                } catch (_: Exception) {
                } finally {
                    try { sock?.close() } catch (_: Exception) { }
                    if (udpSocket === sock) udpSocket = null
                }
                if (running.get()) {
                    try { Thread.sleep(2000L) } catch (_: Exception) { break }
                }
            }
        }.start()

        Thread {
            var txSock: DatagramSocket? = null
            try {
                txSock = DatagramSocket().apply {
                    broadcast = true
                    sendBufferSize = 131072
                }
                val global = InetAddress.getByName("255.255.255.255")
                while (running.get()) {
                    val payload = udpOutQueue.poll(2, TimeUnit.SECONDS) ?: continue
                    val data = payload.toByteArray(StandardCharsets.UTF_8)
                    if (data.size > 65000) continue
                    try { txSock.send(DatagramPacket(data, data.size, global, UDP_PORT)) } catch (_: Exception) { }
                    for (peerIp in knownUdpPeers.keys) {
                        try { txSock.send(DatagramPacket(data, data.size, peerIp, UDP_PORT)) } catch (_: Exception) { }
                    }
                    val ifaces = NetworkInterface.getNetworkInterfaces()
                    while (ifaces != null && ifaces.hasMoreElements()) {
                        val nif = ifaces.nextElement()
                        if (nif.isLoopback || !nif.isUp) continue
                        for (ia in nif.interfaceAddresses) {
                            val localAddr = ia.address
                            if (localAddr !is Inet4Address) continue
                            var boundSock: DatagramSocket? = null
                            try {
                                boundSock = DatagramSocket(0, localAddr).apply { broadcast = true }
                                ia.broadcast?.let { bcast ->
                                    try { boundSock.send(DatagramPacket(data, data.size, bcast, UDP_PORT)) } catch (_: Exception) { }
                                }
                                for (peerIp in knownUdpPeers.keys) {
                                    try { boundSock.send(DatagramPacket(data, data.size, peerIp, UDP_PORT)) } catch (_: Exception) { }
                                }
                            } catch (_: Exception) {
                            } finally {
                                try { boundSock?.close() } catch (_: Exception) { }
                            }
                        }
                    }
                }
            } catch (_: Exception) {
            } finally {
                try { txSock?.close() } catch (_: Exception) { }
            }
        }.start()
    }
}
