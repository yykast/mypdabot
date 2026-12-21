// ZPDA_RADIO: запись/плеер/настройки звука
window.ZPDA_RADIO = (() => {
  const S = () => JSON.parse(localStorage.getItem('zpda_v2') || '{}');
  const saveS = (obj) => localStorage.setItem('zpda_v2', JSON.stringify(obj));
  let rec = null, chunks = [], t0 = 0, holding = false, pending = null, stream = null;
  let currentAudio = null;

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
    const st = getSettings();
    return st.scheme === 2;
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
      osc.connect(gain); gain.connect(ctx.destination);
      osc.start();
      setTimeout(() => { try { osc.stop(); ctx.close(); } catch (_) {} }, 90);
    } catch (_) {}
  }

  function guessMime(b64) {
    try {
      const clean = b64.replace(/\s+/g, '').replace(/-/g, '+').replace(/_/g, '/');
      const bin = atob(clean.slice(0, 16));
      const b = [...bin].map(c => c.charCodeAt(0));
      if (b[0] === 0x1A && b[1] === 0x45) return 'audio/webm';
      if (b[0] === 0x4F && b[1] === 0x67) return 'audio/ogg';
      if (b[0] === 0x23 && b[1] === 0x21) return 'audio/3gpp';
      return 'audio/mp4';
    } catch (_) { return 'audio/mp4'; }
  }

  function playVoice(b64, isAuto = false) {
    if (!b64) return;
    if (isAuto && (isMuted() || !getSettings().autoPlay)) return;
    try { if (currentAudio) { currentAudio.pause(); currentAudio = null; } } catch (_) {}
    const clean = b64.replace(/\s+/g, '').replace(/-/g, '+').replace(/_/g, '/');
    const bytes = Uint8Array.from(atob(clean), c => c.charCodeAt(0));
    const mime = guessMime(b64);
    const url = URL.createObjectURL(new Blob([bytes], { type: mime }));
    const au = new Audio();
    au.src = url;
    au.controls = !isAuto;
    au.style.width = '100%';
    au.style.marginTop = '6px';
    currentAudio = au;
    const playPromise = au.play();
    if (playPromise && playPromise.catch) playPromise.catch(() => {});
    au.onended = () => { URL.revokeObjectURL(url); if (currentAudio === au) currentAudio = null; };
  }

  function showPlayerIn(container, b64) {
    const clean = b64.replace(/\s+/g, '').replace(/-/g, '+').replace(/_/g, '/');
    const bytes = Uint8Array.from(atob(clean), c => c.charCodeAt(0));
    const mime = guessMime(b64);
    const url = URL.createObjectURL(new Blob([bytes], { type: mime }));
    const au = document.createElement('audio');
    au.controls = true;
    au.src = url;
    au.style.width = '100%';
    au.style.marginTop = '6px';
    container.appendChild(au);
    au.onended = () => URL.revokeObjectURL(url);
  }

  async function ensureMic() {
    if (stream) return stream;
    stream = await navigator.mediaDevices.getUserMedia({
      audio: { echoCancellation: true, noiseSuppression: true, autoGainControl: true }
    });
    return stream;
  }

  function startRec(onDone) {
    const mime = MediaRecorder.isTypeSupported('audio/webm;codecs=opus') ? 'audio/webm;codecs=opus'
      : (MediaRecorder.isTypeSupported('audio/webm') ? 'audio/webm' : 'audio/mp4');
    const mr = new MediaRecorder(stream, { mimeType: mime, audioBitsPerSecond: 12000 });
    chunks = []; t0 = Date.now();
    mr.ondataavailable = ev => { if (ev.data.size) chunks.push(ev.data); };
    mr.onstop = () => {
      try { stream.getTracks().forEach(t => t.stop()); } catch (_) {}
      stream = null;
      const sec = Math.max(1, Math.min(6, Math.round((Date.now() - t0) / 1000)));
      const blob = new Blob(chunks, { type: mime });
      if (blob.size < 300 || blob.size > 60000) { onDone && onDone(null, sec); return; }
      const fr = new FileReader();
      fr.onloadend = () => {
        const b64 = String(fr.result || '').split(',')[1] || '';
        onDone && onDone(b64, sec);
      };
      fr.readAsDataURL(blob);
    };
    mr.start();
    rec = mr;
    return mr;
  }

  function stopRec() {
    holding = false;
    if (pending) { clearTimeout(pending); pending = null; }
    if (rec && rec.state === 'recording') {
      try { rec.stop(); } catch (_) {}
    }
    rec = null;
  }

  async function handleMicDown(btn, onSend) {
    if (holding) return;
    holding = true;
    btn.style.background = '#D49B35';
    btn.innerHTML = '<span>⏳</span>';
    pending = setTimeout(async () => {
      pending = null;
      try {
        await ensureMic();
        beep();
        const mr = startRec((b64, sec) => {
          btn.style.background = '#202825';
          btn.innerHTML = '<span>🎙</span>';
          if (b64) onSend(b64, sec);
        });
        if (!holding) { try { mr.stop(); } catch (_) {} return; }
        btn.style.background = '#EF5350';
        btn.innerHTML = '<span>🔴</span>';
        setTimeout(() => { if (holding) stopRec(); }, 6000);
      } catch (_) {
        holding = false;
        btn.style.background = '#202825';
        btn.innerHTML = '<span>🎙</span>';
        alert('Нет доступа к микрофону');
      }
    }, 1000);
  }

  function handleMicUp(btn) {
    if (!holding) return;
    holding = false;
    if (pending) { clearTimeout(pending); pending = null; btn.style.background = '#202825'; btn.innerHTML = '<span>🎙</span>'; return; }
    stopRec();
    btn.style.background = '#202825';
    btn.innerHTML = '<span>🎙</span>';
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

  return { playVoice, showPlayerIn, handleMicDown, handleMicUp, openSettingsModal, getSettings, isMuted };
})();
