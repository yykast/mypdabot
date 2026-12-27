package com.example.stalkerpda

import android.content.Context
import android.location.Location
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

class ZoneEngine(
    private val context: Context,
    private val nostr: NostrZoneClient,
    private val sound: PdaSoundEngine,
    private val mesh: MeshZoneClient? = null,
    private val radio: PdaWalkieTalkie? = null
) {

    private fun dispatchPacket(pkt: ZonePacket): Boolean {
        val signed = pkt.copy(
            senderPubHex = nostr.pubKeyHex,
            room = pkt.room.ifEmpty { if (nostr.hasActiveGame() && pkt.type !in listOf("MSG", "VOICE", "TG_PING", "TG_ACK")) "GAME_MAIN" else nostr.getRoomName() },
            isAdminSigned = nostr.isLocalUserAdmin()
        )
        onLocalPacketDispatched?.invoke(signed)
        val okNostr = nostr.publishPacket(signed)
        val okMesh = mesh?.isMeshActive == true
        if (okMesh) {
            mesh?.broadcastPacket(signed)
        }
        return okNostr || okMesh
    }

    private val prefs = context.getSharedPreferences("stalker_world_state", Context.MODE_PRIVATE)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val voiceCacheDir = File(context.cacheDir, "voice_cache").apply { mkdirs() }

    data class ChatEntry(
        val id: String,
        val timeStr: String,
        val senderCall: String,
        val senderPubHex: String,
        val factionId: Int,
        val recipient: String,
        val room: String,
        val text: String,
        val isOutgoing: Boolean,
        val lat: Double? = null,
        val lon: Double? = null,
        val isAdmin: Boolean = false,
        val inviteRoomCode: String = "",
        val inviteRoomAlias: String = "",
        val voiceB64: String = "",
        val voiceSec: Int = 0
    )

    data class ActiveHackSession(
        val sessionId: String,
        val isAttacker: Boolean,
        val peerCall: String,
        val peerPubHex: String,
        var secondsLeft: Int
    )

    var myCallsign: String = prefs.getString("callsign", "СТРЕЛОК-1") ?: "СТРЕЛОК-1"
    var myFactionId: Int = prefs.getInt("faction_id", Faction.LONER.id)
    var myStatusId: Int = prefs.getInt("status_id", StalkerStatus.ONLINE.id)
    var myRankPoints: Int = prefs.getInt("rank_points", 120)
    var totalWalkedMeters: Float = prefs.getFloat("walked_m", 0f)
        private set
    var completedQuestsCount: Int = prefs.getInt("done_quests", 0)
        private set

    var pocketBalanceRu: Int = prefs.getInt("pocket_ru", ZoneConfig.STARTING_BALANCE_RU)
        private set
    var stashBalanceRu: Int = prefs.getInt("stash_ru", 0)
        private set

    data class PendingTx(
        val pkt: ZonePacket,
        val targetCall: String,
        val amountRu: Int,
        val createdAtMs: Long,
        var lastRetryMs: Long
    )

    val pendingTransfers = mutableListOf<PendingTx>()
    private val cancelledTxIds = mutableSetOf<String>()
    private val deletedPinIds = mutableSetOf<String>()
      private val deletedQuestIds = mutableSetOf<String>()
    private val clearedRoomBeforeMs = java.util.concurrent.ConcurrentHashMap<String, Long>()
    private val clearedDmBeforeMs = java.util.concurrent.ConcurrentHashMap<String, Long>()
    var emissionPhase: EmissionPhase = EmissionPhase.CALM
        private set
    var emissionSecondsLeft: Int = 0
        private set

    var hasGps: Boolean = false
    var myLat: Double = 55.0120
    var myLon: Double = 36.4650

    val contacts = linkedMapOf<String, StalkerContact>()
    val chatHistory = mutableListOf<ChatEntry>()
    val newsFeed = mutableListOf<ZoneNewsItem>()
    val pins = mutableListOf<ZonePin>()
    val quests = mutableListOf<ZoneQuest>()
    val walletLog = mutableListOf<WalletTx>()
    val wikiEntries = mutableListOf<WikiEntry>()
    val localMutedPubs = mutableSetOf<String>()
    val channelUnread = java.util.concurrent.ConcurrentHashMap<String, Int>()
    private val processedPacketIds = java.util.concurrent.ConcurrentHashMap<String, Long>()
    var activeHack: ActiveHackSession? = null
        private set

    var onWorldUpdated: (() -> Unit)? = null
    var onLocalPacketDispatched: ((ZonePacket) -> Unit)? = null
    var onToast: ((String) -> Unit)? = null
    var onIncomingAlert: ((String, String, Boolean) -> Unit)? = null

    private var lastGeigerMs: Long = 0L

    private fun isHeadsetConnected(): Boolean {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return false
        return am.getDevices(AudioManager.GET_DEVICES_OUTPUTS).any { d ->
            d.type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
                d.type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES ||
                d.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                d.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
                d.type == AudioDeviceInfo.TYPE_USB_HEADSET
        }
    }

    private val tickRunnable = object : Runnable {
        override fun run() {
            var changed = false
            val nowMs = System.currentTimeMillis()
            if (emissionPhase != EmissionPhase.CALM && emissionSecondsLeft > 0) {
                emissionSecondsLeft--
                changed = true
                if (emissionSecondsLeft == 0) {
                    if (emissionPhase == EmissionPhase.WARNING) {
                        setEmissionState(EmissionPhase.ACTIVE, 90, announce = false)
                    } else if (emissionPhase == EmissionPhase.ACTIVE) {
                        setEmissionState(EmissionPhase.ENDED, 20, announce = false)
                    } else {
                        emissionPhase = EmissionPhase.CALM
                    }
                }
            }
            val hack = activeHack
            if (hack != null) {
                hack.secondsLeft--
                changed = true
                if (hack.secondsLeft <= 0) {
                    finishHackSession(hack)
                }
            }
            if (pendingTransfers.isNotEmpty()) {
                val it = pendingTransfers.iterator()
                while (it.hasNext()) {
                    val ptx = it.next()
                    if (nowMs - ptx.createdAtMs >= 180_000L) {
                        it.remove()
                        cancelledTxIds.add(ptx.pkt.id)
                        pocketBalanceRu += ptx.amountRu
                        saveBalances()
                        recordWalletTx(ptx.targetCall, ptx.amountRu, "↩ Автовозврат (нет ответа 3 мин)")
                        onToast?.invoke("↩ Автовозврат ${ptx.amountRu} RU: ${ptx.targetCall} не ответил")
                        changed = true
                    } else if (nowMs - ptx.lastRetryMs >= 15_000L) {
                        ptx.lastRetryMs = nowMs
                        nostr.republishRawPacket(ptx.pkt)
                    }
                }
            }
            var questsChanged = false
            for (q in quests) {
                if ((q.state == 0 || q.state == 1) && q.expiresAtMs > 0L && nowMs >= q.expiresAtMs) {
                    q.state = 3
                    pins.removeAll { it.id == "quest_${q.id}" }
                    if (q.issuerPubHex.equals(nostr.pubKeyHex, true) && !q.isOfficial && q.rewardRu > 0) {
                        pocketBalanceRu += q.rewardRu
                        saveBalances()
                        recordWalletTx("КОНТРАКТ: ${q.title}", q.rewardRu, "↩ Истёк срок контракта")
                    }
                    questsChanged = true
                    changed = true
                }
            }
            if (questsChanged) {
                savePins()
                saveQuests()
            }
            if (pins.removeAll { it.expiresAtMs > 0L && nowMs >= it.expiresAtMs }) {
                savePins()
                changed = true
            }
            if (changed) onWorldUpdated?.invoke()
            mainHandler.postDelayed(this, 1000L)
        }
    }
    init {
        val ver = ZoneConfig.appVersion(context)
        wikiEntries.addAll(ZoneWiki.DEFAULT_ENTRIES.map { e ->
            if (e.id == "about_authors") e.copy(dangerLevel = ver) else e
        })
        loadAllState()
        fetchOnlineWiki()
        if (newsFeed.isEmpty()) {
            newsFeed.add(
                ZoneNewsItem(
                    id = "init_news",
                    timeStr = nowTime(),
                    author = "СЕТЬ ЗОНЫ",
                    title = "Терминал КПК подключён",
                    body = "Добро пожаловать в общую сеть сталкеров. Соблюдайте осторожность при приближении Выброса.",
                    isAdminEvent = true
                )
            )
        }
        mainHandler.postDelayed(tickRunnable, 1000L)
    }

    fun fetchOnlineWiki() {
        Thread {
            try {
                val host = listOf("raw", "githubusercontent", "com").joinToString(".")
                val url = "https://$host/yykast/mypdabot/main/wiki.json?t=" + System.currentTimeMillis()
                val text = java.net.URL(url).readText()
                val arr = JSONArray(text)
                var updated = false
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    val title = o.optString("title").trim()
                    val catRaw = o.optString("cat", "Зона").trim()
                    val cat = catRaw.lowercase(Locale.getDefault()).replaceFirstChar { it.titlecase(Locale.getDefault()) }
                    val danger = o.optString("danger", "Инфо").trim()
                    val body = o.optString("body").trim()
                    if (title.isEmpty()) continue
                    val summary = body.substringBefore('.').take(90) + if (body.contains('.')) "." else ""
                    val idx = wikiEntries.indexOfFirst { it.title.equals(title, true) }
                    if (idx >= 0) {
                        val old = wikiEntries[idx]
                        if (old.details != body || old.dangerLevel != danger) {
                            wikiEntries[idx] = old.copy(id = "git_" + title.hashCode(), category = cat, dangerLevel = danger, summary = summary, details = body)
                            updated = true
                        }
                    } else {
                        val id = "git_" + title.hashCode()
                        wikiEntries.add(0, WikiEntry(id, cat, title, danger, summary, body))
                        updated = true
                    }
                }
                mainHandler.post {
                    if (updated) {
                        saveWiki()
                        onWorldUpdated?.invoke()
                        onToast?.invoke("✅ База знаний обновлена с сервера!")
                    } else {
                        onToast?.invoke("✔ В базе знаний уже свежие статьи")
                    }
                }
            } catch (_: Exception) {
                mainHandler.post { onToast?.invoke("❌ Ошибка загрузки базы знаний") }
            }
        }.start()
    }

    fun destroy() {
        mainHandler.removeCallbacks(tickRunnable)
    }

    fun nowTime(): String = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())

    fun myRankTitle(): String = when {
        myRankPoints >= 5000 -> "Мастер"
        myRankPoints >= 2000 -> "Ветеран"
        myRankPoints >= 600 -> "Опытный"
        else -> "Новичок"
    }

    fun saveProfile(callsign: String, factionId: Int, statusId: Int) {
        myCallsign = callsign.trim().uppercase(Locale.US).ifEmpty { "СТАЛКЕР" }.take(18)
        myFactionId = factionId.coerceIn(0, Faction.entries.lastIndex)
        myStatusId = statusId.coerceIn(0, StalkerStatus.entries.lastIndex)
        prefs.edit()
            .putString("callsign", myCallsign)
            .putInt("faction_id", myFactionId)
            .putInt("status_id", myStatusId)
            .apply()
        sendPresencePing()
        onWorldUpdated?.invoke()
    }

    fun addRankPoints(delta: Int) {
        myRankPoints = (myRankPoints + delta).coerceAtLeast(0)
        prefs.edit().putInt("rank_points", myRankPoints).apply()
    }

    fun updateMyLocation(lat: Double, lon: Double) {
        if (hasGps) {
            val res = FloatArray(1)
            Location.distanceBetween(myLat, myLon, lat, lon, res)
            if (res[0] in 5f..500f) {
                totalWalkedMeters += res[0]
                prefs.edit().putFloat("walked_m", totalWalkedMeters).apply()
                addRankPoints((res[0] / 25f).toInt())
            }
        }
        hasGps = true
        myLat = lat
        myLon = lon
        checkProximityTriggers()
        onWorldUpdated?.invoke()
    }

     private fun checkProximityTriggers() {
        if (!hasGps) return
        val now = System.currentTimeMillis()
        var minRatio = 2f
        for (pin in pins) {
            if (pin.type == MapPinType.ANOMALY || pin.type == MapPinType.DANGER) {
                val r = pin.radiusM.coerceAtLeast(10).toFloat()
                val d = distanceMeters(myLat, myLon, pin.lat, pin.lon)
                if (d <= r) {
                    val ratio = (d / r).coerceIn(0f, 1f)
                    if (ratio < minRatio) minRatio = ratio
                }
            }
        }
        if (minRatio <= 1f) {
            val baseInterval = 32L + (minRatio * minRatio * 420L).toLong()
            val jitter = ((baseInterval * 0.25f) * (Math.random().toFloat() * 2f - 1f)).toLong()
            val delay = (baseInterval + jitter).coerceAtLeast(25L)
            if (now - lastGeigerMs >= delay) {
                lastGeigerMs = now
                sound.playGeigerClick()
            }
            mainHandler.removeCallbacks(geigerPulseRunnable)
            mainHandler.postDelayed(geigerPulseRunnable, delay)
        } else {
            mainHandler.removeCallbacks(geigerPulseRunnable)
        }
        for (q in quests) {
            if (q.state == 1 && q.targetLat != null && q.targetLon != null && q.secretCode.isEmpty()) {
                val d = distanceMeters(myLat, myLon, q.targetLat, q.targetLon)
                if (d <= q.radiusM) {
                    completeQuest(q.id, "Прибытие в целевую точку")
                }
            }
        }
    }

    private val geigerPulseRunnable = Runnable {
        checkProximityTriggers()
    }
        fun distanceMeters(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Float {
        val res = FloatArray(1)
        Location.distanceBetween(lat1, lon1, lat2, lon2, res)
        return res[0]
    }

    fun isInsideBaseOrShelter(checkShelter: Boolean): Boolean {
        if (!hasGps) return true
        return pins.any { p ->
            val okType = if (checkShelter) (p.type == MapPinType.SHELTER || p.type == MapPinType.BASE) else (p.type == MapPinType.BASE)
            okType && distanceMeters(myLat, myLon, p.lat, p.lon) <= p.radiusM
        }
    }

    fun moveMoneyToStash(amount: Int): Boolean {
        if (amount <= 0 || pocketBalanceRu < amount) return false
        pocketBalanceRu -= amount
        stashBalanceRu += amount
        recordWalletTx("ЯЧЕЙКА БАЗЫ", -amount, "Сдача в сейф")
        saveBalances()
        onWorldUpdated?.invoke()
        return true
    }

    fun takeMoneyFromStash(amount: Int): Boolean {
        if (amount <= 0 || stashBalanceRu < amount) return false
        stashBalanceRu -= amount
        pocketBalanceRu += amount
        recordWalletTx("ЯЧЕЙКА БАЗЫ", amount, "Снятие из сейфа")
        saveBalances()
        onWorldUpdated?.invoke()
        return true
    }
    fun sendMoneyTransfer(targetPubHex: String, targetCall: String, amount: Int, reason: String = "Перевод RU"): Boolean {
        if (amount <= 0 || pocketBalanceRu < amount) {
            onToast?.invoke("Недостаточно RU в кошельке")
            return false
        }
        val pkt = ZonePacket(
            type = "TX",
            senderCall = myCallsign,
            factionId = myFactionId,
            statusId = myStatusId,
            recipient = targetPubHex.uppercase(Locale.US),
            title = targetCall,
            text = reason.ifEmpty { "Перевод RU" },
            amount = amount
        )
        if (!dispatchPacket(pkt)) {
            onToast?.invoke("Нет связи с сетью Nostr")
            return false
        }
        pocketBalanceRu -= amount
        saveBalances()
        val now = System.currentTimeMillis()
        pendingTransfers.add(PendingTx(pkt, targetCall, amount, now, now))
        recordWalletTx(targetCall, -amount, "⏳ В пути: ${pkt.text}")
        sound.playOutgoingClick()
        onWorldUpdated?.invoke()
        return true
    }

    fun cancelPendingTransfer(txId: String) {
        val idx = pendingTransfers.indexOfFirst { it.pkt.id == txId }
        if (idx < 0) return
        val ptx = pendingTransfers.removeAt(idx)
        cancelledTxIds.add(txId)
        pocketBalanceRu += ptx.amountRu
        saveBalances()
        dispatchPacket(
            ZonePacket(
                type = "TX_CANCEL",
                senderCall = myCallsign,
                recipient = ptx.pkt.recipient,
                extra = txId
            )
        )
        recordWalletTx(ptx.targetCall, ptx.amountRu, "↩ Отмена перевода")
        onToast?.invoke("Перевод отменён, ${ptx.amountRu} RU возвращены")
        onWorldUpdated?.invoke()
    }

    fun startHackAttempt(target: StalkerContact): Boolean {
        if (activeHack != null) {
            onToast?.invoke("Взлом уже выполняется")
            return false
        }
        if (emissionPhase == EmissionPhase.ACTIVE) {
            onToast?.invoke("Во время Выброса связь заблокирована помехами")
            return false
        }
        val now = System.currentTimeMillis()
        if (now - target.lastHackedByMeMs < ZoneConfig.HACK_COOLDOWN_MS) {
            onToast?.invoke("Защита цели активна (кулдаун 45 мин)")
            return false
        }
        if (hasGps && target.lat != null && target.lon != null) {
            val d = distanceMeters(myLat, myLon, target.lat!!, target.lon!!)
            if (d > 150f) {
                onToast?.invoke("Цель слишком далеко (${d.toInt()} м > 150 м)")
                return false
            }
        }
        val sessionId = UUID.randomUUID().toString().take(8)
        val req = ZonePacket(
            type = "ROB_REQ",
            senderCall = myCallsign,
            factionId = myFactionId,
            recipient = target.pubHex.uppercase(Locale.US),
            extra = sessionId,
            lat = if (hasGps) myLat else null,
            lon = if (hasGps) myLon else null
        )
        if (!dispatchPacket(req)) {
            onToast?.invoke("Нет связи с сетью")
            return false
        }
        activeHack = ActiveHackSession(sessionId, true, target.callsign, target.pubHex, ZoneConfig.HACK_DURATION_SEC)
        sound.playOutgoingClick()
        onWorldUpdated?.invoke()
        return true
    }

    fun abortActiveHack(notifyPeer: Boolean = true) {
        val h = activeHack ?: return
        activeHack = null
        if (notifyPeer) {
            dispatchPacket(
                ZonePacket(
                    type = "ROB_ABORT",
                    senderCall = myCallsign,
                    recipient = h.peerPubHex.uppercase(Locale.US),
                    extra = h.sessionId
                )
            )
        }
        onToast?.invoke("Взлом КПК прерван")
        onWorldUpdated?.invoke()
    }

    private fun finishHackSession(hack: ActiveHackSession) {
        activeHack = null
        if (!hack.isAttacker) {
            val loot = ((pocketBalanceRu * ZoneConfig.HACK_LOOT_PERCENT) / 100).coerceAtLeast(0)
            if (loot > 0) {
                pocketBalanceRu -= loot
                saveBalances()
                recordWalletTx(hack.peerCall, -loot, "Взлом КПК (ограбление)")
                dispatchPacket(
                    ZonePacket(
                        type = "ROB_PAY",
                        senderCall = myCallsign,
                        factionId = myFactionId,
                        recipient = hack.peerPubHex.uppercase(Locale.US),
                        extra = hack.sessionId,
                        amount = loot
                    )
                )
            }
            onIncomingAlert?.invoke("⚠️ КПК ВЗЛОМАН!", "Сталкер ${hack.peerCall} скачал $loot RU с вашего счёта.", true)
        } else {
            contacts[hack.peerPubHex.lowercase(Locale.US)]?.lastHackedByMeMs = System.currentTimeMillis()
            saveContacts()
        }
        onWorldUpdated?.invoke()
    }

    fun sendChatMessage(
        text: String,
        recipientPubOrAll: String = "ALL",
        attachGps: Boolean = false,
        roomOverride: String = NostrZoneClient.PUBLIC_ROOM
    ): Boolean {
        val clean = text.trim()
        if (clean.isEmpty() && !attachGps) return false
        if (emissionPhase == EmissionPhase.ACTIVE && !nostr.isLocalUserAdmin()) {
            onToast?.invoke("⛔ Сбой связи: во время Выброса канал забит помехами!")
            return false
        }
        val room = roomOverride.trim().uppercase(Locale.US).ifEmpty { NostrZoneClient.PUBLIC_ROOM }
        val pkt = ZonePacket(
            type = if (attachGps && clean.isEmpty()) "GPS" else "MSG",
            senderCall = myCallsign,
            factionId = myFactionId,
            statusId = myStatusId,
            rankPoints = myRankPoints,
            recipient = recipientPubOrAll.uppercase(Locale.US),
            room = room,
            text = if (clean.isEmpty()) "Координаты маяка" else clean,
            lat = if (attachGps && hasGps) myLat else null,
            lon = if (attachGps && hasGps) myLon else null
        )
        if (!dispatchPacket(pkt)) {
            onToast?.invoke("Нет связи с сетью")
            return false
        }
        chatHistory.add(
            ChatEntry(
                id = pkt.id,
                timeStr = nowTime(),
                senderCall = myCallsign,
                senderPubHex = nostr.pubKeyHex,
                factionId = myFactionId,
                recipient = pkt.recipient,
                room = room,
                text = pkt.text,
                isOutgoing = true,
                lat = pkt.lat,
                lon = pkt.lon,
                isAdmin = nostr.isLocalUserAdmin()
            )
        )
        addRankPoints(2)
        saveChat()
        sound.playOutgoingClick()
        onWorldUpdated?.invoke()
        return true
    }

    fun sendChannelInvite(targetPubHex: String, roomCode: String, roomAlias: String): Boolean {
        val code = roomCode.trim().uppercase(Locale.US)
        val pkt = ZonePacket(
            type = "ROOM_INV",
            senderCall = myCallsign,
            factionId = myFactionId,
            recipient = targetPubHex.uppercase(Locale.US),
            room = NostrZoneClient.PUBLIC_ROOM,
            title = roomAlias.ifBlank { code },
            text = "Приглашение в закрытый канал $code",
            extra = code
        )
        if (!dispatchPacket(pkt)) return false
        chatHistory.add(
            ChatEntry(
                id = pkt.id,
                timeStr = nowTime(),
                senderCall = myCallsign,
                senderPubHex = nostr.pubKeyHex,
                factionId = myFactionId,
                recipient = pkt.recipient,
                room = NostrZoneClient.PUBLIC_ROOM,
                text = pkt.text,
                isOutgoing = true,
                inviteRoomCode = code,
                inviteRoomAlias = roomAlias
            )
        )
        saveChat()
        sound.playOutgoingClick()
        onWorldUpdated?.invoke()
        return true
    }

    fun clearChannelHistory(roomCode: String) {
        val code = roomCode.trim().uppercase(Locale.US)
        clearedRoomBeforeMs[code] = System.currentTimeMillis()
        chatHistory.removeAll { it.recipient == "ALL" && it.room.equals(code, true) }
        channelUnread[code] = 0
        saveChat()
    }

    fun clearDmHistory(peerPubHex: String) {
        val pk = peerPubHex.trim().lowercase(Locale.US)
        clearedDmBeforeMs[pk] = System.currentTimeMillis()
        chatHistory.removeAll { m ->
            (m.isOutgoing && m.recipient.equals(pk, true)) ||
                (!m.isOutgoing && m.senderPubHex.equals(pk, true) && m.recipient != "ALL")
        }
        contacts[pk]?.unreadCount = 0
        saveContacts()
        saveChat()
    }
    private var contactsClearedBeforeMs: Long
        get() = prefs.getLong("contacts_cleared_before_ms", 0L)
        set(v) = prefs.edit().putLong("contacts_cleared_before_ms", v).apply()

    fun removeContact(pubHex: String) {
        contacts.remove(pubHex.lowercase(Locale.US))
        saveContacts()
        onWorldUpdated?.invoke()
    }

    fun pruneOldContacts(olderThanMs: Long = 3_600_000L) {
        val now = System.currentTimeMillis()
        contactsClearedBeforeMs = now - olderThanMs
        contacts.entries.removeIf { now - it.value.lastSeenMs > olderThanMs }
        saveContacts()
        onWorldUpdated?.invoke()
    }

    fun sendVoiceMessage(
        audioBase64: String,
        durationSec: Int,
        recipientPubOrAll: String = "ALL",
        roomOverride: String = NostrZoneClient.PUBLIC_ROOM
    ): Boolean {
        if (audioBase64.isEmpty()) return false
        if (emissionPhase == EmissionPhase.ACTIVE && !nostr.isLocalUserAdmin()) {
            onToast?.invoke("⛔ Сбой связи: во время Выброса эфир забит помехами!")
            return false
        }
        val room = roomOverride.trim().uppercase(Locale.US).ifEmpty { NostrZoneClient.PUBLIC_ROOM }
        val pkt = ZonePacket(
            type = "VOICE",
            senderCall = myCallsign,
            factionId = myFactionId,
            statusId = myStatusId,
            rankPoints = myRankPoints,
            recipient = recipientPubOrAll.uppercase(Locale.US),
            room = room,
            text = "🎙 Радиопередача (${durationSec} сек)",
            extra = audioBase64,
            amount = durationSec
        )
        if (!dispatchPacket(pkt)) {
            onToast?.invoke("Нет связи с сетью")
            return false
        }
        chatHistory.add(
            ChatEntry(
                id = pkt.id,
                timeStr = nowTime(),
                senderCall = myCallsign,
                senderPubHex = nostr.pubKeyHex,
                factionId = myFactionId,
                recipient = pkt.recipient,
                room = room,
                text = pkt.text,
                isOutgoing = true,
                isAdmin = nostr.isLocalUserAdmin(),
                voiceB64 = audioBase64,
                voiceSec = durationSec
            )
        )
        addRankPoints(2)
        saveChat()
        onWorldUpdated?.invoke()
        return true
    }

    fun sendTelegramRelayMessage(formattedCall: String, text: String, onBeforeDispatch: ((String) -> Unit)? = null): String? {
        val clean = text.trim()
        if (clean.isEmpty()) return null
        val pkt = ZonePacket(
            type = "MSG",
            senderCall = formattedCall,
            factionId = Faction.LONER.id,
            recipient = "ALL",
            room = NostrZoneClient.PUBLIC_ROOM,
            text = clean
        )
        onBeforeDispatch?.invoke(pkt.id)
        if (dispatchPacket(pkt)) {
            chatHistory.add(
                ChatEntry(pkt.id, nowTime(), pkt.senderCall, "", Faction.LONER.id, "ALL", NostrZoneClient.PUBLIC_ROOM, clean, false, isAdmin = false)
            )
            saveChat()
            onWorldUpdated?.invoke()
            return pkt.id
        }
        return null
    }

    companion object {
        const val DETECT_RANGE_M = 100f
    }

    fun isPeerVisible(c: StalkerContact): Boolean {
        if (!nostr.hasActiveGame() || c.callsign.equals("BRIDGE", true) || c.pubHex.equals(nostr.pubKeyHex, true)) return false
        if (nostr.isGameAdmin() || nostr.isAdminPubKey(c.pubHex)) return true
        val myRooms = nostr.privateChannels.map { it.code.uppercase(Locale.US) }.toSet()
        if (c.rooms.any { it.uppercase(Locale.US) in myRooms }) return true
        return hasGps && c.lat != null && c.lon != null && distanceMeters(myLat, myLon, c.lat!!, c.lon!!) <= DETECT_RANGE_M
    }

    fun isPinVisible(p: ZonePin): Boolean {
        if (!nostr.hasActiveGame()) return false
        val rm = p.room.trim().uppercase(Locale.US)
        if (rm.isEmpty() || rm == "GAME_MAIN" || nostr.isGameAdmin()) return true
        return nostr.privateChannels.any { it.code.equals(rm, true) }
    }

    fun leaveGameCleanup() {
        nostr.clearGameSession()
        emissionPhase = EmissionPhase.CALM
        emissionSecondsLeft = 0
        pins.clear()
        quests.clear()
        contacts.clear()
        chatHistory.removeAll { it.recipient != "ALL" || !it.room.equals(NostrZoneClient.PUBLIC_ROOM, true) }
        savePins(); saveQuests(); saveContacts(); saveChat()
        onWorldUpdated?.invoke()
    }

    fun publishMapPin(type: MapPinType, title: String, desc: String, lat: Double, lon: Double, radiusM: Int = 40, durationMs: Long = 86_400_000L, targetRoom: String = "GAME_MAIN"): Boolean {
        if (type == MapPinType.BASE && !nostr.isLocalUserAdmin()) {
            onToast?.invoke("Ставить Лагерь/Базу может только Штаб")
            return false
        }
        val expAt = if (durationMs > 0L) System.currentTimeMillis() + durationMs else 0L
        val pin = ZonePin(
            id = UUID.randomUUID().toString(),
            type = type,
            title = title.ifEmpty { type.title },
            description = desc,
            lat = lat,
            lon = lon,
            radiusM = radiusM,
            authorCall = myCallsign,
            authorPubHex = nostr.pubKeyHex,
            isOfficial = nostr.isLocalUserAdmin(),
            expiresAtMs = expAt,
            room = targetRoom.trim().uppercase(Locale.US).ifEmpty { "GAME_MAIN" }
        )
        val pkt = ZonePacket(
            type = "PIN",
            senderCall = myCallsign,
            factionId = myFactionId,
            title = pin.title,
            text = pin.description,
            lat = lat,
            lon = lon,
            radiusM = radiusM,
            extra = "${type.code}|${pin.id}|$expAt|${pin.room}"
        )
        if (!dispatchPacket(pkt)) {
            onToast?.invoke("Нет связи с сетью")
            return false
        }
        pins.add(0, pin)
        savePins()
        addRankPoints(5)
        sound.playOutgoingClick()
        onWorldUpdated?.invoke()
        return true
    }

    fun deleteMapPin(pinId: String): Boolean {
        val pin = pins.firstOrNull { it.id == pinId } ?: return false
        val isMine = pin.authorPubHex.equals(nostr.pubKeyHex, true) || pin.authorCall.equals(myCallsign, true)
        if (!isMine && !nostr.isLocalUserAdmin()) {
            onToast?.invoke("Удалить чужую метку может только Штаб")
            return false
        }
        deletedPinIds.add(pinId)
        pins.removeAll { it.id == pinId }
        savePins()
        dispatchPacket(
            ZonePacket(
                type = "PIN_DEL",
                senderCall = myCallsign,
                extra = pinId
            )
        )
        sound.playOutgoingClick()
        onWorldUpdated?.invoke()
        return true
    }
    fun createAndPublishQuest(
        title: String,
        desc: String,
        rewardRu: Int,
        rewardXp: Int,
        lat: Double?,
        lon: Double?,
        radiusM: Int,
        secretCode: String,
        isMultiUser: Boolean = false,
        durationMs: Long = 0L
    ): Boolean {
        val isAdm = nostr.isLocalUserAdmin()
        val finalMulti = isAdm && isMultiUser
        if (!isAdm && rewardRu > pocketBalanceRu) {
            onToast?.invoke("Недостаточно RU для награды")
            return false
        }
        val expAt = if (durationMs > 0L) System.currentTimeMillis() + durationMs else 0L
        val q = ZoneQuest(
            id = UUID.randomUUID().toString().take(8).uppercase(Locale.US),
            title = title,
            description = desc,
            issuerCall = if (isAdm) "ШТАБ ЗОНЫ" else myCallsign,
            issuerPubHex = nostr.pubKeyHex,
            targetLat = lat,
            targetLon = lon,
            radiusM = radiusM,
            secretCode = secretCode.trim().uppercase(Locale.US),
            rewardRu = rewardRu,
            rewardXp = rewardXp,
            isOfficial = isAdm,
            isMultiUser = finalMulti,
            expiresAtMs = expAt,
            state = 0
        )
        val pkt = ZonePacket(
            type = "QUEST",
            senderCall = q.issuerCall,
            factionId = myFactionId,
            title = q.title,
            text = q.description,
            lat = lat,
            lon = lon,
            radiusM = radiusM,
            extra = "${q.id}|${q.secretCode}|${if (finalMulti) "1" else "0"}|$expAt",
            amount = rewardRu,
            rewardXp = rewardXp
        )
        if (!dispatchPacket(pkt)) {
            onToast?.invoke("Нет связи с сетью")
            return false
        }
        if (!isAdm && rewardRu > 0) {
            pocketBalanceRu -= rewardRu
            recordWalletTx("КОНТРАКТ: ${q.title}", -rewardRu, "Заморозка награды")
            saveBalances()
        }
        quests.add(0, q)
        saveQuests()
        onWorldUpdated?.invoke()
        return true
    }
    fun completeQuest(questId: String, note: String = "Задание выполнено") {
        val q = quests.firstOrNull { it.id == questId } ?: return
        if (q.state == 2) return
        q.state = 2
        q.pendingReviewerPubHex = ""
        q.pendingReviewerCall = ""
        pins.removeAll { it.id == "quest_${q.id}" }
        savePins()
        completedQuestsCount++
        prefs.edit().putInt("done_quests", completedQuestsCount).apply()
        if (q.rewardRu > 0) {
            pocketBalanceRu += q.rewardRu
            recordWalletTx(q.issuerCall, q.rewardRu, "Награда: ${q.title}")
            saveBalances()
            sound.playMoneyTransfer()
        } else {
            sound.playIncoming(true)
        }
        addRankPoints(q.rewardXp)
        saveQuests()
        if (!q.issuerPubHex.equals(nostr.pubKeyHex, true)) {
            dispatchPacket(
                ZonePacket(
                    type = "QUEST_DONE",
                    senderCall = myCallsign,
                    recipient = q.issuerPubHex.uppercase(Locale.US),
                    title = q.title,
                    text = note,
                    extra = q.id,
                    amount = q.rewardRu
                )
            )
        }
        onIncomingAlert?.invoke("✅ ЗАДАНИЕ ВЫПОЛНЕНО", "${q.title} (+${q.rewardRu} RU, +${q.rewardXp} опыта)", true)
        onWorldUpdated?.invoke()
    }

    fun acceptQuest(questId: String) {
        val q = quests.firstOrNull { it.id == questId } ?: return
        if (q.state != 0) return
        q.state = 1
        if (q.targetLat != null && q.targetLon != null) {
            val pinId = "quest_${q.id}"
            pins.removeAll { it.id == pinId }
            pins.add(
                0,
                ZonePin(
                    id = pinId,
                    type = MapPinType.QUEST,
                    title = q.title,
                    description = "Контракт от ${q.issuerCall} (${q.rewardRu} RU)",
                    lat = q.targetLat,
                    lon = q.targetLon,
                    radiusM = q.radiusM,
                    authorCall = q.issuerCall,
                    authorPubHex = q.issuerPubHex,
                    isOfficial = q.isOfficial
                )
            )
            savePins()
        }
        saveQuests()
        if (!q.issuerPubHex.equals(nostr.pubKeyHex, true)) {
            dispatchPacket(
                ZonePacket(
                    type = "QUEST_TAKE",
                    senderCall = myCallsign,
                    recipient = q.issuerPubHex.uppercase(Locale.US),
                    title = q.title,
                    extra = q.id
                )
            )
        }
        onWorldUpdated?.invoke()
    }

    fun requestQuestReview(questId: String) {
        val q = quests.firstOrNull { it.id == questId } ?: return
        if (q.state != 1) return
        if (q.issuerPubHex.equals(nostr.pubKeyHex, true)) {
            completeQuest(q.id)
            return
        }
        dispatchPacket(
            ZonePacket(
                type = "QUEST_REVIEW",
                senderCall = myCallsign,
                recipient = q.issuerPubHex.uppercase(Locale.US),
                title = q.title,
                extra = q.id,
                amount = q.rewardRu,
                rewardXp = q.rewardXp
            )
        )
        onToast?.invoke("Запрос на приёмку отправлен заказчику (${q.issuerCall})")
    }

    fun approveQuestSubmission(questId: String) {
        val q = quests.firstOrNull { it.id == questId } ?: return
        val targetPub = q.pendingReviewerPubHex
        if (targetPub.isEmpty()) return
        val targetCall = q.pendingReviewerCall
        q.pendingReviewerPubHex = ""
        q.pendingReviewerCall = ""
        if (!q.isMultiUser) {
            q.state = 2
        }
        saveQuests()
        val approvePkt = ZonePacket(
            type = "QUEST_APPROVED",
            senderCall = myCallsign,
            recipient = targetPub.uppercase(Locale.US),
            title = q.title,
            extra = "${q.id}|${targetPub.lowercase(Locale.US)}"
        )
        dispatchPacket(approvePkt)
        mainHandler.postDelayed({ dispatchPacket(approvePkt) }, 2000L)

        addNewsLocal("КОНТРАКТЫ", "✅ Принят контракт: ${q.title}", "Вы подтвердили сдачу для $targetCall.", false)
        sound.playOutgoingClick()
        onWorldUpdated?.invoke()
    }

    fun rejectQuestSubmission(questId: String) {
        val q = quests.firstOrNull { it.id == questId } ?: return
        val targetPub = q.pendingReviewerPubHex
        q.pendingReviewerPubHex = ""
        q.pendingReviewerCall = ""
        saveQuests()
        if (targetPub.isNotEmpty()) {
            dispatchPacket(
                ZonePacket(
                    type = "QUEST_REJECTED",
                    senderCall = myCallsign,
                    recipient = targetPub.uppercase(Locale.US),
                    title = q.title,
                    extra = q.id
                )
            )
        }
        onWorldUpdated?.invoke()
    }

    fun cancelOrAbandonQuest(questId: String) {
        val q = quests.firstOrNull { it.id == questId } ?: return
        if (q.state == 2 || q.state == 3) return
        val isCreator = q.issuerPubHex.equals(nostr.pubKeyHex, true)
        if (isCreator) {
            q.state = 3
            pins.removeAll { it.id == "quest_${q.id}" }
            savePins()
            if (!q.isOfficial && q.rewardRu > 0) {
                pocketBalanceRu += q.rewardRu
                saveBalances()
                recordWalletTx("КОНТРАКТ: ${q.title}", q.rewardRu, "↩ Отмена контракта")
            }
            saveQuests()
            dispatchPacket(
                ZonePacket(
                    type = "QUEST_CANCEL",
                    senderCall = myCallsign,
                    title = q.title,
                    extra = q.id
                )
            )
            onToast?.invoke("Контракт отменён")
        } else if (q.state == 1) {
            q.state = 3
            pins.removeAll { it.id == "quest_${q.id}" }
            savePins()
            saveQuests()
            dispatchPacket(
                ZonePacket(
                    type = "QUEST_DROP",
                    senderCall = myCallsign,
                    recipient = q.issuerPubHex.uppercase(Locale.US),
                    title = q.title,
                    extra = q.id
                )
            )
            onToast?.invoke("Вы отказались от контракта")
        }
        onWorldUpdated?.invoke()
    }

    fun clearArchivedQuests() {
        val archiveQuests = quests.filter { it.state == 2 || it.state == 3 }
        for (q in archiveQuests) deletedQuestIds.add(q.id)
        val removedIds = archiveQuests.map { "quest_${it.id}" }.toSet()
        if (removedIds.isNotEmpty()) {
            pins.removeAll { it.id in removedIds }
            savePins()
        }
        quests.removeAll { it.state == 2 || it.state == 3 }
        saveQuests()
        onWorldUpdated?.invoke()
    }
    fun adminTriggerEmission(phase: EmissionPhase, durationSec: Int = 90) {
        if (!nostr.isLocalUserAdmin()) return
        setEmissionState(phase, durationSec, announce = true)
    }

    private fun setEmissionState(phase: EmissionPhase, durationSec: Int, announce: Boolean) {
        emissionPhase = phase
        emissionSecondsLeft = if (phase == EmissionPhase.CALM) 0 else durationSec
        if (phase == EmissionPhase.WARNING || phase == EmissionPhase.ACTIVE) {
            sound.playEmissionSiren()
        }
        val newsTitle = when (phase) {
            EmissionPhase.WARNING -> "⚠️ ВНИМАНИЕ! ПРИБЛИЖАЕТСЯ ВЫБРОС!"
            EmissionPhase.ACTIVE -> "☢ ВЫБРОС НАЧАЛСЯ! ВСЕМ В УКРЫТИЯ!"
            EmissionPhase.ENDED -> "✅ ВЫБРОС ЗАВЕРШЁН"
            EmissionPhase.CALM -> "Фон в норме"
        }
        val newsBody = when (phase) {
            EmissionPhase.WARNING -> "Зафиксирован резкий скачок пси-излучения. Найдите укрытие в течение $durationSec сек!"
            EmissionPhase.ACTIVE -> "Аномальная активность на пике! Связь нарушена, нахождение вне укрытий смертельно опасно."
            EmissionPhase.ENDED -> "Эфир стабилизируется. На локациях появились свежие аномалии и артефакты."
            EmissionPhase.CALM -> ""
        }
        if (newsBody.isNotEmpty()) {
            addNewsLocal("СИСТЕМА ЗОНЫ", newsTitle, newsBody, isAdmin = true)
            onIncomingAlert?.invoke(newsTitle, newsBody, true)
        }
        if (announce && nostr.isLocalUserAdmin()) {
            dispatchPacket(
                ZonePacket(
                    type = "EMISSION",
                    senderCall = "СИСТЕМА ЗОНЫ",
                    title = newsTitle,
                    text = newsBody,
                    extra = phase.code.toString(),
                    amount = durationSec
                )
            )
        }
        onWorldUpdated?.invoke()
    }

    fun adminPublishNews(title: String, body: String) {
        if (!nostr.isLocalUserAdmin()) return
        addNewsLocal("ШТАБ ЗОНЫ", title, body, isAdmin = true)
        dispatchPacket(
            ZonePacket(
                type = "NEWS",
                senderCall = "ШТАБ ЗОНЫ",
                title = title,
                text = body
            )
        )
        onWorldUpdated?.invoke()
    }

    fun adminGrantMoney(targetPubHex: String, targetCall: String, amount: Int, reason: String) {
        if (!nostr.isLocalUserAdmin() || amount == 0) return
        if (targetPubHex.equals(nostr.pubKeyHex, true)) {
            pocketBalanceRu = (pocketBalanceRu + amount).coerceAtLeast(0)
            recordWalletTx("ШТАБ ЗОНЫ", amount, reason)
            saveBalances()
            onWorldUpdated?.invoke()
            return
        }
        dispatchPacket(
            ZonePacket(
                type = "TX",
                senderCall = "ШТАБ ЗОНЫ",
                recipient = targetPubHex.uppercase(Locale.US),
                title = targetCall,
                text = reason,
                amount = amount
            )
        )
    }

    fun adminPublishWiki(category: String, title: String, danger: String, summary: String, details: String) {
        if (!nostr.isLocalUserAdmin()) return
        val entry = WikiEntry(UUID.randomUUID().toString(), category, title, danger, summary, details)
        wikiEntries.add(0, entry)
        saveWiki()
        dispatchPacket(
            ZonePacket(
                type = "WIKI",
                senderCall = "АРХИВ ЗОНЫ",
                title = title,
                text = details,
                extra = "$category|$danger|$summary"
            )
        )
        onWorldUpdated?.invoke()
    }

    fun adminDeleteMessage(msgId: String) {
        if (!nostr.isLocalUserAdmin() || msgId.isEmpty()) return
        chatHistory.removeAll { it.id == msgId }
        saveChat()
        dispatchPacket(
            ZonePacket(
                type = "MSG_DEL",
                senderCall = myCallsign,
                extra = msgId
            )
        )
        onWorldUpdated?.invoke()
    }

    fun adminDeleteQuest(questId: String) {
        if (!nostr.isLocalUserAdmin() || questId.isEmpty()) return
        deletedQuestIds.add(questId)
        quests.removeAll { it.id == questId }
        pins.removeAll { it.id == "quest_$questId" }
        savePins()
        saveQuests()
        dispatchPacket(
            ZonePacket(
                type = "QUEST_DEL",
                senderCall = myCallsign,
                extra = questId
            )
        )
        onWorldUpdated?.invoke()
    }

    fun adminBanUser(targetPubHex: String, targetCall: String, reason: String = "Нарушение правил эфира") {
        if (!nostr.isLocalUserAdmin()) return
        val clean = targetPubHex.trim().lowercase(Locale.US)
        if (clean.length != 64 || nostr.isMasterAdminPubKey(clean) || clean == nostr.pubKeyHex) return
        nostr.banPubKey(clean)
        purgeUserContent(clean)
        dispatchPacket(
            ZonePacket(
                type = "BAN_ADD",
                senderCall = "ШТАБ ЗОНЫ",
                recipient = clean.uppercase(Locale.US),
                title = targetCall,
                text = reason
            )
        )
        addNewsLocal("МОДЕРАЦИЯ", "🚫 Заблокирован: $targetCall", reason, isAdmin = true)
        onWorldUpdated?.invoke()
    }

    fun adminUnbanUser(targetPubHex: String) {
        if (!nostr.isLocalUserAdmin()) return
        val clean = targetPubHex.trim().lowercase(Locale.US)
        if (clean.length != 64) return
        nostr.unbanPubKey(clean)
        dispatchPacket(
            ZonePacket(
                type = "BAN_DEL",
                senderCall = "ШТАБ ЗОНЫ",
                recipient = clean.uppercase(Locale.US)
            )
        )
        onToast?.invoke("✅ Сталкер разблокирован")
        onWorldUpdated?.invoke()
    }

    fun adminSetModerator(targetPubHex: String, targetCall: String, grant: Boolean) {
        if (!nostr.isLocalUserAdmin()) return
        val clean = targetPubHex.trim().lowercase(Locale.US)
        if (clean.length != 64 || nostr.isMasterAdminPubKey(clean)) return
        if (grant) {
            nostr.grantModeratorRole(clean)
            dispatchPacket(
                ZonePacket(
                    type = "MOD_ADD",
                    senderCall = "ШТАБ ЗОНЫ",
                    recipient = clean.uppercase(Locale.US),
                    title = targetCall
                )
            )
            addNewsLocal("ШТАБ ЗОНЫ", "⭐ Назначен администратор", "Сталкер $targetCall получил права Штаба.", isAdmin = true)
        } else if (nostr.isMasterAdminPubKey(nostr.pubKeyHex)) {
            nostr.revokeModeratorRole(clean)
            dispatchPacket(
                ZonePacket(
                    type = "MOD_DEL",
                    senderCall = "ШТАБ ЗОНЫ",
                    recipient = clean.uppercase(Locale.US),
                    title = targetCall
                )
            )
            onToast?.invoke("Права администратора сняты с $targetCall")
        }
        onWorldUpdated?.invoke()
    }

    fun purgeUserContent(targetPubHex: String) {
        val clean = targetPubHex.trim().lowercase(Locale.US)
        if (clean.length != 64) return
        chatHistory.removeAll { it.senderPubHex.equals(clean, true) }
        pins.removeAll { it.authorPubHex.equals(clean, true) }
        val badQuests = quests.filter { it.issuerPubHex.equals(clean, true) }.map { "quest_${it.id}" }.toSet()
        if (badQuests.isNotEmpty()) pins.removeAll { it.id in badQuests }
        quests.removeAll { it.issuerPubHex.equals(clean, true) }
        contacts.remove(clean)
        saveChat()
        savePins()
        saveQuests()
        saveContacts()
    }

    private var lastSyncReqMs: Long = 0L

    fun sendPresencePing() {
        if (nostr.hasActiveGame() && nostr.isGameAdmin()) { nostr.publishPacket(ZonePacket(type = "GAME_OPEN", senderCall = myCallsign, room = "GAME_MAIN", text = "Игра ${nostr.gameKey} открыта", extra = nostr.gameExpiresAtMs.toString())) }
        if (!nostr.hasActiveGame()) return
        val myRoomsCsv = nostr.privateChannels.joinToString(",") { it.code }
        dispatchPacket(
            ZonePacket(
                type = "PING",
                senderCall = myCallsign,
                factionId = myFactionId,
                statusId = myStatusId,
                rankPoints = myRankPoints,
                room = "GAME_MAIN",
                extra = myRoomsCsv,
                lat = if (hasGps) myLat else null,
                lon = if (hasGps) myLon else null
            )
        )
        val now = System.currentTimeMillis()
        if (now - lastSyncReqMs >= 120_000L) {
            lastSyncReqMs = now
            dispatchPacket(
                ZonePacket(
                    type = "SYNC_REQ",
                    senderCall = myCallsign,
                    factionId = myFactionId,
                    text = "Запрос синхронизации"
                )
            )
        }
    }

    fun handleIncomingPacket(pkt: ZonePacket, fromMesh: Boolean = false) {
        val authorPub = pkt.senderPubHex.lowercase(Locale.US)
        if (authorPub.isEmpty() || authorPub == nostr.pubKeyHex) return
        if (localMutedPubs.contains(authorPub)) return
        if (!pkt.isAdminSigned && nostr.isBannedPubKey(authorPub)) return
        if (pkt.type == "TG_PING" || pkt.type == "TG_ACK" || pkt.senderCall.equals("BRIDGE", true)) {
            if (pkt.type == "TG_ACK" && pkt.extra.isNotEmpty()) {
                val idx = chatHistory.indexOfFirst { it.id == pkt.extra }
                if (idx >= 0 && !chatHistory[idx].text.contains("[TG ✓]")) {
                    chatHistory[idx] = chatHistory[idx].copy(text = "${chatHistory[idx].text} [TG ✓]")
                    saveChat()
                    onWorldUpdated?.invoke()
                }
            }
            return
        }
        val now = System.currentTimeMillis()
        if (processedPacketIds.putIfAbsent(pkt.id, now) != null) return
        if (processedPacketIds.size > 800) {
            processedPacketIds.entries.removeIf { now - it.value > 3_600_000L }
        }
        if (pkt.type !in listOf("PING", "ACK", "TX_ACK", "SYNC_REQ")) {
            if (!fromMesh && mesh?.isMeshActive == true && pkt.type != "VOICE") {
                mesh.broadcastPacket(pkt, ttl = 2)
            } else if (fromMesh && nostr.isEnabled && nostr.connectedRelayCount > 0) {
                nostr.publishPacket(pkt)
            }
        }
        val isSystemCall = pkt.senderCall.equals("ШТАБ ЗОНЫ", true) || pkt.senderCall.equals("СИСТЕМА ЗОНЫ", true)
        val isExistingContact = contacts.containsKey(authorPub)
        if (!isExistingContact && pkt.timestampMs < contactsClearedBeforeMs) {
            if (pkt.type == "PING") return
        }
        val st = if (!isSystemCall && (isExistingContact || pkt.timestampMs >= contactsClearedBeforeMs)) {
            contacts.getOrPut(authorPub) { StalkerContact(authorPub, pkt.senderCall) }.apply {
                callsign = pkt.senderCall
                factionId = pkt.factionId
                statusId = pkt.statusId
                rankPoints = pkt.rankPoints
                if (pkt.timestampMs > lastSeenMs || !isExistingContact) {
                    lastSeenMs = pkt.timestampMs.coerceAtMost(System.currentTimeMillis())
                }
                if (pkt.type == "PING") {
                    rooms.clear()
                    pkt.extra.split(",").map { it.trim().uppercase(Locale.US) }.filter { it.isNotEmpty() }.forEach { rooms.add(it) }
                } else if (!pkt.room.equals(NostrZoneClient.PUBLIC_ROOM, true) && !pkt.room.equals("GAME_MAIN", true)) {
                    rooms.add(pkt.room.uppercase(Locale.US))
                }
                if (pkt.lat != null && pkt.lon != null) {
                    lat = pkt.lat
                    lon = pkt.lon
                }
            }
        } else {
            StalkerContact(authorPub, pkt.senderCall, pkt.factionId, pkt.statusId, pkt.rankPoints)
        }
        val isToMe = pkt.recipient.equals(nostr.pubKeyHex, true) || pkt.recipient.equals(myCallsign, true)
        val isBroadcast = pkt.recipient == "ALL"
        when (pkt.type) {
            "PING", "GPS" -> {
                if (pkt.type == "GPS" && (isBroadcast || isToMe) && chatHistory.none { it.id == pkt.id }) {
                    if (isToMe) {
                        st.unreadCount++
                        dispatchPacket(
                            ZonePacket(type = "ACK", senderCall = myCallsign, recipient = authorPub.uppercase(Locale.US), extra = pkt.id)
                        )
                    }
                    chatHistory.add(
                        ChatEntry(pkt.id, nowTime(), pkt.senderCall, authorPub, pkt.factionId, if (isToMe) myCallsign else "ALL", pkt.room, pkt.text, false, pkt.lat, pkt.lon, pkt.isAdminSigned)
                    )
                    saveChat()
                    if (isToMe || radio?.isRoomSoundEnabled(pkt.room) != false) sound.playIncoming(isToMe)
                    if (isToMe) onIncomingAlert?.invoke("📍 Маяк в ЛС от ${pkt.senderCall}", pkt.text, true)
                }
            }
            "MSG" -> {
                if (!isToMe && !isBroadcast) return
                if (chatHistory.any { it.id == pkt.id }) return
                val cutMs = if (isToMe) (clearedDmBeforeMs[authorPub] ?: 0L) else (clearedRoomBeforeMs[pkt.room.uppercase(Locale.US)] ?: 0L)
                if (pkt.timestampMs > 0L && pkt.timestampMs <= cutMs) return
                if (isToMe) {
                    st.unreadCount++
                    dispatchPacket(
                        ZonePacket(type = "ACK", senderCall = myCallsign, recipient = authorPub.uppercase(Locale.US), extra = pkt.id)
                    )
                } else {
                    val rm = pkt.room.uppercase(Locale.US)
                    channelUnread[rm] = (channelUnread[rm] ?: 0) + 1
                }
                chatHistory.add(
                    ChatEntry(pkt.id, nowTime(), pkt.senderCall, authorPub, pkt.factionId, if (isToMe) myCallsign else "ALL", pkt.room, pkt.text, false, pkt.lat, pkt.lon, pkt.isAdminSigned)
                )
                saveChat()
                if (isToMe || radio?.isRoomSoundEnabled(pkt.room) != false) sound.playIncoming(isToMe)
                onIncomingAlert?.invoke(if (isToMe) "ЛС от ${pkt.senderCall}" else "${pkt.senderCall} [${pkt.room}]", pkt.text, isToMe)
            }
            "ROOM_INV" -> {
                if (!isToMe) return
                val invCode = pkt.extra.trim().uppercase(Locale.US)
                if (invCode.isEmpty()) return
                st.unreadCount++
                chatHistory.add(
                    ChatEntry(pkt.id, nowTime(), pkt.senderCall, authorPub, pkt.factionId, myCallsign, NostrZoneClient.PUBLIC_ROOM, pkt.text, false, null, null, pkt.isAdminSigned, invCode, pkt.title)
                )
                saveChat()
                sound.playIncoming(true)
                onIncomingAlert?.invoke("📡 Приглашение в канал", "${pkt.senderCall} зовёт в «${pkt.title}»", true)
            }
            "VOICE" -> {
                if (!isToMe && !isBroadcast) return
                if (pkt.extra.isEmpty()) return
                if (chatHistory.takeLast(15).any { it.voiceB64 == pkt.extra }) return
                val cutMs = if (isToMe) (clearedDmBeforeMs[authorPub] ?: 0L) else (clearedRoomBeforeMs[pkt.room.uppercase(Locale.US)] ?: 0L)
                if (pkt.timestampMs > 0L && pkt.timestampMs <= cutMs) return
                val dur = pkt.amount.coerceIn(1, 15)
                if (isToMe) {
                    st.unreadCount++
                    dispatchPacket(
                        ZonePacket(type = "ACK", senderCall = myCallsign, recipient = authorPub.uppercase(Locale.US), extra = pkt.id)
                    )
                } else {
                    val rm = pkt.room.uppercase(Locale.US)
                    channelUnread[rm] = (channelUnread[rm] ?: 0) + 1
                }
                chatHistory.add(
                    ChatEntry(
                        pkt.id, nowTime(), pkt.senderCall, authorPub, pkt.factionId,
                        if (isToMe) myCallsign else "ALL", pkt.room,
                        "🎙 Радиопередача ($dur сек)", false, null, null, pkt.isAdminSigned,
                        voiceB64 = pkt.extra, voiceSec = dur
                    )
                )
                saveChat()
                val canAutoPlay = radio?.autoPlayRadio == true && (isToMe || radio?.isRoomVoiceEnabled(pkt.room) != false) && (!sound.isMuted() || isHeadsetConnected())
                if (canAutoPlay) {
                    radio?.playBase64Audio(pkt.extra, isIncoming = true)
                } else {
                    if (isToMe || radio?.isRoomSoundEnabled(pkt.room) != false) sound.playIncoming(isToMe)
                }
                onIncomingAlert?.invoke(
                    if (isToMe) "🎙 Рация (ЛС) от ${pkt.senderCall}" else "🎙 Рация [${pkt.room}]: ${pkt.senderCall}",
                    "Голосовое сообщение ($dur сек)",
                    isToMe
                )
            }
            "ACK" -> {
                if (isToMe && pkt.extra.isNotEmpty()) {
                    val idx = chatHistory.indexOfFirst { it.id == pkt.extra && it.isOutgoing }
                    if (idx >= 0 && !chatHistory[idx].text.endsWith(" ✓✓")) {
                        val old = chatHistory[idx]
                        chatHistory[idx] = old.copy(text = "${old.text} ✓✓")
                        saveChat()
                    }
                }
            }
            "TG_ACK" -> {
                if (pkt.extra.isNotEmpty()) {
                    val idx = chatHistory.indexOfFirst { it.id == pkt.extra }
                    if (idx >= 0 && !chatHistory[idx].text.contains("[TG ✓]")) {
                        val old = chatHistory[idx]
                        chatHistory[idx] = old.copy(text = "${old.text} [TG ✓]")
                        saveChat()
                    }
                }
            }
            "PIN" -> {
                val pParts = pkt.extra.split("|")
                val code = pParts.getOrElse(0) { pkt.extra }
                val pinId = pParts.getOrElse(1) { pkt.id }
                val expAt = pParts.getOrElse(2) { "0" }.toLongOrNull() ?: 0L
                val pinRm = pParts.getOrElse(3) { "GAME_MAIN" }.trim().uppercase(Locale.US).ifEmpty { "GAME_MAIN" }
                if (expAt > 0L && System.currentTimeMillis() >= expAt) return
                if (pkt.lat != null && pkt.lon != null && !deletedPinIds.contains(pinId) && pins.none { it.id == pinId }) {
                    pins.add(0, ZonePin(pinId, MapPinType.fromCode(code), pkt.title, pkt.text, pkt.lat, pkt.lon, pkt.radiusM, pkt.senderCall, authorPub, pkt.isAdminSigned, expiresAtMs = expAt, room = pinRm))
                    savePins()
                    sound.playIncoming(false)
                }
            }
            "PIN_DEL" -> {
                val pinId = pkt.extra
                val target = pins.firstOrNull { it.id == pinId }
                if (pinId.isNotEmpty() && (pkt.isAdminSigned || target == null || target.authorPubHex.equals(authorPub, true))) {
                    deletedPinIds.add(pinId)
                    pins.removeAll { it.id == pinId }
                    savePins()
                }
            }
            "SYNC_REQ" -> {
                if (System.currentTimeMillis() - pkt.timestampMs < 120_000L) {
                    val target = authorPub.uppercase(Locale.US)
                    val nowMs = System.currentTimeMillis()
                    for (pin in pins.take(25)) {
                        if (pin.expiresAtMs == 0L || pin.expiresAtMs > nowMs) {
                            dispatchPacket(
                                ZonePacket(
                                    type = "PIN",
                                    senderCall = pin.authorCall.ifEmpty { myCallsign },
                                    factionId = myFactionId,
                                    recipient = target,
                                    title = pin.title,
                                    text = pin.description,
                                    lat = pin.lat,
                                    lon = pin.lon,
                                    radiusM = pin.radiusM,
                                    extra = "${pin.type.code}|${pin.id}|${pin.expiresAtMs}|${pin.room}"
                                )
                            )
                        }
                    }
                    for (q in quests.filter { it.state == 0 || it.isMultiUser }.take(15)) {
                        if (q.expiresAtMs == 0L || q.expiresAtMs > nowMs) {
                            dispatchPacket(
                                ZonePacket(
                                    type = "QUEST",
                                    senderCall = q.issuerCall.ifEmpty { myCallsign },
                                    factionId = myFactionId,
                                    recipient = target,
                                    title = q.title,
                                    text = q.description,
                                    lat = q.targetLat,
                                    lon = q.targetLon,
                                    radiusM = q.radiusM,
                                    extra = "${q.id}|${q.secretCode}|${if (q.isMultiUser) "1" else "0"}|${q.expiresAtMs}",
                                    amount = q.rewardRu,
                                    rewardXp = q.rewardXp
                                )
                            )
                        }
                    }
                    if (nostr.isLocalUserAdmin()) {
                        for (modPk in nostr.delegatedMods) {
                            dispatchPacket(
                                ZonePacket(
                                    type = "MOD_ADD",
                                    senderCall = "ШТАБ ЗОНЫ",
                                    recipient = modPk.uppercase(Locale.US),
                                    text = "Синхронизация прав Штаба"
                                )
                            )
                        }
                        for (banPk in nostr.bannedPubs) {
                            dispatchPacket(
                                ZonePacket(
                                    type = "BAN_ADD",
                                    senderCall = "ШТАБ ЗОНЫ",
                                    recipient = banPk.uppercase(Locale.US),
                                    text = "Синхронизация бан-листа"
                                )
                            )
                        }
                    }
                }
            }
            "QUEST" -> {
                val parts = pkt.extra.split("|")
                val qId = parts.getOrElse(0) { pkt.id }
                if (!deletedQuestIds.contains(qId) && quests.none { it.id == qId }) {
                    val code = parts.getOrElse(1) { "" }
                    val multi = parts.getOrElse(2) { "0" } == "1"
                    val expAt = parts.getOrElse(3) { "0" }.toLongOrNull() ?: 0L
                    quests.add(0, ZoneQuest(qId, pkt.title, pkt.text, pkt.senderCall, authorPub, pkt.lat, pkt.lon, pkt.radiusM, code, pkt.amount, pkt.rewardXp, pkt.isAdminSigned, multi, expAt, 0))
                    saveQuests()
                    sound.playIncoming(true)
                    onIncomingAlert?.invoke("📋 Новое задание: ${pkt.title}", pkt.text, true)
                }
            }
            "QUEST_TAKE" -> {
                val q = quests.firstOrNull { it.id == pkt.extra }
                if (q != null) {
                    if (isToMe) {
                        addNewsLocal("КОНТРАКТЫ", "Контракт принят: ${q.title}", "Исполнитель ${pkt.senderCall} взял задание в работу.", false)
                        sound.playIncoming(true)
                        onIncomingAlert?.invoke("📋 Контракт принят", "${pkt.senderCall} взял: ${q.title}", true)
                    }
                    if (!q.isMultiUser && q.state == 0) {
                        q.state = 3
                    }
                    saveQuests()
                }
            }
            "QUEST_REVIEW" -> {
                val qid = pkt.extra.substringBefore("|").trim()
                val q = quests.firstOrNull { it.id == qid }
                if (q != null && (isToMe || q.issuerPubHex.equals(nostr.pubKeyHex, true) || pkt.isAdminSigned)) {
                    q.pendingReviewerPubHex = authorPub
                    q.pendingReviewerCall = pkt.senderCall
                    saveQuests()
                    onIncomingAlert?.invoke("📋 Сдача задания: ${pkt.title}", "Исполнитель ${pkt.senderCall} просит принять работу. Подтвердите во вкладке ЗАДАЧИ.", true)
                }
            }
            "QUEST_APPROVED" -> {
                val parts = pkt.extra.split("|")
                val qid = parts.getOrElse(0) { "" }.trim()
                val targetPk = parts.getOrElse(1) { "" }.trim()
                if (isToMe || targetPk.equals(nostr.pubKeyHex, true) || quests.any { it.id == qid && it.state == 1 }) {
                    completeQuest(qid, "Принято заказчиком")
                    onWorldUpdated?.invoke()
                }
            }
            "QUEST_REJECTED" -> {
                val qid = pkt.extra.substringBefore("|").trim()
                if (isToMe || quests.any { it.id == qid && it.state == 1 }) {
                    onToast?.invoke("Заказчик отклонил сдачу задания (${pkt.title})")
                }
            }
            "QUEST_DONE" -> {
                if (isToMe) {
                    val q = quests.firstOrNull { it.id == pkt.extra }
                    if (q != null && !q.isMultiUser && q.state != 2) {
                        q.state = 2
                        saveQuests()
                    }
                    val reason = pkt.text.ifEmpty { "Условия выполнены" }
                    addNewsLocal("КОНТРАКТЫ", "✅ Выполнен контракт: ${pkt.title}", "Исполнитель ${pkt.senderCall} сдал задание ($reason).", false)
                    sound.playIncoming(true)
                    onIncomingAlert?.invoke("✅ Задание сдано: ${pkt.title}", "Исполнитель: ${pkt.senderCall} ($reason)", true)
                }
            }
            "QUEST_CANCEL" -> {
                val q = quests.firstOrNull { it.id == pkt.extra }
                if (q != null && (q.issuerPubHex.equals(authorPub, true) || pkt.isAdminSigned)) {
                    q.state = 3
                    pins.removeAll { it.id == "quest_${q.id}" }
                    savePins()
                    saveQuests()
                    addNewsLocal("КОНТРАКТЫ", "❌ Контракт отменён: ${q.title}", "Заказчик ${pkt.senderCall} отменил задание.", false)
                }
            }
            "QUEST_DROP" -> {
                if (isToMe) {
                    val q = quests.firstOrNull { it.id == pkt.extra }
                    if (q != null) {
                        if (!q.isMultiUser && q.state == 3) {
                            q.state = 0
                            saveQuests()
                        }
                        addNewsLocal("КОНТРАКТЫ", "↩ Отказ от контракта: ${q.title}", "Исполнитель ${pkt.senderCall} отказался от выполнения.", false)
                    }
                }
            }
            "NEWS" -> {
                addNewsLocal(pkt.senderCall, pkt.title, pkt.text, pkt.isAdminSigned)
                sound.playIncoming(pkt.isAdminSigned)
                onIncomingAlert?.invoke(pkt.title.ifEmpty { "Сводка Зоны" }, pkt.text, true)
            }
            "GAME_OPEN" -> {
                nostr.onGameManifestSeen(pkt, authorPub)
                if (nostr.hasActiveGame() && pkt.isAdminSigned) {
                    nostr.gameExpiresAtMs = pkt.extra.toLongOrNull() ?: 0L
                    nostr.gameOwnerPubHex = authorPub
                }
            }
            "GAME_STOP" -> {
                nostr.onGameManifestSeen(pkt, authorPub)
                if (nostr.hasActiveGame() && (pkt.isAdminSigned || authorPub.equals(nostr.gameOwnerPubHex, true))) {
                    onIncomingAlert?.invoke("⏹ СТОП-ИГРА", "Организатор завершил игровую сессию.", true)
                    leaveGameCleanup()
                }
            }
            "EMISSION" -> {
                if (pkt.isAdminSigned) {
                    val ageMs = System.currentTimeMillis() - pkt.timestampMs
                    if (ageMs > 120_000L) return
                    val ph = EmissionPhase.fromCode(pkt.extra.toIntOrNull() ?: 0)
                    val totalSec = pkt.amount.coerceAtLeast(15)
                    val elapsedSec = (ageMs.coerceAtLeast(0L) / 1000L).toInt()
                    val remSec = (totalSec - elapsedSec).coerceAtLeast(0)
                    if (ph == EmissionPhase.CALM || ph == EmissionPhase.ENDED) {
                        setEmissionState(ph, remSec.coerceAtLeast(10), announce = false)
                    } else if (remSec > 0) {
                        setEmissionState(ph, remSec, announce = false)
                    }
                }
            }
            "TX" -> {
                if (isToMe && pkt.amount > 0) {
                    val ageMs = System.currentTimeMillis() - pkt.timestampMs
                    if (ageMs > 180_000L || cancelledTxIds.contains(pkt.id)) return
                    dispatchPacket(
                        ZonePacket(type = "TX_ACK", senderCall = myCallsign, recipient = authorPub.uppercase(Locale.US), extra = pkt.id)
                    )
                    if (walletLog.none { it.id == pkt.id }) {
                        pocketBalanceRu += pkt.amount
                        walletLog.add(0, WalletTx(pkt.id, nowTime(), pkt.senderCall, pkt.amount, pkt.text.ifEmpty { "Входящий перевод" }))
                        saveWalletLog()
                        saveBalances()
                        sound.playMoneyTransfer()
                        onIncomingAlert?.invoke("💰 Получено ${pkt.amount} RU", "От: ${pkt.senderCall} (${pkt.text})", true)
                    }
                }
            }
            "TX_CANCEL" -> {
                if (isToMe && pkt.extra.isNotEmpty()) {
                    cancelledTxIds.add(pkt.extra)
                }
            }
            "TX_ACK" -> {
                if (isToMe && pkt.extra.isNotEmpty()) {
                    val idx = pendingTransfers.indexOfFirst { it.pkt.id == pkt.extra }
                    if (idx >= 0) {
                        val done = pendingTransfers.removeAt(idx)
                        recordWalletTx(done.targetCall, 0, "✅ Доставлено (${done.amountRu} RU)")
                        sound.playMoneyTransfer()
                        onToast?.invoke("✅ Перевод ${done.amountRu} RU доставлен для ${done.targetCall}")
                    }
                }
            }
            "ROB_REQ" -> {
                if (isToMe && activeHack == null) {
                    activeHack = ActiveHackSession(pkt.extra, false, pkt.senderCall, authorPub, ZoneConfig.HACK_DURATION_SEC)
                    sound.playHackAlarm()
                    onIncomingAlert?.invoke("⚠️ ПОПЫТКА ВЗЛОМА КПК!", "Сталкер ${pkt.senderCall} пытается скачать средства! Нажмите СБРОС в Кошельке!", true)
                }
            }
            "ROB_ABORT" -> {
                if (isToMe && activeHack?.sessionId == pkt.extra) {
                    activeHack = null
                    onToast?.invoke("Цель разорвала соединение — взлом сорван!")
                }
            }
            "ROB_PAY" -> {
                if (isToMe && pkt.amount > 0 && walletLog.none { it.id == pkt.id }) {
                    pocketBalanceRu += pkt.amount
                    walletLog.add(0, WalletTx(pkt.id, nowTime(), pkt.senderCall, pkt.amount, "Добыча (взлом КПК)"))
                    saveWalletLog()
                    saveBalances()
                    addRankPoints(15)
                    sound.playMoneyTransfer()
                    onIncomingAlert?.invoke("⚡ ВЗЛОМ УСПЕШЕН!", "Скачано ${pkt.amount} RU у ${pkt.senderCall}", true)
                }
            }
            "WIKI" -> {
                if (pkt.isAdminSigned && wikiEntries.none { it.id == pkt.id }) {
                    val p = pkt.extra.split("|")
                    wikiEntries.add(0, WikiEntry(pkt.id, p.getOrElse(0) { "Зона" }, pkt.title, p.getOrElse(1) { "Инфо" }, p.getOrElse(2) { "" }, pkt.text))
                    saveWiki()
                }
            }
            "MSG_DEL" -> {
                if (pkt.isAdminSigned && pkt.extra.isNotEmpty()) {
                    if (chatHistory.removeAll { it.id == pkt.extra }) saveChat()
                }
            }
            "QUEST_DEL" -> {
                if (pkt.isAdminSigned && pkt.extra.isNotEmpty()) {
                    deletedQuestIds.add(pkt.extra)
                    quests.removeAll { it.id == pkt.extra }
                    pins.removeAll { it.id == "quest_${pkt.extra}" }
                    savePins()
                    saveQuests()
                }
            }
            "BAN_ADD" -> {
                val target = pkt.recipient.trim().lowercase(Locale.US)
                if (pkt.isAdminSigned && target.length == 64 && !nostr.isMasterAdminPubKey(target)) {
                    nostr.banPubKey(target)
                    purgeUserContent(target)
                    if (target == nostr.pubKeyHex) {
                        onIncomingAlert?.invoke("🚫 ДОСТУП ОГРАНИЧЕН", "Штаб заблокировал ваш сигнал в общей сети: ${pkt.text}", true)
                    }
                }
            }
            "BAN_DEL" -> {
                val target = pkt.recipient.trim().lowercase(Locale.US)
                if (pkt.isAdminSigned && target.length == 64) {
                    nostr.unbanPubKey(target)
                }
            }
            "MOD_ADD" -> {
                val target = pkt.recipient.trim().lowercase(Locale.US)
                if (pkt.isAdminSigned && target.length == 64) {
                    val wasAdmin = nostr.isAdminPubKey(target)
                    nostr.grantModeratorRole(target)
                    if (!wasAdmin && target == nostr.pubKeyHex) {
                        onIncomingAlert?.invoke("⭐ ПРАВА ШТАБА", "Вам назначены права администратора КПК!", true)
                    }
                }
            }
            "MOD_DEL" -> {
                val target = pkt.recipient.trim().lowercase(Locale.US)
                if (nostr.isMasterAdminPubKey(authorPub) && target.length == 64) {
                    nostr.revokeModeratorRole(target)
                }
            }
        }
        saveContacts()
        onWorldUpdated?.invoke()
    }
        
    fun addNewsLocal(author: String, title: String, body: String, isAdmin: Boolean) {
        newsFeed.add(0, ZoneNewsItem(UUID.randomUUID().toString(), nowTime(), author, title, body, isAdmin))
        if (newsFeed.size > 100) newsFeed.removeAt(newsFeed.lastIndex)
        saveNews()
    }

    private fun recordWalletTx(peer: String, deltaRu: Int, reason: String) {
        walletLog.add(0, WalletTx(UUID.randomUUID().toString(), nowTime(), peer, deltaRu, reason))
        if (walletLog.size > 100) walletLog.removeAt(walletLog.lastIndex)
        saveWalletLog()
    }

    private fun saveBalances() {
        prefs.edit().putInt("pocket_ru", pocketBalanceRu).putInt("stash_ru", stashBalanceRu).apply()
    }

    fun saveContacts() {
        val arr = JSONArray()
        for (c in contacts.values) {
            arr.put(JSONObject().apply {
                put("pk", c.pubHex); put("c", c.callsign); put("f", c.factionId); put("st", c.statusId)
                put("rk", c.rankPoints); put("seen", c.lastSeenMs); put("unr", c.unreadCount); put("hk", c.lastHackedByMeMs)
                if (c.lat != null && c.lon != null) { put("lat", c.lat); put("lon", c.lon) }
            })
        }
        prefs.edit().putString("contacts_json", arr.toString()).apply()
    }

    private fun voiceFileFor(msgId: String): File {
        val safe = msgId.replace("[^A-Za-z0-9_-]".toRegex(), "_")
        return File(voiceCacheDir, "$safe.b64")
    }

    private fun saveChat() {
        val recent = chatHistory.takeLast(200)
        val keepIds = recent.mapTo(HashSet()) { it.id }
        val arr = JSONArray()
        for (m in recent) {
            var hasVoiceFile = false
            if (m.voiceB64.isNotEmpty()) {
                try {
                    val vf = voiceFileFor(m.id)
                    if (!vf.exists()) vf.writeText(m.voiceB64)
                    hasVoiceFile = true
                } catch (_: Exception) { }
            }
            arr.put(JSONObject().apply {
                put("id", m.id); put("t", m.timeStr); put("c", m.senderCall); put("pk", m.senderPubHex)
                put("f", m.factionId); put("to", m.recipient); put("rm", m.room); put("m", m.text); put("out", m.isOutgoing)
                put("adm", m.isAdmin); put("ic", m.inviteRoomCode); put("ia", m.inviteRoomAlias)
                put("vf", hasVoiceFile); put("vs", m.voiceSec)
                if (m.lat != null && m.lon != null) { put("lat", m.lat); put("lon", m.lon) }
            })
        }
        prefs.edit()
            .putString("chat_json", arr.toString())
            .putString("cleared_rooms", JSONObject(clearedRoomBeforeMs.mapValues { it.value }).toString())
            .putString("cleared_dms", JSONObject(clearedDmBeforeMs.mapValues { it.value }).toString())
            .apply()
        try {
            voiceCacheDir.listFiles()?.forEach { f ->
                val idPart = f.name.removeSuffix(".b64")
                if (idPart !in keepIds) f.delete()
            }
        } catch (_: Exception) { }
    }

    private fun saveNews() {
        val arr = JSONArray()
        for (n in newsFeed.take(80)) {
            arr.put(JSONObject().apply {
                put("id", n.id); put("t", n.timeStr); put("a", n.author); put("tt", n.title); put("b", n.body); put("adm", n.isAdminEvent)
            })
        }
        prefs.edit().putString("news_json", arr.toString()).apply()
    }

    private fun savePins() {
        val arr = JSONArray()
        for (p in pins.take(150)) {
            arr.put(JSONObject().apply {
                put("id", p.id)
                put("tp", p.type.code)
                put("tt", p.title)
                put("d", p.description)
                put("lat", p.lat)
                put("lon", p.lon)
                put("rad", p.radiusM)
                put("a", p.authorCall)
                put("apk", p.authorPubHex)
                put("adm", p.isOfficial)
                put("exp", p.expiresAtMs)
                put("rm", p.room)
            })
        }
        prefs.edit()
            .putString("pins_json", arr.toString())
            .putString("del_pins", deletedPinIds.toList().takeLast(300).joinToString(","))
            .apply()
    }

    private fun saveQuests() {
        val arr = JSONArray()
        for (q in quests.take(80)) {
            arr.put(JSONObject().apply {
                put("id", q.id); put("tt", q.title); put("d", q.description); put("ic", q.issuerCall); put("ipk", q.issuerPubHex)
                if (q.targetLat != null && q.targetLon != null) { put("lat", q.targetLat); put("lon", q.targetLon) }
                put("rad", q.radiusM); put("sc", q.secretCode); put("ru", q.rewardRu); put("xp", q.rewardXp)
                put("adm", q.isOfficial); put("mu", q.isMultiUser); put("exp", q.expiresAtMs); put("st", q.state)
                put("revpk", q.pendingReviewerPubHex); put("revc", q.pendingReviewerCall)
            })
        }
        prefs.edit().putString("quests_json", arr.toString()).apply()
    }

    private fun saveWalletLog() {
        val arr = JSONArray()
        for (w in walletLog.take(80)) {
            arr.put(JSONObject().apply {
                put("id", w.id); put("t", w.timeStr); put("p", w.peerCall); put("a", w.amountRu); put("r", w.reason)
            })
        }
        prefs.edit()
            .putString("wallet_json", arr.toString())
            .putString("del_quests", deletedQuestIds.toList().takeLast(300).joinToString(","))
            .apply()
    }

    private fun saveWiki() {
        val custom = wikiEntries.filter { e -> ZoneWiki.DEFAULT_ENTRIES.none { it.id == e.id } }
        val arr = JSONArray()
        for (w in custom) {
            arr.put(JSONObject().apply {
                put("id", w.id); put("cat", w.category); put("tt", w.title); put("dg", w.dangerLevel); put("sm", w.summary); put("dt", w.details)
            })
        }
        prefs.edit().putString("wiki_custom_json", arr.toString()).apply()
    }

    private fun loadAllState() {
        try {
            JSONArray(prefs.getString("contacts_json", "[]") ?: "[]").let { arr ->
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    val pk = o.getString("pk")
                    contacts[pk] = StalkerContact(
                        pk, o.getString("c"), o.optInt("f"), o.optInt("st"), o.optInt("rk"),
                        if (o.has("lat")) o.optDouble("lat") else null, if (o.has("lon")) o.optDouble("lon") else null,
                        o.optLong("seen"), o.optInt("unr"), o.optLong("hk")
                    )
                }
            }
        } catch (_: Exception) { }

        try {
            JSONArray(prefs.getString("chat_json", "[]") ?: "[]").let { arr ->
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    val id = o.getString("id")
                    val vb = if (o.optBoolean("vf", false)) {
                        try { voiceFileFor(id).takeIf { it.exists() }?.readText() ?: "" } catch (_: Exception) { "" }
                    } else {
                        o.optString("vb")
                    }
                    chatHistory.add(
                        ChatEntry(
                            id, o.getString("t"), o.getString("c"), o.optString("pk"),
                            o.optInt("f"), o.optString("to", "ALL"), o.optString("rm", "ZONE-PUBLIC"),
                            o.getString("m"), o.optBoolean("out"),
                            if (o.has("lat")) o.optDouble("lat") else null,
                            if (o.has("lon")) o.optDouble("lon") else null,
                            o.optBoolean("adm"), o.optString("ic"), o.optString("ia"),
                            vb, o.optInt("vs")
                        )
                    )
                }
            }
        } catch (_: Exception) { }

        try {
            JSONArray(prefs.getString("news_json", "[]") ?: "[]").let { arr ->
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    newsFeed.add(ZoneNewsItem(o.getString("id"), o.getString("t"), o.getString("a"), o.getString("tt"), o.getString("b"), o.optBoolean("adm")))
                }
            }
        } catch (_: Exception) { }

        try {
            prefs.getString("del_pins", "")
                ?.split(",")
                ?.filter { it.isNotEmpty() }
                ?.let { deletedPinIds.addAll(it) }
            prefs.getString("del_quests", "")?.split(",")?.filter { it.isNotEmpty() }?.let { deletedQuestIds.addAll(it) }
            try {
                val cr = JSONObject(prefs.getString("cleared_rooms", "{}") ?: "{}")
                cr.keys().forEach { k -> clearedRoomBeforeMs[k] = cr.optLong(k, 0L) }
                val cd = JSONObject(prefs.getString("cleared_dms", "{}") ?: "{}")
                cd.keys().forEach { k -> clearedDmBeforeMs[k] = cd.optLong(k, 0L) }
            } catch (_: Exception) { }
            JSONArray(prefs.getString("pins_json", "[]") ?: "[]").let { arr ->
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    val exp = o.optLong("exp", 0L)
                    if (exp == 0L || System.currentTimeMillis() < exp) {
                        pins.add(
                            ZonePin(
                                id = o.getString("id"),
                                type = MapPinType.fromCode(o.getString("tp")),
                                title = o.getString("tt"),
                                description = o.optString("d"),
                                lat = o.getDouble("lat"),
                                lon = o.getDouble("lon"),
                                radiusM = o.optInt("rad", 40),
                                authorCall = o.optString("a"),
                                authorPubHex = o.optString("apk"),
                                isOfficial = o.optBoolean("adm"),
                                expiresAtMs = exp,
                                room = o.optString("rm", "GAME_MAIN")
                            )
                        )
                    }
                }
            }
        } catch (_: Exception) { }
        try {
            JSONArray(prefs.getString("quests_json", "[]") ?: "[]").let { arr ->
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    quests.add(ZoneQuest(o.getString("id"), o.getString("tt"), o.optString("d"), o.optString("ic"), o.optString("ipk"), if (o.has("lat")) o.optDouble("lat") else null, if (o.has("lon")) o.optDouble("lon") else null, o.optInt("rad", 45), o.optString("sc"), o.optInt("ru"), o.optInt("xp", 100), o.optBoolean("adm"), o.optBoolean("mu"), o.optLong("exp"), o.optInt("st"), o.optString("revpk"), o.optString("revc")))
                }
            }
        } catch (_: Exception) { }

        try {
            JSONArray(prefs.getString("wallet_json", "[]") ?: "[]").let { arr ->
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    walletLog.add(WalletTx(o.getString("id"), o.getString("t"), o.getString("p"), o.getInt("a"), o.getString("r")))
                }
            }
        } catch (_: Exception) { }

        try {
            JSONArray(prefs.getString("wiki_custom_json", "[]") ?: "[]").let { arr ->
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    wikiEntries.add(0, WikiEntry(o.getString("id"), o.getString("cat"), o.getString("tt"), o.optString("dg"), o.optString("sm"), o.optString("dt")))
                }
            }
        } catch (_: Exception) { }
    }
}
