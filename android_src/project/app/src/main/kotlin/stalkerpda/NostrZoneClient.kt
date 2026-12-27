package com.example.stalkerpda

import android.content.Context
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.math.BigInteger
import java.net.InetSocketAddress
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.LinkedBlockingQueue
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import javax.net.ssl.SNIHostName
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

class NostrZoneClient(private val context: Context) {

    data class SavedChannel(
        val code: String,
        var alias: String = ""
    ) {
        fun displayTitle(): String = alias.ifBlank { code }
    }

    companion object {
        const val PUBLIC_ROOM = "ZONE-PUBLIC"
        const val MAX_PRIVATE_CHANNELS = 5

        private val RELAYS = listOf(
            "wss://easy-river-2754.a.tuna.free",
            "wss://adre.su",
            "wss://nostr.oxtr.dev",
            "wss://nos.lol",
            "wss://relay.primal.net",
            "wss://relay.damus.io",
            "wss://relay.ditto.pub",
            "wss://relay.snort.social",
            "wss://nostr.wine",
            "wss://offchain.pub",
            "wss://nostr-pub.wellorder.net",
            "wss://relay.nostr.band"
        )

        private const val EVENT_KIND = 1

        private const val HISTORY_WINDOW_SEC = 86_400L

        private val P = BigInteger("FFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFEFFFFFC2F", 16)
        private val N = BigInteger("FFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFEBAAEDCE6AF48A03BBFD25E8CD0364141", 16)
        private val GX = BigInteger("79BE667EF9DCBBAC55A06295CE870B07029BFCDB2DCE28D959F2815B16F81798", 16)
        private val GY = BigInteger("483ADA7726A3C4655DA4FBFC0E1108A8FD17B448A68554199C47D08FFB10D4B8", 16)
        private val TWO = BigInteger.valueOf(2)
        private val THREE = BigInteger.valueOf(3)
    }

    @Volatile var isEnabled: Boolean = false
        private set
    @Volatile var isConnected: Boolean = false
        private set
    @Volatile var isConnecting: Boolean = false
        private set
    @Volatile var connectedRelayCount: Int = 0
        private set

    var onStateChanged: ((Boolean, Boolean, String) -> Unit)? = null
    var onPacketReceived: ((ZonePacket) -> Unit)? = null

    val privateChannels = mutableListOf<SavedChannel>()
    private val seenEventIds = ConcurrentHashMap<String, Long>()
    private val activeSockets = ConcurrentHashMap<String, RelayWorker>()
    val connectedUrls = ConcurrentHashMap.newKeySet<String>()
    val networkLog = java.util.concurrent.ConcurrentLinkedDeque<String>()

    fun appendNetLog(dir: String, summary: String) {
        val ts = java.text.SimpleDateFormat("HH:mm:ss", Locale.US).format(java.util.Date())
        networkLog.addFirst("[$ts] $dir $summary")
        while (networkLog.size > 80) networkLog.pollLast()
    }

    private val random = SecureRandom()

    private var privKey: BigInteger = BigInteger.ONE
    var pubKeyHex: String = ""
        private set
    var privKeyHex: String = ""
        private set

    val delegatedMods = ConcurrentHashMap.newKeySet<String>()
    val bannedPubs = ConcurrentHashMap.newKeySet<String>()

    init {
        val prefs = context.getSharedPreferences("stalker_pda_prefs", Context.MODE_PRIVATE)
        var hex = prefs.getString("nostr_priv_hex", null)
        if (hex == null || hex.length != 64) {
            val b = ByteArray(32)
            random.nextBytes(b)
            hex = b.joinToString("") { String.format(Locale.US, "%02x", it) }
            prefs.edit().putString("nostr_priv_hex", hex).apply()
        }
        applyPrivateKeyHex(hex, save = false)

        val savedMods = prefs.getString("delegated_mods", "").orEmpty()
        for (m in savedMods.split(",")) {
            val clean = m.trim().lowercase(Locale.US)
            if (clean.length == 64) delegatedMods.add(clean)
        }

        val savedBans = prefs.getString("banned_pubs", "").orEmpty()
        for (b in savedBans.split(",")) {
            val clean = b.trim().lowercase(Locale.US)
            if (clean.length == 64 && !isMasterAdminPubKey(clean)) bannedPubs.add(clean)
        }

        val savedIds = prefs.getString("nostr_seen_ids", "").orEmpty()
        val nowMs = System.currentTimeMillis()
        for (id in savedIds.split(",")) {
            if (id.length == 64) seenEventIds[id] = nowMs
        }
        loadChannels()
    }

