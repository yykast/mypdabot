import glob, os, re, shutil, zipfile

def find_kt(name):
    res = glob.glob(f"android_src/project/**/{name}", recursive=True)
    if not res:
        raise FileNotFoundError(f"Не найден файл {name} в android_src/project/")
    return res[0]

# 1. Заменяем TelegramBotBridge.kt на чистую заглушку без сетевого кода и deleteWebhook
p_bridge = find_kt("TelegramBotBridge.kt")
stub_bridge = '''package com.example.stalkerpda

import android.content.Context

class TelegramBotBridge(
    private val context: Context,
    private val nostr: NostrZoneClient
) {
    var onMessageFromTelegram: ((formattedCall: String, text: String, tgMsgId: Long) -> Unit)? = null
    var onBridgeStateChanged: (() -> Unit)? = null

    var isBridgeAllowed: Boolean
        get() = false
        set(_) { onBridgeStateChanged?.invoke() }

    fun isConfigured(): Boolean = false
    fun isLeader(): Boolean = false
    fun statusLabel(): String =
        if (nostr.isConnected) "☁️ Облачный шлюз (tgcloud)" else "📡 Локальный режим (Mesh / офлайн)"

    fun onHeartbeatReceived(peerPubHex: String) {}
    fun trackEchoDelete(pktId: String, tgMsgId: Long) {}
    fun forwardPacketToTelegram(pkt: ZonePacket) {}
    fun start() {}
    fun stop() {}
}
'''
with open(p_bridge, "w", encoding="utf-8") as f:
    f.write(stub_bridge)
print("✅ TelegramBotBridge.kt очищен (весь код TG-моста удалён, Mesh не затронут)")

# 2. Удаляем TG_BOT_TOKEN и TG_API_MIRROR из ZoneModels.kt (оставляем TG_MINI_APP_URL и TG_CHAT_ID)
p_models = find_kt("ZoneModels.kt")
s_models = open(p_models, encoding="utf-8").read()
s_models = re.sub(r'^\s*const val TG_BOT_TOKEN\s*=.*\n?', '', s_models, flags=re.M)
s_models = re.sub(r'^\s*const val TG_API_MIRROR\s*=.*\n?', '', s_models, flags=re.M)
with open(p_models, "w", encoding="utf-8") as f:
    f.write(s_models)
print("✅ TG_BOT_TOKEN и TG_API_MIRROR удалены из ZoneModels.kt")

# 3. Исправляем saveWalletLog() в ZoneEngine.kt ("wallet_json" вместо "quests_json")
p_engine = find_kt("ZoneEngine.kt")
s_engine = open(p_engine, encoding="utf-8").read()
s_engine = re.sub(
    r'(fun saveWalletLog\s*\([^)]*\)\s*\{[^}]*?putString\s*\(\s*)"quests_json"',
    r'\1"wallet_json"',
    s_engine,
    flags=re.S
)
with open(p_engine, "w", encoding="utf-8") as f:
    f.write(s_engine)
print("✅ saveWalletLog() исправлен в ZoneEngine.kt")

# 4. Перепаковываем .caproj в my-pda-v4.7.caproj
caprojs = sorted(glob.glob("/storage/emulated/0/Download/Mypda/*.caproj"), key=os.path.getmtime, reverse=True)
if not caprojs:
    print("⚠️ Не найден .caproj в /storage/emulated/0/Download/Mypda/ — исходники обновлены только в android_src/")
else:
    src_c = caprojs[0]
    tmp_c = "/storage/emulated/0/Download/Mypda/_tmp_v47.caproj"
    dst_c = "/storage/emulated/0/Download/Mypda/my-pda-v4.7.caproj"
    upd = {}
    for fn in ("TelegramBotBridge.kt", "ZoneModels.kt", "ZoneEngine.kt"):
        full = find_kt(fn)
        upd[os.path.relpath(full, "android_src")] = open(full, "rb").read()
        shutil.copy2(full, f"android_src/{fn}")
    with zipfile.ZipFile(src_c, "r") as zin, zipfile.ZipFile(tmp_c, "w", compression=zipfile.ZIP_DEFLATED) as zout:
        for item in zin.infolist():
            zout.writestr(item, upd.get(item.filename) or zin.read(item.filename))
    shutil.move(tmp_c, dst_c)
    print(f"✅ Готовый архив собран: {dst_c} ({os.path.getsize(dst_c) // 1024} КБ)")
