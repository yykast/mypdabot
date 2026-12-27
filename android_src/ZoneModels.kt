package com.example.stalkerpda

import org.json.JSONObject
import java.util.Locale
import java.util.UUID

object ZoneConfig {
    const val MASTER_ADMIN_PUBKEY = "fc38a15c9d583c5f83c09bb9ba334ffcb0ec85ee324418f9744475999ab71e48"
    const val STARTING_BALANCE_RU = 1000
    const val HACK_DURATION_SEC = 20
    const val HACK_LOOT_PERCENT = 35
    const val HACK_COOLDOWN_MS = 45 * 60 * 1000L
    const val TG_BOT_TOKEN = "1082393441:AAHY0aGbDKr-tJ2ZPG11jSnxAXOe11ozrEc"
    const val TG_CHAT_ID = -1001425102212L
const val TG_MINI_APP_URL = "https://yykast." + "github.io/mypdabot/"
    const val TG_API_MIRROR = "https://tg-pda-proxy." + "yy-kast.workers.dev"
    const val UPDATE_CHECK_URL = "https://yykast." + "github.io/mypdabot/version.json"

    fun appVersion(ctx: android.content.Context): String = try {
        val v = ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName ?: "4.0"
        "v$v"
    } catch (_: Exception) {
        "v4.0"
    }
}
enum class Faction(val id: Int, val title: String, val colorHex: String, val tag: String) {
    LONER(0, "Одиночки", "#CFAF70", "ОДИН"),
    DUTY(1, "Долг", "#E53935", "ДОЛГ"),
    FREEDOM(2, "Свобода", "#7CB342", "СВОБ"),
    CLEAR_SKY(3, "Чистое Небо", "#29B6F6", "ЧН"),
    ECOLOG(4, "Учёные", "#FF9800", "УЧЁН"),
    MERC(5, "Наёмники", "#5C6BC0", "НАЁМ"),
    MILITARY(6, "Военные", "#66BB6A", "ВОЕН"),
    MONOLITH(7, "Монолит", "#AB47BC", "МОНО");

    companion object {
        fun fromId(id: Int): Faction = entries.firstOrNull { it.id == id } ?: LONER
    }
}

enum class StalkerStatus(val id: Int, val label: String) {
    ONLINE(0, "🟢 В сети"),
    RAID(1, "🥾 В рейде"),
    CAMP(2, "🔥 На привале"),
    WOUNDED(3, "🩸 Ранен"),
    SOS(4, "🆘 SOS");

    companion object {
        fun fromId(id: Int): StalkerStatus = entries.firstOrNull { it.id == id } ?: ONLINE
    }
}

enum class MapPinType(val code: String, val title: String, val icon: String, val colorHex: String) {
    ANOMALY("ANOM", "Аномалия", "☢", "#FF7043"),
    STASH("STASH", "Тайник", "🎒", "#CFAF70"),
    SHELTER("SHELT", "Укрытие от Выброса", "🛡", "#4FC3F7"),
    DANGER("DANGR", "Опасность / Мутанты", "⚠️", "#EF5350"),
    BASE("BASE", "Лагерь / База", "⛺", "#81C784"),
    QUEST("QUEST", "Точка задания", "🎯", "#FFD54F");

    companion object {
        fun fromCode(code: String): MapPinType = entries.firstOrNull { it.code.equals(code, true) } ?: BASE
    }
}

enum class EmissionPhase(val code: Int, val title: String) {
    CALM(0, "Фон в норме"),
    WARNING(1, "ВНИМАНИЕ: ПРИБЛИЖАЕТСЯ ВЫБРОС"),
    ACTIVE(2, "КРИТИЧЕСКАЯ ОПАСНОСТЬ: ВЫБРОС"),
    ENDED(3, "ВЫБРОС ЗАВЕРШЁН");

    companion object {
        fun fromCode(code: Int): EmissionPhase = entries.firstOrNull { it.code == code } ?: CALM
    }
}

data class StalkerContact(
    val pubHex: String,
    var callsign: String,
    var factionId: Int = 0,
    var statusId: Int = 0,
    var rankPoints: Int = 0,
    var lat: Double? = null,
    var lon: Double? = null,
    var lastSeenMs: Long = System.currentTimeMillis(),
    var unreadCount: Int = 0,
    var lastHackedByMeMs: Long = 0L,
    val rooms: MutableSet<String> = mutableSetOf()
) {
    fun rankTitle(): String = when {
        rankPoints >= 5000 -> "Мастер"
        rankPoints >= 2000 -> "Ветеран"
        rankPoints >= 600 -> "Опытный"
        else -> "Новичок"
    }
}