    fun applyPrivateKeyHex(rawHex: String, save: Boolean = true): Boolean {
        val clean = rawHex.trim().lowercase(Locale.US).filter { it in '0'..'9' || it in 'a'..'f' }
        if (clean.length != 64) return false
        return try {
            val d0 = BigInteger(clean, 16)
            if (d0 <= BigInteger.ZERO || d0 >= N) return false
            val pt = pointMul(d0, GX to GY) ?: return false
            privKey = d0
            privKeyHex = clean
            pubKeyHex = to32Bytes(pt.first).joinToString("") { String.format(Locale.US, "%02x", it) }
            if (save) {
                context.getSharedPreferences("stalker_pda_prefs", Context.MODE_PRIVATE)
                    .edit().putString("nostr_priv_hex", privKeyHex).apply()
            }
            true
        } catch (_: Exception) {
            false
        }
    }

    fun isMasterAdminPubKey(pkHex: String): Boolean {
        val clean = pkHex.trim().lowercase(Locale.US)
        val master = ZoneConfig.MASTER_ADMIN_PUBKEY.trim().lowercase(Locale.US)
        return master.isNotEmpty() && clean == master
    }

    fun isAdminPubKey(pkHex: String): Boolean {
        val clean = pkHex.trim().lowercase(Locale.US)
        if (clean.isEmpty()) return false
        return isMasterAdminPubKey(clean) || delegatedMods.contains(clean)
    }

    fun isLocalUserAdmin(): Boolean = isAdminPubKey(pubKeyHex)

    fun isBannedPubKey(pkHex: String): Boolean {
        val clean = pkHex.trim().lowercase(Locale.US)
        if (clean.length != 64 || isMasterAdminPubKey(clean)) return false
        return bannedPubs.contains(clean)
    }

    fun grantModeratorRole(targetPubHex: String) {
        val clean = targetPubHex.trim().lowercase(Locale.US)
        if (clean.length != 64) return
        bannedPubs.remove(clean)
        delegatedMods.add(clean)
        saveModerationLists()
    }

    fun revokeModeratorRole(targetPubHex: String) {
        val clean = targetPubHex.trim().lowercase(Locale.US)
        if (clean.length != 64 || isMasterAdminPubKey(clean)) return
        delegatedMods.remove(clean)
        saveModerationLists()
    }

    fun banPubKey(targetPubHex: String) {
        val clean = targetPubHex.trim().lowercase(Locale.US)
        if (clean.length != 64 || isMasterAdminPubKey(clean)) return
        delegatedMods.remove(clean)
        bannedPubs.add(clean)
        saveModerationLists()
    }

    fun unbanPubKey(targetPubHex: String) {
        val clean = targetPubHex.trim().lowercase(Locale.US)
        if (clean.length != 64) return
        bannedPubs.remove(clean)
        saveModerationLists()
    }

    private fun saveModerationLists() {
        context.getSharedPreferences("stalker_pda_prefs", Context.MODE_PRIVATE)
            .edit()
            .putString("delegated_mods", delegatedMods.joinToString(","))
            .putString("banned_pubs", bannedPubs.joinToString(","))
            .apply()
    }

    private fun persistSeenIds() {
        try {
            val latest = seenEventIds.entries
                .sortedByDescending { it.value }
                .take(500)
                .joinToString(",") { it.key }
            context.getSharedPreferences("stalker_pda_prefs", Context.MODE_PRIVATE)
                .edit().putString("nostr_seen_ids", latest).apply()
        } catch (_: Exception) { }
    }

