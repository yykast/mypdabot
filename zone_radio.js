// ZPDA_RADIO: запись WAV 8кГц / плеер / настройки звука
window.ZPDA_RADIO = (() => {
  const S = () => JSON.parse(localStorage.getItem('zpda_v2') || '{}');
  const saveS = (obj) => localStorage.setItem('zpda_v2', JSON.stringify(obj));

  let stream = null, recCtx = null, recProc = null, pcmChunks = [], totalSamples = 0;
  let holding = false, t0 = 0, maxTimer = null, sendCb = null, currentAudio = null;

  function getSettings() {
    const s = S();
    if (!s.settings) s.settings = { scheme: 0, respectSilent: true, importantOnly: true, autoPlay: true };
    return s.settings;
  }

  function saveSettings(patch) {
    const s = S();
    s.settings = { ...(s.settings || {}), ...patch };
    saveS(s);
  }

  function isMuted() {
    return getSettings().scheme === 2;
  }

  function isMicReady() {
    return !!(stream && stream.getAudioTracks().some(t => t.readyState === 'live'));
  }

  async function requestMic() {
    if (isMicReady()) return true;
    stream = await navigator.mediaDevices.getUserMedia({
      audio: { echoCancellation: true, noiseSuppression: true, autoGainControl: true }
    });
    return true;
  }

  function beep() {
    try {
      const AC = window.AudioContext || window.webkitAudioContext;
      if (!AC) return;
      const ctx = new AC();
      const osc = ctx.createOscillator();
      const gain = ctx.createGain();
      osc.type = 'sine';
      osc.frequency.value = 1000;
      gain.gain.value = 0.08;
      osc.connect(gain);
      gain.connect(ctx.destination);
      osc.start();
      setTimeout(() => { try { osc.stop(); ctx.close(); } catch (_) {} }, 80);
    } catch (_) {}
  }

  function encodeWav8k(chunks, total, inRate) {
    const ratio = inRate / 8000;
    const outLen = Math.floor(total / ratio);
    const buf = new ArrayBuffer(44 + outLen * 2);
    const v = new DataView(buf);
    const wStr = (o, str) => { for (let i = 0; i < str.length; i++) v.setUint8(o + i, str.charCodeAt(i)); };

    wStr(0, 'RIFF');
    v.setUint32(4, 36 + outLen * 2, true);
    wStr(8, 'WAVE');
    wStr(12, 'fmt ');
    v.setUint32(16, 16, true);
    v.setUint16(20, 1, true);
    v.setUint16(22, 1, true);
    v.setUint32(24, 8000, true);
    v.setUint32(28, 16000, true);
    v.setUint16(32, 2, true);
    v.setUint16(34, 16, true);
    wStr(36, 'data');
    v.setUint32(40, outLen * 2, true);

    const flat = new Float32Array(total);
    let pos = 0;
    for (const c of chunks) { flat.set(c, pos); pos += c.length; }

    for (let i = 0; i < outLen; i++) {
      const s = Math.max(-1, Math.min(1, flat[Math.floor(i * ratio)] || 0));
      v.setInt16(44 + i * 2, s < 0 ? s * 0x8000 : s * 0x7FFF, true);
    }

    const u8 = new Uint8Array(buf);
    let bin = '';
    for (let i = 0; i < u8.length; i++) bin += String.fromCharCode(u8[i]);
    return btoa(bin);
  }

  function guessMime(b64) {
    try {
      const clean = b64.replace(/\s+/g, '').replace(/-/g, '+').replace(/_/g, '/');
      const bin = atob(clean.slice(0, 16));
      if (bin.startsWith('RIFF')) return 'audio/wav';
      if (bin.startsWith('OggS')) return 'audio/ogg';
      if (bin.startsWith('#!')) return 'audio/3gpp';
      if (bin.charCodeAt(0) === 0x1A && bin.charCodeAt(1) === 0x45) return 'audio/webm';
      return 'audio/mp4';
    } catch (_) {
      return 'audio/wav';
    }
  }

  function b64ToUrl(b64) {
    const clean = b64.replace(/\s+/g, '').replace(/-/g, '+').replace(/_/g, '/');
    const bytes = Uint8Array.from(atob(clean), c => c.charCodeAt(0));
    return URL.createObjectURL(new Blob([bytes], { type: guessMime(b64) }));
  }

  function playVoice(b64, isAuto = false) {
    if (!b64) return;
    if (isAuto && (isMuted() || !getSettings().autoPlay)) return;
    try { if (currentAudio) { currentAudio.pause(); currentAudio = null; } } catch (_) {}
    const url = b64ToUrl(b64);
    const au = new Audio(url);
    currentAudio = au;
    const p = au.play();
    if (p && p.catch) p.catch(() => {});
    au.onended = () => { URL.revokeObjectURL(url); if (currentAudio === au) currentAudio = null; };
  }

  function showPlayerIn(container, b64) {
    if (!b64) return;
    let au = container.querySelector('audio');
    if (!au) {
      au = document.createElement('audio');
      au.controls = true;
      au.style.width = '100%';
      au.style.marginTop = '6px';
      container.appendChild(au);
    }
    const url = b64ToUrl(b64);
    au.src = url;
    au.onended = () => URL.revokeObjectURL(url);
    const p = au.play();
    if (p && p.catch) p.catch(() => {});
  }

  function finishRec(btn) {
    if (!holding) return;
    holding = false;
    if (maxTimer) { clearTimeout(maxTimer); maxTimer = null; }
    if (btn) {
      btn.style.background = '#202825';
      btn.innerHTML = '<span>🎙</span>';
    }
    if (!recCtx) return;

    const inRate = recCtx.sampleRate || 48000;
    const sec = Math.max(1, Math.min(6, Math.round((Date.now() - t0) / 1000)));
    try { recProc.disconnect(); } catch (_) {}
    try { recCtx.close(); } catch (_) {}
    recProc = null;
    recCtx = null;

    const chunks = pcmChunks;
    const total = totalSamples;
    const cb = sendCb;
    pcmChunks = [];
    totalSamples = 0;
    sendCb = null;

    if (total > inRate * 0.3 && cb) {
      const b64 = encodeWav8k(chunks, total, inRate);
      if (b64) cb(b64, sec);
    }
  }

  function handleMicDown(btn, onSend) {
    if (holding || !isMicReady()) return;
    holding = true;
    t0 = Date.now();
    const mime = MediaRecorder.isTypeSupported('audio/ogg;codecs=opus') ? 'audio/ogg;codecs=opus'
      : (MediaRecorder.isTypeSupported('audio/mp4') ? 'audio/mp4'
      : (MediaRecorder.isTypeSupported('audio/webm;codecs=opus') ? 'audio/webm;codecs=opus' : 'audio/webm'));
    const chunks = [];
    const mr = new MediaRecorder(stream, { mimeType: mime, audioBitsPerSecond: 16000 });
    recProc = mr;
    mr.ondataavailable = e => { if (e.data && e.data.size > 0) chunks.push(e.data); };
    mr.onstop = () => {
      const sec = Math.max(1, Math.min(6, Math.round((Date.now() - t0) / 1000)));
      const blob = new Blob(chunks, { type: mime });
      if (blob.size < 200 || blob.size > 45000 || !onSend) return;
      const fr = new FileReader();
      fr.onloadend = () => {
        const b64 = String(fr.result || '').split(',')[1] || '';
        if (b64) onSend(b64, sec);
      };
      fr.readAsDataURL(blob);
    };
    beep();
    mr.start();
    btn.style.background = '#EF5350';
    btn.innerHTML = '<span>🔴</span>';
    maxTimer = setTimeout(() => finishRec(btn), 5500);
  } 
  function handleMicUp(btn) {
    finishRec(btn);
  }

  function openSettingsModal() {
    const st = getSettings();
    const box = document.createElement('div');
    box.style.cssText = 'position:fixed;inset:0;background:rgba(0,0,0,.7);z-index:1000;display:flex;align-items:center;justify-content:center;padding:14px';
    box.innerHTML = `<div class="p-card" style="max-width:360px;width:100%;border-color:#cfaf70">
      <div style="color:#cfaf70;font-weight:bold;margin-bottom:8px">⚙ Настройки терминала</div>
      <div style="font-size:11px;margin-bottom:6px">Звуковой профиль</div>
      <select id="setScheme" class="p-inp" style="margin-bottom:8px">
        <option value="0" ${st.scheme===0?'selected':''}>🔊 КПК Сталкера (громко)</option>
        <option value="1" ${st.scheme===1?'selected':''}>🔉 Тихий тактический</option>
        <option value="2" ${st.scheme===2?'selected':''}>🔇 Без звука</option>
      </select>
      <label style="display:block;margin:6px 0"><input type="checkbox" id="setSilent" ${st.respectSilent?'checked':''}> Молчать, если телефон в беззвучном</label>
      <label style="display:block;margin:6px 0"><input type="checkbox" id="setImp" ${st.importantOnly?'checked':''}> Пуши только на ЛС, Выбросы, RU и Взлом</label>
      <label style="display:block;margin:6px 0"><input type="checkbox" id="setAuto" ${st.autoPlay?'checked':''}> Автоприём рации (сразу вслух при приёме)</label>
      <div style="display:flex;gap:6px;margin-top:10px">
        <div class="p-btn" style="flex:1" id="setClose"><span>Закрыть</span></div>
        <div class="p-btn p-act" style="flex:1" id="setSave"><span>Сохранить</span></div>
      </div>
    </div>`;
    document.body.appendChild(box);
    box.querySelector('#setClose').onclick = () => box.remove();
    box.querySelector('#setSave').onclick = () => {
      saveSettings({
        scheme: +box.querySelector('#setScheme').value,
        respectSilent: box.querySelector('#setSilent').checked,
        importantOnly: box.querySelector('#setImp').checked,
        autoPlay: box.querySelector('#setAuto').checked
      });
      box.remove();
      alert('Настройки применены');
    };
  }
  function geigerClick() {
    if (isMuted()) return;
    try {
      const AC = window.AudioContext || window.webkitAudioContext;
      if (!AC) return;
      const ctx = new AC();
      const osc = ctx.createOscillator(), g = ctx.createGain();
      const now = ctx.currentTime, vol = getSettings().scheme === 1 ? 0.14 : 0.32;
      osc.type = 'sawtooth';
      osc.frequency.setValueAtTime(4200 + (Math.random() - 0.5) * 600, now);
      osc.frequency.exponentialRampToValueAtTime(1100, now + 0.011);
      g.gain.setValueAtTime(vol, now);
      g.gain.exponentialRampToValueAtTime(0.001, now + 0.013);
      osc.connect(g); g.connect(ctx.destination);
      osc.start(now); osc.stop(now + 0.014);
      setTimeout(() => { try { ctx.close(); } catch (_) {} }, 50);
    } catch (_) {}
  }
  return { isMicReady, requestMic, playVoice, showPlayerIn, handleMicDown, handleMicUp, openSettingsModal, getSettings, isMuted, geigerClick };
})();