data class ZonePin(
    val id: String,
    val type: MapPinType,
    val title: String,
    val description: String,
    val lat: Double,
    val lon: Double,
    val radiusM: Int = 40,
    val authorCall: String = "",
    val authorPubHex: String = "",
    val isOfficial: Boolean = false,
    val createdAtMs: Long = System.currentTimeMillis(),
    val expiresAtMs: Long = 0L
,
    val room: String = "GAME_MAIN"
)

data class ZoneQuest(
    val id: String,
    val title: String,
    val description: String,
    val issuerCall: String,
    val issuerPubHex: String,
    val targetLat: Double? = null,
    val targetLon: Double? = null,
    val radiusM: Int = 45,
    val secretCode: String = "",
    val rewardRu: Int = 0,
    val rewardXp: Int = 100,
    val isOfficial: Boolean = false,
    val isMultiUser: Boolean = false,
    val expiresAtMs: Long = 0L,
    var state: Int = 0,
    var pendingReviewerPubHex: String = "",
    var pendingReviewerCall: String = ""
)

data class ZoneNewsItem(
    val id: String,
    val timeStr: String,
    val author: String,
    val title: String,
    val body: String,
    val isAdminEvent: Boolean = false,
    val timestampMs: Long = System.currentTimeMillis()
)

data class WalletTx(
    val id: String,
    val timeStr: String,
    val peerCall: String,
    val amountRu: Int,
    val reason: String
)

data class WikiEntry(
    val id: String,
    val category: String,
    val title: String,
    val dangerLevel: String,
    val summary: String,
    val details: String
)

data class ZonePacket(
    val id: String = UUID.randomUUID().toString(),
    val timestampMs: Long = System.currentTimeMillis(),
    val type: String,
    val senderCall: String,
    val senderPubHex: String = "",
    val factionId: Int = 0,
    val statusId: Int = 0,
    val rankPoints: Int = 0,
    val recipient: String = "ALL",
    val room: String = "ZONE-PUBLIC",
    val title: String = "",
    val text: String = "",
    val lat: Double? = null,
    val lon: Double? = null,
    val radiusM: Int = 40,
    val extra: String = "",
    val amount: Int = 0,
    val rewardXp: Int = 0,
    val isAdminSigned: Boolean = false
) {
    fun toJson(): String = JSONObject().apply {
        put("id", id)
        put("ts", timestampMs)
        put("tp", type)
        put("c", senderCall)
        put("f", factionId)
        put("st", statusId)
        put("rk", rankPoints)
        put("to", recipient)
        put("rm", room)
        if (title.isNotEmpty()) put("tt", title)
        if (text.isNotEmpty()) put("m", text)
        if (lat != null && lon != null) {
            put("lat", lat)
            put("lon", lon)
        }
        put("rad", radiusM)
        if (extra.isNotEmpty()) put("ex", extra)
        if (amount != 0) put("amt", amount)
        if (rewardXp != 0) put("xp", rewardXp)
    }.toString()

    companion object {
        fun fromJson(raw: String, authorPubHex: String, isAdmin: Boolean): ZonePacket? {
            return try {
                val o = JSONObject(raw)
                val id = o.optString("id").ifEmpty { return null }
                val call = o.optString("c").trim().uppercase(Locale.US).ifEmpty { return null }
                ZonePacket(
                    id = id,
                    timestampMs = o.optLong("ts", System.currentTimeMillis()),
                    type = o.optString("tp", "MSG"),
                    senderCall = call,
                    senderPubHex = authorPubHex,
                    factionId = o.optInt("f", 0),
                    statusId = o.optInt("st", 0),
                    rankPoints = o.optInt("rk", 0),
                    recipient = o.optString("to", "ALL").trim().uppercase(Locale.US).ifEmpty { "ALL" },
                    room = o.optString("rm", "ZONE-PUBLIC").trim().uppercase(Locale.US).ifEmpty { "ZONE-PUBLIC" },
                    title = o.optString("tt", ""),
                    text = o.optString("m", ""),
                    lat = if (o.has("lat")) o.optDouble("lat") else null,
                    lon = if (o.has("lon")) o.optDouble("lon") else null,
                    radiusM = o.optInt("rad", 40),
                    extra = o.optString("ex", ""),
                    amount = o.optInt("amt", 0),
                    rewardXp = o.optInt("xp", 0),
                    isAdminSigned = isAdmin
                )
            } catch (_: Exception) {
                null
            }
        }
    }
}