    private fun loadChannels() {
        privateChannels.clear()
        try {
            val prefs = context.getSharedPreferences("stalker_pda_prefs", Context.MODE_PRIVATE)
            val raw = prefs.getString("private_channels_json", "") ?: ""
            if (raw.isNotEmpty()) {
                val arr = JSONArray(raw)
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    val c = o.optString("c").trim().uppercase(Locale.US)
                    val a = o.optString("a").trim()
                    if (c.isNotEmpty() && c != PUBLIC_ROOM && privateChannels.none { it.code == c }) {
                        privateChannels.add(SavedChannel(c, a))
                    }
                }
            }
        } catch (_: Exception) { }
    }

    private fun saveChannels() {
        val arr = JSONArray()
        for (ch in privateChannels.take(MAX_PRIVATE_CHANNELS)) {
            arr.put(JSONObject().apply {
                put("c", ch.code)
                put("a", ch.alias)
            })
        }
        context.getSharedPreferences("stalker_pda_prefs", Context.MODE_PRIVATE)
            .edit().putString("private_channels_json", arr.toString()).apply()
    }

    fun getRoomName(): String = PUBLIC_ROOM

    fun getChannelDisplayTitle(code: String): String {
        val norm = code.trim().uppercase(Locale.US)
        if (norm.isEmpty() || norm == PUBLIC_ROOM) return PUBLIC_ROOM
        return privateChannels.firstOrNull { it.code == norm }?.displayTitle() ?: norm
    }

    fun connectedUrlsList(): List<String> = connectedUrls.toList()

    fun joinOrCreateChannel(rawCode: String, rawAlias: String = ""): Int {
        val code = rawCode.trim().uppercase(Locale.US).take(24)
        if (code.isEmpty() || code == PUBLIC_ROOM) return 1
        val existing = privateChannels.firstOrNull { it.code == code }
        if (existing != null) {
            if (rawAlias.isNotBlank()) {
                existing.alias = rawAlias.trim().take(22)
                saveChannels()
            }
            return 1
        }
        if (privateChannels.size >= MAX_PRIVATE_CHANNELS) return -1
        privateChannels.add(SavedChannel(code, rawAlias.trim().take(22)))
        saveChannels()
        if (isEnabled) {
            disconnect()
            connect()
        }
        return 0
    }

    fun renameChannelAlias(code: String, newAlias: String) {
        val norm = code.trim().uppercase(Locale.US)
        val ch = privateChannels.firstOrNull { it.code == norm } ?: return
        ch.alias = newAlias.trim().take(22)
        saveChannels()
    }

    fun leaveChannel(code: String) {
        val norm = code.trim().uppercase(Locale.US)
        if (privateChannels.removeAll { it.code == norm }) {
            saveChannels()
            if (isEnabled) {
                disconnect()
                connect()
            }
        }
    }

    var gameKey: String
        get() = context.getSharedPreferences("stalker_pda_prefs", Context.MODE_PRIVATE).getString("game_key", "") ?: ""
        set(v) = context.getSharedPreferences("stalker_pda_prefs", Context.MODE_PRIVATE).edit().putString("game_key", v.trim().uppercase(Locale.US).take(32)).apply()

    var gameOwnerPubHex: String
        get() = context.getSharedPreferences("stalker_pda_prefs", Context.MODE_PRIVATE).getString("game_owner_pub", "") ?: ""
        set(v) = context.getSharedPreferences("stalker_pda_prefs", Context.MODE_PRIVATE).edit().putString("game_owner_pub", v.trim().lowercase(Locale.US)).apply()

    var gameExpiresAtMs: Long
        get() = context.getSharedPreferences("stalker_pda_prefs", Context.MODE_PRIVATE).getLong("game_expires_at", 0L)
        set(v) = context.getSharedPreferences("stalker_pda_prefs", Context.MODE_PRIVATE).edit().putLong("game_expires_at", v).apply()

    fun hasActiveGame(): Boolean = gameKey.isNotEmpty()
    fun isGameExpired(): Boolean = hasActiveGame() && gameExpiresAtMs > 0L && System.currentTimeMillis() >= gameExpiresAtMs
    fun isGameAdmin(): Boolean = hasActiveGame() && (isLocalUserAdmin() || (gameOwnerPubHex.isNotEmpty() && gameOwnerPubHex.equals(pubKeyHex, true)))

    fun enterGame(code: String, asCreator: Boolean = false, expiresAtMs: Long = 0L) {
        val extracted = if (code.contains("key=", true)) code.substringAfterLast("key=").substringBefore("&") else code
        val clean = extracted.trim().uppercase(Locale.US).take(32)
        if (clean.length < 3) return
        gameKey = clean
        gameOwnerPubHex = if (asCreator) pubKeyHex else ""
        gameExpiresAtMs = expiresAtMs
        Thread { try { if (isEnabled) { disconnect(); connect() } } catch (_: Exception) {} }.start()
    }

    fun clearGameSession() {
        gameKey = ""
        gameOwnerPubHex = ""
        gameExpiresAtMs = 0L
        try { privateChannels.clear(); saveChannels() } catch (_: Exception) {}
        Thread { try { if (isEnabled) { disconnect(); connect() } } catch (_: Exception) {} }.start()
    }

    fun verifyAndJoinGame(rawCode: String, onResult: (ok: Boolean, msg: String) -> Unit) {
        val extracted = if (rawCode.contains("key=", true)) rawCode.substringAfterLast("key=").substringBefore("&") else rawCode
        val clean = extracted.trim().uppercase(Locale.US).take(32)
        if (clean.length < 3) { onResult(false, "Введите код (минимум 3 символа)"); return }
        if (isLocalUserAdmin()) {
            enterGame(clean, asCreator = true, expiresAtMs = 0L)
            onResult(true, "👑 Вход организатора выполнен!")
            return
        }
        Thread {
            try {
                val digest = MessageDigest.getInstance("SHA-256").digest("STALKER_PDA_GAME:$clean:GAME_MAIN".toByteArray(StandardCharsets.UTF_8))
                val tag = "zpda_" + digest.joinToString("") { "%02x".format(it) }.take(16)
                val subId = "chk_${System.currentTimeMillis() % 100000}"
                val kindsArr = JSONArray().apply { put(1) }
                val tagsArr = JSONArray().apply { put(tag) }
                val filter = JSONObject().put("kinds", kindsArr).put("#t", tagsArr).put("limit", 30)
                val req = JSONArray().apply { put("REQ"); put(subId); put(filter) }.toString()
                var bestOpenTs = 0L; var bestOwner = ""; var bestExp = 0L; var latestStopTs = 0L
                val targets = (if (customRelays.isNotEmpty()) customRelays else DEFAULT_RELAYS).take(3)
                for (rUrl in targets) {
                    try {
                        val latch = java.util.concurrent.CountDownLatch(1)
                        val client = object : org.java_websocket.client.WebSocketClient(java.net.URI(rUrl)) {
                            override fun onOpen(handshakedata: org.java_websocket.handshake.ServerHandshake?) { send(req) }
                            override fun onMessage(message: String?) {
                                try {
                                    val arr = JSONArray(message ?: return)
                                    if (arr.optString(0) == "EVENT" && arr.optString(1) == subId) {
                                        val ev = arr.getJSONObject(2)
                                        val pk = ev.optString("pubkey").lowercase(Locale.US)
                                        if (isAdminPubKey(pk)) {
                                            val tags = ev.optJSONArray("tags") ?: return
                                            for (i in 0 until tags.length()) {
                                                val t = tags.optJSONArray(i) ?: continue
                                                if (t.optString(0) == "zpda") {
                                                    val p = JSONObject(t.optString(1))
                                                    val tp = p.optString("tp")
                                                    val ts = p.optLong("ts")
                                                    if (tp == "GAME_OPEN" && ts >= bestOpenTs) {
                                                        bestOpenTs = ts; bestOwner = pk; bestExp = p.optString("ex").toLongOrNull() ?: 0L
                                                    } else if (tp == "GAME_STOP" && ts > latestStopTs) {
                                                        latestStopTs = ts
                                                    }
                                                }
                                            }
                                        }
                                    } else if (arr.optString(0) == "EOSE") { close(); latch.countDown() }
                                } catch (_: Exception) {}
                            }
                            override fun onClose(code: Int, reason: String?, remote: Boolean) { latch.countDown() }
                            override fun onError(ex: Exception?) { latch.countDown() }
                        }
                        client.connectionLostTimeout = 3
                        client.connect()
                        latch.await(2500, java.util.concurrent.TimeUnit.MILLISECONDS)
                        try { client.close() } catch (_: Exception) {}
                    } catch (_: Exception) {}
                }
                when {
                    bestOpenTs == 0L -> onResult(false, "⛔ Код игры не найден или не подтверждён Штабом!")
                    latestStopTs > 0L && latestStopTs >= bestOpenTs -> onResult(false, "⏹ Игра уже завершена (Стоп-игра)!")
                    bestExp > 0L && System.currentTimeMillis() >= bestExp -> onResult(false, "⌛ Срок действия кода игры истёк!")
                    else -> {
                        enterGame(clean, asCreator = false, expiresAtMs = bestExp)
                        gameOwnerPubHex = bestOwner
                        onResult(true, "✅ Допуск в игру «$clean» подтверждён!")
                    }
                }
            } catch (e: Exception) {
                onResult(false, "Ошибка проверки: ${e.javaClass.simpleName}")
            }
        }.start()
    }

    private fun roomTagHash(room: String = PUBLIC_ROOM): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest((if (room == PUBLIC_ROOM || !hasActiveGame()) "STALKER_PDA_ROOM:$room" else "STALKER_PDA_GAME:$gameKey:$room").toByteArray(StandardCharsets.UTF_8))
        return "zpda_" + digest.take(8).joinToString("") { String.format(Locale.US, "%02x", it) }
    }

    private fun dmAesKey(pkA: String, pkB: String): ByteArray? {
        val a = pkA.trim().lowercase(Locale.US)
        val b = pkB.trim().lowercase(Locale.US)
        if (a.length != 64 || b.length != 64) return null
        val pair = if (a < b) "$a:$b" else "$b:$a"
        return MessageDigest.getInstance("SHA-256")
            .digest("STALKER_PDA_DM:$pair".toByteArray(StandardCharsets.UTF_8))
    }

    private data class OutboxItem(
        val evId: String,
        val frame: String,
        val createdMs: Long,
        var tries: Int,
        val maxTries: Int
    )

    private val outbox = ConcurrentHashMap<String, OutboxItem>()

    private fun flushOutbox() {
        if (!isEnabled || connectedRelayCount <= 0 || outbox.isEmpty()) return
        val now = System.currentTimeMillis()
        for ((evId, item) in outbox) {
            if (item.tries >= item.maxTries || now - item.createdMs > 180_000L) {
                outbox.remove(evId)
                continue
            }
            item.tries++
            for (w in activeSockets.values) w.enqueueSend(item.frame)
        }
    }

    fun toggle() {
        if (isEnabled) disconnect() else connect()
    }

    fun connect() {
        if (isEnabled) return
        isEnabled = true
        isConnecting = true
        notifyState("Поиск релеев Зоны...")
        for (url in RELAYS) {
            val worker = RelayWorker(url)
            activeSockets[url] = worker
            worker.start()
        }
        Thread {
            while (isEnabled) {
                try {
                    Thread.sleep(5000L)
                    flushOutbox()
                } catch (_: Exception) { break }
            }
        }.start()
    }

    fun disconnect() {
        isEnabled = false
        isConnecting = false
        isConnected = false
        connectedRelayCount = 0
        for (w in activeSockets.values) w.stopWorker()
        activeSockets.clear()
        notifyState("Сеть откл.")
    }

    private fun notifyState(label: String) {
        onStateChanged?.invoke(isConnected, isConnecting, label)
    }

    fun publishPacket(pkt: ZonePacket): Boolean {
        if (!isEnabled || connectedRelayCount <= 0) return false
        val targetRoom = pkt.room.ifEmpty { PUBLIC_ROOM }.uppercase(Locale.US)
        val toUp = pkt.recipient.trim().uppercase(Locale.US)
        val isDm = toUp != "ALL" && toUp.length == 64 && toUp.all { it in '0'..'9' || it in 'A'..'F' } && pkt.type in listOf("MSG", "GPS", "TX")
        val enriched = pkt.copy(
            senderPubHex = pubKeyHex,
            recipient = toUp,
            room = targetRoom,
            isAdminSigned = isLocalUserAdmin()
        )
        val plain = enriched.toJson()
        val isPub = targetRoom == PUBLIC_ROOM
        val isVoice = enriched.type == "VOICE"
        val key = if (isDm) dmAesKey(pubKeyHex, toUp) else null
        val readable = when (enriched.type) {
            "MSG" -> "[${enriched.senderCall}] ${enriched.text}"
            "GPS" -> "[${enriched.senderCall}] 📍 ${enriched.lat}, ${enriched.lon}"
            else -> plain
        }
        val contentStr = when {
            key != null -> encryptAesGcm(plain, key)
            isPub -> readable
            else -> plain
        }

        val createdAt = System.currentTimeMillis() / 1000L
        val tags = JSONArray().apply {
            put(JSONArray().put("t").put(roomTagHash(targetRoom)))
            if (isPub && !isVoice && !isDm) {
                put(JSONArray().put("zpda").put(plain))
            }
        }
        val eventJson = buildSignedEvent(createdAt, EVENT_KIND, tags, contentStr)
        val evId = eventJson.optString("id")
        if (evId.isNotEmpty()) {
            seenEventIds[evId] = System.currentTimeMillis()
            persistSeenIds()
        }

        val msgFrame = JSONArray().put("EVENT").put(eventJson).toString()
        if (evId.isNotEmpty() && enriched.type !in listOf("PING", "SYNC_REQ")) {
            outbox[evId] = OutboxItem(evId, msgFrame, System.currentTimeMillis(), 1, if (isVoice) 12 else 36)
            if (outbox.size > 30) {
                outbox.keys.firstOrNull()?.let { outbox.remove(it) }
            }
        }
        appendNetLog("TX->NOSTR", "${enriched.type} [${enriched.room}] to=${toUp.take(8)} ${enriched.text.take(40)}")
        for (w in activeSockets.values) {
            w.enqueueSend(msgFrame)
        }
        return true
    }

    fun republishRawPacket(pkt: ZonePacket): Boolean {
        return publishPacket(pkt)
    }

    private fun handleIncomingEvent(ev: JSONObject) {
        val id = ev.optString("id")
        val authorPub = ev.optString("pubkey").trim().lowercase(Locale.US)
        if (id.isEmpty() || authorPub.length != 64) return
        val now = System.currentTimeMillis()
        if (seenEventIds.putIfAbsent(id, now) != null) return
        persistSeenIds()
        if (seenEventIds.size > 550) {
            seenEventIds.entries.removeIf { now - it.value > 86_400_000L }
        }

        val tagsArr = ev.optJSONArray("tags")
        var zpdaTagJson: String? = null
        if (tagsArr != null) {
            for (i in 0 until tagsArr.length()) {
                val t = tagsArr.optJSONArray(i) ?: continue
                if (t.optString(0) == "zpda" && t.optString(1).isNotEmpty()) {
                    zpdaTagJson = t.optString(1)
                    break
                }
            }
        }

        val rawContent = ev.optString("content")
        appendNetLog("RX<-${authorPub.take(4).uppercase(Locale.US)}", (zpdaTagJson ?: rawContent).take(110))
        if (rawContent.isEmpty() && zpdaTagJson == null) return

        val jsonStr = zpdaTagJson ?: if (rawContent.startsWith("ENC:")) {
            val k = dmAesKey(pubKeyHex, authorPub) ?: return
            decryptAesGcm(rawContent, k) ?: return
        } else {
            rawContent
        }

        val isAdm = isAdminPubKey(authorPub)
        if (!isAdm && isBannedPubKey(authorPub)) return
        val pkt = ZonePacket.fromJson(jsonStr, authorPub, isAdm) ?: if (!rawContent.startsWith("ENC:") && rawContent.isNotBlank()) {
            ZonePacket(
                id = id.take(12),
                timestampMs = ev.optLong("created_at", System.currentTimeMillis() / 1000L) * 1000L,
                type = "MSG",
                senderCall = "NOSTR-${authorPub.take(4).uppercase(Locale.US)}",
                senderPubHex = authorPub,
                room = PUBLIC_ROOM,
                text = rawContent.trim(),
                isAdminSigned = isAdm
            )
        } else return

        val targetClean = pkt.recipient.trim().lowercase(Locale.US)
        if (isAdm && targetClean.length == 64) {
            when (pkt.type) {
                "MOD_ADD" -> grantModeratorRole(targetClean)
                "MOD_DEL" -> if (isMasterAdminPubKey(authorPub)) revokeModeratorRole(targetClean)
                "BAN_ADD" -> banPubKey(targetClean)
                "BAN_DEL" -> unbanPubKey(targetClean)
            }
        }
        onPacketReceived?.invoke(pkt)
    }

    private fun encryptAesGcm(plain: String, key: ByteArray): String {
        val iv = ByteArray(12)
        random.nextBytes(iv)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
        val enc = cipher.doFinal(plain.toByteArray(StandardCharsets.UTF_8))
        return "ENC:" + Base64.encodeToString(iv + enc, Base64.NO_WRAP)
    }

    private fun decryptAesGcm(cipherText: String, key: ByteArray): String? {
        if (!cipherText.startsWith("ENC:")) return null
        return try {
            val all = Base64.decode(cipherText.removePrefix("ENC:"), Base64.NO_WRAP)
            if (all.size < 16) return null
            val iv = all.copyOfRange(0, 12)
            val data = all.copyOfRange(12, all.size)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
            String(cipher.doFinal(data), StandardCharsets.UTF_8)
        } catch (_: Exception) {
            null
        }
    }

