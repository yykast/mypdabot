(() => {
    const CFG_KEY = 'zpda_radio_cfg_v1';
  let cfg = { scheme: 0, autoPlay: true, dmOnlySound: false, pttMode: "tap", rmMuteSound: {}, rmMuteVoice: {} };
  try {
    const saved = JSON.parse(localStorage.getItem(CFG_KEY) || 'null');
    if (saved && typeof saved === 'object') cfg = { ...cfg, ...saved };
  } catch (_) {}
  const saveCfg = () => { try { localStorage.setItem(CFG_KEY, JSON.stringify(cfg)); } catch (_) {} };

  let actx = null;
  function getCtx() {
    const AC = window.AudioContext || window.webkitAudioContext;
    if (!AC) return null;
    if (!actx) actx = new AC();
    if (actx.state === 'suspended') { try { actx.resume(); } catch (_) {} }
    return actx;
  }
  ['pointerdown', 'touchstart', 'keydown'].forEach(ev => {
    window.addEventListener(ev, () => { getCtx(); }, { passive: true, once: false });
  });

  function gainMul() {
    if (cfg.scheme === 2) return 0;
    return cfg.scheme === 1 ? 0.25 : 0.7;
  }

  function playBurst(steps, decay = 10, harm = 0.2, volScale = 1) {
    const g = gainMul() * volScale;
    if (g <= 0) return;
    const ctx = getCtx();
    if (!ctx) return;
    let t = ctx.currentTime + 0.005;
    for (const [freq, ms] of steps) {
      const dur = ms / 1000;
      if (freq > 1) {
        const osc1 = ctx.createOscillator();
        const osc2 = ctx.createOscillator();
        const gain = ctx.createGain();
        osc1.type = 'sine';
        osc2.type = 'triangle';
        osc1.frequency.setValueAtTime(freq, t);
        osc2.frequency.setValueAtTime(freq * 2, t);
        gain.gain.setValueAtTime(0.0001, t);
        gain.gain.linearRampToValueAtTime(g * 0.35, t + 0.006);
        gain.gain.exponentialRampToValueAtTime(0.0001, t + Math.max(0.02, dur * (10 / decay)));
        const hGain = ctx.createGain();
        hGain.gain.setValueAtTime(harm, t);
        osc1.connect(gain);
        osc2.connect(hGain);
        hGain.connect(gain);
        gain.connect(ctx.destination);
        osc1.start(t);
        osc2.start(t);
        osc1.stop(t + dur + 0.02);
        osc2.stop(t + dur + 0.02);
      }
      t += dur;
    }
  }

  const playOut = () => playBurst([[1250, 40]], 18, 0.15, 0.55);
  const playAck = () => playBurst([[1660, 45], [0, 20], [2217, 75]], 14, 0.2, 0.65);
  const playInPub = (rm) => {
    if (cfg.importantOnly) return;
    if (cfg.rmMuteSound?.[String(rm || "ZONE-PUBLIC").toUpperCase()]) return;
    playBurst([[1480, 50], [0, 25], [1975.5, 95]], 12, 0.22, 0.85);
  };
  const playInDm = () => {
    const notes = [[1760, 58], [1318.5, 58], [1568, 58], [1174.7, 65], [1975.5, 170]];
    playBurst(notes, 9.5, 0.25, 1.0);
    setTimeout(() => playBurst(notes, 9.5, 0.25, 0.35), 95);
  };
  const playMoney = () => playBurst([[1318.5, 55], [0, 20], [1760, 70], [0, 20], [2349.3, 130]], 10, 0.25, 0.9);
  const playHack = () => playBurst([[980, 80], [520, 80], [980, 80], [520, 110]], 8, 0.3, 1.0);

  function playEmission() {
    const g = gainMul();
    if (g <= 0) return;
    const ctx = getCtx();
    if (!ctx) return;
    const now = ctx.currentTime + 0.01;
    const osc = ctx.createOscillator();
    const osc2 = ctx.createOscillator();
    const gain = ctx.createGain();
    osc.type = 'sawtooth';
    osc2.type = 'sine';
    osc.frequency.setValueAtTime(360, now);
    osc.frequency.linearRampToValueAtTime(840, now + 0.55);
    osc.frequency.linearRampToValueAtTime(380, now + 1.1);
    osc2.frequency.setValueAtTime(180, now);
    osc2.frequency.linearRampToValueAtTime(420, now + 0.55);
    osc2.frequency.linearRampToValueAtTime(190, now + 1.1);
    gain.gain.setValueAtTime(0.001, now);
    gain.gain.linearRampToValueAtTime(g * 0.42, now + 0.2);
    gain.gain.linearRampToValueAtTime(g * 0.42, now + 0.85);
    gain.gain.exponentialRampToValueAtTime(0.0001, now + 1.15);
    osc.connect(gain);
    osc2.connect(gain);
    gain.connect(ctx.destination);
    osc.start(now);
    osc2.start(now);
    osc.stop(now + 1.18);
    osc2.stop(now + 1.18);
  }

  function geigerClick() {
    const g = gainMul();
    if (g <= 0) return;
    const ctx = getCtx();
    if (!ctx) return;
    const sr = ctx.sampleRate;
    const len = Math.max(32, Math.floor(sr * 0.014));
    const buf = ctx.createBuffer(1, len, sr);
    const ch = buf.getChannelData(0);
    const f1 = 4200 + (Math.random() * 600 - 300);
    const f2 = 7600 + (Math.random() * 900 - 450);
    for (let i = 0; i < len; i++) {
      const t = i / sr;
      const punch = i < 6 ? 1 : (i < 12 ? -1 : (i < 16 ? 0.65 : 0));
      const ping = (0.6 * Math.sin(2 * Math.PI * (f1 * t + 900 * t * t)) + 0.4 * Math.sin(2 * Math.PI * f2 * t)) * Math.exp(-t / 0.0021);
      ch[i] = Math.max(-1, Math.min(1, (punch * 0.95 + ping * 0.85) * g));
    }
    const src = ctx.createBufferSource();
    src.buffer = buf;
    src.connect(ctx.destination);
    src.start();
  }
    let micStream = null;
  let recState = null;

  function isMicReady() {
    return !!(micStream && micStream.active && micStream.getAudioTracks().some(t => t.readyState === 'live'));
  }

  async function requestMic() {
    getCtx();
    if (isMicReady()) return true;
    if (!navigator.mediaDevices || !navigator.mediaDevices.getUserMedia) {
      throw new Error('getUserMedia unsupported');
    }
    micStream = await navigator.mediaDevices.getUserMedia({
      audio: { echoCancellation: true, noiseSuppression: true, autoGainControl: true, channelCount: 1 }
    });
    return isMicReady();
  }

  function pickMime() {
    if (typeof MediaRecorder === 'undefined') return '';
    const list = ['audio/webm;codecs=opus', 'audio/webm', 'audio/ogg;codecs=opus', 'audio/mp4', ''];
    for (const m of list) {
      if (!m || (MediaRecorder.isTypeSupported && MediaRecorder.isTypeSupported(m))) return m;
    }
    return '';
  }

  function blobToBase64(blob) {
    return new Promise((resolve, reject) => {
      const fr = new FileReader();
      fr.onload = () => {
        const res = String(fr.result || '');
        const idx = res.indexOf(',');
        resolve(idx >= 0 ? res.slice(idx + 1) : res);
      };
      fr.onerror = reject;
      fr.readAsDataURL(blob);
    });
  }

  async function handleMicDown(btn, onDone) {
    if (recState) return;
    getCtx();
    if (!isMicReady()) {
      try { await requestMic(); } catch (_) { return; }
    }
    const mime = pickMime();
    let mr;
    try {
      mr = mime
        ? new MediaRecorder(micStream, { mimeType: mime, audioBitsPerSecond: 8000 })
        : new MediaRecorder(micStream, { audioBitsPerSecond: 8000 });
    } catch (_) {
      try { mr = new MediaRecorder(micStream); } catch (e) { return; }
    }

    const chunks = [];
    const startedAt = Date.now();
    const state = { mr, chunks, startedAt, onDone, stopped: false, timer: null, tick: null };
    recState = state;

    const paintBtn = (sec) => {
      const el = document.getElementById('bMic') || btn;
      if (el) {
        el.style.background = '#b71c1c';
        el.style.borderColor = '#ff5252';
        el.style.color = '#fff';
        el.innerHTML = `<span>🔴 ${sec}/6с</span>`;
      }
      const inp = document.getElementById('cInp');
      if (inp) inp.placeholder = `🔴 ЭФИР: ${sec}/6 сек...`;
    };
    paintBtn(0);
    playOut();

    state.tick = setInterval(() => {
      if (!recState || recState !== state) return;
      const s = Math.min(6, Math.floor((Date.now() - startedAt) / 1000));
      paintBtn(s);
    }, 250);

    state.timer = setTimeout(() => handleMicUp(btn), 6000);

    mr.ondataavailable = e => { if (e.data && e.data.size > 0) chunks.push(e.data); };
    mr.onstop = async () => {
      clearInterval(state.tick);
      clearTimeout(state.timer);
      if (recState === state) recState = null;
      const el = document.getElementById('bMic') || btn;
      if (el) {
        el.style.background = '';
        el.style.borderColor = '#7fb069';
        el.style.color = '#7fb069';
        el.innerHTML = '<span>🎙</span>';
      }
      const elapsed = Date.now() - startedAt;
      if (elapsed < 400 || !chunks.length) return;
      const sec = Math.max(1, Math.min(6, Math.round(elapsed / 1000)));
      const blob = new Blob(chunks, { type: mr.mimeType || mime || 'audio/webm' });
      if (blob.size < 300) return;
      if (blob.size > 18500) {
        alert('⚠ Запись слишком длинная (>18 КБ), говорите короче (до 5–6 сек)');
        return;
      }
      try {
        const b64 = await blobToBase64(blob);
        if (!b64) return;
        if (cfg.pttMode === "tap") {
          pendingVoice = { b64, sec, onSend: state.onDone };
          renderPendingDraft();
          playAck();
        } else if (typeof state.onDone === "function") {
          state.onDone(b64, sec);
        }
      } catch (_) {}
    };

    try { mr.start(200); } catch (_) { mr.start(); }
  }

  function handleMicUp() {
    const st = recState;
    if (!st || st.stopped) return;
    st.stopped = true;
    clearInterval(st.tick);
    clearTimeout(st.timer);
    try {
      if (st.mr && st.mr.state !== 'inactive') st.mr.stop();
    } catch (_) {
      recState = null;
    }
  }
  let curAudio = null;

  function detectAudioMime(b64) {
    if (b64.startsWith('UklGR')) return 'audio/wav';
    if (b64.startsWith('GkXf')) return 'audio/webm';
    if (b64.startsWith('T2dn')) return 'audio/ogg';
    if (b64.startsWith('IyFB')) return 'audio/3gpp';
    return 'audio/mp4';
  }

  function playVoice(b64, isAuto = false, rm = "ZONE-PUBLIC") {
    if (!b64) return;
    if (isAuto && (!cfg.autoPlay || cfg.scheme === 2 || cfg.rmMuteVoice?.[String(rm || "ZONE-PUBLIC").toUpperCase()])) return;
    try {
      if (curAudio) { curAudio.pause(); curAudio = null; }
      const clean = b64.replace(/\s+/g, '');
      const mime = detectAudioMime(clean);
      if (isAuto) playOut();
      const audio = new Audio(`data:${mime};base64,${clean}`);
      curAudio = audio;
      audio.onended = () => { if (curAudio === audio) curAudio = null; playOut(); };
      audio.onerror = () => { if (curAudio === audio) curAudio = null; };
      audio.play().catch(() => {});
    } catch (_) {}
  }

  function showPlayerIn(cardEl, b64) {
    if (!cardEl || !b64) return;
    const old = cardEl.querySelector('.zpda-player');
    if (old) old.remove();
    const clean = b64.replace(/\s+/g, '');
    const mime = detectAudioMime(clean);
    const wrap = document.createElement('div');
    wrap.className = 'zpda-player';
    wrap.style.cssText = 'margin-top:6px';
    const au = document.createElement('audio');
    au.controls = true;
    au.autoplay = true;
    au.src = `data:${mime};base64,${clean}`;
    au.style.cssText = 'width:100%;height:32px;filter:invert(90%) hue-rotate(150deg)';
    wrap.appendChild(au);
    cardEl.appendChild(wrap);
    au.play().catch(() => {});
  }  function openSettingsModal() {
    getCtx();
    const old = document.getElementById('zpdaSetModal');
    if (old) old.remove();
    const ov = document.createElement('div');
    ov.id = 'zpdaSetModal';
    ov.style.cssText = 'position:fixed;inset:0;background:rgba(0,0,0,.78);z-index:1001;display:flex;align-items:center;justify-content:center;padding:12px';
    const card = document.createElement('div');
    card.className = 'p-card';
    card.style.cssText = 'max-width:340px;width:100%;border-color:#cfaf70';
    const tit = document.createElement('div');
    tit.style.cssText = 'color:#cfaf70;font-weight:bold;margin-bottom:8px';
    tit.textContent = '⚙ НАСТРОЙКИ ТЕРМИНАЛА';
    const sel = document.createElement('select');
    sel.className = 'p-inp';
    sel.style.marginBottom = '8px';
    ['🔊 КПК Сталкера (громко)', '🔉 Тихий тактический', '🔇 Без звука'].forEach((t, i) => {
      const o = document.createElement('option');
      o.value = String(i);
      o.textContent = t;
      if (cfg.scheme === i) o.selected = true;
      sel.appendChild(o);
    });
    const lbl = document.createElement('label');
    lbl.style.cssText = 'display:flex;align-items:center;gap:6px;font-size:11px;margin-bottom:6px;cursor:pointer';
    const chk = document.createElement('input');
    chk.type = 'checkbox';
    chk.checked = !!cfg.autoPlay;
    lbl.append(chk, ' Автоприём рации вслух');

    const lbl2 = document.createElement('label');
    lbl2.style.cssText = 'display:flex;align-items:center;gap:6px;font-size:11px;margin-bottom:10px;cursor:pointer';
    const chk2 = document.createElement('input');
    chk2.type = 'checkbox';
    chk2.checked = !!cfg.importantOnly;
    lbl2.append(chk2, ' Звук только на ЛС, Выбросы, RU и Взлом');

    const row = document.createElement('div');
    row.style.cssText = 'display:flex;gap:6px';
    const bSave = document.createElement('div');
    bSave.className = 'p-btn p-act';
    bSave.style.flex = '1';
    bSave.innerHTML = '<span>Сохранить</span>';
    const bCls = document.createElement('div');
    bCls.className = 'p-btn';
    bCls.style.flex = '1';
    bCls.innerHTML = '<span>Закрыть</span>';
    bSave.onclick = () => {
      cfg.scheme = Number(sel.value) || 0;
      cfg.autoPlay = !!chk.checked;
      cfg.importantOnly = !!chk2.checked;
      saveCfg();
      playOut();
      ov.remove();
    };
    bCls.onclick = () => ov.remove();
    row.append(bSave, bCls);
    const bPtt = document.createElement("div");
    bPtt.className = "p-btn";
    bPtt.style.cssText = "display:flex;justify-content:center;padding:6px 8px;font-size:11px;margin-bottom:8px;border-color:#7fb069;color:#7fb069";
    const updP = () => { bPtt.innerHTML = `<span>${cfg.pttMode === "tap" ? "🎙 РАЦИЯ: НАЖАЛ / НАЖАЛ (КЛИК)" : "🎙 РАЦИЯ: УДЕРЖАНИЕ (PTT)"}</span>`; };
    updP();
    bPtt.onclick = () => { cfg.pttMode = cfg.pttMode === "tap" ? "hold" : "tap"; saveCfg(); updP(); navigator.vibrate?.(30); };
    card.append(tit, sel, lbl, lbl2, bPtt);
    if (/Android/i.test(navigator.userAgent)) {
      const bApk = document.createElement('a');
      bApk.href = 'https://github.' + 'com/yykast/mypdabot/releases/latest/download/stalker-pda.apk';
      bApk.target = '_blank';
      bApk.rel = 'noopener';
      bApk.className = 'p-btn p-grn';
      bApk.style.cssText = 'display:flex;justify-content:center;padding:5px 8px;font-size:11px;margin-bottom:8px;text-decoration:none';
      bApk.innerHTML = '<span>📲 СКАЧАТЬ APK (ANDROID)</span>';
      card.append(bApk, row);
    } else {
      card.append(row);
    }
    ov.appendChild(card);
    document.body.appendChild(ov);
  }

  function getRoomPrefs(rm) {
    const k = String(rm || "ZONE-PUBLIC").toUpperCase();
    return { sound: !cfg.rmMuteSound?.[k], voice: !cfg.rmMuteVoice?.[k] };
  }
  function toggleRoomPref(rm, kind) {
    const k = String(rm || "ZONE-PUBLIC").toUpperCase();
    if (kind === "sound") { cfg.rmMuteSound = cfg.rmMuteSound || {}; cfg.rmMuteSound[k] = !cfg.rmMuteSound[k]; }
    else { cfg.rmMuteVoice = cfg.rmMuteVoice || {}; cfg.rmMuteVoice[k] = !cfg.rmMuteVoice[k]; }
    saveCfg();
  }
  let tapBusy = false;
  let pendingVoice = null;
  let draftAudio = null;
  function renderPendingDraft() {
    const inp = document.getElementById("cInp");
    const bmic = document.getElementById("bMic");
    const oldBox = document.getElementById("zpdaVoiceDraft");
    if (oldBox) oldBox.remove();
    if (!pendingVoice) {
      if (inp) { inp.style.display = ""; inp.placeholder = "Передача в эфир..."; }
      const bSendOld = document.getElementById("bSend"); if (bSendOld) bSendOld.style.display = ""; if (bmic) { bmic.style.display = ""; bmic.style.background = ""; bmic.style.borderColor = "#7fb069"; bmic.style.color = "#7fb069"; bmic.innerHTML = "<span>🎙</span>"; }
      return;
    }
    if (inp) inp.style.display = "none";
    if (bmic) bmic.style.display = "none";
    const box = document.createElement("div");
    box.id = "zpdaVoiceDraft";
    box.style.cssText = "flex:1;display:flex;align-items:center;gap:8px;background:#13261c;border:1px solid #7fb069;border-radius:6px;padding:5px 8px;min-height:34px;user-select:none;-webkit-user-select:none";
    const bPlay = document.createElement("div");
    bPlay.className = "p-btn p-grn";
    bPlay.style.cssText = "padding:3px 8px;font-size:11px;flex-shrink:0";
    bPlay.innerHTML = "<span>▶</span>";
    const bar = document.createElement("div");
    bar.style.cssText = "flex:1;height:6px;background:#24382e;border-radius:3px;overflow:hidden;position:relative";
    const fill = document.createElement("div");
    fill.style.cssText = "width:100%;height:100%;background:#7fb069;transition:width .15s linear";
    bar.appendChild(fill);
    const lbl = document.createElement("span");
    lbl.style.cssText = "color:#cfe8d6;font-size:11px;font-weight:bold;flex-shrink:0";
    lbl.textContent = `🎙 0:0${pendingVoice.sec}`;
    const bDel = document.createElement("div");
    bDel.className = "p-btn";
    bDel.style.cssText = "padding:3px 8px;font-size:11px;border-color:#ff5252;color:#ff5252;flex-shrink:0";
    bDel.innerHTML = "<span>✕</span>";
    bPlay.onclick = e => {
      e.stopPropagation();
      if (draftAudio) { draftAudio.pause(); draftAudio = null; bPlay.innerHTML = "<span>▶</span>"; fill.style.width = "100%"; return; }
      const clean = pendingVoice.b64.replace(/\s+/g, "");
      const au = new Audio(`data:${detectAudioMime(clean)};base64,${clean}`);
      draftAudio = au;
      bPlay.innerHTML = "<span>⏸</span>";
      fill.style.width = "0%";
      au.ontimeupdate = () => { if (au.duration) fill.style.width = `${Math.min(100, (au.currentTime / au.duration) * 100)}%`; };
      au.onended = () => { if (draftAudio === au) draftAudio = null; bPlay.innerHTML = "<span>▶</span>"; fill.style.width = "100%"; };
      au.play().catch(() => {});
    };
    const bGo = document.createElement("div");
    bGo.className = "p-btn p-grn";
    bGo.style.cssText = "padding:4px 10px;font-size:12px;font-weight:bold;flex-shrink:0";
    bGo.innerHTML = "<span>➤</span>";
    bGo.onpointerdown = bGo.onclick = e => { e.preventDefault(); e.stopPropagation(); navigator.vibrate?.(35); flushPendingVoice(); };
    bDel.onpointerdown = bDel.onclick = e => { e.preventDefault(); e.stopPropagation(); navigator.vibrate?.(20); clearPendingVoice(); };
    box.append(bPlay, bar, lbl, bDel, bGo);
    const bSendOld = document.getElementById("bSend");
    if (bSendOld) bSendOld.style.display = "none";
    if (inp && inp.parentNode) inp.parentNode.insertBefore(box, inp);
  }
  function clearPendingVoice() {
    if (draftAudio) { draftAudio.pause(); draftAudio = null; }
    pendingVoice = null;
    renderPendingDraft();
  }
  function flushPendingVoice() {
    if (!pendingVoice) return false;
    const pv = pendingVoice;
    clearPendingVoice();
    if (typeof pv.onSend === "function") pv.onSend(pv.b64, pv.sec);
    return true;
  }
  function bindMicButton(bmic, onSend) {
    if (!bmic) return;
    Object.assign(bmic.style, { userSelect: "none", webkitUserSelect: "none", webkitTouchCallout: "none", touchAction: "none" });
    bmic.oncontextmenu = bmic.onselectstart = e => { e.preventDefault(); e.stopPropagation(); return false; };
    if (pendingVoice) setTimeout(renderPendingDraft, 0);
    bmic.onpointerdown = async e => {
      e.preventDefault(); e.stopPropagation();
      const inp = document.getElementById("cInp");
      if (inp && document.activeElement === inp) inp.blur();
      if (cfg.pttMode === "tap") {
        if (tapBusy) return;
        tapBusy = true;
        setTimeout(() => { tapBusy = false; }, 350);
        if (pendingVoice) {
          navigator.vibrate?.(20);
          clearPendingVoice();
          return;
        }
        if (recState && !recState.stopped) {
          navigator.vibrate?.(25);
          handleMicUp(bmic);
        } else {
          navigator.vibrate?.(45);
          await handleMicDown(bmic, onSend);
        }
      } else {
        try { bmic.setPointerCapture(e.pointerId); } catch (_) {}
        navigator.vibrate?.(45);
        handleMicDown(bmic, onSend);
      }
    };
    bmic.onpointerup = bmic.onpointercancel = e => {
      if (e) { e.preventDefault(); e.stopPropagation(); }
      if (cfg.pttMode === "hold" && recState && !recState.stopped) {
        navigator.vibrate?.(25);
        handleMicUp(bmic);
      }
    };
  }
  const isRecording = () => !!(recState && !recState.stopped) || !!pendingVoice;
  window.ZPDA_RADIO = { isRecording, flushPendingVoice, clearPendingVoice, getRoomPrefs, toggleRoomPref, bindMicButton,
    isMicReady,
    requestMic,
    handleMicDown,
    handleMicUp,
    playVoice,
    showPlayerIn,
    openSettingsModal,
    geigerClick,
    playOut,
    playAck,
    playInPub,
    playInDm,
    playMoney,
    playHack,
    playEmission
  };
})();
