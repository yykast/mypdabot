const crypto = require("node:crypto");
const api = require("sdk/api");
const db = require("sdk/db");

global.window = global;
require("./nostr.bundle.js");
const NostrTools = global.window.NostrTools;

const TARGET_CHAT_ID = -1001425102212;
const MINI_APP_URL = "https://" + "yykast.github.io/mypdabot/";
const MINI_APP_TG_LINK = "https://" + "t.me/myPDAbot/terminal";
const CHAT_INVITE_URL = "https://" + "t.me/stalkerbaza";
const PUB_ROOM = "ZONE-PUBLIC";
const RELAYS = ["wss://easy-river-2754.a.tuna.free", "wss://adre.su", "wss://nos.lol"];

const esc = s => String(s || "").replace(/&/g, "&amp;").replace(/</g, "&lt;").replace(/>/g, "&gt;");
const sha256Hex = s => crypto.createHash("sha256").update(String(s)).digest("hex");
const roomTag = rm => "zpda_" + sha256Hex("STALKER_PDA_ROOM:" + rm).slice(0, 16);

async function getBotKeys() {
  let priv = await db.get("nostr_priv");
  if (!priv || !/^[0-9a-f]{64}$/i.test(priv)) {
    priv = crypto.randomBytes(32).toString("hex");
    await db.set("nostr_priv", priv);
  }
  const pub = typeof NostrTools.getPublicKey === "function" ? NostrTools.getPublicKey(priv) : "";
  return { priv, pub };
}

function signEvent(ev, priv) {
  if (typeof NostrTools.finishEvent === "function") {
    try { return NostrTools.finishEvent(ev, priv); } catch (_) { return NostrTools.finishEvent(ev, Buffer.from(priv, "hex")); }
  }
  if (typeof NostrTools.finalizeEvent === "function") {
    try { return NostrTools.finalizeEvent(ev, priv); } catch (_) { return NostrTools.finalizeEvent(ev, Buffer.from(priv, "hex")); }
  }
  return ev;
}

function extractReplyTarget(replyText) {
  const firstLine = String(replyText || "").split("\n")[0].trim();
  if (!firstLine) return "";
  const cleaned = firstLine.replace(/^[📡📍🆘🎙]\s*/u, "").split("[")[0].split(":")[0].trim();
  return cleaned.includes(">") ? cleaned.split(">")[0].trim() : cleaned;
}

function publishToRelays(signedEv) {
  const frame = JSON.stringify(["EVENT", signedEv]);
  return Promise.all(RELAYS.map(url => new Promise(resolve => {
    let done = false;
    const finish = ok => { if (!done) { done = true; resolve({ url, ok }); } };
    const tmr = setTimeout(() => finish(false), 3500);
    try {
      const ws = new WebSocket(url);
      ws.onopen = () => { ws.send(frame); setTimeout(() => { try { ws.close(); } catch (_) {} clearTimeout(tmr); finish(true); }, 600); };
      ws.onerror = () => { clearTimeout(tmr); finish(false); };
    } catch (_) { clearTimeout(tmr); finish(false); }
  })));
}

function fetchRecentEvents(sinceSec) {
  const tag = roomTag(PUB_ROOM);
  const sub = JSON.stringify(["REQ", "tg_sync", { kinds: [1], "#t": [tag], since: sinceSec, limit: 40 }]);
  return Promise.all(RELAYS.map(url => new Promise(resolve => {
    const found = []; let done = false;
    const finish = () => { if (!done) { done = true; resolve({ url, events: found, ok: true }); } };
    const tmr = setTimeout(() => { if (!done) { done = true; resolve({ url, events: found, ok: false }); } }, 3500);
    try {
      const ws = new WebSocket(url);
      ws.onopen = () => ws.send(sub);
      ws.onmessage = e => {
        try {
          const arr = JSON.parse(String(e.data));
          if (arr[0] === "EVENT" && arr[2]) found.push(arr[2]);
          if (arr[0] === "EOSE") { try { ws.close(); } catch (_) {} clearTimeout(tmr); finish(); }
        } catch (_) {}
      };
      ws.onerror = () => { clearTimeout(tmr); if (!done) { done = true; resolve({ url, events: [], ok: false }); } };
    } catch (_) { clearTimeout(tmr); if (!done) { done = true; resolve({ url, events: [], ok: false }); } }
  })));
}

