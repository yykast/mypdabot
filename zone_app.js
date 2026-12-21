(async () => {
  const esc = s => String(s ?? '').replace(/[&<>"']/g, c => ({
    '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;'
  }[c]));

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

  const MASTER = '3c18bbc80515369afad54c4fa5f82d15d5635e98a7445b902851e42c9b729e5f';
  const RELAYS = ['wss://relay.' + 'nostr.band', 'wss://nos.' + 'lol', 'wss://relay.' + 'damus.io', 'wss://relay.' + 'primal.net'];
  const KIND = 4195, PUB_ROOM = 'ZONE-PUBLIC';
  const HACK_RANGE_M = 30;
  const HACK_COOLDOWN_MS = 45 * 60 * 1000;
  const FACTIONS = [
    {t:'Одиночки',c:'#CFAF70'},{t:'Долг',c:'#E53935'},{t:'Свобода',c:'#7CB342'},
    {t:'Чистое Небо',c:'#29B6F6'},{t:'Учёные',c:'#FF9800'},{t:'Наёмники',c:'#5C6BC0'},
    {t:'Военные',c:'#66BB6A'},{t:'Монолит',c:'#AB47BC'}
  ];
  const STATUSES = ['🟢 В сети','🟠 В рейде','🟡 На привале','🔴 Ранен','🆘 SOS'];
  const PIN_META = {
    ANOMALY:{t:'Аномалия',i:'☢',c:'#FF7043'},STASH:{t:'Тайник',i:'🎒',c:'#CFAF70'},
    SHELTER:{t:'Укрытие',i:'🛡',c:'#4FC3F7'},DANGER:{t:'Опасность',i:'⚠️',c:'#EF5350'},
    BASE:{t:'База',i:'⛺',c:'#81C784'},QUEST:{t:'Точка задания',i:'🎯',c:'#FFD54F'}
  };
  const PIN_ALIAS = {ANOM:'ANOMALY',SHELT:'SHELTER',DANGR:'DANGER'};
  const pinType = code => PIN_ALIAS[code] || code || 'ANOMALY';

  const S = JSON.parse(localStorage.getItem('zpda_v2') || 'null') || {
    priv: '', call: 'СТАЛКЕР-TG', pass: '', hint: '', fac: 0, st: 0, ru: 0, wallets: {},
    rooms: [], msgs: [], news: [], pins: [], quests: [], wiki: [], peers: {}, escrow: [], mods: [], bans: [],
    robLog: [], cancelledTx: [], emit: null
  };
  S.wallets = S.wallets || {};
  S.mods = Array.isArray(S.mods) ? S.mods : [];
  S.bans = Array.isArray(S.bans) ? S.bans : [];
  S.robLog = Array.isArray(S.robLog) ? S.robLog : [];
  S.cancelledTx = Array.isArray(S.cancelledTx) ? S.cancelledTx : [];
  if (S.emit === undefined) S.emit = null;

  const save = () => { S.msgs = S.msgs.slice(-150); localStorage.setItem('zpda_v2', JSON.stringify(S)); };
  const isMaster = pk => (pk || '').toLowerCase() === MASTER;
  const isAdmin = pk => { const c = (pk || '').toLowerCase(); return !!c && (isMaster(c) || S.mods.includes(c)); };
  const isBanned = pk => { const c = (pk || '').toLowerCase(); return !!c && !isAdmin(c) && S.bans.includes(c); };
  const getPub = () => (window.NostrTools && S.priv) ? window.NostrTools.getPublicKey(S.priv) : '';

  let tab = 0, netSub = 0, room = PUB_ROOM, dmPeer = 'ALL', dmTitle = '', wikiCat = 'ВСЕ';
  let myLat = 55.0120, myLon = 36.4650, hasGps = false, mapLat = 55.0120, mapLon = 36.4650, mapZoom = 14;
  let activeHack = null, connGen = 0;
  let curAudio = null, curBtn = null;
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
  const roomTag = async rm => 'zpda_' + (await sha('STALKER_PDA_ROOM:' + rm)).slice(0, 16);
  const aesKey = async rm => {
    if (rm === PUB_ROOM) return null;
    const raw = await crypto.subtle.digest('SHA-256', new TextEncoder().encode('STALKER_PDA_AES:' + rm));
    return crypto.subtle.importKey('raw', raw, 'AES-GCM', false, ['encrypt', 'decrypt']);
  };
  const encRoom = async (plain, rm) => {
    const k = await aesKey(rm);
    if (!k) return plain;
    const iv = crypto.getRandomValues(new Uint8Array(12));
    const enc = new Uint8Array(await crypto.subtle.encrypt({ name: 'AES-GCM', iv }, k, new TextEncoder().encode(plain)));
    const out = new Uint8Array(12 + enc.length);
    out.set(iv); out.set(enc, 12);
    let bin = '';
    for (let i = 0; i < out.length; i++) bin += String.fromCharCode(out[i]);
    return 'ENC:' + btoa(bin);
  };
  const decRoom = async str => {
    if (!str.startsWith('ENC:')) return str;
    const bin = atob(str.slice(4));
    const all = new Uint8Array(bin.length);
    for (let i = 0; i < bin.length; i++) all[i] = bin.charCodeAt(i);
    if (all.length < 16) return null;
    const iv = all.slice(0, 12), data = all.slice(12);
    for (const r of S.rooms) {
      try {
        const k = await aesKey(r.code);
        return new TextDecoder().decode(await crypto.subtle.decrypt({ name: 'AES-GCM', iv }, k, data));
      } catch (_) {}
    }
    return null;
  };
  const distM = (a,b,c,d) => {
    const R = 6371000, r = x => x * Math.PI / 180;
    const x1 = r(a), y1 = r(b), x2 = r(c), y2 = r(d);
    const h = Math.sin((x2-x1)/2)**2 + Math.cos(x1)*Math.cos(x2)*Math.sin((y2-y1)/2)**2;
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
    if (!window.NostrTools || !S.priv) return null;
    const rm = (pkt.rm || PUB_ROOM).toUpperCase();
    const full = {
      id: crypto.randomUUID().slice(0, 12), ts: Date.now(), tp: pkt.tp || 'MSG',
      c: S.call, f: S.fac, st: S.st, rk: 120, to: (pkt.to || 'ALL').toUpperCase(),
      rm, tt: pkt.tt || '', m: pkt.m || '', ex: pkt.ex || '', amt: pkt.amt || 0, xp: pkt.xp || 0, r: 40
    };
    if (pkt.lat != null && pkt.lon != null) { full.lat = pkt.lat; full.lon = pkt.lon; }
    const content = await encRoom(JSON.stringify(full), rm);
    const tags = [['t', await roomTag(rm)]];
    if (rm !== PUB_ROOM) tags.push(['t', await roomTag(PUB_ROOM)]);
    const ev = { kind: KIND, pubkey: getPub(), created_at: Math.floor(Date.now() / 1000), tags, content };
    ev.id = window.NostrTools.getEventHash(ev);
    ev.sig = window.NostrTools.getSignature(ev, S.priv);
    markSeen(ev.id);
    const frame = JSON.stringify(['EVENT', ev]);
    const push = () => Object.values(sockets).forEach(ws => { if (ws.readyState === 1) ws.send(frame); });
    push(); setTimeout(push, 2000);
    return full;
  }

  async function onEvent(ev) {
    if (!ev || !ev.id || seen.has(ev.id)) return;
    markSeen(ev.id);
    const pk = (ev.pubkey || '').toLowerCase();
    if (!pk || isBanned(pk)) return;
    const raw = await decRoom(ev.content || '');
    if (!raw) return;
    let p; try { p = JSON.parse(raw); } catch (_) { return; }
    const myPk = getPub().toLowerCase(), myUp = S.call.trim().toUpperCase();
    const tp = p.tp || p.t || 'MSG', amt = p.amt ?? p.a ?? 0;
    const ts = p.ts || (ev.created_at ? ev.created_at * 1000 : Date.now());
    const adm = isAdmin(pk);

    if (pk !== myPk && !['TG_PING', 'TG_ACK'].includes(tp) && (p.c || '').toUpperCase() !== 'BRIDGE') {
      S.peers[pk] = { ...S.peers[pk], pk, c: p.c || 'СТАЛКЕР', f: p.f || 0, st: p.st || 0, lat: p.lat ?? S.peers[pk]?.lat, lon: p.lon ?? S.peers[pk]?.lon };
    }
    const time = new Date(ts).toTimeString().slice(0, 5);
    const toRaw = (p.to || 'ALL').trim();
    const toMe = (toRaw.toLowerCase() === myPk) || (myUp && toRaw.toUpperCase() === myUp);
    const fromMe = pk === myPk, isDmPkt = toRaw.toUpperCase() !== 'ALL';

    if (tp === 'MSG' || tp === 'GPS' || tp === 'VOICE') {
      if ((!isDmPkt || toMe || fromMe) && !S.msgs.some(x => x.id === p.id)) {
        if (toMe && !fromMe) {
          if (S.peers[pk]) S.peers[pk].unr = (S.peers[pk].unr || 0) + 1;
          sendPkt({ tp: 'ACK', to: pk.toUpperCase(), ex: p.id });
        }
        const dmTarget = isDmPkt ? (fromMe ? toRaw.toLowerCase() : myPk) : 'ALL';
        S.msgs.push({
          id: p.id, ts, time, c: p.c || 'НЕИЗВЕСТНЫЙ', pk, f: p.f || 0, to: dmTarget, adm,
          rm: (p.rm || PUB_ROOM).toUpperCase(),
          m: tp === 'VOICE' ? `🎙 Радиопередача (${amt || 2} сек)` : p.m,
          vb: tp === 'VOICE' ? (p.ex || '') : '', vs: tp === 'VOICE' ? (amt || 2) : 0,
          out: fromMe, lat: p.lat, lon: p.lon
        });
      }
    } else if (tp === 'ACK' && toMe && p.ex) {
      const mObj = S.msgs.find(m => m.id === p.ex);
      if (mObj && !mObj.m.endsWith(' ✓✓')) mObj.m += ' ✓✓';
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
    } else if (tp === 'MOD_ADD' && adm) {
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
      const [codeRaw, pid] = (p.ex || '').split('|');
      const code = pinType(codeRaw);
      if (p.lat && p.lon && !S.pins.some(x => x.id === pid)) {
        S.pins.unshift({ id: pid || p.id, tp: code, tt: p.tt, d: p.m, lat: p.lat, lon: p.lon, a: p.c, apk: pk });
      }
    } else if (tp === 'PIN_DEL') {
      S.pins = S.pins.filter(x => x.id !== p.ex);
    } else if (tp === 'QUEST') {
      const [qid, code, multi, expAt] = (p.ex || '').split('|');
      if (qid && !S.quests.some(x => x.id === qid)) {
        S.quests.unshift({ id: qid, tt: p.tt, d: p.m, c: p.c, ipk: pk, lat: p.lat, lon: p.lon, code: code || '', ru: amt, xp: p.xp || 100, multi: multi === '1', exp: +expAt || 0, st: 0 });
      }
    } else if (tp === 'QUEST_DEL' && adm && p.ex) {
      S.quests = S.quests.filter(x => x.id !== p.ex);
    } else if (tp === 'QUEST_TAKE') {
      const q = S.quests.find(x => x.id === p.ex);
      if (q && !q.multi && q.st === 0 && !fromMe) q.st = 3;
    } else if (tp === 'QUEST_APPROVED' && toMe) {
      const q = S.quests.find(x => x.id === p.ex);
      if (q && q.st !== 2) { q.st = 2; S.ru += q.ru; alert(`✅ Задание принято: ${q.tt} (+${q.ru} RU)`); }
    } else if (tp === 'QUEST_DONE' && toMe) {
      const q = S.quests.find(x => x.id === p.ex);
      if (q && !q.multi && q.st !== 2) q.st = 2;
    } else if (tp === 'QUEST_REVIEW' && toMe) {
      const q = S.quests.find(x => x.id === p.ex);
      if (q) { q.rev = pk; q.revCall = p.c; }
    } else if (tp === 'QUEST_REJECTED' && toMe) {
      alert(`❌ Заказчик отклонил сдачу: ${p.tt}`);
    } else if (tp === 'QUEST_CANCEL') {
      const q = S.quests.find(x => x.id === p.ex);
      if (q) q.st = 3;
    } else if (tp === 'QUEST_DROP' && toMe) {
      const q = S.quests.find(x => x.id === p.ex);
      if (q && !q.multi && q.st === 3) q.st = 0;
    } else if (tp === 'ROB_REQ' && toMe && !activeHack && Date.now() - ts < 25000) {
      if (S.emit && S.emit.phase === 2) return;
      activeHack = { sid: p.ex, peerPk: pk, peerCall: p.c || 'СТАЛКЕР', sec: 20, isAttacker: false };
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
      S.news.unshift({ time, a: p.c, tt: p.tt, b: p.m });
    } else if (tp === 'TX' && toMe && amt > 0 && Date.now() - ts <= 180000) {
      if (S.cancelledTx.includes(p.id)) return;
      sendPkt({ tp: 'TX_ACK', to: pk.toUpperCase(), ex: p.id });
      if (!seen.has('tx_' + p.id)) { markSeen('tx_' + p.id); S.ru += amt; alert(`💸 Получено ${amt} RU от ${p.c}: ${p.m}`); }
    } else if (tp === 'TX_CANCEL' && toMe && p.ex) {
      if (!S.cancelledTx.includes(p.ex)) S.cancelledTx.push(p.ex);
    } else if (tp === 'TX_ACK' && toMe && p.ex) {
      const idx = S.escrow.findIndex(x => x.id === p.ex);
      if (idx >= 0) {
        const done = S.escrow.splice(idx, 1)[0];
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
    } else if (tp === 'EMISSION') {
      const age = Date.now() - ts;
      if (age > 120000) return;
      const ph = parseInt(p.ex || '0', 10) || 0;
      const total = Math.max(15, amt || 90);
      const rem = Math.max(0, total - Math.floor(Math.max(0, age) / 1000));
      S.emit = { phase: ph, left: rem, ts };
      renderEmit();
    }
    save();
    const tag = document.activeElement?.tagName;
    if (tab === 1 && tag === 'INPUT') { renderChatOnly(); }
    else if (tab !== 4 && tag !== 'INPUT' && tag !== 'SELECT') render();
    else renderHdr();
  }
  async function connect() {
    if (!window.NostrTools) return;
    const gen = ++connGen;
    Object.values(sockets).forEach(ws => { try { ws.onclose = ws.onerror = null; ws.close(); } catch (_) {} });
    const since = Math.floor(Date.now() / 1000) - 86400;
    const tags = [await roomTag(PUB_ROOM)];
    for (const r of S.rooms) tags.push(await roomTag(r.code));
    const sub = JSON.stringify(['REQ', 'zpda', { kinds: [KIND], '#t': tags, since, limit: 200 }]);
    RELAYS.forEach(url => {
      const open = () => {
        if (gen !== connGen) return;
        const ws = new WebSocket(url); sockets[url] = ws;
        ws.onopen = () => { if (gen === connGen) { ws.send(sub); renderHdr(); } else ws.close(); };
        ws.onclose = ws.onerror = () => { if (gen === connGen) { renderHdr(); setTimeout(open, 4000); } };
        ws.onmessage = e => { if (gen === connGen) { try { const a = JSON.parse(e.data); if (a[0] === 'EVENT' && a[2]) onEvent(a[2]); } catch (_) {} } };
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
    document.getElementById('hdr').innerHTML = `<div style="background:#181e1c;padding:7px 10px;display:flex;justify-content:space-between;align-items:center;border-bottom:1px solid #3c4844"><div><div style="font-weight:bold;font-size:13px">[ ${esc(S.call)}${isAdmin(getPub()) ? ' [ШТАБ]' : ''} ]</div><div style="font-size:10px;color:#86948e">${FACTIONS[S.fac]?.t || ''} • ${STATUSES[S.st] || ''} • ${S.ru} RU</div></div><div class="p-btn ${ok > 0 ? 'p-grn' : ''}" id="btnPing"><span>${ok > 0 ? `🌐 ${ok}/4` : '🟡 ПОИСК'}</span></div></div>${hackBar}`;
    document.getElementById('btnPing').onclick = connect;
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
    const dot = (la, lo, col, lbl, sub) => {
      const p = toW(la, lo), sx = p.x - lw, sy = p.y - tw;
      if (sx < -30 || sx > w + 30 || sy < -30 || sy > h + 30) return;
      ctx.beginPath(); ctx.arc(sx, sy, 6, 0, Math.PI * 2); ctx.fillStyle = col; ctx.fill();
      ctx.font = 'bold 11px monospace'; ctx.fillStyle = col; ctx.fillText(lbl, sx + 9, sy + 4);
      hits.push({ sx, sy, lbl, sub });
    };
    if (hasGps) dot(myLat, myLon, '#7FB069', S.call, 'Ваша позиция');
    Object.values(S.peers).filter(p => p.c !== 'BRIDGE' && p.pk !== getPub().toLowerCase() && p.lat && p.lon).forEach(p => dot(p.lat, p.lon, FACTIONS[p.f]?.c || '#fff', p.c, FACTIONS[p.f]?.t || ''));
    S.pins.forEach(p => { const m = PIN_META[p.tp] || PIN_META.ANOMALY; dot(p.lat, p.lon, m.c, `${m.i} ${p.tt}`, `${p.d || m.t} (${p.a})`); });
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

  function renderChatOnly() {
    const cb = document.getElementById('cBox');
    if (!cb) return;
    const inp = document.getElementById('cInp');
    const keep = inp ? inp.value : '';
    render();
    const inp2 = document.getElementById('cInp');
    if (inp2) { inp2.value = keep; inp2.focus(); }
  }

  function render() {
    renderHdr(); renderNav();
    const scr = document.getElementById('scr'), myAdm = isAdmin(getPub());
    if (tab === 0) {
      scr.innerHTML = `<div style="display:flex;flex-direction:column;height:100%;padding:6px"><div style="display:flex;justify-content:space-between;align-items:center;margin-bottom:5px"><span style="color:#cfaf70;font-size:11px">${mapLat.toFixed(5)}, ${mapLon.toFixed(5)}</span><div class="p-btn" id="bMe"><span>◎ Я</span></div></div><div style="flex:1;position:relative;border:1px solid #3c4844;border-radius:5px;overflow:hidden;touch-action:none" id="mBox"><canvas id="mCvs" style="width:100%;height:100%;display:block"></canvas><div style="position:absolute;top:50%;left:50%;transform:translate(-50%,-50%);color:#cfaf70;font-size:22px;pointer-events:none">+</div><div style="position:absolute;right:8px;bottom:8px;display:flex;flex-direction:column;gap:5px"><button id="zIn" style="width:32px;height:32px;background:#181e1c;border:1px solid #cfaf70;color:#cfaf70;font-size:18px">+</button><button id="zOut" style="width:32px;height:32px;background:#181e1c;border:1px solid #cfaf70;color:#cfaf70;font-size:18px">−</button></div><div id="mPop" style="position:absolute;left:8px;right:48px;bottom:8px;background:#181e1c;border:1px solid #cfaf70;padding:7px;border-radius:5px;display:none"></div></div><div style="display:flex;gap:6px;margin-top:6px"><div class="p-btn p-grn" style="flex:1" id="bGps"><span>📍 МАЯК В СЕТЬ</span></div><div class="p-btn p-act" style="flex:1" id="bPin"><span>📌 МЕТКА НА КАРТУ</span></div></div></div>`;
      drawMap();
      document.getElementById('bMe').onclick = () => { mapLat = myLat; mapLon = myLon; mapZoom = 16; render(); };
      document.getElementById('zIn').onclick = () => { mapZoom = Math.min(18, mapZoom + 1); render(); };
      document.getElementById('zOut').onclick = () => { mapZoom = Math.max(4, mapZoom - 1); render(); };
      document.getElementById('bGps').onclick = async () => { await sendPkt({ tp: 'GPS', m: 'Координаты маяка', lat: myLat, lon: myLon }); alert('📍 Координаты отправлены'); };
      document.getElementById('bPin').onclick = async () => {
        const tt = prompt('Название метки (напр. Электра):'); if (!tt) return;
        const id = crypto.randomUUID();
        S.pins.unshift({ id, tp: 'ANOMALY', tt, d: '', lat: mapLat, lon: mapLon, a: S.call, apk: getPub().toLowerCase() });
        await sendPkt({ tp: 'PIN', tt, lat: mapLat, lon: mapLon, ex: `ANOM|${id}` }); save(); render();
      };
      const cvs = document.getElementById('mCvs'); let drag = false, mv = false, lx = 0, ly = 0;
      cvs.onpointerdown = e => { drag = true; mv = false; lx = e.clientX; ly = e.clientY; cvs.setPointerCapture(e.pointerId); };
      cvs.onpointermove = e => {
        if (!drag) return;
        const dx = e.clientX - lx, dy = e.clientY - ly;
        if (Math.abs(dx) > 2 || Math.abs(dy) > 2) mv = true;
        lx = e.clientX; ly = e.clientY;
        const n = Math.pow(2, mapZoom), rad = mapLat * Math.PI / 180;
        const wx = ((mapLon + 180) / 360) * n * 256 - dx, wy = ((1 - Math.log(Math.tan(rad) + 1 / Math.cos(rad)) / Math.PI) / 2) * n * 256 - dy;
        mapLon = (wx / (n * 256)) * 360 - 180;
        mapLat = Math.max(-85, Math.min(85, Math.atan(Math.sinh(Math.PI * (1 - 2 * wy / (n * 256)))) * 180 / Math.PI));
        drawMap();
      };
      cvs.onpointerup = e => {
        drag = false;
        if (!mv) {
          const r = cvs.getBoundingClientRect(), hit = hits.find(m => Math.hypot(m.sx - (e.clientX - r.left), m.sy - (e.clientY - r.top)) <= 22);
          const pop = document.getElementById('mPop');
          if (hit) { pop.innerHTML = `<b style="color:#cfaf70">${esc(hit.lbl)}</b><br>${esc(hit.sub)}`; pop.style.display = 'block'; } else pop.style.display = 'none';
        }
      };
    } else if (tab === 1) {
      const inpEl = document.getElementById('cInp');
      const keepVal = inpEl ? inpEl.value : '';
      const keepFocus = document.activeElement === inpEl;

      let chips = `<div class="chip ${dmPeer === 'ALL' && room === PUB_ROOM ? 'act' : ''}" data-r="${PUB_ROOM}">📡 ${PUB_ROOM}</div>`;
      S.rooms.forEach(r => chips += `<div class="chip ${dmPeer === 'ALL' && room === r.code ? 'act' : ''}" data-r="${esc(r.code)}">🔒 ${esc(r.alias || r.code)}</div>`);
      chips += `<div class="chip" id="addRm" style="color:#7fb069;border-color:#7fb069">+ КАНАЛ</div>`;
      Object.values(S.peers).filter(p => p.c !== 'BRIDGE' && p.pk !== getPub().toLowerCase()).forEach(p => {
        if (p.unr > 0 || dmPeer === p.pk || S.msgs.some(m => m.to !== 'ALL' && (m.pk === p.pk || m.to === p.pk))) {
          chips += `<div class="chip ${dmPeer === p.pk ? 'act' : ''}" data-dm="${esc(p.pk)}" data-nm="${esc(p.c)}">💬 ${esc(p.c)}${p.unr > 0 ? ` (+${p.unr})` : ''}</div>`;
        }
      });
      const dmBar = (netSub === 0 && dmPeer !== 'ALL') ? `<div class="p-card" style="display:flex;justify-content:space-between;align-items:center;border-color:#7fb069;gap:5px"><span style="color:#7fb069;flex:1">🔒 ЛС: ${esc(dmTitle)}</span><div class="p-btn p-act" id="bTx"><span>💸 ПЕРЕВЕСТИ RU</span></div><div class="p-btn" id="bClrDm" style="padding:6px 8px"><span>🧹</span></div></div>` : '';
      const curRm = S.rooms.find(x => x.code === room), rmTitle = curRm ? (curRm.alias || curRm.code) : room;
      const chBar = (netSub === 0 && dmPeer === 'ALL' && room !== PUB_ROOM) ? `<div class="p-card" style="display:flex;justify-content:space-between;align-items:center;border-color:#cfaf70;background:#222018;gap:4px"><span style="color:#cfaf70;font-weight:bold;font-size:11px;flex:1">🔒 ${esc(rmTitle)} [${esc(room)}]</span><div class="p-btn p-grn" id="bInv" style="padding:4px 8px"><span>➕ ПОЗВАТЬ</span></div><div class="p-btn" id="bChCfg" style="padding:4px 8px"><span>⚙</span></div></div>` : '';
      let body = '';
      if (netSub === 0) {
        const list = S.msgs.filter(m => dmPeer === 'ALL' ? (m.to === 'ALL' && m.rm === room) : (m.to !== 'ALL' && (m.pk === dmPeer || m.to === dmPeer))).sort((a, b) => (a.ts || 0) - (b.ts || 0));
        body = list.map(m => {
          const isTg = (m.c || '').startsWith('TG:');
          const idTag = isTg ? '' : ` #${esc((m.pk || '').slice(-4).toUpperCase())}`;
          const admTag = (m.adm && !isTg) ? ' [ШТАБ]' : '';
          const modBtn = myAdm ? ` <span data-mod="${esc(m.id)}" style="color:#ef5350;cursor:pointer;float:right">[⚙]</span>` : '';
          return `<div class="p-card ${m.out ? 'out' : ''}"><div style="font-size:10px;font-weight:bold;color:${(m.adm && !isTg) ? '#cfaf70' : (FACTIONS[m.f]?.c || '#cfaf70')}">${esc(m.c)}${idTag}${admTag} • ${esc(m.time)}${modBtn}</div>${m.vb ? `<div class="p-btn p-grn" style="margin-top:5px;display:inline-block" data-vb="${esc(m.id)}"><span>▶ СЛУШАТЬ РАЦИЮ (${Number(m.vs) || 2} сек)</span></div>` : `<div style="margin-top:2px">${esc(m.m)}</div>`}${m.lat ? `<div style="color:#7fb069;font-size:10px">📍 ${Number(m.lat).toFixed(5)}, ${Number(m.lon).toFixed(5)}</div>` : ''}</div>`;
        }).join('');
      } else if (netSub === 1) {
        body = S.news.map(n => `<div class="p-card"><div style="color:#cfaf70;font-weight:bold">[${esc(n.time)}] ${esc(n.a)}: ${esc(n.tt)}</div><div>${esc(n.b)}</div></div>`).join('');
      } else {
        body = Object.values(S.peers).filter(p => p.c !== 'BRIDGE' && p.pk !== getPub().toLowerCase()).map(p => {
          const d = (hasGps && p.lat != null && p.lon != null) ? distM(myLat, myLon, p.lat, p.lon) : null;
          const dStr = d != null ? (d >= 1000 ? `${(d / 1000).toFixed(1)} км` : `${d.toFixed(0)} м`) : '';
          return `<div class="p-card"><div style="font-weight:bold;color:${FACTIONS[p.f]?.c || '#fff'}">${esc(p.c)} #${esc(p.pk.slice(-4).toUpperCase())} [${FACTIONS[p.f]?.t}] • ${STATUSES[p.st] || ''}${dStr ? ` • ${dStr}` : ''}</div><div style="display:flex;gap:4px;margin-top:5px"><div class="p-btn p-grn" style="flex:1" data-go="${esc(p.pk)}" data-nm="${esc(p.c)}"><span>💬 ЛС</span></div><div class="p-btn p-act" style="flex:1" data-tx="${esc(p.pk)}" data-nm="${esc(p.c)}"><span>💸</span></div><div class="p-btn p-red" style="flex:1" data-hack="${esc(p.pk)}"><span>⚡</span></div></div></div>`;
        }).join('');
      }
      const inBar = netSub === 0 ? `<div style="display:flex;gap:5px;margin-top:5px"><div class="p-btn" id="bLoc"><span>📍</span></div><div class="p-btn" id="bMic" style="border-color:#7fb069;color:#7fb069"><span>🎙</span></div><input class="p-inp" id="cInp" placeholder="${dmPeer === 'ALL' ? `В канал (${esc(rmTitle)})...` : `Лично для ${esc(dmTitle)}...`}"><div class="p-btn p-act" id="bSnd"><span>➤</span></div></div>` : '';
      scr.innerHTML = `<div style="display:flex;flex-direction:column;height:100%;padding:6px"><div style="display:flex;gap:5px;margin-bottom:5px"><div class="p-btn ${netSub === 0 ? 'p-act' : ''}" style="flex:1" data-s="0"><span>💬 ЧАТЫ</span></div><div class="p-btn ${netSub === 1 ? 'p-act' : ''}" style="flex:1" data-s="1"><span>📰 СВОДКА</span></div><div class="p-btn ${netSub === 2 ? 'p-act' : ''}" style="flex:1" data-s="2"><span>👥 КОНТАКТЫ</span></div></div>${netSub === 0 ? `<div style="display:flex;gap:5px;overflow-x:auto;padding-bottom:5px">${chips}</div>${dmBar}${chBar}` : ''}<div id="cBox" style="flex:1;overflow-y:auto">${body}</div>${inBar}</div>`;
      const cb = document.getElementById('cBox'); if (cb) cb.scrollTop = cb.scrollHeight;
      scr.querySelectorAll('[data-s]').forEach(b => b.onclick = () => { netSub = +b.dataset.s; render(); });
      scr.querySelectorAll('[data-r]').forEach(b => b.onclick = () => { dmPeer = 'ALL'; room = b.dataset.r; render(); });
      scr.querySelectorAll('[data-dm]').forEach(b => b.onclick = () => { dmPeer = b.dataset.dm; dmTitle = b.dataset.nm; if (S.peers[dmPeer]) S.peers[dmPeer].unr = 0; save(); render(); });
      scr.querySelectorAll('[data-go]').forEach(b => b.onclick = () => { dmPeer = b.dataset.go; dmTitle = b.dataset.nm; netSub = 0; render(); });
      scr.querySelectorAll('[data-tx]').forEach(b => b.onclick = async () => {
        const pk = b.dataset.tx, nm = b.dataset.nm;
        const amt = parseInt(prompt(`Перевод для ${nm} (есть ${S.ru} RU):`, '100') || '0', 10);
        if (!amt || amt <= 0 || amt > S.ru) return;
        const pkt = await sendPkt({ tp: 'TX', to: pk.toUpperCase(), tt: nm, m: 'Перевод RU', amt }); if (!pkt) return;
        S.ru -= amt; S.escrow.push({ id: pkt.id, to: nm, amt, ts: Date.now() });
        S.msgs.push({ id: pkt.id, time: new Date().toTimeString().slice(0, 5), c: S.call, pk: getPub().toLowerCase(), f: S.fac, to: pk, rm: PUB_ROOM, m: `💸 Перевод ${amt} RU — ⏳ ожидание...`, out: true });
        save(); render();
      });
      scr.querySelectorAll('[data-hack]').forEach(b => b.onclick = () => { const p = S.peers[b.dataset.hack]; if (p) startHack(p); });
      scr.querySelectorAll('[data-mod]').forEach(b => b.onclick = async () => {
        const m = S.msgs.find(x => x.id === b.dataset.mod); if (!m || !myAdm) return;
        const act = prompt(`Модерация (${m.c}):\n1 — Удалить сообщение у всех\n2 — Забанить ${m.c} и очистить спам`);
        if (act === '1') { S.msgs = S.msgs.filter(x => x.id !== m.id); await sendPkt({ tp: 'MSG_DEL', ex: m.id }); save(); render(); }
        else if (act === '2' && m.pk && m.pk.length === 64 && !isMaster(m.pk)) {
          if (!S.bans.includes(m.pk)) S.bans.push(m.pk); purgeUser(m.pk);
          await sendPkt({ tp: 'BAN_ADD', to: m.pk.toUpperCase(), tt: m.c, m: 'Бан из веб-терминала' }); save(); render();
        }
      });
      const arm = document.getElementById('addRm');
      if (arm) arm.onclick = () => {
        const c = (prompt('Код закрытого канала:') || '').trim().toUpperCase().slice(0, 24);
        if (c && c !== PUB_ROOM && !S.rooms.some(x => x.code === c)) { S.rooms.push({ code: c, alias: c }); room = c; dmPeer = 'ALL'; save(); connect(); render(); }
      };
      const binv = document.getElementById('bInv');
      if (binv) binv.onclick = async () => {
        const list = Object.values(S.peers).filter(p => p.c !== 'BRIDGE' && p.pk !== getPub().toLowerCase());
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
        S.msgs.push({ id: pkt.id, time: new Date().toTimeString().slice(0, 5), c: S.call, pk: getPub().toLowerCase(), f: S.fac, to: dmPeer, rm: PUB_ROOM, m: `💸 Перевод ${amt} RU — ⏳ ожидание...`, out: true });
        save(); render();
      };
      const bclr = document.getElementById('bClrDm');
      if (bclr) bclr.onclick = () => {
        if (!confirm(`Удалить переписку с ${dmTitle} и закрыть вкладку ЛС?`)) return;
        S.msgs = S.msgs.filter(m => !(m.to !== 'ALL' && (m.pk === dmPeer || m.to === dmPeer)));
        if (S.peers[dmPeer]) S.peers[dmPeer].unr = 0; dmPeer = 'ALL'; room = PUB_ROOM; save(); render();
      };
      const sendFn = async gps => {
        const inp = document.getElementById('cInp'), txt = inp ? inp.value.trim() : '';
        if (!txt && !gps) return;
        const isDm = dmPeer !== 'ALL';
        const pkt = await sendPkt({ tp: gps && !txt ? 'GPS' : 'MSG', to: isDm ? dmPeer.toUpperCase() : 'ALL', rm: isDm ? PUB_ROOM : room, m: txt || 'Координаты маяка', lat: gps ? myLat : undefined, lon: gps ? myLon : undefined });
        if (!pkt) return;
        S.msgs.push({ id: pkt.id, ts: Date.now(), time: new Date().toTimeString().slice(0, 5), c: S.call, pk: getPub().toLowerCase(), f: S.fac, to: isDm ? dmPeer : 'ALL', rm: pkt.rm, m: pkt.m, out: true, lat: pkt.lat, lon: pkt.lon });
        save(); render();
      };
      const bs = document.getElementById('bSnd'); if (bs) bs.onclick = () => sendFn(false);
      const bl = document.getElementById('bLoc'); if (bl) bl.onclick = () => sendFn(true);
      scr.querySelectorAll('[data-vb]').forEach(b => b.onclick = () => {
        const item = S.msgs.find(x => x.id === b.dataset.vb); if (!item || !item.vb) return;
        const cleanB64 = item.vb.replace(/\s+/g, '').replace(/-/g, '+').replace(/_/g, '/');
        const rawBytes = Uint8Array.from(atob(cleanB64), ch => ch.charCodeAt(0));
        const mime = MediaRecorder.isTypeSupported('audio/webm;codecs=opus') ? 'audio/webm;codecs=opus'
              : (MediaRecorder.isTypeSupported('audio/webm') ? 'audio/webm' : 'audio/mp4');
        const url = URL.createObjectURL(new Blob([rawBytes], { type: mime }));
        let au = document.getElementById('pdaAudio');
        if (!au) { au = document.createElement('audio'); au.id = 'pdaAudio'; au.setAttribute('playsinline', ''); document.body.appendChild(au); }
        au.pause(); au.src = url;
        au.play().catch(err => alert('Ошибка воспроизведения: ' + (err?.message || mime)));
      });
      const bmic = document.getElementById('bMic');
      if (bmic) {
        let rec = null, chunks = [], t0 = 0, holding = false, micReady = false;
        const stopRec = () => {
          holding = false;
          if (rec && rec.state === 'recording') {
            bmic.style.background = '#202825'; bmic.innerHTML = '<span>🎙</span>';
            rec.stop();
          }
        };
        bmic.onpointerdown = async e => {
          e.preventDefault();
          if (!micReady) {
            try {
              const st = await navigator.mediaDevices.getUserMedia({ audio: true });
              st.getTracks().forEach(t => t.stop());
              micReady = true;
              bmic.style.borderColor = '#cfaf70'; bmic.style.color = '#cfaf70';
              const inp = document.getElementById('cInp');
              if (inp) inp.placeholder = 'Микрофон готов — зажмите 🎙 для эфира...';
            } catch (_) { alert('Нет доступа к микрофону'); }
            return;
          }
          holding = true;
          try {
            const stream = await navigator.mediaDevices.getUserMedia({ audio: true });
            if (!holding) { stream.getTracks().forEach(t => t.stop()); return; }
            const mime = MediaRecorder.isTypeSupported('audio/webm;codecs=opus') ? 'audio/webm;codecs=opus'
              : (MediaRecorder.isTypeSupported('audio/webm') ? 'audio/webm' : 'audio/mp4');
            rec = new MediaRecorder(stream, { mimeType: mime, audioBitsPerSecond: 16000 });
            chunks = []; t0 = Date.now();
            rec.ondataavailable = ev => { if (ev.data.size) chunks.push(ev.data); };
            rec.onstop = () => {
              stream.getTracks().forEach(t => t.stop());
              const sec = Math.max(1, Math.min(6, Math.round((Date.now() - t0) / 1000)));
              const blob = new Blob(chunks, { type: mime });
              if (blob.size < 300 || blob.size > 24000) return;
              const fr = new FileReader();
              fr.onloadend = async () => {
                const b64 = String(fr.result || '').split(',')[1] || ''; if (!b64) return;
                const isDm = dmPeer !== 'ALL';
                const pkt = await sendPkt({ tp: 'VOICE', to: isDm ? dmPeer.toUpperCase() : 'ALL', rm: isDm ? PUB_ROOM : room, m: `🎙 Радиопередача (${sec} сек)`, ex: b64, amt: sec });
                if (!pkt) return;
                S.msgs.push({ id: pkt.id, time: new Date().toTimeString().slice(0, 5), c: S.call, pk: getPub().toLowerCase(), f: S.fac, to: isDm ? dmPeer : 'ALL', rm: pkt.rm, m: pkt.m, vb: b64, vs: sec, out: true });
                save(); render();
              };
              fr.readAsDataURL(blob);
            };
            rec.start();
            bmic.style.background = '#EF5350'; bmic.innerHTML = '<span>🔴</span>';
            setTimeout(stopRec, 5500);
          } catch (_) { holding = false; micReady = false; }
        };
        bmic.onpointerup = bmic.onpointerleave = bmic.onpointercancel = stopRec;
      }

      if (keepFocus) {
        const inp2 = document.getElementById('cInp');
        if (inp2) { inp2.value = keepVal; inp2.focus(); }
      }
    } else if (tab === 2) {
      const stN = ['ДОСТУПНО', 'В РАБОТЕ', 'ВЫПОЛНЕНО', 'ПРОВАЛЕНО'];
      const html = S.quests.length ? S.quests.map(q => {
        const bTake = q.st === 0 ? `<div class="p-btn p-act" data-qt="${esc(q.id)}"><span>ПРИНЯТЬ</span></div>` : '';
        const bDone = q.st === 1 ? `<div class="p-btn p-grn" data-qd="${esc(q.id)}"><span>✅ СДАТЬ</span></div>` : '';
        const bRev = (q.st === 1 && q.rev && q.ipk === getPub().toLowerCase()) ? `<div class="p-btn p-grn" data-qrev="${esc(q.id)}"><span>✔ ПРИНЯТЬ СДАЧУ</span></div><div class="p-btn p-red" data-qrej="${esc(q.id)}"><span>✖ ОТКЛОНИТЬ</span></div>` : '';
        const bMap = q.lat ? `<div class="p-btn" data-qm="${esc(q.id)}"><span>🎯 КАРТА</span></div>` : '';
        const bDel = myAdm ? `<div class="p-btn p-red" data-qdel="${esc(q.id)}"><span>🗑</span></div>` : '';
        return `<div class="p-card"><div style="color:#cfaf70;font-weight:bold">${esc(q.tt)} [${stN[q.st] || 'ДОСТУПНО'}]${q.multi ? ' [ДЛЯ ВСЕХ]' : ''}</div><div style="color:#7fb069;font-size:10px">От: ${esc(q.c)} • ${q.ru} RU (+${q.xp || 100} XP)${q.revCall ? ` • Сдаёт: ${esc(q.revCall)}` : ''}</div><div style="margin:4px 0">${esc(q.d || '')}</div><div style="display:flex;gap:5px;flex-wrap:wrap">${bTake}${bDone}${bRev}${bMap}${bDel}</div></div>`;
      }).join('') : 'Контрактов пока нет.';
      scr.innerHTML = `<div style="padding:6px;overflow-y:auto;height:100%">${html}</div>`;
      scr.querySelectorAll('[data-qt]').forEach(b => b.onclick = async () => {
        const q = S.quests.find(x => x.id === b.dataset.qt); if (!q) return;
        q.st = 1; await sendPkt({ tp: 'QUEST_TAKE', to: q.ipk.toUpperCase(), tt: q.tt, ex: q.id }); save(); render();
      });
      scr.querySelectorAll('[data-qd]').forEach(b => b.onclick = async () => {
        const q = S.quests.find(x => x.id === b.dataset.qd); if (!q) return;
        if (q.code) {
          if ((prompt('Секретный код:') || '').trim().toUpperCase() !== q.code.toUpperCase()) { alert('Неверный код'); return; }
          q.st = 2; S.ru += q.ru; await sendPkt({ tp: 'QUEST_DONE', to: q.ipk.toUpperCase(), tt: q.tt, ex: q.id, amt: q.ru });
        } else {
          await sendPkt({ tp: 'QUEST_REVIEW', to: q.ipk.toUpperCase(), tt: q.tt, ex: q.id, amt: q.ru, xp: q.xp });
          alert('Отправлено на приёмку заказчику');
        }
        save(); render();
      });
      scr.querySelectorAll('[data-qrev]').forEach(b => b.onclick = async () => {
        const q = S.quests.find(x => x.id === b.dataset.qrev); if (!q) return;
        q.st = 2; q.rev = ''; q.revCall = '';
        await sendPkt({ tp: 'QUEST_APPROVED', to: (q.ipk || '').toUpperCase(), tt: q.tt, ex: q.id });
        save(); render();
      });
      scr.querySelectorAll('[data-qrej]').forEach(b => b.onclick = async () => {
        const q = S.quests.find(x => x.id === b.dataset.qrej); if (!q) return;
        q.rev = ''; q.revCall = '';
        await sendPkt({ tp: 'QUEST_REJECTED', to: (q.ipk || '').toUpperCase(), tt: q.tt, ex: q.id });
        save(); render();
      });
      scr.querySelectorAll('[data-qm]').forEach(b => b.onclick = () => {
        const q = S.quests.find(x => x.id === b.dataset.qm); if (!q) return;
        mapLat = q.lat; mapLon = q.lon; mapZoom = 16; tab = 0; render();
      });
      scr.querySelectorAll('[data-qdel]').forEach(b => b.onclick = async () => {
        if (!myAdm || !confirm('Удалить это задание у всех игроков?')) return;
        const qid = b.dataset.qdel; S.quests = S.quests.filter(x => x.id !== qid);
        await sendPkt({ tp: 'QUEST_DEL', ex: qid }); save(); render();
      });
    } else if (tab === 3) {
      const cats = ['ВСЕ', ...new Set(S.wiki.map(w => (w.cat || 'ИНФО').trim().toUpperCase()))];
      const chips = cats.map(c => `<div class="chip ${wikiCat === c ? 'act' : ''}" data-wc="${esc(c)}">${esc(c)}</div>`).join('');
      const items = S.wiki.filter(w => wikiCat === 'ВСЕ' || (w.cat || 'ИНФО').trim().toUpperCase() === wikiCat);
      const list = items.length ? items.map(w => `<div class="p-card"><div style="color:#cfaf70;font-weight:bold">[${esc((w.cat || 'ИНФО').trim())}] ${esc((w.title || '').trim())}</div><div style="color:#7fb069;font-size:10px;margin:2px 0">Уровень: ${esc((w.danger || 'ИНФО').trim())}</div><div>${esc((w.body || '').trim())}</div></div>`).join('') : 'Загрузка статей из wiki.json...';
      scr.innerHTML = `<div style="display:flex;flex-direction:column;height:100%;padding:6px"><div style="display:flex;gap:5px;overflow-x:auto;padding-bottom:5px">${chips}</div><div style="flex:1;overflow-y:auto">${list}</div></div>`;
      scr.querySelectorAll('[data-wc]').forEach(b => b.onclick = () => { wikiCat = b.dataset.wc; render(); });
    } else {
      scr.innerHTML = `<div style="padding:6px;overflow-y:auto;height:100%"><div class="p-card"><div style="color:#cfaf70;font-weight:bold;margin-bottom:6px">🔐 ВХОД ПО ПОЗЫВНОМУ И ПАРОЛЮ</div><input class="p-inp" id="pCall" value="${esc(S.call)}" placeholder="Позывной" style="margin-bottom:6px"><input class="p-inp" id="pPass" type="password" value="${esc(S.pass || '')}" placeholder="Пароль (мин. 4 символа)" style="margin-bottom:6px"><input class="p-inp" id="pHint" value="${esc(S.hint || '')}" placeholder="Подсказка (необязательно)" style="margin-bottom:6px"><div class="p-btn p-act" id="pLogin"><span>🔑 ВОЙТИ / ЗАКРЕПИТЬ ПОЗЫВНОЙ</span></div></div><div class="p-card"><div style="color:#cfaf70;font-weight:bold;margin-bottom:6px">СТАТУС И ГРУППИРОВКА</div><select class="p-inp" id="pFac" style="margin-bottom:6px">${FACTIONS.map((f, i) => `<option value="${i}" ${S.fac === i ? 'selected' : ''}>${f.t}</option>`).join('')}</select><select class="p-inp" id="pSt" style="margin-bottom:6px">${STATUSES.map((s, i) => `<option value="${i}" ${S.st === i ? 'selected' : ''}>${s}</option>`).join('')}</select><div class="p-btn p-grn" id="pSave"><span>СОХРАНИТЬ СТАТУС</span></div></div><div class="p-card"><div style="color:#cfaf70;font-weight:bold">БАЛАНС: ${S.ru} RU</div><div style="font-size:10px;color:#86948e;word-break:break-all;margin:5px 0">ID: ${getPub()}</div><div style="display:flex;gap:6px"><div class="p-btn" style="flex:1" id="pExp"><span>🔑 ЭКСПОРТ</span></div><div class="p-btn" style="flex:1" id="pImp"><span>📥 ИМПОРТ</span></div></div></div></div>`;
      document.getElementById('pLogin').onclick = async () => {
        const call = (document.getElementById('pCall').value.trim() || '').toUpperCase().slice(0, 18);
        const pass = document.getElementById('pPass').value.trim(), hint = document.getElementById('pHint').value.trim().slice(0, 40);
        if (!call || pass.length < 4) { alert('Укажите позывной и пароль (минимум 4 символа)'); return; }
        const oldPub = getPub(); if (oldPub) S.wallets[oldPub] = S.ru;
        S.priv = await sha(`STALKER_PDA_ACC:${call}:${pass}`); S.call = call; S.pass = pass; S.hint = hint;
        S.ru = S.wallets[getPub()] ?? 0;
        save(); connect(); sendPkt({ tp: 'PING', m: 'В эфире', lat: hasGps ? myLat : undefined, lon: hasGps ? myLon : undefined }); render();
        alert(`✅ Вход выполнен: ${call}`);
      };
      document.getElementById('pSave').onclick = () => {
        S.fac = +document.getElementById('pFac').value; S.st = +document.getElementById('pSt').value;
        save(); sendPkt({ tp: 'PING', m: 'В эфире', lat: hasGps ? myLat : undefined, lon: hasGps ? myLon : undefined }); render();
      };
      document.getElementById('pExp').onclick = () => { navigator.clipboard?.writeText(S.priv); alert('Приватный ключ скопирован:\n' + S.priv); };
      document.getElementById('pImp').onclick = () => {
        const k = (prompt('Вставьте 64 символа приватного ключа:') || '').trim().toLowerCase();
        if (k.length === 64) { S.priv = k; save(); connect(); render(); }
      };
    }
  }

  const startGps = () => {
    if (!navigator.geolocation) return;
    navigator.geolocation.watchPosition(pos => {
      myLat = pos.coords.latitude; myLon = pos.coords.longitude;
      if (!hasGps) { mapLat = myLat; mapLon = myLon; hasGps = true; if (tab === 0) drawMap(); }
    }, () => {}, { enableHighAccuracy: true, maximumAge: 15000 });
  };

  const checkPermsAndBoot = async () => {
    let geoState = 'prompt', micState = 'prompt';
    try {
      if (navigator.permissions?.query) {
        const g = await navigator.permissions.query({ name: 'geolocation' }).catch(() => null);
        const m = await navigator.permissions.query({ name: 'microphone' }).catch(() => null);
        if (g) geoState = g.state;
        if (m) micState = m.state;
      }
    } catch (_) {}

    if (geoState === 'granted') startGps();
    if ((geoState === 'granted' && micState === 'granted') || localStorage.getItem('zpda_perms_done') === '1') {
      render();
      return;
    }

    document.getElementById('scr').innerHTML = `<div style="display:flex;flex-direction:column;justify-content:center;align-items:center;height:100%;padding:20px;text-align:center"><div class="p-card" style="max-width:340px;border-color:#cfaf70;padding:16px"><div style="color:#cfaf70;font-weight:bold;font-size:14px;margin-bottom:8px">📡 ИНИЦИАЛИЗАЦИЯ КПК</div><div style="font-size:11px;color:#dce3df;margin-bottom:14px;line-height:1.4">Для работы радара и голосовой рации разрешите доступ к геолокации и микрофону. Запрос появится один раз.</div><div class="p-btn p-grn" id="bGrantAll" style="margin-bottom:8px;padding:10px"><span>⚡ РАЗРЕШИТЬ GPS И РАЦИЮ</span></div><div class="p-btn" id="bSkipPerm" style="padding:7px;font-size:10px"><span>ПРОПУСТИТЬ (ТОЛЬКО ЧАТ)</span></div></div></div>`;
    renderHdr(); renderNav();
    document.getElementById('bGrantAll').onclick = async () => {
      try {
        const st = await navigator.mediaDevices.getUserMedia({ audio: true });
        st.getTracks().forEach(t => t.stop());
      } catch (_) {}
      startGps();
      localStorage.setItem('zpda_perms_done', '1');
      render();
    };
    document.getElementById('bSkipPerm').onclick = () => {
      localStorage.setItem('zpda_perms_done', '1');
      render();
    };
  };

  await checkPermsAndBoot();
  const loadScript = (u, ms = 4500) => new Promise(r => {
    const s = document.createElement('script'); let done = false;
    const fin = ok => { if (!done) { done = true; r(ok); } };
    const t = setTimeout(() => fin(0), ms);
    s.src = u; s.onload = () => { clearTimeout(t); fin(1); }; s.onerror = () => { clearTimeout(t); fin(0); };
    document.head.appendChild(s);
  });

  loadScript('https://telegram.' + 'org/js/telegram-web-app.js', 3000).then(() => {
    if (window.Telegram?.WebApp) { window.Telegram.WebApp.ready(); window.Telegram.WebApp.expand(); }
  });

  await Promise.any([
    loadScript('https://unpkg.' + 'com/nostr-tools@1.17.0/lib/nostr.bundle.js', 5000).then(ok => ok ? 1 : Promise.reject()),
    loadScript('https://cdn.jsdelivr.' + 'net/npm/nostr-tools@1.17.0/lib/nostr.bundle.js', 5000).then(ok => ok ? 1 : Promise.reject())
  ]).catch(() => 0);

  if (!window.NostrTools) {
    document.getElementById('hdr').innerHTML = '<div style="background:#3a1818;color:#ef5350;padding:10px;font:bold 12px monospace">⚠ ОШИБКА: Не удалось загрузить крипто-модуль Nostr.</div>';
    return;
  }
  if (!S.priv) { S.priv = window.NostrTools.generatePrivateKey(); save(); }

  try {
    const wr = await fetch('wiki.json');
    if (wr.ok) {
      const arr = await wr.json();
      arr.forEach(w => {
        if (!S.wiki.some(x => x.title === w.title)) {
          S.wiki.push({ cat: (w.cat || 'ИНФО').toUpperCase(), title: w.title, danger: w.danger || 'ИНФО', body: w.body || '' });
        }
      });
      save();
    }
  } catch (_) {}

  render();
  renderEmit();
  connect();
})();
