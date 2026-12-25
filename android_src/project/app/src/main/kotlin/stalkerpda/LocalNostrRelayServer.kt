package com.example.stalkerpda

import android.content.Context
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.io.InputStreamReader
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

class LocalNostrRelayServer(
    private val context: Context,
    private val port: Int = 8080,
    private val onStatsChanged: (() -> Unit)? = null
) {
    companion object {
        const val DEFAULT_SUBDOMAIN = "easy-river-2754"
        const val DEFAULT_API_KEY = "tak_fwls9eq6yq2bqweim3ctiwhvjwz0u79t"
    }

    private val running = AtomicBoolean(false)
    private var serverSocket: ServerSocket? = null
    private var tunaProcess: Process? = null

    val isRunning: Boolean
        get() = running.get()

    @Volatile var tunnelStatus: String = "Остановлен"
        private set

    val connectedClientsCount = AtomicInteger(0)
    val relayedEventsCount = AtomicInteger(0)

    private val clients = CopyOnWriteArrayList<ClientSession>()
    private val storedEvents = CopyOnWriteArrayList<JSONObject>()
    private val storedIds = ConcurrentHashMap.newKeySet<String>()

    fun start(
        subdomain: String = DEFAULT_SUBDOMAIN,
        apiKey: String = DEFAULT_API_KEY
    ) {
        if (!running.compareAndSet(false, true)) return
        tunnelStatus = "Запуск туннеля..."
        Thread {
            try {
                val ss = ServerSocket()
                ss.reuseAddress = true
                ss.bind(InetSocketAddress("0.0.0.0", port))
                serverSocket = ss
                startEmbeddedTuna(subdomain.trim().ifEmpty { DEFAULT_SUBDOMAIN }, apiKey.trim().ifEmpty { DEFAULT_API_KEY })
                onStatsChanged?.invoke()
                while (running.get() && !ss.isClosed) {
                    val sock = try { ss.accept() } catch (_: Exception) { break }
                    ClientSession(sock).start()
                }
            } catch (e: Exception) {
                tunnelStatus = "Ошибка порта: ${e.message}"
            } finally {
                stop()
            }
        }.start()
    }

    private fun startEmbeddedTuna(subdomain: String, apiKey: String) {
        Thread {
            val bin = File(context.applicationInfo.nativeLibraryDir, "libtuna.so")
            if (!bin.exists()) {
                tunnelStatus = "Локальный режим (нет libtuna.so)"
                onStatsChanged?.invoke()
                return@Thread
            }
            val cfgDir = File(context.filesDir, "tuna_cfg").apply { mkdirs() }
            while (running.get()) {
                var busySubdomain = false
                try {
                    val pb = ProcessBuilder(bin.absolutePath, "http", port.toString(), "--subdomain=$subdomain", "--api-key=$apiKey")
                    pb.directory(cfgDir)
                    pb.environment()["HOME"] = cfgDir.absolutePath
                    pb.environment()["TUNA_API_KEY"] = apiKey
                    pb.redirectErrorStream(true)
                    val proc = pb.start()
                    tunaProcess = proc
                    if (!tunnelStatus.startsWith("🟡 Горячий резерв")) {
                        tunnelStatus = "🟡 Подключение к Tuna..."
                        onStatsChanged?.invoke()
                    }
                    val reader = BufferedReader(InputStreamReader(proc.inputStream, StandardCharsets.UTF_8))
                    while (running.get()) {
                        val line = reader.readLine() ?: break
                        val clean = line.replace(Regex("\u001B\\[[;\\d]*m"), "").trim()
                        if (clean.contains("Forwarding", ignoreCase = true) || clean.contains("online", ignoreCase = true) || clean.contains("tuna.free", ignoreCase = true)) {
                            busySubdomain = false
                            tunnelStatus = "🟢 Онлайн: wss://$subdomain.a.tuna.free"
                            onStatsChanged?.invoke()
                        } else if (clean.contains("Failed to get connection setting", ignoreCase = true) || clean.contains("already in use", ignoreCase = true)) {
                            busySubdomain = true
                            tunnelStatus = "🟡 Горячий резерв (занят другим сервером, проверка раз в 32с)"
                            onStatsChanged?.invoke()
                        } else if (clean.contains("ERR", ignoreCase = true) || clean.contains("error", ignoreCase = true) || clean.contains("failed", ignoreCase = true)) {
                            if (!busySubdomain) {
                                tunnelStatus = "🔴 ${clean.take(55)} (повтор 32с)"
                                onStatsChanged?.invoke()
                            }
                        }
                    }
                    try { proc.waitFor() } catch (_: Exception) { }
                } catch (e: Exception) {
                    tunnelStatus = "🔴 Сбой туннеля: ${e.message} (повтор 32с)"
                    onStatsChanged?.invoke()
                } finally {
                    try { tunaProcess?.destroy() } catch (_: Exception) { }
                    tunaProcess = null
                }
                if (!running.get()) break
                if (!busySubdomain && tunnelStatus.startsWith("🟢")) {
                    tunnelStatus = "🟡 Переподключение туннеля (32с)..."
                    onStatsChanged?.invoke()
                }
                try { Thread.sleep(32_000L) } catch (_: InterruptedException) { break }
            }
        }.start()
    }

    fun stop() {
        if (!running.compareAndSet(true, false)) return
        try { tunaProcess?.destroy() } catch (_: Exception) { }
        try { tunaProcess?.destroyForcibly() } catch (_: Exception) { }
        tunaProcess = null
        tunnelStatus = "Остановлен"
        try { serverSocket?.close() } catch (_: Exception) { }
        serverSocket = null
        for (c in clients) c.closeSession()
        clients.clear()
        connectedClientsCount.set(0)
        onStatsChanged?.invoke()
    }

    private fun saveAndBroadcastEvent(ev: JSONObject) {
        val id = ev.optString("id")
        if (id.length != 64) return
        if (storedIds.add(id)) {
            storedEvents.add(ev)
            relayedEventsCount.incrementAndGet()
            while (storedEvents.size > 800) {
                val old = storedEvents.removeAt(0)
                storedIds.remove(old.optString("id"))
            }
            onStatsChanged?.invoke()
        }
        for (c in clients) {
            c.deliverIfMatches(ev)
        }
    }

    private inner class ClientSession(private val sock: Socket) : Thread() {
        @Volatile private var alive = true
        private lateinit var outStream: OutputStream
        private val subs = ConcurrentHashMap<String, JSONObject>()

        fun closeSession() {
            alive = false
            try { sock.close() } catch (_: Exception) { }
        }

        fun deliverIfMatches(ev: JSONObject) {
            if (!alive || sock.isClosed) return
            for ((subId, filter) in subs) {
                if (matchesFilter(ev, filter)) {
                    sendWsText(JSONArray().put("EVENT").put(subId).put(ev).toString())
                }
            }
        }

        override fun run() {
            try {
                sock.soTimeout = 120_000
                val ins = sock.getInputStream()
                outStream = sock.getOutputStream()
                val reqText = readHttpHeaders(ins) ?: return
                val wsKey = reqText.lines()
                    .firstOrNull { it.startsWith("Sec-WebSocket-Key:", ignoreCase = true) }
                    ?.substringAfter(":")?.trim()

                if (wsKey.isNullOrEmpty()) {
                    val body = "{\"status\":\"ok\",\"relay\":\"StalkerPDA Local Relay\",\"events\":${storedEvents.size}}"
                    val resp = "HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: ${body.length}\r\nConnection: close\r\n\r\n$body"
                    outStream.write(resp.toByteArray(StandardCharsets.UTF_8))
                    outStream.flush()
                    return
                }

                val acceptHash = MessageDigest.getInstance("SHA-1")
                    .digest((wsKey + "258EAFA5-E914-47DA-95CA-C5AB0DC85B11").toByteArray(StandardCharsets.US_ASCII))
                val acceptB64 = Base64.encodeToString(acceptHash, Base64.NO_WRAP)
                val handshake = "HTTP/1.1 101 Switching Protocols\r\n" +
                    "Upgrade: websocket\r\n" +
                    "Connection: Upgrade\r\n" +
                    "Sec-WebSocket-Accept: $acceptB64\r\n\r\n"
                outStream.write(handshake.toByteArray(StandardCharsets.US_ASCII))
                outStream.flush()

                clients.add(this)
                connectedClientsCount.incrementAndGet()
                onStatsChanged?.invoke()

                while (alive && running.get() && !sock.isClosed) {
                    val frame = readWsFrame(ins) ?: break
                    handleNostrMessage(frame)
                }
            } catch (_: Exception) {
            } finally {
                if (clients.remove(this)) {
                    connectedClientsCount.decrementAndGet()
                    onStatsChanged?.invoke()
                }
                closeSession()
            }
        }

        private fun handleNostrMessage(raw: String) {
            if (!raw.startsWith("[")) return
            val arr = try { JSONArray(raw) } catch (_: Exception) { return }
            when (arr.optString(0)) {
                "EVENT" -> {
                    val ev = arr.optJSONObject(1) ?: return
                    val id = ev.optString("id")
                    if (id.length == 64) {
                        sendWsText(JSONArray().put("OK").put(id).put(true).put("").toString())
                        saveAndBroadcastEvent(ev)
                    }
                }
                "REQ" -> {
                    val subId = arr.optString(1)
                    val filter = arr.optJSONObject(2) ?: JSONObject()
                    if (subId.isNotEmpty()) {
                        subs[subId] = filter
                        val limit = filter.optInt("limit", 150).coerceIn(1, 400)
                        val matched = storedEvents.filter { matchesFilter(it, filter) }.takeLast(limit)
                        for (ev in matched) {
                            sendWsText(JSONArray().put("EVENT").put(subId).put(ev).toString())
                        }
                        sendWsText(JSONArray().put("EOSE").put(subId).toString())
                    }
                }
                "CLOSE" -> {
                    val subId = arr.optString(1)
                    if (subId.isNotEmpty()) subs.remove(subId)
                }
            }
        }

        private fun matchesFilter(ev: JSONObject, filter: JSONObject): Boolean {
            val kinds = filter.optJSONArray("kinds")
            if (kinds != null && kinds.length() > 0) {
                val evKind = ev.optInt("kind", -1)
                var okKind = false
                for (i in 0 until kinds.length()) {
                    if (kinds.optInt(i) == evKind) { okKind = true; break }
                }
                if (!okKind) return false
            }
            val since = filter.optLong("since", 0L)
            if (since > 0L && ev.optLong("created_at", 0L) < since) return false

            val tagFilter = filter.optJSONArray("#t")
            if (tagFilter != null && tagFilter.length() > 0) {
                val wanted = HashSet<String>()
                for (i in 0 until tagFilter.length()) wanted.add(tagFilter.optString(i))
                val evTags = ev.optJSONArray("tags") ?: return false
                var okTag = false
                for (i in 0 until evTags.length()) {
                    val t = evTags.optJSONArray(i) ?: continue
                    if (t.optString(0) == "t" && wanted.contains(t.optString(1))) {
                        okTag = true
                        break
                    }
                }
                if (!okTag) return false
            }
            return true
        }

        private fun sendWsText(text: String) {
            val data = text.toByteArray(StandardCharsets.UTF_8)
            val header = ByteArrayOutputStream()
            header.write(0x81)
            when {
                data.size <= 125 -> header.write(data.size)
                data.size <= 65535 -> {
                    header.write(126)
                    header.write((data.size ushr 8) and 0xFF)
                    header.write(data.size and 0xFF)
                }
                else -> return
            }
            synchronized(outStream) {
                try {
                    outStream.write(header.toByteArray())
                    outStream.write(data)
                    outStream.flush()
                } catch (_: Exception) {
                    closeSession()
                }
            }
        }

        private fun readHttpHeaders(ins: InputStream): String? {
            val sb = StringBuilder()
            while (sb.length < 8192) {
                val b = ins.read()
                if (b == -1) return null
                sb.append(b.toChar())
                if (sb.endsWith("\r\n\r\n")) return sb.toString()
            }
            return null
        }

        private fun readWsFrame(ins: InputStream): String? {
            while (alive && running.get()) {
                val b0 = ins.read()
                if (b0 == -1) return null
                val b1 = ins.read()
                if (b1 == -1) return null
                val opcode = b0 and 0x0F
                val masked = (b1 and 0x80) != 0
                var len = (b1 and 0x7F).toLong()
                if (len == 126L) {
                    val h = ins.read(); val l = ins.read()
                    if (h == -1 || l == -1) return null
                    len = ((h shl 8) or l).toLong()
                } else if (len == 127L) {
                    len = 0L
                    for (i in 0 until 8) {
                        val v = ins.read()
                        if (v == -1) return null
                        len = (len shl 8) or (v.toLong() and 0xFFL)
                    }
                }
                if (len > 131_072L) return null
                val maskKey = if (masked) ByteArray(4).also { readFully(ins, it) } else null
                val payload = ByteArray(len.toInt())
                if (len > 0) readFully(ins, payload)
                if (maskKey != null) {
                    for (i in payload.indices) payload[i] = (payload[i].toInt() xor maskKey[i % 4].toInt()).toByte()
                }
                when (opcode) {
                    1 -> return String(payload, StandardCharsets.UTF_8)
                    8 -> return null
                    9 -> {
                        synchronized(outStream) {
                            try {
                                outStream.write(byteArrayOf(0x8A.toByte(), payload.size.toByte()) + payload)
                                outStream.flush()
                            } catch (_: Exception) { return null }
                        }
                    }
                }
            }
            return null
        }

        private fun readFully(ins: InputStream, buf: ByteArray) {
            var off = 0
            while (off < buf.size) {
                val r = ins.read(buf, off, buf.size - off)
                if (r <= 0) throw IllegalStateException("EOF")
                off += r
            }
        }
    }
}