async function syncNostrToTg() {
  const nowSec = Math.floor(Date.now() / 1000);
  const lastSync = Number(await db.get("last_sync_sec")) || (nowSec - 120);
  const resList = await fetchRecentEvents(Math.max(lastSync - 15, nowSec - 600));
  const seenMap = (await db.get("seen_ids")) || {};
  const byId = new Map();
  for (const r of resList) for (const ev of r.events) if (ev && ev.id && !seenMap[ev.id]) byId.set(ev.id, ev);
  const ordered = Array.from(byId.values()).sort((a, b) => (a.created_at || 0) - (b.created_at || 0));
  let forwarded = 0;

  for (const ev of ordered) {
    seenMap[ev.id] = nowSec;
    const zTag = Array.isArray(ev.tags) ? ev.tags.find(t => Array.isArray(t) && t[0] === "zpda" && t[1]) : null;
    if (!zTag) continue;
    let pkt; try { pkt = JSON.parse(zTag[1]); } catch (_) { continue; }
    if (!pkt || String(pkt.rm || "").toUpperCase() !== PUB_ROOM) continue;
    const call = String(pkt.c || "").trim();
    if (!call || call.toUpperCase().startsWith("TG:")) continue;

    let html = "";
    if (pkt.tp === "MSG" && (pkt.to || "ALL").toUpperCase() === "ALL" && pkt.m) {
      html = `📡 <b>${esc(call)}</b>:\n${esc(pkt.m)}`;
    } else if (pkt.tp === "GPS" && (pkt.to || "ALL").toUpperCase() === "ALL" && pkt.lat != null && pkt.lon != null) {
      const lat = Number(pkt.lat).toFixed(5), lon = Number(pkt.lon).toFixed(5);
      const yMap = "https://" + `yandex.ru/maps/?pt=${lon},${lat}&z=16`;
      html = `📍 <b>Маяк от ${esc(call)}</b>: ${esc(pkt.m || "")}\n🗺 <a href="${yMap}">${lat}, ${lon}</a>`;
    } else if (pkt.tp === "NEWS" && (pkt.tt || pkt.m)) {
      html = `📰 <b>СВОДКА ЗОНЫ — ${esc(pkt.tt || "ШТАБ")}</b>\n${esc(pkt.m || "")}`;
    } else if (pkt.tp === "EMISSION" && (pkt.tt || pkt.m)) {
      html = `☢ <b>ВНИМАНИЕ! ${esc(pkt.tt || "ВЫБРОС")}</b>\n${esc(pkt.m || "")}`;
    }

    if (html) {
      await api.sendMessage({ chat_id: TARGET_CHAT_ID, text: html, parse_mode: "HTML", disable_web_page_preview: true });
      forwarded++;
    }
  }

  for (const [k, ts] of Object.entries(seenMap)) if (nowSec - Number(ts) > 86400) delete seenMap[k];
  await db.set("seen_ids", seenMap);
  await db.set("last_sync_sec", nowSec);
  return { forwarded, relays: resList };
}

