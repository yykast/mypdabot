package com.example.stalkerpda

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

class TelegramBotBridge(
    private val context: Context,
    private val nostr: NostrZoneClient
) {
    private val running = AtomicBoolean(false)
    private val startedAtMs = System.currentTimeMillis()
    private val forwardedCount = AtomicInteger(0)

    private var lastUpdateId: Long = 0L
    private var lastPingSentMs: Long = 0L
    private var conflictBackoffUntilMs: Long = 0L
    private var webhookCleared = false
    @Volatile private var lastErrorText: String = ""

    private val activePeers = ConcurrentHashMap<String, Long>()
    private val inFlightTgMsgIds = ConcurrentHashMap<String, Long>()
    private val deliveredTgMsgIds = ConcurrentHashMap<String, Long>()
    private val pendingTgDeleteMap = ConcurrentHashMap<String, Long>()
    private val recentSysEvents = ConcurrentHashMap<String, Long>()
    @Volatile private var netFailStreak: Int = 0

    var onMessageFromTelegram: ((formattedCall: String, text: String, tgMsgId: Long) -> Unit)? = null
    var onBridgeStateChanged: (() -> Unit)? = null

    var isBridgeAllowed: Boolean
        get() = context.getSharedPreferences("stalker_pda_prefs", Context.MODE_PRIVATE)
            .getBoolean("tg_bridge_enabled", true)
        set(v) {
            context.getSharedPreferences("stalker_pda_prefs", Context.MODE_PRIVATE)
                .edit().putBoolean("tg_bridge_enabled", v).apply()
            onBridgeStateChanged?.invoke()
        }

    fun isConfigured(): Boolean = ZoneConfig.TG_BOT_TOKEN.trim().isNotEmpty()

    fun isLeader(): Boolean {
        if (!isConfigured() || !isBridgeAllowed || !nostr.isConnected) return false
        val now = System.currentTimeMillis()
        if (now - startedAtMs < 6_000L) return false
        if (now < conflictBackoffUntilMs || netFailStreak >= 2) return false

        activePeers.entries.removeIf { now - it.value > 18_000L }
        val myPub = nostr.pubKeyHex.trim().lowercase(Locale.US)
        if (myPub.length != 64) return false
        activePeers[myPub] = now

        val adminPeers = activePeers.keys.filter { nostr.isAdminPubKey(it) }
        val leaderPub = if (adminPeers.isNotEmpty()) {
            adminPeers.minOrNull()
        } else {
            activePeers.keys.minOrNull()
        } ?: return false

        return leaderPub.equals(myPub, ignoreCase = true)
    }

    fun statusLabel(): String = when {
        !isConfigured() -> "Не настроен токен"
        !isBridgeAllowed -> "Отключён вручную"
        !nostr.isConnected -> "Ожидание сети"
        lastErrorText.isNotEmpty() -> "🔴 $lastErrorText"
        isLeader() -> "🟢 ВЕДУЩИЙ ШЛЮЗ (${forwardedCount.get()})"
        else -> "🟡 РЕЗЕРВ (в рое: ${activePeers.size})"
    }

    fun onHeartbeatReceived(peerPubHex: String) {
        val clean = peerPubHex.trim().lowercase(Locale.US)
        if (clean.length == 64) {
            activePeers[clean] = System.currentTimeMillis()
        }
    }

    fun trackEchoDelete(pktId: String, tgMsgId: Long) {
        if (tgMsgId > 0L) {
            pendingTgDeleteMap[pktId] = tgMsgId
        }
    }

    fun start() {
        if (!running.compareAndSet(false, true)) return
        Thread {
            while (running.get()) {
                try {
                    if (!isConfigured() || !isBridgeAllowed || !nostr.isConnected) {
                        Thread.sleep(2000L)
                        continue
                    }
                    val now = System.currentTimeMillis()
                    if (now - lastPingSentMs >= 8_000L) {
                        lastPingSentMs = now
                        activePeers[nostr.pubKeyHex.lowercase(Locale.US)] = now
                        nostr.publishPacket(
                            ZonePacket(
                                type = "TG_PING",
                                senderCall = "BRIDGE",
                                room = NostrZoneClient.PUBLIC_ROOM
                            )
                        )
                        onBridgeStateChanged?.invoke()
                    }
                    if (isLeader()) {
                        if (!webhookCleared) {
                            clearWebhookOnce()
                        }
                        pollTelegramUpdates()
                    } else {
                        if (netFailStreak > 0) netFailStreak = 0
                        Thread.sleep(2000L)
                    }
                } catch (e: Exception) {
                    val isExpectedReset = e is java.net.SocketTimeoutException ||
                        e is java.net.SocketException ||
                        e is java.io.EOFException
                    if (!isExpectedReset) {
                        lastErrorText = e.javaClass.simpleName
                        onBridgeStateChanged?.invoke()
                    }
                    try {
                        Thread.sleep(if (isExpectedReset) 700L else 2500L)
                    } catch (_: Exception) {
                        break
                    }
                }
            }
        }.start()
    }

    fun stop() {
        running.set(false)
    }

    private fun apiBase(): String {
        val base = ZoneConfig.TG_API_MIRROR.trim().trimEnd('/').ifEmpty {
            "https://api." + "telegram.org"
        }
        return "$base/bot" + ZoneConfig.TG_BOT_TOKEN.trim()
    }

    private fun clearWebhookOnce() {
        try {
            val conn = (URL("${apiBase()}/deleteWebhook").openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 8_000
                readTimeout = 8_000
            }
            if (conn.responseCode == 200) webhookCleared = true
            conn.disconnect()
        } catch (_: Exception) { }
    }
    fun forwardPacketToTelegram(pkt: ZonePacket) {
        if (!isLeader() || ZoneConfig.TG_CHAT_ID == 0L) return
        val now = System.currentTimeMillis()
        if (deliveredTgMsgIds.containsKey(pkt.id)) return
        if (inFlightTgMsgIds.putIfAbsent(pkt.id, now) != null) return

        if (pkt.type == "EMISSION" || pkt.type == "NEWS") {
            val sysKey = "${pkt.type}:${pkt.extra}:${pkt.title}"
            val prev = recentSysEvents.put(sysKey, now)
            if (prev != null && now - prev < 45_000L) {
                inFlightTgMsgIds.remove(pkt.id)
                return
            }
            recentSysEvents.entries.removeIf { now - it.value > 120_000L }
        }

        if (deliveredTgMsgIds.size > 600) {
            deliveredTgMsgIds.entries.removeIf { now - it.value > 3_600_000L }
        }
        if (inFlightTgMsgIds.size > 200) {
            inFlightTgMsgIds.entries.removeIf { now - it.value > 120_000L }
        }

        val isTgRelay = pkt.senderCall.startsWith("TG:")
        val fac = Faction.fromId(pkt.factionId).title
        val adm = if (pkt.isAdminSigned && !isTgRelay) " [ШТАБ]" else ""
        val formatted = when (pkt.type) {
            "MSG" -> if (pkt.recipient == "ALL" && pkt.room.equals(NostrZoneClient.PUBLIC_ROOM, true)) {
                "📡 <b>${esc(pkt.senderCall)}</b> [${esc(fac)}]$adm:\n${esc(pkt.text)}"
            } else null
            "GPS" -> if (pkt.recipient == "ALL" && pkt.room.equals(NostrZoneClient.PUBLIC_ROOM, true)) {
                val mapLink = if (pkt.lat != null && pkt.lon != null) {
                    val u = "https" + "://yandex.ru/maps/?pt=${pkt.lon},${pkt.lat}&z=16"
                    "\n🗺 <a href=\"$u\">${String.format(Locale.US, "%.5f, %.5f", pkt.lat, pkt.lon)}</a>"
                } else ""
                "📍 <b>Маяк от ${esc(pkt.senderCall)}</b> [${esc(fac)}]: ${esc(pkt.text)}$mapLink"
            } else null
            "STATUS" -> if (pkt.statusId == StalkerStatus.SOS.id) {
                val mapLink = if (pkt.lat != null && pkt.lon != null) {
                    val u = "https" + "://yandex.ru/maps/?pt=${pkt.lon},${pkt.lat}&z=16"
                    "\n🗺 <a href=\"$u\">Координаты SOS</a>"
                } else ""
                "🆘 <b>СИГНАЛ SOS!</b> Сталкер <b>${esc(pkt.senderCall)}</b> [${esc(fac)}] просит помощи!$mapLink"
            } else null
            "NEWS" -> "📰 <b>СВОДКА ЗОНЫ — ${esc(pkt.title)}</b>\n${esc(pkt.text)}"
            "EMISSION" -> "☢ <b>ВНИМАНИЕ! ${esc(pkt.title)}</b>\n${esc(pkt.text)}"
            "VOICE" -> if (pkt.recipient == "ALL" && pkt.room.equals(NostrZoneClient.PUBLIC_ROOM, true)) {
                "🎙 <b>Радиопередача (${pkt.amount} сек)</b> от <b>${esc(pkt.senderCall)}</b> [${esc(fac)}]"
            } else null
            else -> null
        }

        if (formatted == null) {
            inFlightTgMsgIds.remove(pkt.id)
            return
        }

        val isVoiceAudio = pkt.type == "VOICE" && pkt.extra.isNotEmpty()
        Thread {
            try {
                var ok = false
                for (attempt in 1..3) {
                    val sent = if (isVoiceAudio) {
                        sendTelegramVoice(ZoneConfig.TG_CHAT_ID, pkt.extra, formatted)
                    } else {
                        sendTelegramMessage(ZoneConfig.TG_CHAT_ID, formatted, withMiniAppBtn = false)
                    }
                    if (sent) {
                        ok = true
                        break
                    }
                    if (attempt < 3) {
                        try { Thread.sleep(2000L) } catch (_: Exception) { break }
                    }
                }
                if (ok) {
                    deliveredTgMsgIds[pkt.id] = System.currentTimeMillis()
                    forwardedCount.incrementAndGet()
                    onBridgeStateChanged?.invoke()

                    pendingTgDeleteMap.remove(pkt.id)?.let { origMsgId ->
                        deleteTelegramMessage(ZoneConfig.TG_CHAT_ID, origMsgId)
                    }

                    if (pkt.senderPubHex.length == 64 && !isTgRelay) {
                        nostr.publishPacket(
                            ZonePacket(
                                type = "TG_ACK",
                                senderCall = "BRIDGE",
                                recipient = pkt.senderPubHex.uppercase(Locale.US),
                                room = pkt.room,
                                extra = pkt.id
                            )
                        )
                    }
                }
            } finally {
                inFlightTgMsgIds.remove(pkt.id)
            }
        }.start()
    }

    private fun pollTelegramUpdates() {
        val url = URL("${apiBase()}/getUpdates?timeout=5&offset=${lastUpdateId + 1}")
        val conn = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 6_000
            readTimeout = 9_000
        }
        try {
            val code = conn.responseCode
            if (code == 409) {
                netFailStreak++
                conflictBackoffUntilMs = System.currentTimeMillis() + 20_000L
                lastErrorText = "Конфликт 409 (сброс вебхука)"
                webhookCleared = false
                onBridgeStateChanged?.invoke()
                return
            }
            if (code != 200) {
                netFailStreak++
                lastErrorText = "HTTP $code (проверь токен)"
                onBridgeStateChanged?.invoke()
                Thread.sleep(4000L)
                return
            }
            netFailStreak = 0
            if (lastErrorText.isNotEmpty()) {
                lastErrorText = ""
                onBridgeStateChanged?.invoke()
            }
            val body = conn.inputStream.bufferedReader(StandardCharsets.UTF_8).use { it.readText() }
            val root = JSONObject(body)
            if (!root.optBoolean("ok")) return
            val arr = root.optJSONArray("result") ?: return
            for (i in 0 until arr.length()) {
                val upd = arr.getJSONObject(i)
                val updId = upd.optLong("update_id")
                if (updId > lastUpdateId) lastUpdateId = updId
                val msg = upd.optJSONObject("message") ?: continue
                handleIncomingTgMessage(msg)
            }
        } catch (e: Exception) {
            netFailStreak++
            throw e
        } finally {
            conn.disconnect()
        }
    }

    private fun extractReplyTarget(replyText: String): String {
        val firstLine = replyText.lineSequence().firstOrNull()?.trim().orEmpty()
        if (firstLine.isEmpty()) return ""
        val cleaned = firstLine
            .removePrefix("📡 ")
            .removePrefix("📍 ")
            .removePrefix("🆘 ")
            .removePrefix("🎙 ")
            .substringBefore("[")
            .substringBefore(":")
            .trim()
        return if (cleaned.contains(">")) cleaned.substringBefore(">").trim() else cleaned
    }

    private fun handleIncomingTgMessage(msg: JSONObject) {
        val chat = msg.optJSONObject("chat") ?: return
        val chatId = chat.optLong("id")
        val chatType = chat.optString("type")
        val from = msg.optJSONObject("from") ?: return
        if (from.optBoolean("is_bot")) return
        val senderName = from.optString("first_name").ifBlank { from.optString("username", "TG") }
        val tgTag = (from.optLong("id") % 10000L).toString().padStart(4, '0')
        val text = msg.optString("text").trim()
        if (text.isEmpty()) return

        val myBotId = ZoneConfig.TG_BOT_TOKEN.substringBefore(":").toLongOrNull() ?: 0L
        val replyTo = msg.optJSONObject("reply_to_message")
        val replyFrom = replyTo?.optJSONObject("from")
        val isReplyToOurBot = replyFrom != null && (
            (myBotId != 0L && replyFrom.optLong("id") == myBotId) ||
            replyFrom.optString("username").equals("myPDAbot", ignoreCase = true)
        )

        if (chatType == "private") {
            val welcome = "☢ <b>ТЕРМИНАЛ КПК СТАЛКЕРА</b>\nID этого чата: <code>$chatId</code>\n\n" +
                "• Общий эфир работает в группе: https://t.me" +
                "• Запустить веб-терминал КПК можно по кнопке ниже."
            sendTelegramMessage(chatId, welcome, withMiniAppBtn = true, withChatBtn = false)
            return
        }

        if (ZoneConfig.TG_CHAT_ID != 0L && chatId != ZoneConfig.TG_CHAT_ID) {
            val isDirectCall = text.startsWith("/start") || text.startsWith("/app") ||
                text.startsWith("/pda") || isReplyToOurBot
            if (isDirectCall) {
                val promo = "☢ <b>ТЕРМИНАЛ КПК СТАЛКЕРА</b>\n" +
                    "Шлюз рации работает только в официальном чате проекта.\n\n" +
                    "Присоединяйтесь к эфиру и открывайте КПК по кнопкам ниже:"
                sendTelegramMessage(chatId, promo, withMiniAppBtn = true, withChatBtn = true)
            }
            leaveTelegramChat(chatId)
            return
        }

        if (text.startsWith("/status", ignoreCase = true)) {
            val upMin = ((System.currentTimeMillis() - startedAtMs) / 60_000L).coerceAtLeast(0L)
            val role = if (isLeader()) "🟢 ВЕДУЩИЙ ШЛЮЗ" else "🟡 РЕЗЕРВ"
            val adminTag = if (nostr.isLocalUserAdmin()) " [ШТАБ]" else ""
            val errLine = if (lastErrorText.isNotEmpty()) "\n⚠️ Ошибка: <code>${esc(lastErrorText)}</code>" else ""
            val diag = "📡 <b>СТАТУС ШЛЮЗА КПК</b>\n" +
                "• Роль: <b>$role</b>$adminTag\n" +
                "• ID узла: <code>${nostr.pubKeyHex.take(12)}...</code>\n" +
                "• Релеев Nostr: <b>${nostr.connectedRelayCount}</b>\n" +
                "• Узлов в рое: <b>${activePeers.size}</b>\n" +
                "• Переслано в TG: <b>${forwardedCount.get()}</b>\n" +
                "• Аптайм: <b>${upMin} мин</b>$errLine"
            sendTelegramMessage(chatId, diag, withMiniAppBtn = false)
            return
        }

        val pdaText = when {
            text.startsWith("/pda ", ignoreCase = true) -> text.substring(5).trim()
            text.startsWith("/pda@myPDAbot ", ignoreCase = true) -> text.substring(14).trim()
            isReplyToOurBot -> text
            else -> ""
        }
        if (pdaText.isNotEmpty()) {
            val replyTarget = if (isReplyToOurBot) extractReplyTarget(replyTo?.optString("text").orEmpty()) else ""
            val header = if (replyTarget.isNotEmpty()) "TG:$senderName #$tgTag > $replyTarget" else "TG:$senderName #$tgTag"
            onMessageFromTelegram?.invoke(header, pdaText.take(280), msg.optLong("message_id"))
        }
    }

    private fun leaveTelegramChat(chatId: Long) {
        try {
            val url = URL("${apiBase()}/leaveChat")
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
                doOutput = true
                connectTimeout = 6_000
                readTimeout = 6_000
            }
            val payload = JSONObject().put("chat_id", chatId)
            OutputStreamWriter(conn.outputStream, StandardCharsets.UTF_8).use { it.write(payload.toString()) }
            conn.responseCode
            conn.disconnect()
        } catch (_: Exception) { }
    }

    private fun deleteTelegramMessage(chatId: Long, messageId: Long) {
        try {
            val url = URL("${apiBase()}/deleteMessage")
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
                doOutput = true
                connectTimeout = 6_000
                readTimeout = 6_000
            }
            val payload = JSONObject().apply {
                put("chat_id", chatId)
                put("message_id", messageId)
            }
            OutputStreamWriter(conn.outputStream, StandardCharsets.UTF_8).use { it.write(payload.toString()) }
            conn.responseCode
            conn.disconnect()
        } catch (_: Exception) { }
    }

    fun sendTelegramVoice(chatId: Long, voiceBase64: String, captionHtml: String): Boolean {
        return try {
            val clean = voiceBase64.trim()
            val audioBytes = android.util.Base64.decode(clean, android.util.Base64.DEFAULT)
            if (audioBytes.isEmpty()) return false

            val (ext, mime) = when {
                audioBytes.size >= 4 && audioBytes[0] == 0x52.toByte() && audioBytes[1] == 0x49.toByte() -> "wav" to "audio/wav"
                audioBytes.size >= 4 && audioBytes[0] == 0x4F.toByte() && audioBytes[1] == 0x67.toByte() -> "ogg" to "audio/ogg"
                audioBytes.size >= 2 && audioBytes[0] == 0x1A.toByte() && audioBytes[1] == 0x45.toByte() -> "webm" to "audio/webm"
                else -> "m4a" to "audio/mp4"
            }

            val boundary = "----StalkerPdaBoundary${System.currentTimeMillis()}"
            val url = URL("${apiBase()}/sendAudio")
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
                doOutput = true
                connectTimeout = 12_000
                readTimeout = 15_000
            }

            conn.outputStream.use { out ->
                fun writeField(name: String, value: String) {
                    val part = "--$boundary\r\nContent-Disposition: form-data; name=\"$name\"\r\n\r\n$value\r\n"
                    out.write(part.toByteArray(StandardCharsets.UTF_8))
                }
                writeField("chat_id", chatId.toString())
                writeField("caption", captionHtml)
                writeField("parse_mode", "HTML")
                writeField("title", "Радиоперехват КПК")

                val fileHeader = "--$boundary\r\n" +
                    "Content-Disposition: form-data; name=\"audio\"; filename=\"radio_${System.currentTimeMillis()}.$ext\"\r\n" +
                    "Content-Type: $mime\r\n\r\n"
                out.write(fileHeader.toByteArray(StandardCharsets.UTF_8))
                out.write(audioBytes)
                out.write("\r\n--$boundary--\r\n".toByteArray(StandardCharsets.UTF_8))
                out.flush()
            }

            val respCode = conn.responseCode
            conn.disconnect()
            if (respCode == 200) {
                if (lastErrorText.isNotEmpty()) {
                    lastErrorText = ""
                    onBridgeStateChanged?.invoke()
                }
                true
            } else {
                lastErrorText = "Audio HTTP $respCode"
                onBridgeStateChanged?.invoke()
                false
            }
        } catch (e: Exception) {
            lastErrorText = "Audio: ${e.javaClass.simpleName}"
            onBridgeStateChanged?.invoke()
            false
        }
    }

    fun sendTelegramMessage(chatId: Long, htmlText: String, withMiniAppBtn: Boolean, withChatBtn: Boolean = false): Boolean {
        return try {
            val url = URL("${apiBase()}/sendMessage")
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
                doOutput = true
                connectTimeout = 8_000
                readTimeout = 8_000
            }
            val appUrl = ZoneConfig.TG_MINI_APP_URL.trim()
            val payload = JSONObject().apply {
                put("chat_id", chatId)
                put("text", htmlText)
                put("parse_mode", "HTML")
                put("disable_web_page_preview", true)
                val rows = JSONArray()
                if (withMiniAppBtn && appUrl.startsWith("https")) {
                    val btn = JSONObject().apply {
                        put("text", "☢ ОТКРЫТЬ КПК (Mini App)")
                        put("web_app", JSONObject().put("url", appUrl))
                    }
                    rows.put(JSONArray().put(btn))
                }
                if (withChatBtn) {
                    val chatBtn = JSONObject().apply {
                        put("text", "💬 Чат сталкеров (#База_сталкеров)")
                        put("url", "https://t.me/stalkerbaza")
                    }
                    rows.put(JSONArray().put(chatBtn))
                }
                if (rows.length() > 0) {
                    put("reply_markup", JSONObject().put("inline_keyboard", rows))
                }
            }
            OutputStreamWriter(conn.outputStream, StandardCharsets.UTF_8).use { it.write(payload.toString()) }
            val respCode = conn.responseCode
            conn.disconnect()
            if (respCode == 200) {
                if (lastErrorText.isNotEmpty()) {
                    lastErrorText = ""
                    onBridgeStateChanged?.invoke()
                }
                true
            } else {
                lastErrorText = "Send HTTP $respCode"
                onBridgeStateChanged?.invoke()
                false
            }
        } catch (e: Exception) {
            lastErrorText = "Net: ${e.javaClass.simpleName}"
            onBridgeStateChanged?.invoke()
            false
        }
    }

    private fun esc(s: String): String =
        s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
}