private inner class RelayWorker(private val url: String) : Thread() {
        @Volatile private var running = true
        private var socket: SSLSocket? = null
        private val outQueue = LinkedBlockingQueue<String>()

        fun stopWorker() {
            running = false
            try { socket?.close() } catch (_: Exception) { }
            interrupt()
        }

        fun enqueueSend(jsonText: String) {
            if (running) outQueue.offer(jsonText)
        }

        override fun run() {
            val cleanHost = url.removePrefix("wss://").substringBefore("/")
            while (running && isEnabled) {
                var connectedThisTry = false
                try {
                    val factory = SSLSocketFactory.getDefault() as SSLSocketFactory
                    val ssl = factory.createSocket() as SSLSocket
                    ssl.soTimeout = 45_000
                    val sslParams = ssl.sslParameters
                    sslParams.serverNames = listOf(SNIHostName(cleanHost))
                    ssl.sslParameters = sslParams
                    ssl.connect(InetSocketAddress(cleanHost, 443), 8000)
                    ssl.startHandshake()
                    socket = ssl

                    val inStream = ssl.inputStream
                    val outStream = ssl.outputStream
                    val wsKey = Base64.encodeToString(ByteArray(16).also { random.nextBytes(it) }, Base64.NO_WRAP)
                    val req = "GET / HTTP/1.1\r\n" +
                        "Host: $cleanHost\r\n" +
                        "Upgrade: websocket\r\n" +
                        "Connection: Upgrade\r\n" +
                        "Sec-WebSocket-Key: $wsKey\r\n" +
                        "Sec-WebSocket-Version: 13\r\n\r\n"
                    outStream.write(req.toByteArray(StandardCharsets.US_ASCII))
                    outStream.flush()

                    if (!readHttpUpgradeResponse(inStream)) {
                        throw IllegalStateException("WS Upgrade failed")
                    }

                    connectedThisTry = true
                    connectedRelayCount++
                    isConnected = true
                    isConnecting = false
                    notifyState("СЕТЬ (${privateChannels.size + 1} кан.)")
                    connectedUrls.add(url)
                    flushOutbox()
                    val since = (System.currentTimeMillis() / 1000L) - HISTORY_WINDOW_SEC
                    val tagList = JSONArray().put(roomTagHash(PUBLIC_ROOM))
                    if (hasActiveGame()) {
                        tagList.put(roomTagHash("GAME_MAIN"))
                        for (ch in privateChannels) {
                            tagList.put(roomTagHash(ch.code))
                        }
                    }
                    val filter = JSONObject().apply {
                        put("kinds", JSONArray().put(EVENT_KIND))
                        put("#t", tagList)
                        put("since", since)
                        put("limit", 200)
                    }
                    val subReq = JSONArray().put("REQ").put("zpda_sub").put(filter).toString()
                    sendWsTextFrame(outStream, subReq)

                    val writerThread = Thread {
                        try {
                            while (running && isEnabled && !ssl.isClosed) {
                                val msg = outQueue.poll(6, java.util.concurrent.TimeUnit.SECONDS)
                                if (msg != null) {
                                    sendWsTextFrame(outStream, msg)
                                } else {
                                    sendWsPingFrame(outStream)
                                }
                            }
                        } catch (_: Exception) {
                            try { ssl.close() } catch (_: Exception) { }
                        }
                    }
                    writerThread.start()

                    while (running && isEnabled && !ssl.isClosed) {
                        val text = readWsTextFrame(inStream, outStream) ?: break
                        if (text.startsWith("[")) {
                            val arr = JSONArray(text)
                            val cmd = arr.optString(0)
                            if (cmd == "EVENT" && arr.length() >= 3) {
                                arr.optJSONObject(2)?.let { handleIncomingEvent(it) }
                            } else if (cmd == "OK" && arr.optBoolean(2, false)) {
                                outbox.remove(arr.optString(1))
                            }
                        }
                    }
                    writerThread.interrupt()
                } catch (_: Exception) {
                } finally {
                    try { socket?.close() } catch (_: Exception) { }
                    socket = null
                    if (connectedThisTry) {
                        connectedUrls.remove(url)
                        connectedRelayCount = (connectedRelayCount - 1).coerceAtLeast(0)
                        if (connectedRelayCount == 0 && isEnabled) {
                            isConnected = false
                            isConnecting = true
                            notifyState("Восстановление связи...")
                        }
                    }
                }
                if (running && isEnabled) {
                    try { sleep(1500L) } catch (_: Exception) { break }
                }
            }
        }

        private fun readHttpUpgradeResponse(ins: InputStream): Boolean {
            val sb = StringBuilder()
            while (sb.length < 4096) {
                val b = ins.read()
                if (b == -1) return false
                sb.append(b.toChar())
                if (sb.endsWith("\r\n\r\n")) break
            }
            return sb.toString().contains("101")
        }

        private fun sendWsTextFrame(out: OutputStream, text: String) {
            val data = text.toByteArray(StandardCharsets.UTF_8)
            val mask = ByteArray(4).also { random.nextBytes(it) }
            val header = ByteArrayOutputStream()
            header.write(0x81)
            when {
                data.size <= 125 -> header.write(0x80 or data.size)
                data.size <= 65535 -> {
                    header.write(0x80 or 126)
                    header.write((data.size ushr 8) and 0xFF)
                    header.write(data.size and 0xFF)
                }
                else -> return
            }
            header.write(mask)
            val masked = ByteArray(data.size) { i -> (data[i].toInt() xor mask[i % 4].toInt()).toByte() }
            synchronized(out) {
                out.write(header.toByteArray())
                out.write(masked)
                out.flush()
            }
        }

        private fun sendWsPingFrame(out: OutputStream) {
            val mask = ByteArray(4).also { random.nextBytes(it) }
            synchronized(out) {
                out.write(byteArrayOf(0x89.toByte(), 0x80.toByte()) + mask)
                out.flush()
            }
        }

        private fun readWsTextFrame(ins: InputStream, out: OutputStream): String? {
            while (true) {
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
                        val m = ByteArray(4).also { random.nextBytes(it) }
                        synchronized(out) {
                            out.write(byteArrayOf(0x8A.toByte(), 0x80.toByte()) + m)
                            out.flush()
                        }
                    }
                }
            }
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
    private fun buildSignedEvent(createdAt: Long, kind: Int, tags: JSONArray, content: String): JSONObject {
        val ser = JSONArray()
            .put(0)
            .put(pubKeyHex)
            .put(createdAt)
            .put(kind)
            .put(tags)
            .put(content)
            .toString()
        val idBytes = sha256(ser.toByteArray(StandardCharsets.UTF_8))
        val idHex = idBytes.joinToString("") { String.format(Locale.US, "%02x", it) }
        val sigHex = schnorrSign(idBytes, privKey)

        return JSONObject().apply {
            put("id", idHex)
            put("pubkey", pubKeyHex)
            put("created_at", createdAt)
            put("kind", kind)
            put("tags", tags)
            put("content", content)
            put("sig", sigHex)
        }
    }

    private fun schnorrSign(msg32: ByteArray, dRaw: BigInteger): String {
        val p0 = pointMul(dRaw, GX to GY)!!
        val d = if (p0.second.testBit(0)) N - dRaw else dRaw
        val aux = ByteArray(32).also { random.nextBytes(it) }
        val t = xor32(to32Bytes(d), taggedHash("BIP0340/aux", aux))
        val rand = taggedHash("BIP0340/nonce", t + hexToBytes(pubKeyHex) + msg32)
        val k0 = BigInteger(1, rand).mod(N)
        val R = pointMul(k0, GX to GY)!!
        val k = if (R.second.testBit(0)) N - k0 else k0
        val rxBytes = to32Bytes(R.first)
        val eBytes = taggedHash("BIP0340/challenge", rxBytes + hexToBytes(pubKeyHex) + msg32)
        val e = BigInteger(1, eBytes).mod(N)
        val s = k.add(e.multiply(d)).mod(N)
        val sig = rxBytes + to32Bytes(s)
        return sig.joinToString("") { String.format(Locale.US, "%02x", it) }
    }

    private fun pointAdd(p1: Pair<BigInteger, BigInteger>?, p2: Pair<BigInteger, BigInteger>?): Pair<BigInteger, BigInteger>? {
        if (p1 == null) return p2
        if (p2 == null) return p1
        val (x1, y1) = p1
        val (x2, y2) = p2
        if (x1 == x2 && y1 != y2) return null
        val lam = if (x1 == x2) {
            THREE.multiply(x1.modPow(TWO, P)).multiply(TWO.multiply(y1).modInverse(P)).mod(P)
        } else {
            y2.subtract(y1).multiply(x2.subtract(x1).modInverse(P)).mod(P)
        }
        val x3 = lam.modPow(TWO, P).subtract(x1).subtract(x2).mod(P)
        val y3 = lam.multiply(x1.subtract(x3)).subtract(y1).mod(P)
        return x3 to y3
    }

    private fun pointMul(k: BigInteger, p: Pair<BigInteger, BigInteger>): Pair<BigInteger, BigInteger>? {
        var r: Pair<BigInteger, BigInteger>? = null
        var q: Pair<BigInteger, BigInteger>? = p
        for (i in 0 until k.bitLength()) {
            if (k.testBit(i)) r = pointAdd(r, q)
            q = pointAdd(q, q)
        }
        return r
    }

    private fun sha256(data: ByteArray): ByteArray = MessageDigest.getInstance("SHA-256").digest(data)

    private fun taggedHash(tag: String, msg: ByteArray): ByteArray {
        val th = sha256(tag.toByteArray(StandardCharsets.UTF_8))
        return sha256(th + th + msg)
    }

    private fun to32Bytes(v: BigInteger): ByteArray {
        val raw = v.toByteArray()
        val out = ByteArray(32)
        val srcOff = if (raw.size > 32) raw.size - 32 else 0
        val len = minOf(raw.size, 32)
        System.arraycopy(raw, srcOff, out, 32 - len, len)
        return out
    }

    private fun xor32(a: ByteArray, b: ByteArray): ByteArray = ByteArray(32) { i -> (a[i].toInt() xor b[i].toInt()).toByte() }

    private fun hexToBytes(hex: String): ByteArray =
        ByteArray(hex.length / 2) { i -> hex.substring(i * 2, i * 2 + 2).toInt(16).toByte() }
}