module.exports = async function handleUpdate(update) {
  const msg = update && (update.message || update.edited_message);
  if (!msg || !msg.chat || (msg.from && msg.from.is_bot)) return;

  const chatId = msg.chat.id, chatType = msg.chat.type;
  const text = String(msg.text || msg.caption || "").trim();
  const me = await api.getMe().catch(() => ({ id: 0 }));
  const isReplyToBot = Boolean(msg.reply_to_message && msg.reply_to_message.from && msg.reply_to_message.from.id === me.id);

  if (chatType === "private") {
    const welcome = `☢ <b>ТЕРМИНАЛ КПК СТАЛКЕРА</b>\nID этого чата: <code>${chatId}</code>\n\n• Общий эфир работает в группе: ${CHAT_INVITE_URL}\n• Запустить веб-терминал КПК можно по кнопке ниже.`;
    await api.sendMessage({ chat_id: chatId, text: welcome, parse_mode: "HTML", disable_web_page_preview: true, reply_markup: { inline_keyboard: [[{ text: "☢ ОТКРЫТЬ КПК (Mini App)", web_app: { url: MINI_APP_URL } }]] } });
    return;
  }

  if (chatId !== TARGET_CHAT_ID) {
    if (/^\/(start|app|pda)/i.test(text) || isReplyToBot) {
      await api.sendMessage({ chat_id: chatId, text: "☢ <b>ТЕРМИНАЛ КПК СТАЛКЕРА</b>\nШлюз рации работает только в официальном чате проекта.\n\nПрисоединяйтесь к эфиру и открывайте КПК по кнопкам ниже:", parse_mode: "HTML", disable_web_page_preview: true, reply_markup: { inline_keyboard: [[{ text: "☢ ОТКРЫТЬ КПК (Mini App)", url: MINI_APP_TG_LINK }], [{ text: "💬 Чат сталкеров (#База_сталкеров)", url: CHAT_INVITE_URL }]] } });
    }
    await api.leaveChat({ chat_id: chatId }).catch(() => {});
    return;
  }

  if (/^\/status(@myPDAbot)?(\s|$)/i.test(text)) {
    const t0 = Date.now(), syncRes = await syncNostrToTg(), ms = Date.now() - t0;
    const onlineRelays = syncRes.relays.filter(r => r.ok).map(r => r.url.replace("wss://", ""));
    const diag = `📡 <b>СТАТУС ОБЛАЧНОГО ШЛЮЗА (TGCLOUD)</b>\n• Режим: <b>☁️ Serverless Webhook</b>\n• Релеи онлайн (${onlineRelays.length}/${RELAYS.length}): <code>${esc(onlineRelays.join(", ") || "нет")}</code>\n• Синхронизировано в TG: <b>${syncRes.forwarded}</b>\n• Отклик опроса: <b>${ms} мс</b>`;
    await api.sendMessage({ chat_id: chatId, text: diag, parse_mode: "HTML" });
    return;
  }

  let pdaText = "";
  if (/^\/pda@myPDAbot\s+/i.test(text)) pdaText = text.replace(/^\/pda@myPDAbot\s+/i, "").trim();
  else if (/^\/pda\s+/i.test(text)) pdaText = text.replace(/^\/pda\s+/i, "").trim();
  else if (isReplyToBot) pdaText = text;

  if (pdaText) {
    const sender = (msg.from && (msg.from.first_name || msg.from.username)) || "TG";
    const tgTag = String((msg.from ? Number(msg.from.id) : 0) % 10000).padStart(4, "0");
    const replyTarget = isReplyToBot ? extractReplyTarget(msg.reply_to_message && msg.reply_to_message.text) : "";
    const callsign = replyTarget ? `TG:${sender} #${tgTag} > ${replyTarget}` : `TG:${sender} #${tgTag}`;
    const keys = await getBotKeys();
    const pkt = { id: crypto.randomUUID().slice(0, 12), ts: Date.now(), tp: "MSG", c: callsign.toUpperCase(), f: 0, st: 0, rk: 100, to: "ALL", rm: PUB_ROOM, tt: "", m: pdaText.slice(0, 280), ex: "", amt: 0, xp: 0, rad: 40 };
    const jsonStr = JSON.stringify(pkt);
    const ev = signEvent({ kind: 1, pubkey: keys.pub, created_at: Math.floor(Date.now() / 1000), tags: [["t", roomTag(PUB_ROOM)], ["zpda", jsonStr]], content: `[${pkt.c}] ${pkt.m}` }, keys.priv);
    const pubRes = await publishToRelays(ev);
    if (pubRes.some(r => r.ok)) {
      await api.sendMessage({ chat_id: chatId, text: `📡 <b>${esc(pkt.c)}</b> [TG]:\n${esc(pkt.m)}`, parse_mode: "HTML", disable_web_page_preview: true });
      await api.deleteMessage({ chat_id: chatId, message_id: msg.message_id }).catch(() => {});
    }
  }

  await syncNostrToTg().catch(() => {});
};
