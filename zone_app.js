["pointerdown","click"].forEach(ev => document.addEventListener(ev, e => { if (e.target && e.target.closest && e.target.closest("#bSend") && window.ZPDA_RADIO?.flushPendingVoice?.()) { e.preventDefault(); e.stopImmediatePropagation(); } }, { capture: true, passive: false }));
(async () => {
  const esc = s => String(s ?? '').replace(/[&<>"']/g, c => ({
    '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;'
  }[c]));
  const linkify = s => esc(s).replace(/(https?:\/\/[^\s<]+)/g, "<a href='$1' target='_blank' rel='noopener' style='color:#7FB069;text-decoration:underline;word-break:break-all'>$1</a>");

  const stEl = document.createElement('style');
  stEl.textContent = `
    *{box-sizing:border-box;font-family:'Courier New',monospace;-webkit-tap-highlight-color:transparent}
    .p-btn{transform:skewX(-12deg);border:1px solid #3c4844;background:#202825;color:#dce3df;padding:6px 10px;font:bold 11px monospace;cursor:pointer;text-align:center}
    .p-btn>span{transform:skewX(12deg);display:inline-block}
    .p-act{background:#cfaf70;color:#101413;border-color:#cfaf70}
    .p-grn{background:#7fb069;color:#101413;border-color:#7fb069}
    .p-red{background:#b71c1c;color:#fff;border-color:#ef5350}
    .p-card{background:#181e1c;border:1px solid #3c4844;border-radius:5px;padding:8px;margin-bottom:6px}
    .p-card.out{background:#1e3229;border-color:#3b5e4d}
    .p-inp{background:#101413;border:1px solid #3c4844;color:#dce3df;padding:7px;border-radius:4px;font:12px monospace;width:100%}
    .chip{background:#181e1c;border:1px solid #3c4844;color:#dce3df;padding:5px 9px;border-radius:4px;font-size:11px;white-space:nowrap;cursor:pointer}
    .chip.act{background:#cfaf70;color:#101413;border-color:#cfaf70;font-weight:bold}
    #emitBar{display:none;position:fixed;top:0;left:0;right:0;z-index:999;background:#B71C1C;color:#fff;text-align:center;font:bold 12px monospace;padding:4px}
    body.noise::after{content:'';position:fixed;inset:0;pointer-events:none;z-index:998;opacity:.16;background:repeating-linear-gradient(0deg,#fff 0 2px,transparent 2px 4px);animation:noise .15s infinite}
    @keyframes noise{0%{transform:translate(0,0)}50%{transform:translate(2px,-2px)}100%{transform:translate(-1px,1px)}}
  `;
  document.head.appendChild(stEl);

  const MASTERS = ['fc38a15c9d583c5f83c09bb9ba334ffcb0ec85ee324418f9744475999ab71e48', '6db09f4411ad08cfcff6a30a12ab5da000f364554e23d5ce2062640a53da19e6'];
  const RELAYS = [
  "wss://easy-river-2754.a.tuna.free",
    'wss://adre.su',
    'wss://nostr.oxtr.dev',
    'wss://nos.lol',
    'wss://relay.primal.net',
    'wss://relay.damus.io',
    'wss://relay.ditto.pub',
    'wss://relay.snort.social',
    'wss://nostr.wine',
    'wss://offchain.pub',
    'wss://nostr-pub.wellorder.net',
    'wss://relay.nostr.band'
  ];

  const KIND = 1, PUB_ROOM = 'ZONE-PUBLIC';
  const HACK_RANGE_M = 30, HACK_COOLDOWN_MS = 45 * 60 * 1000;
  const FACTIONS = [
    {t:'Одиночки',c:'#CFAF70'},{t:'Долг',c:'#E53935'},{t:'Свобода',c:'#7CB342'},
    {t:'Чистое Небо',c:'#29B6F6'},{t:'Учёные',c:'#FF9800'},{t:'Наёмники',c:'#5C6BC0'},
    {t:'Военные',c:'#66BB6A'},{t:'Монолит',c:'#AB47BC'}
  ];
  const STATUSES = ['🟢 В сети','🟠 В рейде','🟡 На привале','🔴 Ранен','🆘 SOS'];
  const PIN_META = {
    ANOMALY:{t:'Аномалия',i:'☢',c:'#FF7043',w:'ANOM'},STASH:{t:'Тайник',i:'🎒',c:'#CFAF70',w:'STASH'},
    SHELTER:{t:'Укрытие',i:'🛡',c:'#4FC3F7',w:'SHELT'},DANGER:{t:'Опасность',i:'⚡',c:'#EF5350',w:'DANGR'},
    BASE:{t:'База',i:'⛺',c:'#81C784',w:'BASE'},QUEST:{t:'Точка задания',i:'🎯',c:'#FFD54F',w:'QUEST'}
  };
  const PIN_ALIAS = {ANOM:'ANOMALY',SHELT:'SHELTER',DANGR:'DANGER'};
  const pinType = code => PIN_ALIAS[(code || '').toUpperCase()] || (code || 'ANOMALY').toUpperCase();

  const S = JSON.parse(localStorage.getItem('zpda_v2') || 'null') || {
    priv: '', call: 'СТАЛКЕР-TG', pass: '', hint: '', fac: 0, st: 0, ru: 0, wallets: {},
    rooms: [], msgs: [], news: [], pins: [], delPins: [], delQuests: [], quests: [], wiki: [], peers: {}, escrow: [], mods: [], bans: [],
    robLog: [], cancelledTx: [], emit: null, stash: 0, gameKey: '', gameOwner: '', gameExp: 0
  };
  S.wallets = S.wallets || {};
  S.delPins = Array.isArray(S.delPins) ? S.delPins : [];
  S.mods = Array.isArray(S.mods) ? S.mods : [];
  S.bans = Array.isArray(S.bans) ? S.bans : [];
  S.robLog = Array.isArray(S.robLog) ? S.robLog : [];
  S.cancelledTx = Array.isArray(S.cancelledTx) ? S.cancelledTx : [];
  if (S.emit === undefined) S.emit = null;
  S.gameKey = typeof S.gameKey === 'string' ? S.gameKey : '';
  S.gameOwner = typeof S.gameOwner === 'string' ? S.gameOwner : '';
  S.gameExp = Number(S.gameExp) || 0;
  let pendingGameKey = '';
  S.call = (typeof S.call === 'string' && S.call.trim()) ? S.call : 'СТАЛКЕР-TG';
  S.fac = Number(S.fac) || 0;
  S.st = Number(S.st) || 0;
  S.ru = Number(S.ru) || 0;
  S.stash = Number(S.stash) || 0;

  const save = () => { S.msgs = S.msgs.slice(-150); S.delPins = S.delPins.slice(-300); localStorage.setItem('zpda_v2', JSON.stringify(S)); };
  const urlKeyMatch = (location.hash || '').match(/key=([^&]+)/i);
  if (urlKeyMatch) {
    try {
      const k0 = decodeURIComponent(urlKeyMatch[1]).trim().toUpperCase().slice(0, 32);
      if (k0.length >= 3 && S.gameKey !== k0) pendingGameKey = k0;
      history.replaceState(null, '', location.pathname + location.search);
    } catch (_) {}
  }
  const isMaster = pk => MASTERS.includes((pk || '').toLowerCase());
  const isAdmin = pk => { const c = (pk || '').toLowerCase(); return !!c && (isMaster(c) || S.mods.includes(c)); };
  const isBanned = pk => { const c = (pk || '').toLowerCase(); return !!c && !isAdmin(c) && S.bans.includes(c); };

  const hexToBytes = h => new Uint8Array(h.match(/.{2}/g).map(b => parseInt(b, 16)));
  const bytesToHex = b => [...b].map(x => x.toString(16).padStart(2, '0')).join('');

  const getPub = () => {
    const clean = (S.priv || '').trim().toLowerCase();
    if (!window.NostrTools || !/^[0-9a-f]{64}$/.test(clean)) return '';
    try {
      const p = window.NostrTools.getPublicKey(clean);
      if (typeof p === 'string' && p.length === 64) return p.toLowerCase();
    } catch (_) {}
    try {
      const p = window.NostrTools.getPublicKey(hexToBytes(clean));
      if (p instanceof Uint8Array) return bytesToHex(p);
      if (typeof p === 'string' && p.length === 64) return p.toLowerCase();
    } catch (_) {}
    return '';
  };

  let tab = 0, netSub = 0, room = PUB_ROOM, dmPeer = 'ALL', dmTitle = '', wikiCat = 'ВСЕ';
  let myLat = 55.0120, myLon = 36.4650, hasGps = false, mapLat = 55.0120, mapLon = 36.4650, mapZoom = 14, mapFollow = false, pinDistMax = 0, pinGrpFilter = "ALL";
  let activeHack = null, connGen = 0, geigerTmr = null, lastGeigerMs = 0;
  const sockets = {}, seen = new Set(JSON.parse(localStorage.getItem('zpda_seen') || '[]')), tiles = new Map(), hits = [];

  const markSeen = id => {
    seen.add(id);
    if (seen.size > 600) { const a = [...seen].slice(-500); seen.clear(); a.forEach(x => seen.add(x)); }
    localStorage.setItem('zpda_seen', JSON.stringify([...seen].slice(-500)));
  };
  const sha = async txt => {
    const b = await crypto.subtle.digest('SHA-256', new TextEncoder().encode(txt));
    return [...new Uint8Array(b)].map(x => x.toString(16).padStart(2, '0')).join('');
  };
      const outbox = [], evToMsg = {};
  const flushOutbox = () => {
    const openWs = Object.values(sockets).filter(ws => ws.readyState === 1);
    if (!openWs.length || !outbox.length) return;
    const now = Date.now();
    for (let i = outbox.length - 1; i >= 0; i--) {
      const it = outbox[i];
      if (it.tries >= it.maxTries || now - it.ts > 180000) { outbox.splice(i, 1); continue; }
      it.tries++;
      openWs.forEach(ws => { try { ws.send(it.frame); } catch (_) {} });
    }
  };
  setInterval(flushOutbox, 5000);
  setInterval(() => { if (isGameExpired()) { alert('⌛ Время игровой сессии истекло!'); leaveGameCleanup(); } }, 10000);

  const hasGame = () => !!(S.gameKey && S.gameKey.trim());
  const isGameAdmin = () => {
    const pk = getPub().toLowerCase();
    return hasGame() && (isAdmin(pk) || (S.gameOwner && S.gameOwner.toLowerCase() === pk));
  };
  const gameRoomTag = async rm => {
    const gk = (S.gameKey || '').trim().toUpperCase();
    const salt = (rm === PUB_ROOM || !gk) ? `STALKER_PDA_ROOM:${rm}` : `STALKER_PDA_GAME:${gk}:${rm}`;
    return 'zpda_' + (await sha(salt)).slice(0, 16);
  };
  const isGameExpired = () => hasGame() && S.gameExp > 0 && Date.now() >= S.gameExp;
  async function verifyAndJoinGame(rawCode, onStatus) {
    const clean = (rawCode.includes('key=') ? decodeURIComponent(rawCode.split('key=')[1].split('&')[0]) : rawCode).trim().toUpperCase().slice(0, 32);
    if (clean.length < 3) { alert('Введите код игры (минимум 3 символа)'); return false; }
    if (isAdmin(getPub().toLowerCase())) {
      resetGameWorld(); S.gameKey = clean; S.gameOwner = getPub().toLowerCase(); S.gameExp = 0; room = 'GAME_MAIN';
      save(); connect(); sendPing(); render(); return true;
    }
    const openWs = Object.values(sockets).filter(ws => ws.readyState === 1);
    if (!openWs.length) { alert('Нет связи с релеями для проверки кода игры.'); return false; }
    if (onStatus) onStatus('⏳ Проверка подписи организатора...');
    const tag = 'zpda_' + (await sha(`STALKER_PDA_GAME:${clean}:GAME_MAIN`)).slice(0, 16);
    const subId = 'chk_' + Math.random().toString(36).slice(2, 8);
    return new Promise(resolve => {
      let bestOpen = null, latestStopTs = 0, done = false;
      const prevHandlers = new Map();
      const finish = () => {
        if (done) return; done = true;
        openWs.forEach(ws => { try { ws.onmessage = prevHandlers.get(ws) || ws.onmessage; ws.send(JSON.stringify(['CLOSE', subId])); } catch (_) {} });
        if (!bestOpen) { if (onStatus) onStatus(''); alert('⛔ Код игры не найден или не подтверждён Штабом!'); resolve(false); return; }
        if (latestStopTs > 0 && latestStopTs >= bestOpen.ts) { if (onStatus) onStatus(''); alert('⏹ Эта игра уже завершена организатором!'); resolve(false); return; }
        if (bestOpen.exp > 0 && Date.now() >= bestOpen.exp) { if (onStatus) onStatus(''); alert('⌛ Срок действия кода игры истёк!'); resolve(false); return; }
        resetGameWorld(); S.gameKey = clean; S.gameOwner = bestOpen.owner; S.gameExp = bestOpen.exp; room = 'GAME_MAIN';
        save(); connect(); sendPing(); render(); resolve(true);
      };
      openWs.forEach(ws => {
        const orig = ws.onmessage;
        prevHandlers.set(ws, orig);
        ws.onmessage = e => {
          if (orig) orig(e);
          try {
            const arr = JSON.parse(String(e.data));
            if (arr[0] === 'EVENT' && arr[1] === subId && arr[2]) {
              const ev = arr[2], pk = (ev.pubkey || '').toLowerCase();
              const zt = (ev.tags || []).find(t => t[0] === 'zpda');
              if (zt && isAdmin(pk)) {
                const p = JSON.parse(zt[1]);
                if (p.tp === 'GAME_OPEN') {
                  const exp = Number(p.ex) || 0;
                  if (!bestOpen || (p.ts || 0) > bestOpen.ts) bestOpen = { ts: p.ts || 0, owner: pk, exp };
                } else if (p.tp === 'GAME_STOP' && (p.ts || 0) > latestStopTs) latestStopTs = p.ts || 0;
              }
            } else if (arr[0] === 'EOSE' && arr[1] === subId) setTimeout(finish, 300);
          } catch (_) {}
        };
        ws.send(JSON.stringify(['REQ', subId, { kinds: [1], '#t': [tag], limit: 30 }]));
      });
      setTimeout(finish, 3200);
    });
  }
  const resetGameWorld = () => {
    S.emit = null; S.pins = []; S.quests = []; S.peers = {};
    S.msgs = S.msgs.filter(m => m.to === 'ALL' && m.rm === PUB_ROOM);
  };
  const leaveGameCleanup = () => {
    S.gameKey = ''; S.gameOwner = ''; S.gameExp = 0; S.emit = null;
    S.pins = []; S.quests = []; S.peers = {}; S.rooms = [];
    S.msgs = S.msgs.filter(m => m.to === 'ALL' && m.rm === PUB_ROOM);
    room = PUB_ROOM; dmPeer = 'ALL'; mapFollow = false;
    save(); renderEmit(); connect(); render();
  };
  const roomTag = async rm => 'zpda_' + (await sha('STALKER_PDA_ROOM:' + rm)).slice(0, 16);
  const dmKey = async (pkA, pkB) => {
    const a = (pkA || '').toLowerCase(), b = (pkB || '').toLowerCase();
    if (!/^[0-9a-f]{64}$/.test(a) || !/^[0-9a-f]{64}$/.test(b)) return null;
    const pair = a < b ? `${a}:${b}` : `${b}:${a}`;
    const raw = await crypto.subtle.digest('SHA-256', new TextEncoder().encode('STALKER_PDA_DM:' + pair));
    return crypto.subtle.importKey('raw', raw, 'AES-GCM', false, ['encrypt', 'decrypt']);
  };
  const encDm = async (plain, pkA, pkB) => {
    const k = await dmKey(pkA, pkB);
    if (!k) return plain;
    const iv = crypto.getRandomValues(new Uint8Array(12));
    const enc = new Uint8Array(await crypto.subtle.encrypt({ name: 'AES-GCM', iv }, k, new TextEncoder().encode(plain)));
    const out = new Uint8Array(12 + enc.length);
    out.set(iv); out.set(enc, 12);
    let bin = '';
    for (let i = 0; i < out.length; i++) bin += String.fromCharCode(out[i]);
    return 'ENC:' + btoa(bin);
  };
  const decDm = async (str, senderPk) => {
    if (!str.startsWith('ENC:')) return str;
    const bin = atob(str.slice(4));
    const all = new Uint8Array(bin.length);
    for (let i = 0; i < bin.length; i++) all[i] = bin.charCodeAt(i);
    if (all.length < 16) return null;
    const iv = all.slice(0, 12), data = all.slice(12);
    const k = await dmKey(getPub(), senderPk);
    if (!k) return null;
    try { return new TextDecoder().decode(await crypto.subtle.decrypt({ name: 'AES-GCM', iv }, k, data)); }
    catch (_) { return null; }
  };
  const distM = (a, b, c, d) => {
    const R = 6371000, r = x => x * Math.PI / 180;
    const x1 = r(a), y1 = r(b), x2 = r(c), y2 = r(d);
    const h = Math.sin((x2 - x1) / 2) ** 2 + Math.cos(x1) * Math.cos(x2) * Math.sin((y2 - y1) / 2) ** 2;
    return 2 * R * Math.asin(Math.sqrt(h));
  };

  function purgeUser(targetPk) {
    const c = (targetPk || '').toLowerCase();
    if (!c) return;
    S.msgs = S.msgs.filter(m => (m.pk || '').toLowerCase() !== c);
    S.pins = S.pins.filter(p => (p.apk || '').toLowerCase() !== c);
    S.quests = S.quests.filter(q => (q.ipk || '').toLowerCase() !== c);
    delete S.peers[c];
  }
  async function sendPkt(pkt) {
    const priv = (S.priv || '').trim().toLowerCase();
    if (!window.NostrTools || !/^[0-9a-f]{64}$/.test(priv)) { alert('⚠ Некорректный приватный ключ'); return null; }
    const pub = getPub();
    if (!pub) { alert('⚠ Не удалось получить публичный ключ'); return null; }
    const defaultRm = (hasGame() && !['MSG', 'VOICE'].includes(pkt.tp || 'MSG')) ? 'GAME_MAIN' : PUB_ROOM;
    const rm = (pkt.rm || defaultRm).toUpperCase();
    const toUp = (pkt.to || 'ALL').toUpperCase();
    const isDm = toUp !== 'ALL' && /^[0-9A-F]{64}$/.test(toUp) && ['MSG','GPS','TX'].includes(pkt.tp || 'MSG');
    const full = {
      id: crypto.randomUUID().slice(0, 12), ts: Date.now(), tp: pkt.tp || 'MSG',
      c: (S.call || 'СТАЛКЕР-TG').trim().toUpperCase(), f: S.fac, st: S.st, rk: 120,
      to: toUp, rm, tt: pkt.tt || '', m: pkt.m || '',
      ex: pkt.ex || '', amt: pkt.amt || 0, xp: pkt.xp || 0, rad: pkt.rad || 40
    };
    if (pkt.lat != null && pkt.lon != null) { full.lat = pkt.lat; full.lon = pkt.lon; }
    const jsonStr = JSON.stringify(full);
    const isPub = rm === PUB_ROOM, isVoice = full.tp === 'VOICE';
    const readable = full.tp === 'MSG'
      ? `[${full.c}] ${full.m}`
      : (full.tp === 'GPS' ? `[${full.c}] 📍 ${full.lat?.toFixed(5)}, ${full.lon?.toFixed(5)}` : '');
    const content = isDm ? await encDm(jsonStr, pub, toUp) : (isPub ? (readable || jsonStr) : jsonStr);
    const tags = [['t', await gameRoomTag(rm)]];
    if ((isPub || rm === 'GAME_MAIN') && !isVoice && !isDm) tags.push(['zpda', jsonStr]);
    let ev = { kind: KIND, pubkey: pub, created_at: Math.floor(Date.now() / 1000), tags, content };

    try {
      if (typeof window.NostrTools.finishEvent === 'function') {
        try { ev = window.NostrTools.finishEvent(ev, priv); }
        catch (_) { ev = window.NostrTools.finishEvent(ev, hexToBytes(priv)); }
      } else if (typeof window.NostrTools.finalizeEvent === 'function') {
        try { ev = window.NostrTools.finalizeEvent(ev, priv); }
        catch (_) { ev = window.NostrTools.finalizeEvent(ev, hexToBytes(priv)); }
      } else {
        ev.id = window.NostrTools.getEventHash(ev);
        try { ev.sig = window.NostrTools.getSignature(ev, priv); }
        catch (_) { ev.sig = window.NostrTools.getSignature(ev, hexToBytes(priv)); }
      }
    } catch (err) {
      alert('⚠ Ошибка подписи: ' + (err && err.message ? err.message : err));
      return null;
    }

    if (!ev.sig || !ev.id || !ev.pubkey) { alert('⚠ Не удалось подписать событие'); return null; }
    markSeen(ev.id);
    evToMsg[ev.id] = full.id;
    const frame = JSON.stringify(['EVENT', ev]);
    if (!['PING', 'SYNC_REQ'].includes(full.tp)) {
      outbox.push({ evId: ev.id, frame, ts: Date.now(), tries: 1, maxTries: isVoice ? 12 : 36 });
      if (outbox.length > 25) outbox.shift();
    }
    Object.values(sockets).forEach(ws => { if (ws.readyState === 1) { try { ws.send(frame); } catch (_) {} } });
    if (!['PING', 'ACK', 'TX_ACK', 'SYNC_REQ'].includes(full.tp)) window.ZPDA_RADIO?.playOut?.();
    return full;
  }
  const sendPing = () => {
    if (!hasGame()) return;
    return sendPkt({ tp: 'PING', rm: 'GAME_MAIN', m: 'В эфире', ex: S.rooms.map(r => r.code).join(','), lat: hasGps ? myLat : undefined, lon: hasGps ? myLon : undefined });
  };

  async function onEvent(ev) {
    if (!ev || !ev.id || seen.has(ev.id)) return;
    const pk = (ev.pubkey || '').toLowerCase();
    if (!pk || isBanned(pk)) return;

    const zTag = Array.isArray(ev.tags) ? ev.tags.find(t => t[0] === 'zpda' && t[1]) : null;
    let raw = zTag ? zTag[1] : null;
    if (!raw) {
      try { raw = await decDm(ev.content || '', pk); } catch (_) { return; }
    }
    if (!raw) return;

    let p;
    try { p = JSON.parse(raw); }
    catch (_) {
      if ((ev.content || '').startsWith('ENC:')) return;
      const body = String(ev.content || '').trim();
      if (!body) return;
      p = {
        id: ev.id.slice(0, 12), ts: (ev.created_at || 0) * 1000, tp: 'MSG',
        c: 'NOSTR-' + pk.slice(0, 4).toUpperCase(), f: 0, st: 0, to: 'ALL', rm: PUB_ROOM, m: body
      };
    }
    markSeen(ev.id);

    const myPk = getPub().toLowerCase(), myUp = S.call.trim().toUpperCase();
    const tp = p.tp || p.t || 'MSG', amt = p.amt ?? p.a ?? 0;
    const ts = p.ts || (ev.created_at ? ev.created_at * 1000 : Date.now());
    const adm = isAdmin(pk);

    if (pk !== myPk && !['TG_PING', 'TG_ACK'].includes(tp) && (p.c || '').toUpperCase() !== 'BRIDGE') {
      const callUp = (p.c || 'СТАЛКЕР').trim().toUpperCase();
      Object.keys(S.peers).forEach(k => { if (k !== pk && (S.peers[k]?.c || '').trim().toUpperCase() === callUp) delete S.peers[k]; });
      const pRooms = tp === 'PING' ? String(p.ex || '').split(',').map(x => x.trim().toUpperCase()).filter(Boolean) : (S.peers[pk]?.rooms || (p.rm && p.rm !== PUB_ROOM && p.rm !== 'GAME_MAIN' ? [p.rm.toUpperCase()] : []));
      S.peers[pk] = { ts: Date.now(), ...S.peers[pk], pk, c: p.c || 'СТАЛКЕР', f: p.f || 0, st: p.st || 0, seen: ts, rooms: pRooms, lat: p.lat ?? S.peers[pk]?.lat, lon: p.lon ?? S.peers[pk]?.lon };
    }
    const time = new Date(ts).toTimeString().slice(0, 5);
    const toRaw = (p.to || 'ALL').trim();
    const toMe = (toRaw.toLowerCase() === myPk) || (myUp && toRaw.toUpperCase() === myUp);
    const fromMe = pk === myPk, isDmPkt = toRaw.toUpperCase() !== 'ALL';

    if (tp === 'MSG' || tp === 'GPS' || tp === 'VOICE') {
      if ((!isDmPkt || toMe || fromMe) && !S.msgs.some(x => x.id === p.id)) {
        if (!fromMe && (toMe || !isDmPkt)) {
          if (toMe && S.peers[pk]) S.peers[pk].unr = (S.peers[pk].unr || 0) + 1;
          sendPkt({ tp: 'ACK', to: pk.toUpperCase(), rm: (p.rm || PUB_ROOM).toUpperCase(), ex: p.id });
        }
        const dmTarget = isDmPkt ? (fromMe ? toRaw.toLowerCase() : pk) : 'ALL';
        S.msgs.push({
          id: p.id, ts, time, c: p.c || 'НЕИЗВЕСТНЫЙ', pk, f: p.f || 0, to: dmTarget, adm,
          rm: (p.rm || PUB_ROOM).toUpperCase(),
          m: tp === 'VOICE' ? `🎙 Радиопередача (${amt || 2} сек)` : p.m,
          vb: tp === 'VOICE' ? (p.ex || '') : '', vs: tp === 'VOICE' ? (amt || 2) : 0,
          out: fromMe, lat: p.lat, lon: p.lon
        });
        if (tp === 'VOICE' && window.ZPDA_RADIO) ZPDA_RADIO.playVoice(p.ex || '', true, (p.rm || PUB_ROOM).toUpperCase());
        else if (!fromMe) {
          if (isDmPkt) window.ZPDA_RADIO?.playInDm?.();
          else window.ZPDA_RADIO?.playInPub?.((p.rm || PUB_ROOM).toUpperCase());
        }
      }
    } else if (tp === 'ACK' && toMe && p.ex) {
      const mObj = S.msgs.find(m => m.id === p.ex);
      if (mObj && !mObj.m.endsWith(' ✓✓')) {
        mObj.m = mObj.m.replace(/ ✓$/, '') + ' ✓✓';
        window.ZPDA_RADIO?.playAck?.();
      }
    } else if (tp === 'MSG_DEL' && adm && p.ex) {
      S.msgs = S.msgs.filter(x => x.id !== p.ex);
    } else if (tp === 'BAN_ADD' && adm) {
      const tPk = (p.to || '').toLowerCase();
      if (tPk.length === 64 && !isMaster(tPk)) {
        if (!S.bans.includes(tPk)) S.bans.push(tPk);
        S.mods = S.mods.filter(x => x !== tPk);
        purgeUser(tPk);
        if (tPk === myPk) alert(`🚫 Штаб заблокировал ваш сигнал: ${p.m || ''}`);
      }
    } else if (tp === 'BAN_DEL' && adm) {
      S.bans = S.bans.filter(x => x !== (p.to || '').toLowerCase());
    } else if (tp === 'MOD_ADD' && isMaster(pk)) {
      const tPk = (p.to || '').toLowerCase();
      if (tPk.length === 64 && !S.mods.includes(tPk)) { S.mods.push(tPk); S.bans = S.bans.filter(x => x !== tPk); }
    } else if (tp === 'MOD_DEL' && isMaster(pk)) {
      S.mods = S.mods.filter(x => x !== (p.to || '').toLowerCase());
    } else if (tp === 'ROOM_INV' && toMe) {
      const invCode = (p.ex || '').trim().toUpperCase(), invAlias = (p.tt || invCode).trim();
      if (invCode && confirm(`📡 ${p.c} приглашает в закрытый канал «${invAlias}» (${invCode}). Подключиться?`)) {
        if (!S.rooms.some(x => x.code === invCode) && S.rooms.length < 5) S.rooms.push({ code: invCode, alias: invAlias });
        room = invCode; dmPeer = 'ALL'; save(); connect(); render();
      }
    } else if (tp === 'PIN') {
      const [codeRaw, pid, expStr, pinRmRaw] = (p.ex || '').split('|');
      const pinRm = (pinRmRaw || 'GAME_MAIN').toUpperCase();
      const code = pinType(codeRaw);
      const rad = Number(p.rad ?? p.r) || 40;
      const exp = Number(expStr) || 0;
      const id = pid || p.id;
      if (exp > 0 && Date.now() >= exp) return;
      if (p.lat && p.lon && !S.delPins.includes(id) && !S.pins.some(x => x.id === id)) {
        S.pins.unshift({ id, tp: code, tt: p.tt, d: p.m, lat: p.lat, lon: p.lon, rad, exp, rm: pinRm, a: p.c, apk: pk });
      }
    } else if (tp === 'PIN_DEL') {
      if (p.ex && !S.delPins.includes(p.ex)) S.delPins.push(p.ex);
      S.pins = S.pins.filter(x => x.id !== p.ex);
    } else if (tp === 'QUEST') {
      const [qid, code, multi, expAt] = (p.ex || '').split('|');
      if (qid && !(S.delQuests || []).includes(qid) && !S.quests.some(x => x.id === qid)) {
        S.quests.unshift({ id: qid, tt: p.tt, d: p.m, c: p.c, ipk: pk, lat: p.lat, lon: p.lon, code: code || '', ru: amt, xp: p.xp || 100, multi: multi === '1', exp: +expAt || 0, st: 0 });
      }
    } else if (tp === 'QUEST_DEL' && adm && p.ex) {
    if (!(S.delQuests || []).includes(p.ex)) S.delQuests = [...(S.delQuests || []), p.ex].slice(-200);
      S.quests = S.quests.filter(x => x.id !== p.ex);
    } else if (tp === 'QUEST_TAKE') {
      const qid = (p.ex || '').split('|')[0]; const q = S.quests.find(x => x.id === qid);
      if (q && !q.multi && q.st === 0 && !fromMe) q.st = 3;
    } else if (tp === 'QUEST_APPROVED') {
      const qid = (p.ex || '').split('|')[0].trim();
      const q = S.quests.find(x => x.id.toLowerCase() === qid.toLowerCase());
      if (q && (toMe || q.st === 1) && q.st !== 2) {
        q.st = 2; S.ru += (q.ru || 0);
        save();
        window.ZPDA_RADIO?.playMoney?.();
        if (tab === 2) render();
        alert(`✅ Задание принято: ${q.tt} (+${q.ru} RU)`);
      }
    } else if (tp === 'QUEST_REJECTED') {
      const qid = (p.ex || '').split('|')[0].trim();
      const q = S.quests.find(x => x.id.toLowerCase() === qid.toLowerCase());
      if (q && (toMe || q.st === 1)) {
        alert(`❌ Заказчик отклонил сдачу: ${q.tt}`);
      }
    } else if (tp === 'QUEST_DONE' && toMe) {
      const qid = (p.ex || '').split('|')[0]; const q = S.quests.find(x => x.id === qid);
      if (q && !q.multi && q.st !== 2) q.st = 2;
    } else if (tp === 'QUEST_REVIEW' && toMe) {
      const qid = (p.ex || '').split('|')[0]; const q = S.quests.find(x => x.id === qid);
      if (q) { q.rev = pk; q.revCall = p.c; }
    } else if (tp === 'QUEST_REJECTED' && toMe) {
      alert(`❌ Заказчик отклонил сдачу: ${p.tt}`);
    } else if (tp === 'QUEST_CANCEL') {
      const qid = (p.ex || '').split('|')[0]; const q = S.quests.find(x => x.id === qid);
      if (q) q.st = 3;
    } else if (tp === 'QUEST_DROP' && toMe) {
      const qid = (p.ex || '').split('|')[0]; const q = S.quests.find(x => x.id === qid);
      if (q && !q.multi && q.st === 3) q.st = 0;
    } else if (tp === 'ROB_REQ' && toMe && !activeHack && Date.now() - ts < 25000) {
      if (S.emit && S.emit.phase === 2) return;
      activeHack = { sid: p.ex, peerPk: pk, peerCall: p.c || 'СТАЛКЕР', sec: 20, isAttacker: false };
      window.ZPDA_RADIO?.playHack?.();
      renderHdr();
    } else if (tp === 'ROB_ABORT' && toMe && activeHack?.sid === p.ex) {
      activeHack = null; renderHdr();
    } else if (tp === 'ROB_PAY' && toMe && amt > 0) {
      if (!S.robLog.includes(p.id)) {
        S.robLog.push(p.id);
        S.ru += amt;
        alert(`⚡ ВЗЛОМ УСПЕШЕН! Скачано ${amt} RU у ${p.c}`);
      }
    } else if (tp === 'TG_ACK' && p.ex) {
      const mObj = S.msgs.find(m => m.id === p.ex);
      if (mObj && !mObj.m.includes('[TG ✓]')) mObj.m += ' [TG ✓]';
    } else if (tp === 'NEWS') {
      if (!S.news.some(x => x.id === p.id || (x.time === time && x.tt === p.tt && x.b === p.m))) {
        S.news.unshift({ id: p.id, time, a: p.c, tt: p.tt, b: p.m });
        window.ZPDA_RADIO?.[adm ? 'playInDm' : 'playInPub']?.();
      }
    } else if (tp === 'TX' && toMe && amt > 0 && Date.now() - ts <= 180000) {
      if (S.cancelledTx.includes(p.id)) return;
      sendPkt({ tp: 'TX_ACK', to: pk.toUpperCase(), ex: p.id });
      if (!seen.has('tx_' + p.id)) {
        markSeen('tx_' + p.id);
        S.ru += amt;
        window.ZPDA_RADIO?.playMoney?.();
        alert(`💸 Получено ${amt} RU от ${p.c}: ${p.m}`);
      }
    } else if (tp === 'TX_CANCEL' && toMe && p.ex) {
      if (!S.cancelledTx.includes(p.ex)) S.cancelledTx.push(p.ex);
      if (seen.has('tx_' + p.ex)) { alert(`↩ Отмена перевода ${p.ex}`); }
    } else if (tp === 'TX_ACK' && toMe && p.ex) {
      const idx = S.escrow.findIndex(x => x.id === p.ex);
      if (idx >= 0) {
        const done = S.escrow.splice(idx, 1)[0];
        window.ZPDA_RADIO?.playMoney?.();
        const mObj = S.msgs.find(m => m.id === p.ex);
        if (mObj) mObj.m = mObj.m.replace('⏳ ожидание...', '✅ Доставлено');
        alert(`✅ Перевод ${done.amt} RU доставлен для ${done.to}!`);
      }
    } else if (tp === 'WIKI' && p.tt && !S.wiki.some(w => w.title === p.tt)) {
      const parts = (p.ex || '').split('|');
      S.wiki.unshift({
        cat: (parts[0] || 'ИНФО').toUpperCase(),
        title: p.tt,
        danger: parts[1] || 'ИНФО',
        body: (parts[2] ? parts[2] + '\n\n' : '') + (p.m || '')
      });
    } else if (tp === 'SYNC_REQ' && !fromMe && Date.now() - ts < 120000) {
      const target = pk.toUpperCase();
      S.pins.slice(0, 25).forEach(pin => {
        if (!pin.exp || pin.exp > Date.now()) {
          const w = PIN_META[pin.tp]?.w || pin.tp;
          sendPkt({ tp: 'PIN', to: target, tt: pin.tt, m: pin.d || '', lat: pin.lat, lon: pin.lon, rad: pin.rad || 40, ex: `${w}|${pin.id}|${pin.exp || 0}` });
        }
      });
      S.quests.filter(q => q.st === 0 || q.multi).slice(0, 15).forEach(q => {
        sendPkt({ tp: 'QUEST', to: target, tt: q.tt, m: q.d || '', lat: q.lat, lon: q.lon, amt: q.ru || 0, xp: q.xp || 100, ex: `${q.id}|${q.code || ''}|${q.multi ? '1' : '0'}|${q.exp || 0}` });
      });
    } else if (tp === 'GAME_OPEN' && hasGame() && isAdmin(pk)) {
      S.gameExp = Number(p.ex) || 0; S.gameOwner = pk; save();
    } else if (tp === 'GAME_STOP' && hasGame() && (isAdmin(pk) || pk === S.gameOwner)) {
      alert('⏹ Организатор объявил СТОП-ИГРУ. Тактический контур закрыт.');
      leaveGameCleanup(); return;
    } else if (tp === 'EMISSION') {
      const age = Date.now() - ts;
      if (age > 120000) return;
      const ph = parseInt(p.ex || '0', 10) || 0;
      const total = Math.max(15, amt || 90);
      const rem = Math.max(0, total - Math.floor(Math.max(0, age) / 1000));
      S.emit = { phase: ph, left: rem, ts };
      if (ph === 1 || ph === 2) window.ZPDA_RADIO?.playEmission?.();
      renderEmit();
    }
    save();
    const tag = document.activeElement?.tagName;
    if (tab === 1 && (tag === 'INPUT' || window.ZPDA_RADIO?.isRecording?.())) { renderChatOnly(); }
    else if (tab !== 4 && tag !== 'INPUT' && tag !== 'SELECT') render();
    else renderHdr();
  }

  async function connect() {
    if (!window.NostrTools) return;
    const gen = ++connGen;
    Object.values(sockets).forEach(ws => { try { ws.onclose = ws.onerror = null; ws.close(); } catch (_) {} });
    const since = Math.floor(Date.now() / 1000) - 86400;
    const tags = [await gameRoomTag(PUB_ROOM)];
    if (hasGame()) {
      tags.push(await gameRoomTag('GAME_MAIN'));
      for (const r of S.rooms) tags.push(await gameRoomTag(r.code));
    }
    const sub = JSON.stringify(['REQ', 'zpda', { kinds: [KIND], '#t': tags, since, limit: 200 }]);
    RELAYS.forEach(url => {
      let tmr = null;
      const open = () => {
        if (gen !== connGen) return;
        const ws = new WebSocket(url); sockets[url] = ws;
        const retry = () => { if (!tmr && gen === connGen) { renderHdr(); tmr = setTimeout(() => { tmr = null; open(); }, 4000); } };
        ws.onopen = () => {
          if (gen === connGen) {
            ws.send(sub);
            flushOutbox();
            renderHdr();
            if (Object.values(sockets).filter(w => w.readyState === 1).length === 1) {
              sendPing();
              sendPkt({ tp: 'SYNC_REQ', m: 'Запрос синхронизации' });
            }
          } else ws.close();
        };
        ws.onclose = ws.onerror = retry;
        ws.onmessage = e => {
          if (gen !== connGen) return;
          try {
            const a = JSON.parse(e.data);
            if (a[0] === 'EVENT' && a[2]) onEvent(a[2]);
            else if (a[0] === 'OK' && a[2] === true) {
              const oi = outbox.findIndex(x => x.evId === a[1]);
              if (oi >= 0) outbox.splice(oi, 1);
              if (evToMsg[a[1]]) {
                const mObj = S.msgs.find(m => m.id === evToMsg[a[1]]);
                if (mObj && !mObj.m.endsWith(' ✓') && !mObj.m.endsWith(' ✓✓')) {
                  mObj.m += ' ✓';
                  save();
                  if (tab === 1) renderChatOnly();
                }
              }
            }
          } catch (_) {}
        };
      };
      open();
    });
  }

  function renderEmit() {
    const el = document.getElementById('emitBar');
    if (!el) return;
    if (!S.emit || S.emit.left <= 0 || S.emit.phase === 0 || S.emit.phase === 3) {
      el.style.display = 'none'; document.body.classList.remove('noise'); return;
    }
    el.style.display = 'block';
    const titles = { 1: '⚠️ ВНИМАНИЕ: ПРИБЛИЖАЕТСЯ ВЫБРОС', 2: '☢ ВЫБРОС! В УКРЫТИЕ!' };
    el.textContent = `${titles[S.emit.phase] || ''} (${S.emit.left}с)`;
    if (S.emit.phase === 2) document.body.classList.add('noise'); else document.body.classList.remove('noise');
  }
  setInterval(() => {
    if (S.emit && S.emit.left > 0) {
      S.emit.left--;
      if (S.emit.left === 0) S.emit.phase = 3;
      renderEmit();
    }
  }, 1000);

  setInterval(() => {
    if (Object.values(sockets).some(w => w.readyState === 1)) sendPing();
  }, 45000);

  setInterval(() => {
    if (S.pins.some(p => p.exp > 0 && Date.now() >= p.exp)) {
      S.pins = S.pins.filter(p => !(p.exp > 0 && Date.now() >= p.exp));
      save();
      if (tab === 0) render();
    }
    if (activeHack) {
      activeHack.sec--;
      if (activeHack.sec <= 0) {
        const h = activeHack; activeHack = null;
        if (!h.isAttacker) {
          const loot = Math.floor((S.ru * 35) / 100);
          if (loot > 0) {
            S.ru -= loot; save();
            sendPkt({ tp: 'ROB_PAY', to: h.peerPk.toUpperCase(), ex: h.sid, amt: loot });
            alert(`⚠️ КПК ВЗЛОМАН! ${h.peerCall} скачал ${loot} RU!`);
          }
        } else {
          const peer = S.peers[h.peerPk];
          if (peer) peer.hackedAt = Date.now();
          save();
          alert(`⚡ Взлом завершён`);
        }
        render();
      } else renderHdr();
    }
    if (!S.escrow.length) return;
    const now = Date.now(); let ch = false;
    S.escrow = S.escrow.filter(tx => {
      if (now - tx.ts >= 180000) {
        S.ru += tx.amt;
        const mObj = S.msgs.find(m => m.id === tx.id);
        if (mObj) mObj.m = mObj.m.replace('⏳ ожидание...', '↩ Автовозврат');
        alert(`↩ Автовозврат ${tx.amt} RU (${tx.to} не в сети)`); ch = true; return false;
      }
      return true;
    });
    if (ch) { save(); render(); }
  }, 1000);

  function renderHdr() {
    const ok = Object.values(sockets).filter(w => w.readyState === 1).length;
    const hackBar = activeHack ? `<div style="background:#b71c1c;color:#fff;padding:6px 10px;display:flex;justify-content:space-between;align-items:center;font-size:11px;font-weight:bold"><span>${activeHack.isAttacker ? `⚡ ВЗЛОМ ${esc(activeHack.peerCall)}: ${activeHack.sec}с` : `⚠️ ВЗЛОМ ОТ ${esc(activeHack.peerCall)}: ${activeHack.sec}с!`}</span>${activeHack.isAttacker ? '' : '<div class="p-btn p-act" id="bAbortHack" style="padding:4px 8px"><span>СБРОС</span></div>'}</div>` : '';
    document.getElementById('hdr').innerHTML = `<div style="background:#181e1c;padding:7px 10px;display:flex;justify-content:space-between;align-items:center;border-bottom:1px solid #3c4844"><div><div style="font-weight:bold;font-size:13px">[ ${esc(S.call)}${isAdmin(getPub()) ? ' [ШТАБ]' : ''} ]</div><div style="font-size:10px;color:#86948e">${FACTIONS[S.fac]?.t || ''} • ${STATUSES[S.st] || ''} • ${S.ru} RU</div></div><div class="p-btn" id="btnSet" style="margin-right:4px"><span>⚙</span></div><div class="p-btn ${ok > 0 ? 'p-grn' : ''}" id="btnPing"><span>${ok > 0 ? `🌐 ${ok}/${RELAYS.length}` : '🟡 ПОИСК'}</span></div></div>${hackBar}`;
    document.getElementById('btnPing').onclick = connect;
    const bset = document.getElementById('btnSet'); if (bset) bset.onclick = () => { if (window.ZPDA_RADIO) ZPDA_RADIO.openSettingsModal(); };
    const bab = document.getElementById('bAbortHack');
    if (bab && activeHack) bab.onclick = () => {
      const h = activeHack; activeHack = null;
      sendPkt({ tp: 'ROB_ABORT', to: h.peerPk.toUpperCase(), ex: h.sid });
      renderHdr();
    };
  }
  function renderNav() {
    const names = ['🗺 КАРТА', '📡 СЕТЬ', '📋 ЗАДАЧИ', '📖 ВИКИ', '👤 ДОСЬЕ'];
    document.getElementById('nav').innerHTML = names.map((n, i) => `<div class="p-btn ${tab === i ? 'p-act' : ''}" style="flex:1;padding:8px 2px;font-size:10px" data-t="${i}"><span>${n}</span></div>`).join('');
    document.querySelectorAll('#nav .p-btn').forEach(b => b.onclick = () => { tab = +b.dataset.t; render(); });
  }

  const DETECT_RANGE_M = 100;
  const isPeerVisible = p => {
    if (!hasGame() || !p || p.c === 'BRIDGE' || p.pk === getPub().toLowerCase()) return false;
    if (isGameAdmin() || isAdmin(p.pk)) return true;
    const myRms = S.rooms.map(r => r.code.toUpperCase());
    if ((p.rooms || []).some(rc => myRms.includes(rc))) return true;
    return hasGps && p.lat != null && p.lon != null && distM(myLat, myLon, p.lat, p.lon) <= DETECT_RANGE_M;
  };
  const isPinVisible = p => {
    if (!hasGame() || !p) return false;
    if (!p.rm || p.rm === 'GAME_MAIN' || isGameAdmin()) return true;
    return S.rooms.some(r => r.code.toUpperCase() === p.rm.toUpperCase());
  };
  function getFilteredPins() {
    const myPk = getPub().toLowerCase();
    return S.pins.filter(p => {
      if (!isPinVisible(p)) return false;
      if (pinGrpFilter === 'SQUAD') return !!(p.rm && p.rm !== 'GAME_MAIN');
      if (pinDistMax > 0 && hasGps && distM(myLat, myLon, p.lat, p.lon) > pinDistMax) return false;
      if (pinGrpFilter === "MINE") return (p.apk || "").toLowerCase() === myPk;
      if (pinGrpFilter === "FAC") {
        const peer = S.peers[(p.apk || "").toLowerCase()];
        return ((p.apk || "").toLowerCase() === myPk ? S.fac : (peer ? peer.f : -1)) === S.fac;
      }
      if (pinGrpFilter === "STAFF") return isAdmin((p.apk || "").toLowerCase());
      return true;
    });
  }
  function drawMap() {
    const cvs = document.getElementById('mCvs');
    if (!cvs) return;
    const w = cvs.clientWidth, h = cvs.clientHeight;
    if (!w || !h) return;
    cvs.width = w; cvs.height = h;
    const ctx = cvs.getContext('2d');
    ctx.fillStyle = '#101413'; ctx.fillRect(0, 0, w, h);
    const toW = (la, lo) => {
      const n = Math.pow(2, mapZoom), rad = la * Math.PI / 180;
      return { x: ((lo + 180) / 360) * n * 256, y: ((1 - Math.log(Math.tan(rad) + 1 / Math.cos(rad)) / Math.PI) / 2) * n * 256 };
    };
    const cw = toW(mapLat, mapLon), lw = cw.x - w / 2, tw = cw.y - h / 2, maxT = Math.pow(2, mapZoom);
    ctx.save();
    ctx.filter = 'invert(100%) hue-rotate(180deg) brightness(88%) contrast(115%) sepia(25%)';
    for (let tx = Math.floor(lw / 256); tx <= Math.floor((lw + w) / 256); tx++) {
      for (let ty = Math.floor(tw / 256); ty <= Math.floor((tw + h) / 256); ty++) {
        if (ty < 0 || ty >= maxT) continue;
        const wx = ((tx % maxT) + maxT) % maxT, k = `${mapZoom}/${wx}/${ty}`;
        let img = tiles.get(k);
        if (!img) {
          img = new Image(); img.crossOrigin = 'anonymous';
          img.src = `https://${['tile', 'openstreetmap', 'org'].join('.')}/${k}.png`;
          img.onload = () => { if (tab === 0) drawMap(); };
          tiles.set(k, img);
        }
        if (img.complete && img.naturalWidth > 0) ctx.drawImage(img, Math.round(tx * 256 - lw), Math.round(ty * 256 - tw), 256, 256);
      }
    }
    ctx.restore();
    hits.length = 0;

    getFilteredPins().forEach(p => {
      const m = PIN_META[p.tp] || PIN_META.ANOMALY;
      const pt = toW(p.lat, p.lon), sx = pt.x - lw, sy = pt.y - tw;
      const mpp = 156543.03 * Math.cos(p.lat * Math.PI / 180) / Math.pow(2, mapZoom);
      const rPx = Math.max(8, (p.rad || 40) / mpp);
      if (sx < -rPx - 30 || sx > w + rPx + 30 || sy < -rPx - 30 || sy > h + rPx + 30) return;
      ctx.beginPath(); ctx.arc(sx, sy, rPx, 0, Math.PI * 2);
      ctx.fillStyle = m.c + '26'; ctx.fill();
      ctx.strokeStyle = m.c + 'aa'; ctx.lineWidth = 1.5; ctx.stroke();
    });

    const labelsRects = [];
    const badge = (la, lo, col, ico, lbl, sub, pinObj) => {
      const p = toW(la, lo), sx = p.x - lw, sy = p.y - tw;
      if (sx < -30 || sx > w + 30 || sy < -30 || sy > h + 30) return;
      ctx.beginPath(); ctx.arc(sx, sy, 13, 0, Math.PI * 2);
      ctx.fillStyle = '#181e1c'; ctx.fill();
      ctx.strokeStyle = col; ctx.lineWidth = 2; ctx.stroke();
      ctx.font = 'bold 14px monospace'; ctx.textAlign = 'center'; ctx.textBaseline = 'middle';
      ctx.fillStyle = col; ctx.fillText(ico, sx, sy + 1);
      ctx.font = 'bold 11px monospace'; ctx.textAlign = 'left';
      let ly = sy + 1;
      while (labelsRects.some(r => Math.abs(r.x - (sx + 17)) < 85 && Math.abs(r.y - ly) < 14)) ly += 14;
      labelsRects.push({ x: sx + 17, y: ly });
      ctx.fillText(lbl, sx + 17, ly);
      hits.push({ sx, sy, la, lo, lbl, sub, pin: pinObj || null });
    };

    if (hasGps) badge(myLat, myLon, '#7FB069', '🧭', S.call, 'Ваша позиция');
    Object.values(S.peers).filter(p => isPeerVisible(p) && p.lat && p.lon && (Date.now() - (p.seen || 0) <= 1800000)).forEach(p => {
      const d = hasGps ? ` (${Math.round(distM(myLat, myLon, p.lat, p.lon))} м)` : '';
      badge(p.lat, p.lon, FACTIONS[p.f]?.c || '#fff', '👤', `${p.c}${d}`, FACTIONS[p.f]?.t || '');
    });
    getFilteredPins().forEach(p => {
      const m = PIN_META[p.tp] || PIN_META.ANOMALY;
      const d = hasGps ? ` [${Math.round(distM(myLat, myLon, p.lat, p.lon))} м]` : '';
      badge(p.lat, p.lon, m.c, m.i, `${p.tt}${d}`, `${m.t} • радиус ${p.rad || 40} м • от ${p.a}${p.d ? '\n' + p.d : ''}`, p);
    });

    const cx = w / 2, cy = h / 2;
    ctx.strokeStyle = '#CFAF70'; ctx.lineWidth = 2;
    ctx.beginPath();
    ctx.moveTo(cx - 14, cy); ctx.lineTo(cx - 4, cy);
    ctx.moveTo(cx + 4, cy); ctx.lineTo(cx + 14, cy);
    ctx.moveTo(cx, cy - 14); ctx.lineTo(cx, cy - 4);
    ctx.moveTo(cx, cy + 4); ctx.lineTo(cx, cy + 14);
    ctx.stroke();
    ctx.beginPath(); ctx.arc(cx, cy, 10, 0, Math.PI * 2); ctx.stroke();

    const aimEl = document.getElementById('mAim');
    if (aimEl) aimEl.textContent = `ПРИЦЕЛ: ${mapLat.toFixed(4)}, ${mapLon.toFixed(4)} • Целей: ${hits.length}`;
  }
  function canHack(peer) {
    if (!peer || peer.lat == null || peer.lon == null || !hasGps) return 'Нет GPS';
    if (S.emit && S.emit.phase === 2) return 'Выброс';
    const d = distM(myLat, myLon, peer.lat, peer.lon);
    if (d > HACK_RANGE_M) return `Далеко (${d.toFixed(0)} м > ${HACK_RANGE_M} м)`;
    if (peer.hackedAt && Date.now() - peer.hackedAt < HACK_COOLDOWN_MS) return 'Кулдаун 45 мин';
    return '';
  }
  async function startHack(peer) {
    if (activeHack) { alert('Взлом уже выполняется'); return; }
    const err = canHack(peer);
    if (err) { alert(err); return; }
    const sid = crypto.randomUUID().slice(0, 8);
    const pkt = await sendPkt({ tp: 'ROB_REQ', to: peer.pk.toUpperCase(), ex: sid, lat: myLat, lon: myLon });
    if (!pkt) return;
    activeHack = { sid, peerPk: peer.pk, peerCall: peer.c, sec: 20, isAttacker: true };
    renderHdr();
  }

  function fmtPinLeft(exp) {
    if (!exp || exp <= 0) return ' • бессрочно';
    const sec = Math.max(0, Math.floor((exp - Date.now()) / 1000));
    const h = Math.floor(sec / 3600), m = Math.floor((sec % 3600) / 60);
    return h >= 24 ? ` • ${Math.floor(h / 24)}д ${h % 24}ч` : (h > 0 ? ` • ${h}ч ${m}м` : ` • ${m}м`);
  }

  function openPinModal() {
    const isAdm = isAdmin(getPub());
    const types = Object.entries(PIN_META).filter(([k]) => k !== 'QUEST' && (k !== 'BASE' || isAdm));
    const box = document.createElement('div');
    box.style.cssText = 'position:fixed;inset:0;background:rgba(0,0,0,.75);z-index:1000;display:flex;align-items:center;justify-content:center;padding:12px';
    box.innerHTML = `<div class="p-card" style="max-width:360px;width:100%;border-color:#cfaf70">
      <div style="color:#cfaf70;font-weight:bold;margin-bottom:8px">📌 Новая метка на карту</div>
      <select id="mpType" class="p-inp" style="margin-bottom:6px">${types.map(([k, m]) => `<option value="${k}">${m.i} ${m.t}</option>`).join('')}</select>
      <label style="display:block;font-size:11px;margin:4px 0"><input type="radio" name="mpSrc" value="aim" checked> 🎯 По прицелу карты (${mapLat.toFixed(4)}, ${mapLon.toFixed(4)})</label>
      <label style="display:block;font-size:11px;margin:4px 0 6px"><input type="radio" name="mpSrc" value="gps" ${hasGps ? '' : 'disabled'}> 📍 По моим GPS (${myLat.toFixed(4)}, ${myLon.toFixed(4)})</label>
      <select id="mpScope" class="p-inp" style="margin-bottom:6px"><option value="GAME_MAIN">🌐 Общая метка (видят все в игре)</option>${S.rooms.map(r => `<option value="${esc(r.code)}" ${room === r.code ? 'selected' : ''}>🔒 Только отряд: ${esc(r.alias || r.code)}</option>`).join('')}</select><input id="mpTit" class="p-inp" placeholder="Название точки" style="margin-bottom:6px">
      <input id="mpDesc" class="p-inp" placeholder="Примечание" style="margin-bottom:6px">
      <div style="display:flex;gap:6px;margin-bottom:8px">
        <input id="mpRad" class="p-inp" type="number" value="40" placeholder="Радиус (м)" style="flex:1">
        <select id="mpTtl" class="p-inp" style="flex:1.2">
          <option value="3600000">Срок: 1 час</option>
          <option value="86400000" selected>Срок: Сутки (24 ч)</option>
          <option value="604800000">Срок: Неделя (7 дн.)</option>
          <option value="0">Срок: Бессрочно</option>
        </select>
      </div>
      <div style="display:flex;gap:6px"><div class="p-btn" style="flex:1" id="mpCan"><span>Отмена</span></div><div class="p-btn p-act" style="flex:1" id="mpOk"><span>Установить</span></div></div>
    </div>`;
    document.body.appendChild(box);
    const selType = box.querySelector('#mpType'), selTtl = box.querySelector('#mpTtl');
    selType.onchange = () => { if (selType.value === 'BASE') selTtl.value = '0'; };
    box.querySelector('#mpCan').onclick = () => box.remove();
    box.querySelector('#mpOk').onclick = async () => {
      const code = selType.value;
      const wireCode = PIN_META[code]?.w || code;
      const useGps = box.querySelector('input[name="mpSrc"]:checked')?.value === 'gps' && hasGps;
      const la = useGps ? myLat : mapLat, lo = useGps ? myLon : mapLon;
      const tt = box.querySelector('#mpTit').value.trim() || PIN_META[code].t;
      const d = box.querySelector('#mpDesc').value.trim();
      const rad = Math.max(10, Math.min(500, parseInt(box.querySelector('#mpRad').value || '40', 10) || 40));
      const ttlMs = parseInt(selTtl.value || '86400000', 10);
      const exp = ttlMs > 0 ? Date.now() + ttlMs : 0;
      const pid = crypto.randomUUID().slice(0, 10);
      const pinRm = (box.querySelector('#mpScope')?.value || 'GAME_MAIN').toUpperCase();
      const pkt = await sendPkt({ tp: 'PIN', rm: 'GAME_MAIN', tt, m: d, lat: la, lon: lo, rad, ex: `${wireCode}|${pid}|${exp}|${pinRm}` });
      if (pkt) { S.pins.unshift({ id: pid, tp: code, tt, d, lat: la, lon: lo, rad, exp, rm: pinRm, a: S.call, apk: getPub().toLowerCase() }); save(); }
      box.remove(); render();
    };
  }

  function showHitModal(h) {
    const canDel = h.pin && (isAdmin(getPub()) || h.pin.apk === getPub().toLowerCase() || h.pin.a === S.call);
    const ttlTxt = h.pin ? fmtPinLeft(h.pin.exp) : '';
    const box = document.createElement('div');
    box.style.cssText = 'position:fixed;inset:0;background:rgba(0,0,0,.75);z-index:1000;display:flex;align-items:center;justify-content:center;padding:12px';
    box.innerHTML = `<div class="p-card" style="max-width:340px;width:100%;border-color:#cfaf70">
      <div style="color:#cfaf70;font-weight:bold;margin-bottom:4px">${esc(h.lbl)}</div>
      <div style="white-space:pre-wrap;font-size:11px;margin-bottom:6px">${esc(h.sub + ttlTxt)}</div>
      <div style="font-size:10px;color:#86948e;margin-bottom:8px">Координаты: ${h.la.toFixed(5)}, ${h.lo.toFixed(5)}</div>
      <div style="display:flex;gap:6px">${canDel ? '<div class="p-btn p-red" style="flex:1" id="hmDel"><span>🗑 Удалить</span></div>' : ''}<div class="p-btn" style="flex:1" id="hmCls"><span>Закрыть</span></div></div>
    </div>`;
    document.body.appendChild(box);
    box.querySelector('#hmCls').onclick = () => box.remove();
    const delBtn = box.querySelector('#hmDel');
    if (delBtn && h.pin) delBtn.onclick = async () => {
      if (!S.delPins.includes(h.pin.id)) S.delPins.push(h.pin.id);
      S.pins = S.pins.filter(x => x.id !== h.pin.id);
      await sendPkt({ tp: 'PIN_DEL', ex: h.pin.id });
      save(); box.remove(); render();
    };
  }
  function renderChatOnly() {
    const cb = document.getElementById('cBox');
    if (!cb) return;
    const isDm = dmPeer !== 'ALL', myPk = getPub().toLowerCase();
    const list = S.msgs.filter(m => isDm ? (m.to !== 'ALL' && (m.pk === dmPeer || m.to === dmPeer)) : (m.to === 'ALL' && m.rm === room));
    cb.innerHTML = list.map(m => {
      const fc = FACTIONS[m.f] || FACTIONS[0];
      const col = m.adm ? '#cfaf70' : (fc.c || '#dce3df');
      const tag = (m.pk && m.pk.length >= 4 && !m.c.includes('#')) ? ` #${m.pk.slice(-4).toUpperCase()}` : '';
      const facTag = fc.t ? ` [${fc.t}]` : '';
      const admTag = m.adm ? ' [ШТАБ]' : '';
      const brd = m.adm ? 'border-color:#cfaf70;' : '';
      const vBtn = m.vb ? `<div class="p-btn p-grn" style="margin-top:4px;display:inline-block" data-vb="${esc(m.id)}"><span>▶ СЛУШАТЬ РАЦИЮ (${m.vs || 2} сек)</span></div>` : '';
      const gBtn = (m.lat != null && m.lon != null) ? `<div class="p-btn" style="margin-top:4px;display:inline-block;border-color:#7fb069;color:#7fb069" data-gmap="${m.lat},${m.lon}"><span>🎯 ПОКАЗАТЬ НА КАРТЕ (${Number(m.lat).toFixed(4)}, ${Number(m.lon).toFixed(4)})</span></div>` : '';
      return `<div class="p-card ${m.out ? 'out' : ''}" style="${brd}"><div style="color:${col};font-size:10px;font-weight:bold">${esc(m.c + tag + facTag + admTag)} • ${m.time}</div><div style="margin-top:2px">${linkify(m.m)}</div>${vBtn}${gBtn}</div>`;
    }).join('');
    cb.scrollTop = cb.scrollHeight;
    cb.querySelectorAll('[data-vb]').forEach(b => b.onclick = () => {
      const item = S.msgs.find(x => x.id === b.dataset.vb), card = b.closest('.p-card');
      if (item?.vb && card && window.ZPDA_RADIO) ZPDA_RADIO.showPlayerIn(card, item.vb);
    });
    cb.querySelectorAll('[data-gmap]').forEach(b => b.onclick = () => {
      const [la, lo] = b.dataset.gmap.split(',').map(Number);
      mapLat = la; mapLon = lo; mapZoom = 16; tab = 0; render();
    });
  }
  function render() {
    renderHdr(); renderNav();
    const scr = document.getElementById('scr'), myPk = getPub().toLowerCase(), myAdm = isAdmin(myPk);
    if ((tab === 0 || tab === 2) && !hasGame()) {
      const canCreate = isAdmin(myPk);
      scr.innerHTML = `<div style="padding:12px;display:flex;flex-direction:column;justify-content:center;height:100%">
        <div class="p-card" style="border-color:#cfaf70;padding:14px">
          <div style="color:#cfaf70;font-weight:bold;font-size:13px;margin-bottom:6px">🔒 ТАКТИЧЕСКИЙ КОНТУР ЗАБЛОКИРОВАН</div>
          <div style="font-size:11px;color:#86948e;margin-bottom:10px">Карта, GPS, метки, задачи и закрытые каналы изолированы. Введите Код допуска игры.<br><br>Открытое Радио Базы (<b>ZONE-PUBLIC</b>) и <b>ВИКИ</b> доступны без кода.</div>
          <input id="gkInp" class="p-inp" value="${esc(pendingGameKey)}" placeholder="Код допуска игры (напр. КОРДОН-26)" style="margin-bottom:8px;text-transform:uppercase">${canCreate ? '<select id="gkDur" class="p-inp" style="margin-bottom:8px"><option value="21600000">⏱ Длительность: 6 часов</option><option value="43200000" selected>⏱ Длительность: 12 часов</option><option value="86400000">⏱ Длительность: 24 часа</option><option value="172800000">⏱ Длительность: 48 часов</option><option value="0">♾ Без таймера (до Стоп-игры)</option></select>' : ''}
          <div class="p-btn p-grn" id="gkJoin" style="margin-bottom:${canCreate ? '8px' : '0'}"><span id="gkJoinLbl">🔑 ВОЙТИ В ИГРУ ПО КОДУ</span></div>
          ${canCreate ? '<div class="p-btn p-act" id="gkCreate"><span>👑 СОЗДАТЬ НОВУЮ ИГРУ (ОРГАНИЗАТОР)</span></div>' : ''}
        </div>
      </div>`;
      document.getElementById('gkJoin').onclick = () => { const lbl = document.getElementById('gkJoinLbl'); verifyAndJoinGame(document.getElementById('gkInp').value || '', msg => { if (lbl) lbl.textContent = msg || '🔑 ВОЙТИ В ИГРУ ПО КОДУ'; }); };
      const bCr = document.getElementById('gkCreate');
      if (bCr) bCr.onclick = async () => { const k = (document.getElementById('gkInp').value || '').trim().toUpperCase().slice(0, 32) || ('ZONE-' + Math.floor(1000 + Math.random() * 9000)); const dur = Number(document.getElementById('gkDur')?.value || 0); const exp = dur > 0 ? (Date.now() + dur) : 0; resetGameWorld(); S.gameKey = k; S.gameOwner = myPk; S.gameExp = exp; room = 'GAME_MAIN'; save(); connect(); await sendPkt({ tp: 'GAME_OPEN', rm: 'GAME_MAIN', m: `Игра ${k} открыта`, ex: String(exp) }); sendPing(); render(); alert(`👑 Игра «${k}» создана! Открыт общий чат игры.`); };
      return;
    }
    if (tab === 0) {
      const peerRows = Object.values(S.peers).filter(p => isPeerVisible(p) && p.lat && p.lon && (Date.now() - (p.seen || 0) <= 1800000)).map(p => {
        const fc = FACTIONS[p.f] || FACTIONS[0];
        const d = hasGps ? ` [${Math.round(distM(myLat, myLon, p.lat, p.lon))} м]` : '';
        return `<div class="p-card" style="padding:6px 8px;margin-bottom:4px;color:${fc.c};font-size:11px;font-weight:bold;cursor:pointer" data-fly="${p.lat},${p.lon}">👤 ${esc(p.c)}${d}</div>`;
      }).join('');
      const pinRows = getFilteredPins().map(p => {
        const m = PIN_META[p.tp] || PIN_META.ANOMALY;
        const d = hasGps ? ` [${Math.round(distM(myLat, myLon, p.lat, p.lon))} м]` : '';
        return `<div class="p-card" style="padding:6px 8px;margin-bottom:4px;display:flex;justify-content:space-between;align-items:center;cursor:pointer" data-pid="${esc(p.id)}"><span style="color:${m.c};font-size:11px;font-weight:bold">${m.i} ${esc(p.tt)}${d}</span><span style="color:#86948e;font-size:10px">${esc(p.a)}</span></div>`;
      }).join('');
      const listHtml = (peerRows + pinRows) || '<div style="color:#86948e;font-size:11px;padding:4px">На карте пока нет меток и сталкеров рядом.</div>';

      scr.innerHTML = `<div style="display:flex;flex-direction:column;height:100%;padding:6px">
        <div style="background:#181e1c;border:1px solid #3c4844;padding:4px 8px;font-size:10px;color:#cfaf70;margin-bottom:5px;border-radius:4px" id="mAim">ПРИЦЕЛ: ${mapLat.toFixed(4)}, ${mapLon.toFixed(4)}</div>
        <div style="position:relative;height:52%;min-height:190px;border:1px solid #3c4844;border-radius:5px;overflow:hidden">
          <canvas id="mCvs" style="width:100%;height:100%;display:block;touch-action:none"></canvas>
          <div style="position:absolute;right:8px;top:8px;display:flex;flex-direction:column;gap:4px">
            <div class="p-btn ${mapFollow ? 'p-grn' : 'p-act'}" id="bMe"><span>${mapFollow ? '◎ СЛЕЖУ' : '◎ Я'}</span></div>
            <div class="p-btn" id="zIn"><span>+</span></div>
            <div class="p-btn" id="zOut"><span>-</span></div>
          </div>
        </div>
        <div style="display:flex;gap:6px;margin:5px 0">
          <div class="p-btn p-grn" style="flex:1" id="bGps"><span>📍 МАЯК В СЕТЬ</span></div>
          <div class="p-btn p-act" style="flex:1" id="bPin"><span>📌 МЕТКА НА КАРТУ</span></div>
        </div>
        <div style="display:flex;gap:4px;overflow-x:auto;margin-bottom:5px">
          ${[[0,"🌐 ВСЕ"],[50000,"<50КМ"],[5000,"<5КМ"],[1000,"<1КМ"]].map(([d,l])=>`<div class="chip ${pinDistMax===d?'act':''}" data-pdist="${d}">${l}</div>`).join("")}
          ${[["ALL","👥 ВСЕ"],["MINE","⭐ МОИ"],["SQUAD","🔒 ОТРЯД"],["FAC","🛡 ФРАКЦИЯ"],["STAFF","👑 ШТАБ"]].map(([g,l])=>`<div class="chip ${pinGrpFilter===g?'act':''}" data-pgrp="${g}">${l}</div>`).join("")}
        </div>
        <div style="flex:1;overflow-y:auto">${listHtml}</div>
      </div>`;
      drawMap();
      const cvs = document.getElementById('mCvs');
      let drag = null, moved = false, pinchD0 = 0, pinchZ0 = mapZoom;
      cvs.ontouchstart = e => {
        if (e.touches.length === 2) {
          drag = null;
          pinchD0 = Math.hypot(e.touches[0].clientX - e.touches[1].clientX, e.touches[0].clientY - e.touches[1].clientY);
          pinchZ0 = mapZoom;
        }
      };
      cvs.ontouchmove = e => {
        if (e.touches.length === 2 && pinchD0 > 0) {
          e.preventDefault();
          const d = Math.hypot(e.touches[0].clientX - e.touches[1].clientX, e.touches[0].clientY - e.touches[1].clientY);
          const nz = Math.max(4, Math.min(18, Math.round(pinchZ0 + Math.log2(d / pinchD0))));
          if (nz !== mapZoom) { mapZoom = nz; drawMap(); }
        }
      };
      cvs.ontouchend = () => { pinchD0 = 0; };
      cvs.onpointerdown = e => { if (pinchD0) return; drag = { x: e.clientX, y: e.clientY, la: mapLat, lo: mapLon }; moved = false; };
      cvs.onpointermove = e => {
        if (!drag || pinchD0) return;
        if (Math.hypot(e.clientX - drag.x, e.clientY - drag.y) > 6) { moved = true; if (mapFollow) { mapFollow = false; const bm = document.getElementById("bMe"); if (bm) { bm.className = "p-btn p-act"; bm.innerHTML = "<span>◎ Я</span>"; } } }
        const k = 360 / (Math.pow(2, mapZoom) * 256);
        mapLon = drag.lo - (e.clientX - drag.x) * k;
        mapLat = Math.max(-85, Math.min(85, drag.la + (e.clientY - drag.y) * k * Math.cos(drag.la * Math.PI / 180)));
        drawMap();
      };
      cvs.onpointerup = e => {
        if (drag && !moved) {
          const r = cvs.getBoundingClientRect(), x = e.clientX - r.left, y = e.clientY - r.top;
          const hit = [...hits].reverse().find(h => Math.hypot(x - h.sx, y - h.sy) <= 36);
          if (hit) showHitModal(hit);
        }
        drag = null;
      };
      cvs.onpointercancel = () => { drag = null; };
      scr.querySelectorAll('[data-fly]').forEach(el => el.onclick = () => {
        const [la, lo] = el.dataset.fly.split(',').map(Number);
        mapLat = la; mapLon = lo; mapZoom = 16; drawMap();
      });
      scr.querySelectorAll('[data-pid]').forEach(el => el.onclick = () => {
        const p = S.pins.find(x => x.id === el.dataset.pid); if (!p) return;
        mapLat = p.lat; mapLon = p.lon; mapZoom = 16; drawMap();
        const m = PIN_META[p.tp] || PIN_META.ANOMALY;
        showHitModal({ la: p.lat, lo: p.lon, lbl: `${m.i} ${p.tt}`, sub: `${m.t} • радиус ${p.rad || 40} м • от ${p.a}${p.d ? '\n' + p.d : ''}`, pin: p });
      });
      scr.querySelectorAll("[data-pdist]").forEach(el => el.onclick = () => { pinDistMax = +el.dataset.pdist; render(); });
      scr.querySelectorAll("[data-pgrp]").forEach(el => el.onclick = () => { pinGrpFilter = el.dataset.pgrp; render(); });
      document.getElementById('bMe').onclick = () => { if (!hasGps) { startGps(); return; } mapFollow = !mapFollow; mapLat = myLat; mapLon = myLon; if (mapZoom < 15) mapZoom = 16; render(); };
      document.getElementById('zIn').onclick = () => { mapZoom = Math.min(18, mapZoom + 1); drawMap(); };
      document.getElementById('zOut').onclick = () => { mapZoom = Math.max(4, mapZoom - 1); drawMap(); };
      document.getElementById('bGps').onclick = async () => { if (!hasGps) { startGps(); return; } await sendPkt({ tp: 'GPS', m: 'Координаты маяка', lat: myLat, lon: myLon }); alert('📍 Координаты отправлены'); };
      document.getElementById('bPin').onclick = openPinModal;
    } else if (tab === 1) {
      const keepFocus = document.activeElement?.id === 'cInp', keepVal = keepFocus ? document.getElementById('cInp').value : '';
      const curRm = S.rooms.find(x => x.code === room), rmTitle = room === PUB_ROOM ? PUB_ROOM : (curRm?.alias || room);
      const isDm = dmPeer !== 'ALL';
      const subBar = `<div style="display:flex;gap:5px;margin-bottom:5px">${['💬 ЧАТЫ', '📰 СВОДКА', '👥 КОНТАКТЫ'].map((t, i) => `<div class="p-btn ${netSub === i ? 'p-act' : ''}" style="flex:1" data-ns="${i}"><span>${t}</span></div>`).join('')}</div>`;
      const offlineBar = netSub === 2 ? `<div style="display:flex;justify-content:flex-end;margin-bottom:5px"><div class="p-btn" id="bPruneOff"><span>🧹 ОФФЛАЙН (>1Ч)</span></div></div>` : '';
      const chBar = netSub === 0 ? `<div style="display:flex;gap:5px;overflow-x:auto;margin-bottom:5px"><div class="chip ${!isDm && room === PUB_ROOM ? 'act' : ''}" data-rm="${PUB_ROOM}">📡 ${PUB_ROOM}</div>${hasGame() ? `<div class="chip ${!isDm && room === 'GAME_MAIN' ? 'act' : ''}" data-rm="GAME_MAIN">🎮 ЭФИР ИГРЫ</div>` : ''}${hasGame() ? S.rooms.map(r => `<div class="chip ${!isDm && room === r.code ? 'act' : ''}" data-rm="${esc(r.code)}">🔒 ${esc(r.alias || r.code)}</div>`).join('') + '<div class="chip" id="addRm">+ КАНАЛ</div>' : ''}</div>` : '';
      const dmBar = (netSub === 0 && isDm) ? `<div style="display:flex;justify-content:space-between;align-items:center;background:#1d2a24;border:1px solid #7fb069;padding:4px 8px;border-radius:4px;margin-bottom:5px"><span style="color:#7fb069;font-size:11px;font-weight:bold">🔒 ЛС: ${esc(dmTitle)}</span><div style="display:flex;gap:4px"><div class="p-btn p-act" id="bTx"><span>💸 RU</span></div><div class="p-btn" id="bClrDm"><span>🧹</span></div></div></div>` : '';
      const rmP = window.ZPDA_RADIO?.getRoomPrefs ? ZPDA_RADIO.getRoomPrefs(room) : { sound: true, voice: true };
      const chCfgBar = (netSub === 0 && !isDm) ? `<div style="display:flex;justify-content:space-between;align-items:center;background:#1a211e;border:1px solid ${room === PUB_ROOM ? '#3c4844' : '#cfaf70'};padding:4px 8px;border-radius:4px;margin-bottom:5px"><span style="color:${room === PUB_ROOM ? '#86948e' : '#cfaf70'};font-size:11px">${room === PUB_ROOM ? '📡 ОБЩИЙ ЭФИР' : `🔒 ${esc(rmTitle)}`}</span><div style="display:flex;gap:4px"><div class="p-btn ${rmP.sound ? 'p-grn' : ''}" id="bRmSnd"><span>${rmP.sound ? '🔊' : '🔇'}</span></div><div class="p-btn ${rmP.voice ? 'p-grn' : ''}" id="bRmVoc"><span>${rmP.voice ? '🎙 АВТО' : '🎙 ВЫКЛ'}</span></div>${room !== PUB_ROOM ? '<div class="p-btn p-grn" id="bInv"><span>➕</span></div><div class="p-btn" id="bChCfg"><span>⚙</span></div>' : ''}</div></div>` : '';
      const micOk = window.ZPDA_RADIO?.isMicReady();
      const micBtn = micOk ? `<div class="p-btn" id="bMic" style="border-color:#7fb069;color:#7fb069"><span>🎙</span></div>` : `<div class="p-btn p-act" id="bMicOn"><span>🎤 ВКЛ</span></div>`;
      const inBar = netSub === 0 ? `<div style="display:flex;gap:5px;padding-top:6px"><div class="p-btn p-grn" id="bChatGps"><span>📍</span></div><input id="cInp" class="p-inp" style="flex:1" placeholder="Передача в ${esc(isDm ? dmTitle : rmTitle)}...">${micBtn}<div class="p-btn p-act" id="bSnd"><span>➤</span></div></div>` : '';
      let body = '';
      if (netSub === 0) body = `<div id="cBox" style="flex:1;overflow-y:auto"></div>`;
      else if (netSub === 1) body = `<div style="flex:1;overflow-y:auto">${S.news.length ? S.news.map(n => `<div class="p-card"><div style="color:#cfaf70;font-weight:bold">[${esc(n.time)}] ${esc(n.a)}: ${esc(n.tt)}</div><div style="margin-top:3px">${linkify(n.b)}</div></div>`).join('') : 'Сводок пока нет.'}</div>`;
      else {
        const list = Object.values(S.peers).filter(p => isPeerVisible(p));
        body = `<div style="margin-bottom:5px"><div class="p-btn p-act" id="bClrPeers"><span>🧹 УБРАТЬ ОФЛАЙН (>1 ЧАСА)</span></div></div><div style="flex:1;overflow-y:auto">${list.length ? list.map(p => {
          const fc = FACTIONS[p.f] || FACTIONS[0], d = (hasGps && p.lat) ? ` • ${Math.round(distM(myLat, myLon, p.lat, p.lon))} м` : '';
          return `<div class="p-card"><div style="color:${fc.c};font-weight:bold">${esc(p.c)} [${fc.t}]${p.unr ? ` (+${p.unr})` : ''}</div><div style="font-size:10px;color:#86948e">${STATUSES[p.st] || ''}${d}</div><div style="display:flex;gap:5px;margin-top:6px"><div class="p-btn p-grn" style="flex:1" data-dm="${esc(p.pk)}"><span>💬 ЛС</span></div><div class="p-btn p-act" style="flex:1" data-ptx="${esc(p.pk)}"><span>💸 RU</span></div><div class="p-btn p-red" style="flex:1" data-phk="${esc(p.pk)}"><span>⚡ ВЗЛОМ</span></div></div></div>`;
        }).join('') : 'В эфире пока никого нет.'}</div>`;
      }
      scr.innerHTML = `<div style="display:flex;flex-direction:column;height:100%;padding:6px">${subBar}${offlineBar}${chBar}${dmBar}${chCfgBar}${body}${inBar}</div>`;
      scr.querySelectorAll('[data-ns]').forEach(b => b.onclick = () => { netSub = +b.dataset.ns; render(); });
      scr.querySelectorAll('[data-rm]').forEach(b => b.onclick = () => { room = b.dataset.rm; dmPeer = 'ALL'; render(); });
      const bcp = document.getElementById('bClrPeers'); if (bcp) bcp.onclick = () => { const cut = Date.now() - 3600000; let del = 0; Object.keys(S.peers).forEach(k => { if ((S.peers[k]?.ts || 0) < cut) { delete S.peers[k]; del++; } }); save(); render(); alert(`🧹 Убрано офлайн-контактов: ${del}`); };
      scr.querySelectorAll('[data-dm]').forEach(b => b.onclick = () => { const p = S.peers[b.dataset.dm]; if (!p) return; p.unr = 0; dmPeer = p.pk; dmTitle = p.c; netSub = 0; save(); render(); });
      scr.querySelectorAll('[data-phk]').forEach(b => b.onclick = () => { const p = S.peers[b.dataset.phk]; if (p) startHack(p); });
      scr.querySelectorAll('[data-ptx]').forEach(b => b.onclick = () => { const p = S.peers[b.dataset.ptx]; if (!p) return; dmPeer = p.pk; dmTitle = p.c; netSub = 0; render(); document.getElementById('bTx')?.click(); });
      if (netSub === 0) renderChatOnly();

      const arm = document.getElementById('addRm');
      if (arm) arm.onclick = () => {
        const c = (prompt('Код закрытого канала:') || '').trim().toUpperCase().slice(0, 24);
        if (c && c !== PUB_ROOM && !S.rooms.some(x => x.code === c)) { S.rooms.push({ code: c, alias: c }); room = c; dmPeer = 'ALL'; save(); connect(); render(); }
      };
      const bRs = document.getElementById('bRmSnd'); if (bRs) bRs.onclick = () => { ZPDA_RADIO?.toggleRoomPref?.(room, "sound"); render(); }; const bRv = document.getElementById('bRmVoc'); if (bRv) bRv.onclick = () => { ZPDA_RADIO?.toggleRoomPref?.(room, "voice"); render(); }; const binv = document.getElementById('bInv');
      if (binv) binv.onclick = async () => {
        const list = Object.values(S.peers).filter(p => p.c !== 'BRIDGE' && p.pk !== myPk);
        if (!list.length) { alert('Список контактов пуст'); return; }
        const pick = prompt('Кого позвать? Введите номер:\n' + list.map((p, i) => `${i + 1}. ${p.c}`).join('\n'));
        const target = list[parseInt(pick || '0', 10) - 1]; if (!target) return;
        await sendPkt({ tp: 'ROOM_INV', to: target.pk.toUpperCase(), rm: PUB_ROOM, tt: rmTitle, m: `Приглашение в закрытый канал ${room}`, ex: room });
        alert(`📡 Приглашение отправлено для ${target.c}`);
      };
      const bcfg = document.getElementById('bChCfg');
      if (bcfg) bcfg.onclick = () => {
        const act = prompt(`Канал ${rmTitle} [${room}]:\n1 — Переименовать ярлык\n2 — Очистить историю канала\n3 — Покинуть и удалить канал`);
        if (act === '1' && curRm) { const nw = (prompt('Новое название канала:', rmTitle) || '').trim().slice(0, 22); if (nw) { curRm.alias = nw; save(); render(); } }
        else if (act === '2') { S.msgs = S.msgs.filter(m => !(m.to === 'ALL' && m.rm === room)); save(); render(); }
        else if (act === '3') { S.rooms = S.rooms.filter(x => x.code !== room); room = PUB_ROOM; save(); connect(); render(); }
      };
      const btx = document.getElementById('bTx');
      if (btx) btx.onclick = async () => {
        const amt = parseInt(prompt(`Перевод для ${dmTitle} (есть ${S.ru} RU):`, '100') || '0', 10);
        if (!amt || amt <= 0 || amt > S.ru) return;
        const pkt = await sendPkt({ tp: 'TX', to: dmPeer.toUpperCase(), tt: dmTitle, m: 'Перевод RU', amt }); if (!pkt) return;
        S.ru -= amt; S.escrow.push({ id: pkt.id, to: dmTitle, amt, ts: Date.now() });
        S.msgs.push({ id: pkt.id, time: new Date().toTimeString().slice(0, 5), c: S.call, pk: myPk, f: S.fac, to: dmPeer, rm: PUB_ROOM, m: `💸 Перевод ${amt} RU — ⏳ ожидание...`, out: true });
        save(); render();
      };
      const bhk = document.getElementById('bHk');
      if (bhk) bhk.onclick = () => { const p = S.peers[dmPeer]; if (p) startHack(p); };
      const bclr = document.getElementById('bClrDm');
      if (bclr) bclr.onclick = () => {
        if (!confirm(`Удалить переписку с ${dmTitle} и закрыть вкладку ЛС?`)) return;
        S.msgs = S.msgs.filter(m => !(m.to !== 'ALL' && (m.pk === dmPeer || m.to === dmPeer)));
        if (S.peers[dmPeer]) S.peers[dmPeer].unr = 0; dmPeer = 'ALL'; room = PUB_ROOM; save(); render();
      };
      const sendFn = async () => {
        const inp = document.getElementById('cInp'), txt = inp ? inp.value.trim() : '';
        if (!txt) return;
        const pkt = await sendPkt({ tp: 'MSG', to: isDm ? dmPeer.toUpperCase() : 'ALL', rm: isDm ? PUB_ROOM : room, m: txt });
        if (!pkt) return;
        S.msgs.push({ id: pkt.id, ts: Date.now(), time: new Date().toTimeString().slice(0, 5), c: S.call, pk: myPk, f: S.fac, to: isDm ? dmPeer : 'ALL', rm: pkt.rm, m: pkt.m, out: true });
        save(); render();
      };
      const bs = document.getElementById('bSnd'); if (bs) bs.onclick = sendFn;
      const bCg = document.getElementById('bChatGps');
      if (bCg) bCg.onclick = async () => {
        if (!hasGps) { startGps(); alert('⏳ Получение координат GPS...'); return; }
        const p = await sendPkt({ tp: 'GPS', to: isDm ? dmPeer.toUpperCase() : 'ALL', rm: isDm ? PUB_ROOM : room, m: '📍 Мои координаты', lat: myLat, lon: myLon });
        if (p) { S.msgs.push({ id: p.id, ts: Date.now(), time: new Date().toTimeString().slice(0, 5), c: S.call, pk: myPk, f: S.fac, to: isDm ? dmPeer : 'ALL', adm: myAdm, rm: p.rm, m: p.m, out: true, lat: myLat, lon: myLon }); save(); render(); }
      };
      const bMicOn = document.getElementById('bMicOn');
      if (bMicOn) bMicOn.onclick = async () => { try { await window.ZPDA_RADIO?.requestMic(); render(); } catch (_) { alert('Нет доступа к микрофону'); } };
      const bmic = document.getElementById('bMic');
      if (bmic) {
        window.ZPDA_RADIO?.bindMicButton?.(bmic, async (b64, sec) => { const pkt = await sendPkt({ tp: 'VOICE', to: isDm ? dmPeer.toUpperCase() : 'ALL', rm: isDm ? PUB_ROOM : room, ex: b64, amt: sec }); if (!pkt) return; S.msgs.push({ id: pkt.id, ts: Date.now(), time: new Date().toTimeString().slice(0, 5), c: S.call, pk: myPk, f: S.fac, to: isDm ? dmPeer : 'ALL', adm: myAdm, rm: isDm ? PUB_ROOM : room, m: `🎙 Радиопередача (${sec} сек)`, vb: b64, vs: sec, out: true }); save(); render(); });
        if (false) bmic.onpointerdown = e => {
          e.preventDefault(); try { bmic.setPointerCapture(e.pointerId); } catch (_) {}
          if (false) ZPDA_RADIO.handleMicDown(bmic, async (b64, sec) => {
            const pkt = await sendPkt({ tp: 'VOICE', to: isDm ? dmPeer.toUpperCase() : 'ALL', rm: isDm ? PUB_ROOM : room, ex: b64, amt: sec });
            if (!pkt) return;
            S.msgs.push({ id: pkt.id, ts: Date.now(), time: new Date().toTimeString().slice(0, 5), c: S.call, pk: myPk, f: S.fac, to: isDm ? dmPeer : 'ALL', adm: myAdm, rm: isDm ? PUB_ROOM : room, m: `🎙 Радиопередача (${sec} сек)`, vb: b64, vs: sec, out: true });
            save(); render();
          });
        };
        if (false) bmic.onpointerup = null;
      }
      if (keepFocus) { const inp2 = document.getElementById('cInp'); if (inp2) { inp2.value = keepVal; inp2.focus(); } }
    } else if (tab === 2) {
      const stN = ['ДОСТУПНО', 'В РАБОТЕ', 'ВЫПОЛНЕНО', 'ПРОВАЛЕНО'];
      const html = S.quests.length ? S.quests.map(q => {
        const bTake = q.st === 0 ? `<div class="p-btn p-act" data-qt="${esc(q.id)}"><span>ПРИНЯТЬ</span></div>` : '';
        const bDone = q.st === 1 ? `<div class="p-btn p-grn" data-qd="${esc(q.id)}"><span>✅ СДАТЬ</span></div>` : '';
        const bRev = (q.st === 1 && q.rev && q.ipk === myPk) ? `<div class="p-btn p-grn" data-qrev="${esc(q.id)}"><span>✔ ПРИНЯТЬ СДАЧУ</span></div><div class="p-btn p-red" data-qrej="${esc(q.id)}"><span>✖ ОТКЛОНИТЬ</span></div>` : '';
        const bMap = q.lat ? `<div class="p-btn" data-qm="${esc(q.id)}"><span>🎯 КАРТА</span></div>` : '';
        const bDel = myAdm ? `<div class="p-btn p-red" data-qdel="${esc(q.id)}"><span>🗑</span></div>` : '';
        return `<div class="p-card"><div style="color:#cfaf70;font-weight:bold">${esc(q.tt)} [${stN[q.st] || 'ДОСТУПНО'}]${q.multi ? ' [ДЛЯ ВСЕХ]' : ''}</div><div style="color:#7fb069;font-size:10px">От: ${esc(q.c)} • ${q.ru} RU (+${q.xp || 100} XP)${q.revCall ? ` • Сдаёт: ${esc(q.revCall)}` : ''}</div><div style="margin:4px 0">${esc(q.d || '')}</div><div style="display:flex;gap:5px;flex-wrap:wrap">${bTake}${bDone}${bRev}${bMap}${bDel}</div></div>`;
      }).join('') : 'Контрактов пока нет.';
      scr.innerHTML = `<div style="padding:6px;overflow-y:auto;height:100%">${html}</div>`;
      scr.querySelectorAll('[data-qt]').forEach(b => b.onclick = async () => { const q = S.quests.find(x => x.id === b.dataset.qt); if (q) { q.st = 1; await sendPkt({ tp: 'QUEST_TAKE', to: q.ipk.toUpperCase(), tt: q.tt, ex: q.id }); save(); render(); } });
      scr.querySelectorAll('[data-qd]').forEach(b => b.onclick = async () => {
        const q = S.quests.find(x => x.id === b.dataset.qd); if (!q) return;
        if (q.code) {
          if ((prompt('Секретный код:') || '').trim().toUpperCase() !== q.code.toUpperCase()) { alert('Неверный код'); return; }
          q.st = 2; S.ru += q.ru; await sendPkt({ tp: 'QUEST_DONE', to: q.ipk.toUpperCase(), tt: q.tt, ex: q.id, amt: q.ru });
        } else { await sendPkt({ tp: 'QUEST_REVIEW', to: q.ipk.toUpperCase(), tt: q.tt, ex: q.id, amt: q.ru, xp: q.xp }); alert('Отправлено на приёмку заказчику'); }
        save(); render();
      });
      scr.querySelectorAll('[data-qrev]').forEach(b => b.onclick = async () => { const q = S.quests.find(x => x.id === b.dataset.qrev); if (q) { q.st = 2; q.rev = ''; q.revCall = ''; await sendPkt({ tp: 'QUEST_APPROVED', to: (q.ipk || '').toUpperCase(), tt: q.tt, ex: q.id }); save(); render(); } });
} else if (tab === 1) {
      const keepFocus = document.activeElement?.id === 'cInp', keepVal = keepFocus ? document.getElementById('cInp').value : '';
      const curRm = S.rooms.find(x => x.code === room), rmTitle = room === PUB_ROOM ? PUB_ROOM : (curRm?.alias || room);
      const isDm = dmPeer !== 'ALL';
      const dmPeers = [...new Set(S.msgs.filter(m => m.to !== 'ALL').map(m => m.pk === myPk ? m.to : m.pk))];
      if (isDm && !dmPeers.includes(dmPeer)) dmPeers.unshift(dmPeer);
      const dmChips = dmPeers.map(pk => {
        const title = (pk === dmPeer && dmTitle) ? dmTitle : (S.peers[pk]?.c || pk.slice(0, 6).toUpperCase());
        const act = isDm && dmPeer === pk;
        return `<div class="chip ${act ? 'act' : ''}" style="${act ? 'background:#7fb069;border-color:#7fb069;color:#101413' : 'border-color:#7fb069;color:#7fb069'}" data-dmchip="${esc(pk)}">💬 ${esc(title)}</div>`;
      }).join('');
      const subBar = `<div style="display:flex;gap:5px;margin-bottom:5px">${['💬 ЧАТЫ', '📰 СВОДКА', '👥 КОНТАКТЫ'].map((t, i) => `<div class="p-btn ${netSub === i ? 'p-act' : ''}" style="flex:1" data-ns="${i}"><span>${t}</span></div>`).join('')}</div>`;
      const chBar = netSub === 0 ? `<div style="display:flex;gap:5px;overflow-x:auto;margin-bottom:5px"><div class="chip ${!isDm && room === PUB_ROOM ? 'act' : ''}" data-rm="${PUB_ROOM}">📡 ${PUB_ROOM}</div>${hasGame() ? S.rooms.map(r => `<div class="chip ${!isDm && room === r.code ? 'act' : ''}" data-rm="${esc(r.code)}">🔒 ${esc(r.alias || r.code)}</div>`).join('') + '<div class="chip" id="addRm">+ КАНАЛ</div>' : ''}${dmChips}</div>` : '';
      const dmBar = (netSub === 0 && isDm) ? `<div style="display:flex;justify-content:space-between;align-items:center;background:#1d2a24;border:1px solid #7fb069;padding:4px 8px;border-radius:4px;margin-bottom:5px"><span style="color:#7fb069;font-size:11px;font-weight:bold">🔒 ЛС: ${esc(dmTitle)}</span><div style="display:flex;gap:4px"><div class="p-btn p-act" id="bTx"><span>💸 RU</span></div><div class="p-btn p-red" id="bHk"><span>⚡ ВЗЛОМ</span></div><div class="p-btn" id="bClrDm"><span>🧹</span></div></div></div>` : '';
      const rmP = window.ZPDA_RADIO?.getRoomPrefs ? ZPDA_RADIO.getRoomPrefs(room) : { sound: true, voice: true };
      const chCfgBar = (netSub === 0 && !isDm) ? `<div style="display:flex;justify-content:space-between;align-items:center;background:#1a211e;border:1px solid ${room === PUB_ROOM ? '#3c4844' : '#cfaf70'};padding:4px 8px;border-radius:4px;margin-bottom:5px"><span style="color:${room === PUB_ROOM ? '#86948e' : '#cfaf70'};font-size:11px">${room === PUB_ROOM ? '📡 ОБЩИЙ ЭФИР' : `🔒 ${esc(rmTitle)}`}</span><div style="display:flex;gap:4px"><div class="p-btn ${rmP.sound ? 'p-grn' : ''}" id="bRmSnd"><span>${rmP.sound ? '🔊' : '🔇'}</span></div><div class="p-btn ${rmP.voice ? 'p-grn' : ''}" id="bRmVoc"><span>${rmP.voice ? '🎙 АВТО' : '🎙 ВЫКЛ'}</span></div>${room !== PUB_ROOM ? '<div class="p-btn p-grn" id="bInv"><span>➕</span></div><div class="p-btn" id="bChCfg"><span>⚙</span></div>' : ''}</div></div>` : '';
      const micOk = window.ZPDA_RADIO?.isMicReady();
      const micBtn = isDm ? '' : (micOk ? `<div class="p-btn" id="bMic" style="flex-shrink:0;border-color:#7fb069;color:#7fb069"><span>🎙</span></div>` : `<div class="p-btn p-act" id="bMicOn" style="flex-shrink:0"><span>🎤 ВКЛ</span></div>`);
      const inBar = netSub === 0 ? `<div style="display:flex;gap:5px;padding-top:6px"><div class="p-btn p-grn" id="bChatGps" style="flex-shrink:0"><span>📍</span></div><input id="cInp" class="p-inp" style="flex:1;min-width:0" placeholder="Передача в ${esc(isDm ? dmTitle : rmTitle)}...">${micBtn}<div class="p-btn p-act" id="bSnd" style="flex-shrink:0"><span>➤</span></div></div>` : '';
      let body = '';
      if (netSub === 0) body = `<div id="cBox" style="flex:1;overflow-y:auto"></div>`;
      else if (netSub === 1) body = `<div style="margin-bottom:6px"><div class="p-btn p-act" id="bNewNews"><span>📰 ОПУБЛИКОВАТЬ НОВОСТЬ</span></div></div><div style="flex:1;overflow-y:auto">${S.news.length ? S.news.map(n => `<div class="p-card"><div style="color:#cfaf70;font-weight:bold">[${esc(n.time)}] ${esc(n.a)}: ${esc(n.tt)}</div><div style="margin-top:3px">${linkify(n.b)}</div></div>`).join('') : 'Сводок пока нет.'}</div>`;
      else {
        const list = Object.values(S.peers).filter(p => p.c !== 'BRIDGE' && p.pk !== myPk);
        body = `<div style="flex:1;overflow-y:auto">${list.length ? list.map(p => {
          const fc = FACTIONS[p.f] || FACTIONS[0], d = (hasGps && p.lat) ? ` • ${Math.round(distM(myLat, myLon, p.lat, p.lon))} м` : '';
          return `<div class="p-card"><div style="color:${fc.c};font-weight:bold">${esc(p.c)} [${fc.t}]${p.unr ? ` (+${p.unr})` : ''}</div><div style="font-size:10px;color:#86948e">${STATUSES[p.st] || ''}${d}</div><div style="display:flex;gap:5px;margin-top:6px"><div class="p-btn p-grn" style="flex:1" data-dm="${esc(p.pk)}"><span>💬 ЛС</span></div><div class="p-btn p-act" style="flex:1" data-ptx="${esc(p.pk)}"><span>💸 RU</span></div><div class="p-btn p-red" style="flex:1" data-phk="${esc(p.pk)}"><span>⚡ ВЗЛОМ</span></div></div></div>`;
        }).join('') : 'В эфире пока никого нет.'}</div>`;
      }
      scr.innerHTML = `<div style="display:flex;flex-direction:column;height:100%;padding:6px">${subBar}${chBar}${dmBar}${chCfgBar}${body}${inBar}</div>`;
      scr.querySelectorAll('[data-ns]').forEach(b => b.onclick = () => { netSub = +b.dataset.ns; render(); });
      scr.querySelectorAll('[data-rm]').forEach(b => b.onclick = () => { room = b.dataset.rm; dmPeer = 'ALL'; render(); });
      scr.querySelectorAll('[data-dmchip]').forEach(b => b.onclick = () => { const pk = b.dataset.dmchip; if (S.peers[pk]) S.peers[pk].unr = 0; dmPeer = pk; dmTitle = S.peers[pk]?.c || pk.slice(0, 6).toUpperCase(); save(); render(); });
      scr.querySelectorAll('[data-dm]').forEach(b => b.onclick = () => { const p = S.peers[b.dataset.dm]; if (!p) return; p.unr = 0; dmPeer = p.pk; dmTitle = p.c; netSub = 0; save(); render(); });
      scr.querySelectorAll('[data-phk]').forEach(b => b.onclick = () => { const p = S.peers[b.dataset.phk]; if (p) startHack(p); });
      scr.querySelectorAll('[data-ptx]').forEach(b => b.onclick = () => { const p = S.peers[b.dataset.ptx]; if (!p) return; dmPeer = p.pk; dmTitle = p.c; netSub = 0; render(); document.getElementById('bTx')?.click(); });
      const bpo = document.getElementById('bPruneOff');
      if (bpo) bpo.onclick = () => { const cut = Date.now() - 3600000; let n = 0; Object.keys(S.peers).forEach(k => { if ((S.peers[k].seen || 0) < cut) { delete S.peers[k]; n++; } }); save(); render(); toast(n ? `🧹 Удалено офлайн: ${n}` : 'Офлайн-контактов (>1ч) нет'); };
      const bnn = document.getElementById('bNewNews');
      if (bnn) bnn.onclick = async () => {
        const tt = (prompt('Заголовок новости:') || '').trim(); if (!tt) return;
        const m = (prompt('Текст сводки:') || '').trim(); if (!m) return;
        const pkt = await sendPkt({ tp: 'NEWS', tt, m });
        if (pkt) { S.news.unshift({ id: pkt.id, time: new Date().toTimeString().slice(0, 5), a: S.call, tt, b: m }); save(); render(); }
      };
      if (netSub === 0) renderChatOnly();

      const arm = document.getElementById('addRm');
      if (arm) arm.onclick = () => {
        const c = (prompt('Код закрытого канала:') || '').trim().toUpperCase().slice(0, 24);
        if (c && c !== PUB_ROOM && !S.rooms.some(x => x.code === c)) { S.rooms.push({ code: c, alias: c }); room = c; dmPeer = 'ALL'; save(); connect(); render(); }
      };
      const bRs = document.getElementById('bRmSnd'); if (bRs) bRs.onclick = () => { ZPDA_RADIO?.toggleRoomPref?.(room, "sound"); render(); }; const bRv = document.getElementById('bRmVoc'); if (bRv) bRv.onclick = () => { ZPDA_RADIO?.toggleRoomPref?.(room, "voice"); render(); }; const binv = document.getElementById('bInv');
      if (binv) binv.onclick = async () => {
        const list = Object.values(S.peers).filter(p => p.c !== 'BRIDGE' && p.pk !== myPk);
        if (!list.length) { alert('Список контактов пуст'); return; }
        const pick = prompt('Кого позвать? Введите номер:\n' + list.map((p, i) => `${i + 1}. ${p.c}`).join('\n'));
        const target = list[parseInt(pick || '0', 10) - 1]; if (!target) return;
        await sendPkt({ tp: 'ROOM_INV', to: target.pk.toUpperCase(), rm: PUB_ROOM, tt: rmTitle, m: `Приглашение в закрытый канал ${room}`, ex: room });
        alert(`📡 Приглашение отправлено для ${target.c}`);
      };
      const bcfg = document.getElementById('bChCfg');
      if (bcfg) bcfg.onclick = () => {
        const act = prompt(`Канал ${rmTitle} [${room}]:\n1 — Переименовать ярлык\n2 — Очистить историю канала\n3 — Покинуть и удалить канал`);
        if (act === '1' && curRm) { const nw = (prompt('Новое название канала:', rmTitle) || '').trim().slice(0, 22); if (nw) { curRm.alias = nw; save(); render(); } }
        else if (act === '2') { S.msgs = S.msgs.filter(m => !(m.to === 'ALL' && m.rm === room)); save(); render(); }
        else if (act === '3') { S.rooms = S.rooms.filter(x => x.code !== room); room = PUB_ROOM; save(); connect(); render(); }
      };
      const btx = document.getElementById('bTx');
      if (btx) btx.onclick = async () => {
        const amt = parseInt(prompt(`Перевод для ${dmTitle} (есть ${S.ru} RU):`, '100') || '0', 10);
        if (!amt || amt <= 0 || amt > S.ru) return;
        const pkt = await sendPkt({ tp: 'TX', to: dmPeer.toUpperCase(), tt: dmTitle, m: 'Перевод RU', amt }); if (!pkt) return;
        S.ru -= amt; S.escrow.push({ id: pkt.id, to: dmTitle, amt, ts: Date.now() });
        S.msgs.push({ id: pkt.id, time: new Date().toTimeString().slice(0, 5), c: S.call, pk: myPk, f: S.fac, to: dmPeer, rm: PUB_ROOM, m: `💸 Перевод ${amt} RU — ⏳ ожидание...`, out: true });
        save(); render();
      };
      const bhk = document.getElementById('bHk');
      if (bhk) bhk.onclick = () => { const p = S.peers[dmPeer]; if (p) startHack(p); };
      const bclr = document.getElementById('bClrDm');
      if (bclr) bclr.onclick = () => {
        if (!confirm(`Удалить переписку с ${dmTitle} и закрыть вкладку ЛС?`)) return;
        S.msgs = S.msgs.filter(m => !(m.to !== 'ALL' && (m.pk === dmPeer || m.to === dmPeer)));
        if (S.peers[dmPeer]) S.peers[dmPeer].unr = 0; dmPeer = 'ALL'; room = PUB_ROOM; save(); render();
      };
      const sendFn = async () => {
        const inp = document.getElementById('cInp'), txt = inp ? inp.value.trim() : '';
        if (!txt) return;
        const pkt = await sendPkt({ tp: 'MSG', to: isDm ? dmPeer.toUpperCase() : 'ALL', rm: isDm ? PUB_ROOM : room, m: txt });
        if (!pkt) return;
        S.msgs.push({ id: pkt.id, ts: Date.now(), time: new Date().toTimeString().slice(0, 5), c: S.call, pk: myPk, f: S.fac, to: isDm ? dmPeer : 'ALL', rm: pkt.rm, m: pkt.m, out: true });
        save(); render();
      };
      const bs = document.getElementById('bSnd'); if (bs) bs.onclick = sendFn;
            const bCg = document.getElementById('bChatGps');
      if (bCg) bCg.onclick = async () => {
        if (!hasGps) { startGps(); alert('⏳ Получение координат GPS...'); return; }
        const p = await sendPkt({ tp: 'GPS', to: isDm ? dmPeer.toUpperCase() : 'ALL', rm: isDm ? PUB_ROOM : room, m: '📍 Мои координаты', lat: myLat, lon: myLon });
        if (p) { S.msgs.push({ id: p.id, ts: Date.now(), time: new Date().toTimeString().slice(0, 5), c: S.call, pk: myPk, f: S.fac, to: isDm ? dmPeer : 'ALL', adm: myAdm, rm: p.rm, m: p.m, out: true, lat: myLat, lon: myLon }); save(); render(); }
      };
      const bMicOn = document.getElementById('bMicOn');
      if (bMicOn) bMicOn.onclick = async () => { try { await window.ZPDA_RADIO?.requestMic(); render(); } catch (_) { alert('Нет доступа к микрофону'); } };
      const bmic = document.getElementById('bMic');
      if (bmic) {
        window.ZPDA_RADIO?.bindMicButton?.(bmic, async (b64, sec) => { const pkt = await sendPkt({ tp: 'VOICE', to: isDm ? dmPeer.toUpperCase() : 'ALL', rm: isDm ? PUB_ROOM : room, ex: b64, amt: sec }); if (!pkt) return; S.msgs.push({ id: pkt.id, ts: Date.now(), time: new Date().toTimeString().slice(0, 5), c: S.call, pk: myPk, f: S.fac, to: isDm ? dmPeer : 'ALL', adm: myAdm, rm: isDm ? PUB_ROOM : room, m: `🎙 Радиопередача (${sec} сек)`, vb: b64, vs: sec, out: true }); save(); render(); });
        if (false) bmic.onpointerdown = e => {
          e.preventDefault(); try { bmic.setPointerCapture(e.pointerId); } catch (_) {}
          if (false) ZPDA_RADIO.handleMicDown(bmic, async (b64, sec) => {
            const pkt = await sendPkt({ tp: 'VOICE', to: 'ALL', rm: room, ex: b64, amt: sec });
            if (!pkt) return;
            S.msgs.push({ id: pkt.id, ts: Date.now(), time: new Date().toTimeString().slice(0, 5), c: S.call, pk: myPk, f: S.fac, to: 'ALL', adm: myAdm, rm: room, m: `🎙 Радиопередача (${sec} сек)`, vb: b64, vs: sec, out: true });
            save(); render();
          });
        };
        if (false) bmic.onpointerup = null;
      }
      if (keepFocus) { const inp2 = document.getElementById('cInp'); if (inp2) { inp2.value = keepVal; inp2.focus(); } }
    } else if (tab === 2) {
      const stN = ['ДОСТУПНО', 'В РАБОТЕ', 'ВЫПОЛНЕНО', 'ПРОВАЛЕНО'];
      const html = S.quests.length ? S.quests.map(q => {
        const bTake = q.st === 0 ? `<div class="p-btn p-act" data-qt="${esc(q.id)}"><span>ПРИНЯТЬ</span></div>` : '';
        const bDone = q.st === 1 ? `<div class="p-btn p-grn" data-qd="${esc(q.id)}"><span>✅ СДАТЬ</span></div>` : '';
        const bRev = (q.st === 1 && q.rev && q.ipk === myPk) ? `<div class="p-btn p-grn" data-qrev="${esc(q.id)}"><span>✔ ПРИНЯТЬ СДАЧУ</span></div><div class="p-btn p-red" data-qrej="${esc(q.id)}"><span>✖ ОТКЛОНИТЬ</span></div>` : '';
        const bMap = q.lat ? `<div class="p-btn" data-qm="${esc(q.id)}"><span>🎯 КАРТА</span></div>` : '';
        const bDel = myAdm ? `<div class="p-btn p-red" data-qdel="${esc(q.id)}"><span>🗑</span></div>` : '';
        return `<div class="p-card"><div style="color:#cfaf70;font-weight:bold">${esc(q.tt)} [${stN[q.st] || 'ДОСТУПНО'}]${q.multi ? ' [ДЛЯ ВСЕХ]' : ''}</div><div style="color:#7fb069;font-size:10px">От: ${esc(q.c)} • ${q.ru} RU (+${q.xp || 100} XP)${q.revCall ? ` • Сдаёт: ${esc(q.revCall)}` : ''}</div><div style="margin:4px 0">${esc(q.d || '')}</div><div style="display:flex;gap:5px;flex-wrap:wrap">${bTake}${bDone}${bRev}${bMap}${bDel}</div></div>`;
      }).join('') : 'Контрактов пока нет.';
      scr.innerHTML = `<div style="display:flex;flex-direction:column;height:100%;padding:6px"><div style="margin-bottom:6px"><div class="p-btn p-act" id="bNewQ"><span>🎯 СОЗДАТЬ ЗАДАНИЕ</span></div></div><div style="flex:1;overflow-y:auto">${html}</div></div>`;
      document.getElementById('bNewQ').onclick = async () => {
        const tt = (prompt('Название задания:') || '').trim(); if (!tt) return;
        const d = (prompt('Описание задачи:') || '').trim();
        const ru = Math.max(0, parseInt(prompt('Награда (RU):', '100') || '100', 10) || 0);
        const code = (prompt('Секретный код сдачи (пусто = по GPS/проверке):') || '').trim().toUpperCase();
        const qid = crypto.randomUUID().slice(0, 10);
        const pkt = await sendPkt({ tp: 'QUEST', tt, m: d, lat: mapLat, lon: mapLon, amt: ru, xp: 100, ex: `${qid}|${code}|0|0` });
        if (pkt) { S.quests.unshift({ id: qid, tt, d, c: S.call, ipk: myPk, lat: mapLat, lon: mapLon, code, ru, xp: 100, multi: false, exp: 0, st: 0 }); save(); render(); }
      };
      scr.querySelectorAll('[data-qt]').forEach(b => b.onclick = async () => { const q = S.quests.find(x => x.id === b.dataset.qt); if (q) { q.st = 1; await sendPkt({ tp: 'QUEST_TAKE', to: q.ipk.toUpperCase(), tt: q.tt, ex: q.id }); save(); render(); } });
      scr.querySelectorAll('[data-qd]').forEach(b => b.onclick = async () => {
        const q = S.quests.find(x => x.id === b.dataset.qd); if (!q) return;
        if (q.code) {
          if ((prompt('Секретный код:') || '').trim().toUpperCase() !== q.code.toUpperCase()) { alert('Неверный код'); return; }
          q.st = 2; S.ru += q.ru; await sendPkt({ tp: 'QUEST_DONE', to: q.ipk.toUpperCase(), tt: q.tt, ex: q.id, amt: q.ru });
        } else { await sendPkt({ tp: 'QUEST_REVIEW', to: q.ipk.toUpperCase(), tt: q.tt, ex: q.id, amt: q.ru, xp: q.xp }); alert('Отправлено на приёмку заказчику'); }
        save(); render();
      });
      scr.querySelectorAll('[data-qrev]').forEach(b => b.onclick = async () => { const q = S.quests.find(x => x.id === b.dataset.qrev); if (q) { q.st = 2; q.rev = ''; q.revCall = ''; await sendPkt({ tp: 'QUEST_APPROVED', to: (q.ipk || '').toUpperCase(), tt: q.tt, ex: q.id }); save(); render(); } });
      scr.querySelectorAll('[data-qrej]').forEach(b => b.onclick = async () => { const q = S.quests.find(x => x.id === b.dataset.qrej); if (q) { q.rev = ''; q.revCall = ''; await sendPkt({ tp: 'QUEST_REJECTED', to: (q.ipk || '').toUpperCase(), tt: q.tt, ex: q.id }); save(); render(); } });
      scr.querySelectorAll('[data-qm]').forEach(b => b.onclick = () => { const q = S.quests.find(x => x.id === b.dataset.qm); if (q) { mapLat = q.lat; mapLon = q.lon; mapZoom = 16; tab = 0; render(); } });
      scr.querySelectorAll('[data-qdel]').forEach(b => b.onclick = async () => { if (!(myAdm || isGameAdmin())) return; const qid = b.dataset.qdel; if (!(S.delQuests || []).includes(qid)) S.delQuests = [...(S.delQuests || []), qid].slice(-200); S.quests = S.quests.filter(x => x.id !== qid); save(); render(); toast('🗑 Задание удалено'); await sendPkt({ tp: 'QUEST_DEL', ex: qid }); });

        } else if (tab === 3) {
      const cats = ['ВСЕ', ...new Set(S.wiki.map(w => (w.cat || 'ИНФО').trim().toUpperCase()))];
      const chips = cats.map(c => `<div class="chip ${wikiCat === c ? 'act' : ''}" data-wc="${esc(c)}">${esc(c)}</div>`).join('');
      const items = S.wiki.filter(w => wikiCat === 'ВСЕ' || (w.cat || 'ИНФО').trim().toUpperCase() === wikiCat);
      const list = items.length ? items.map(w => `<div class="p-card"><div style="color:#cfaf70;font-weight:bold">[${esc((w.cat || 'ИНФО').trim())}] ${esc((w.title || '').trim())}</div><div style="color:#7fb069;font-size:10px;margin:2px 0">Уровень: ${esc((w.danger || 'ИНФО').trim())}</div><div>${esc((w.body || '').trim())}</div></div>`).join('') : 'Загрузка статей из wiki.json...';
      scr.innerHTML = `<div style="display:flex;flex-direction:column;height:100%;padding:6px"><div style="display:flex;gap:5px;overflow-x:auto;padding-bottom:5px">${chips}</div><div style="flex:1;overflow-y:auto">${list}</div></div>`;
      scr.querySelectorAll('[data-wc]').forEach(b => b.onclick = () => { wikiCat = b.dataset.wc; render(); });
    } else {
      const gameCard = hasGame()
        ? `<div class="p-card" style="border-color:#7fb069"><div style="color:#7fb069;font-weight:bold;margin-bottom:6px">🎮 АКТИВНАЯ ИГРА: ${esc(S.gameKey)} ${isGameAdmin() ? '[ОРГАНИЗАТОР]' : ''}${S.gameExp > 0 ? ` • ⏱ до ${new Date(S.gameExp).toLocaleTimeString([], {hour:'2-digit', minute:'2-digit'})}` : ''}</div><div style="display:flex;gap:6px;margin-bottom:6px"><div class="p-btn p-act" style="flex:1" id="bCopyGLink"><span>🔗 ССЫЛКА-ПРОПУСК</span></div><div class="p-btn" style="flex:1" id="bLeaveGame"><span>🚪 ВЫЙТИ</span></div></div>${isGameAdmin() ? '<div class="p-btn p-red" id="bStopGame"><span>⏹ СТОП-ИГРА (ДЛЯ ВСЕХ)</span></div>' : ''}</div>`
        : `<div class="p-card" style="border-color:#cfaf70"><div style="color:#cfaf70;font-weight:bold;margin-bottom:6px">🔒 ТАКТИЧЕСКИЙ КОНТУР (НЕ АКТИВЕН)</div><input class="p-inp" id="profGkInp" value="${esc(pendingGameKey)}" placeholder="Код игры" style="margin-bottom:6px;text-transform:uppercase">${myAdm ? '<select id="profGkDur" class="p-inp" style="margin-bottom:6px"><option value="21600000">⏱ 6 часов</option><option value="43200000" selected>⏱ 12 часов</option><option value="86400000">⏱ 24 часа</option><option value="172800000">⏱ 48 часов</option><option value="0">♾ До Стоп-игры</option></select>' : ''}<div style="display:flex;gap:6px"><div class="p-btn p-grn" style="flex:1" id="bProfJoin"><span>🔑 ВОЙТИ</span></div>${myAdm ? '<div class="p-btn p-act" style="flex:1" id="bProfCreate"><span>👑 СОЗДАТЬ</span></div>' : ''}</div></div>`;
      const myGameAdm = myAdm || isGameAdmin();
      const admCard = myGameAdm ? `<div class="p-card" style="border-color:#cfaf70"><div style="color:#cfaf70;font-weight:bold;margin-bottom:6px">👑 ПАНЕЛЬ УПРАВЛЕНИЯ [ШТАБ]</div><div style="display:flex;gap:6px;margin-bottom:6px"><div class="p-btn p-act" style="flex:1" id="bAdmNews"><span>📰 НОВОСТЬ</span></div><div class="p-btn p-red" style="flex:1" id="bAdmEmit"><span>☢ ВЫБРОС</span></div></div><div style="display:flex;gap:6px;margin-bottom:6px"><div class="p-btn p-grn" style="flex:1" id="bAdmRu"><span>💸 ВЫДАТЬ RU</span></div><div class="p-btn p-red" style="flex:1" id="bAdmBan"><span>🚫 БАН/РАЗБАН</span></div></div><div class="p-btn" id="bAdmStop"><span>⏹ СТОП ВЫБРОС</span></div></div>` : '';
      scr.innerHTML = `<div style="padding:6px;overflow-y:auto;height:100%">${gameCard}${admCard}<div class="p-card"><div style="color:#cfaf70;font-weight:bold;margin-bottom:6px">🔐 ВХОД ПО ПОЗЫВНОМУ И ПАРОЛЮ</div><input class="p-inp" id="pCall" value="${esc(S.call)}" placeholder="Позывной" style="margin-bottom:6px"><input class="p-inp" id="pPass" type="password" value="${esc(S.pass || '')}" placeholder="Пароль (мин. 4 символа)" style="margin-bottom:6px"><input class="p-inp" id="pHint" value="${esc(S.hint || '')}" placeholder="Подсказка (необязательно)" style="margin-bottom:6px"><div class="p-btn p-act" id="pLogin"><span>🔑 ВОЙТИ / ЗАКРЕПИТЬ ПОЗЫВНОЙ</span></div><div class="p-btn" id="pRename" style="margin-top:6px"><span>✏️ СМЕНИТЬ ПОЗЫВНОЙ</span></div></div><div class="p-card"><div style="color:#cfaf70;font-weight:bold;margin-bottom:6px">СТАТУС И ГРУППИРОВКА</div><select class="p-inp" id="pFac" style="margin-bottom:6px">${FACTIONS.map((f, i) => `<option value="${i}" ${S.fac === i ? 'selected' : ''}>${f.t}</option>`).join('')}</select><select class="p-inp" id="pSt" style="margin-bottom:6px">${STATUSES.map((s, i) => `<option value="${i}" ${S.st === i ? 'selected' : ''}>${s}</option>`).join('')}</select><div class="p-btn p-grn" id="pSave"><span>СОХРАНИТЬ СТАТУС</span></div></div><div class="p-card"><div style="color:#cfaf70;font-weight:bold">БАЛАНС: ${S.ru} RU • ЯЧЕЙКА: ${S.stash || 0} RU</div><div style="font-size:10px;color:#86948e;word-break:break-all;margin:5px 0">ID: ${getPub()}</div><div style="display:flex;gap:6px;margin-bottom:6px"><div class="p-btn p-act" style="flex:1" id="bToStash"><span>📥 В ЯЧЕЙКУ</span></div><div class="p-btn" style="flex:1" id="bFromStash"><span>📤 СНЯТЬ</span></div>${(S.wlog || []).length ? `<div style="width:100%;margin-top:6px;border-top:1px solid #2b3532;padding-top:4px">${(S.wlog || []).slice(0, 8).map(w => `<div style="font-size:10px;line-height:1.35;color:${w.a > 0 ? '#7FB069' : '#E57373'}">[${esc(w.t)}] ${w.a > 0 ? '+' + w.a : w.a} RU • ${esc(w.p)} (${esc(w.r)})</div>`).join('')}</div>` : ''}</div><div style="display:flex;gap:6px"><div class="p-btn" style="flex:1" id="pExp"><span>🔑 ЭКСПОРТ</span></div><div class="p-btn" style="flex:1" id="pImp"><span>📥 ИМПОРТ</span></div></div></div></div>`;
      if (myGameAdm) {
        document.getElementById('bAdmNews').onclick = async () => {
          const tt = (prompt('Заголовок новости:') || '').trim(); if (!tt) return;
          const m = (prompt('Текст сводки:') || '').trim(); if (!m) return;
          const pkt = await sendPkt({ tp: 'NEWS', tt, m });
          if (pkt) { S.news.unshift({ id: pkt.id, time: new Date().toTimeString().slice(0, 5), a: S.call, tt, b: m }); save(); alert('📰 Новость опубликована'); }
        };
        document.getElementById('bAdmEmit').onclick = async () => {
          const ph = parseInt(prompt('Фаза Выброса (1 — Внимание, 2 — Выброс):', '2') || '0', 10);
          if (ph !== 1 && ph !== 2) return;
          const sec = Math.max(15, parseInt(prompt('Длительность в секундах:', '90') || '90', 10) || 90);
          const pkt = await sendPkt({ tp: 'EMISSION', ex: String(ph), amt: sec, m: ph === 1 ? 'Внимание: приближается Выброс' : 'ВЫБРОС! В укрытие!' });
          if (pkt) { S.emit = { phase: ph, left: sec, ts: Date.now() }; window.ZPDA_RADIO?.playEmission?.(); renderEmit(); }
        };
        document.getElementById('bAdmRu').onclick = async () => {
          const list = Object.values(S.peers).filter(p => p.c !== 'BRIDGE');
          const pick = prompt('Кому выдать RU (номер или себе — 0):\n0. Себе (' + S.call + ')\n' + list.map((p, i) => `${i + 1}. ${p.c}`).join('\n'));
          if (pick === null) return;
          const idx = parseInt(pick, 10);
          const amt = parseInt(prompt('Сколько RU начислить:', '500') || '0', 10);
          if (!amt || amt <= 0) return;
          if (idx === 0) { S.ru += amt; save(); render(); alert(`✅ Начислено +${amt} RU`); return; }
          const target = list[idx - 1]; if (!target) return;
          await sendPkt({ tp: 'TX', to: target.pk.toUpperCase(), tt: target.c, m: 'Начисление от Штаба', amt });
          alert(`💸 Начислено ${amt} RU для ${target.c}`);
        };
        document.getElementById('bAdmBan').onclick = async () => {
          const list = Object.values(S.peers).filter(p => p.c !== 'BRIDGE' && p.pk !== myPk);
          const pick = prompt('БАН / РАЗБАН (номер игрока):\n' + list.map((p, i) => `${i + 1}. ${p.c} ${S.bans.includes(p.pk) ? '[В БАНЕ]' : ''}`).join('\n'));
          const target = list[parseInt(pick || '0', 10) - 1]; if (!target) return;
          const banned = S.bans.includes(target.pk);
          await sendPkt({ tp: banned ? 'BAN_DEL' : 'BAN_ADD', to: target.pk.toUpperCase(), m: banned ? 'Разблокирован' : 'Нарушение правил Зоны' });
          alert(banned ? `✅ ${target.c} разблокирован` : `🚫 ${target.c} заблокирован`);
        };
        document.getElementById('bAdmStop').onclick = async () => {
          await sendPkt({ tp: 'EMISSION', ex: '3', amt: 0, m: 'Выброс завершён' });
          S.emit = { phase: 3, left: 0, ts: Date.now() }; renderEmit();
        };
      }
      const bCgl = document.getElementById('bCopyGLink');
      if (bCgl) bCgl.onclick = () => { const u = location.origin + location.pathname + '#key=' + encodeURIComponent(S.gameKey); navigator.clipboard?.writeText(u); alert('🔗 Ссылка-пропуск скопирована:\n' + u); };
      const bLg = document.getElementById('bLeaveGame');
      if (bLg) bLg.onclick = () => { if (confirm('Выйти из текущей игры и очистить метки выезда?')) leaveGameCleanup(); };
      const bSg = document.getElementById('bStopGame');
      if (bSg) bSg.onclick = async () => { if (!confirm('Завершить игру для ВСЕХ участников?')) return; await sendPkt({ tp: 'GAME_STOP', rm: 'GAME_MAIN', m: 'Стоп-игра' }); leaveGameCleanup(); };
      const bPj = document.getElementById('bProfJoin');
      if (bPj) bPj.onclick = () => verifyAndJoinGame(document.getElementById('profGkInp').value || '');
      const bPc = document.getElementById('bProfCreate');
      if (bPc) bPc.onclick = async () => { const k = (document.getElementById('profGkInp').value || '').trim().toUpperCase().slice(0, 32) || ('ZONE-' + Math.floor(1000 + Math.random() * 9000)); const dur = Number(document.getElementById('profGkDur')?.value || 0); const exp = dur > 0 ? (Date.now() + dur) : 0; resetGameWorld(); S.gameKey = k; S.gameOwner = myPk; S.gameExp = exp; room = 'GAME_MAIN'; save(); connect(); await sendPkt({ tp: 'GAME_OPEN', rm: 'GAME_MAIN', m: `Игра ${k} открыта`, ex: String(exp) }); sendPing(); render(); alert(`👑 Игра «${k}» создана!`); };
      const inBase = () => hasGps && S.pins.some(p => p.tp === 'BASE' && p.lat != null && p.lon != null && distM(myLat, myLon, p.lat, p.lon) <= (p.rad || 40));
      document.getElementById('pSave').onclick = async () => { S.fac = +document.getElementById('pFac').value; S.st = +document.getElementById('pSt').value; save(); await sendPing(); render(); alert('Статус обновлён'); };
      document.getElementById('bToStash').onclick = () => { if (!inBase()) { alert('Ячейка доступна только в радиусе Базы'); return; } const amt = parseInt(prompt(`В ячейку (есть ${S.ru} RU):`, '100') || '0', 10); if (amt > 0 && amt <= S.ru) { S.ru -= amt; S.stash = (S.stash || 0) + amt; save(); render(); } };
      document.getElementById('bFromStash').onclick = () => { if (!inBase()) { alert('Ячейка доступна только в радиусе Базы'); return; } const amt = parseInt(prompt(`Снять из ячейки (есть ${S.stash || 0} RU):`, '100') || '0', 10); if (amt > 0 && amt <= (S.stash || 0)) { S.stash -= amt; S.ru += amt; save(); render(); } };
      document.getElementById('pLogin').onclick = async () => {
        const call = (document.getElementById('pCall').value.trim() || '').toUpperCase().slice(0, 18), pass = document.getElementById('pPass').value.trim(), hint = document.getElementById('pHint').value.trim().slice(0, 40);
        if (!call || pass.length < 4) { alert('Укажите позывной и пароль (минимум 4 символа)'); return; }
        if (S.priv && S.pass === pass) { S.call = call; S.hint = hint; save(); sendPing(); render(); alert('Позывной изменён: ' + call); return; }
        const oldPub = getPub(); if (oldPub) S.wallets[oldPub] = S.ru;
        S.priv = (await sha(`STALKER_PDA_ACC:${call}:${pass}`)).toLowerCase(); S.call = call; S.pass = pass; S.hint = hint; S.ru = S.wallets[getPub()] ?? 0;
        save(); connect(); sendPing(); render(); alert(`✅ Вход выполнен: ${call}`);
      };
      document.getElementById('pRename').onclick = () => { const nw = (prompt('Новый позывной:', S.call) || '').trim().toUpperCase().slice(0, 18); if (nw) { S.call = nw; save(); sendPing(); render(); } };
      document.getElementById('pExp').onclick = () => { navigator.clipboard?.writeText(S.priv); alert('Приватный ключ скопирован:\n' + S.priv); };
      document.getElementById('pImp').onclick = () => {
        const k = (prompt('Вставьте 64 символа приватного ключа:') || '').trim().toLowerCase().replace(/[^0-9a-f]/g, '');
        if (k.length === 64) { S.priv = k; save(); connect(); sendPing(); render(); alert('✅ Ключ применён!'); }
        else if (k) alert('Нужно ровно 64 hex-символа');
      };
    }
  }

  function checkGeiger() {
    if (geigerTmr) { clearTimeout(geigerTmr); geigerTmr = null; }
    if (!hasGps) return;
    S.quests.forEach(q => {
      if (q.st === 1 && !q.code && q.lat != null && q.lon != null && distM(myLat, myLon, q.lat, q.lon) <= 35) {
        q.st = 2; S.ru += (q.ru || 0);
        sendPkt({ tp: 'QUEST_DONE', to: (q.ipk || '').toUpperCase(), tt: q.tt, ex: q.id, amt: q.ru });
        window.ZPDA_RADIO?.playMoney?.(); save();
        alert(`✅ Задание выполнено по GPS: ${q.tt} (+${q.ru} RU)`);
      }
    });
    let minRatio = 2;
    S.pins.forEach(p => {
      if (p.tp === 'ANOMALY' || p.tp === 'DANGER') {
        const r = Math.max(10, p.rad || 40), d = distM(myLat, myLon, p.lat, p.lon);
        if (d <= r) minRatio = Math.min(minRatio, d / r);
      }
    });
    if (minRatio <= 1) {
      const base = 45 + minRatio * minRatio * 550;
      const delay = Math.max(40, Math.round(base + (Math.random() * 0.4 - 0.2) * base));
      if (Date.now() - lastGeigerMs >= delay) { lastGeigerMs = Date.now(); window.ZPDA_RADIO?.geigerClick(); }
      geigerTmr = setTimeout(checkGeiger, delay);
    }
  }

  const startGps = () => {
    if (!navigator.geolocation) return;
    const ok = pos => {
      myLat = pos.coords.latitude; myLon = pos.coords.longitude;
      if (!hasGps) { mapLat = myLat; mapLon = myLon; hasGps = true; if (tab === 0) drawMap(); sendPing(); } else if (mapFollow) { mapLat = myLat; mapLon = myLon; if (tab === 0) drawMap(); }
      checkGeiger();
    };
    navigator.geolocation.getCurrentPosition(ok, () => {}, { enableHighAccuracy: true, maximumAge: 15000, timeout: 10000 });
    navigator.geolocation.watchPosition(ok, () => {}, { enableHighAccuracy: true, maximumAge: 15000 });
  };

  startGps();
  render();
  if (window.Telegram?.WebApp) { window.Telegram.WebApp.ready(); window.Telegram.WebApp.expand(); }
  if (!window.NostrTools) {
    document.getElementById('hdr').innerHTML = '⚠ ОШИБКА: nostr.bundle.js не загружен';
    return;
  }
  if (!S.priv || S.priv.length !== 64) { S.priv = window.NostrTools.generatePrivateKey().toLowerCase(); save(); }
  try {
    const wr = await fetch('wiki.json');
    if (wr.ok) {
      (await wr.json()).forEach(w => {
        if (!S.wiki.some(x => x.title === w.title)) S.wiki.push({ cat: (w.cat || 'ИНФО').toUpperCase(), title: w.title, danger: w.danger || 'ИНФО', body: w.body || '' });
      });
      save();
    }
  } catch (_) {}
  document.addEventListener('visibilitychange', () => { if (!document.hidden) connect(); });
  render(); renderEmit(); connect();
})();
