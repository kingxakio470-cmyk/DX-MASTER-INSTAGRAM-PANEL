(function () {
  if (window.__dxReady) return; window.__dxReady = true;
  const BRAND = '👑 DX MASTER VPN KING 👑';
  const KEY = 'dx_cfg_v3';
  const DEF = { enabled:true, mute:false, gainDb:36, loudness:3.2, maxBoost:8, vol:100, drive:1.8,
    thresholdDb:-70, knee:40, ratio:12, attack:0.0006, release:0.05, lowShelfDb:7, presenceDb:9,
    highShelfDb:5, air:15, gate:-80, limiterDb:-1, sustain:true, sustainTargetDb:-6, sustainMaxGain:10,
    forceRawMic:true };

  const PRESETS = {
    ROYAL:{gainDb:29,loudness:5,maxBoost:12,vol:100,drive:0.38,thresholdDb:-48,ratio:17,limiterDb:-3,presenceDb:9,lowShelfDb:9,highShelfDb:1,air:10,sustainTargetDb:-9,sustainMaxGain:12},
    LORD:{gainDb:36,loudness:3.2,maxBoost:8,vol:100,drive:1.8,thresholdDb:-34,ratio:12,limiterDb:-1,presenceDb:9,lowShelfDb:7,highShelfDb:5,air:15,sustainTargetDb:-6,sustainMaxGain:10},
    TITAN:{gainDb:44,loudness:6,maxBoost:12,vol:150,drive:2.5,thresholdDb:-60,ratio:20,limiterDb:-0.5,presenceDb:10,lowShelfDb:10,highShelfDb:6,air:20,sustainTargetDb:-4,sustainMaxGain:12},
    KING:{gainDb:48,loudness:8,maxBoost:12,vol:250,drive:3,thresholdDb:-70,ratio:20,limiterDb:-0.5,presenceDb:11,lowShelfDb:11,highShelfDb:7,air:25,sustainTargetDb:-3,sustainMaxGain:12}
  };
  const PROFILES = {
    Clear:{gainDb:8,loudness:1.2,drive:0.1,thresholdDb:-24,ratio:4,lowShelfDb:2,presenceDb:4,highShelfDb:1,limiterDb:-2},
    Warm:{gainDb:7,loudness:1.1,drive:0.18,thresholdDb:-26,ratio:5,lowShelfDb:5,presenceDb:2,highShelfDb:0,limiterDb:-2},
    Deep:{gainDb:7,loudness:1.1,drive:0.12,thresholdDb:-25,ratio:5,lowShelfDb:8,presenceDb:1,highShelfDb:-1,limiterDb:-2},
    Boom:{gainDb:6,loudness:1.1,drive:0.16,thresholdDb:-27,ratio:6,lowShelfDb:10,presenceDb:0,highShelfDb:-2,limiterDb:-2},
    Radio:{gainDb:8,loudness:1.15,drive:0.2,thresholdDb:-28,ratio:6,lowShelfDb:4,presenceDb:5,highShelfDb:1,limiterDb:-2},
    BassVoice:{gainDb:6,loudness:1.05,drive:0.1,thresholdDb:-25,ratio:5,lowShelfDb:9,presenceDb:-1,highShelfDb:-2,limiterDb:-2},
    Smooth:{gainDb:7,loudness:1.05,drive:0.08,thresholdDb:-23,ratio:4,lowShelfDb:4,presenceDb:2,highShelfDb:0,limiterDb:-2},
    LoudClean:{gainDb:10,loudness:1.15,drive:0.08,thresholdDb:-30,ratio:7,lowShelfDb:3,presenceDb:3,highShelfDb:1,limiterDb:-1.5},
    Stage:{gainDb:9,loudness:1.15,drive:0.14,thresholdDb:-30,ratio:7,lowShelfDb:6,presenceDb:4,highShelfDb:0,limiterDb:-1.5},
    DeepBoom:{gainDb:7,loudness:1.1,drive:0.12,thresholdDb:-26,ratio:6,lowShelfDb:12,presenceDb:1,highShelfDb:-2,limiterDb:-2}
  };

  const clamp = (v, a, b) => Math.min(b, Math.max(a, Number.isFinite(+v) ? +v : a));
  const dbLin = d => Math.pow(10, d / 20);
  function cfg(i) {
    const m = Object.assign({}, DEF, i || {});
    m.maxBoost = clamp(m.maxBoost, 1, 12); m.loudness = clamp(m.loudness, 0.5, m.maxBoost);
    m.gainDb = clamp(m.gainDb, 0, 48); m.vol = clamp(m.vol, 50, 1000); m.drive = clamp(m.drive, 0, 4);
    m.thresholdDb = clamp(m.thresholdDb, -100, 0); m.knee = clamp(m.knee, 0, 40);
    m.ratio = clamp(m.ratio, 1, 20); m.attack = clamp(m.attack, 0.0001, 1); m.release = clamp(m.release, 0.01, 1);
    m.lowShelfDb = clamp(m.lowShelfDb, -40, 40); m.presenceDb = clamp(m.presenceDb, -40, 40);
    m.highShelfDb = clamp(m.highShelfDb, -40, 40); m.air = clamp(m.air, 0, 50);
    m.gate = clamp(m.gate, -80, -30); m.limiterDb = clamp(m.limiterDb, -24, 0);
    m.sustainTargetDb = clamp(m.sustainTargetDb, -24, -1); m.sustainMaxGain = clamp(m.sustainMaxGain, 1, 12);
    m.enabled = !!m.enabled; m.mute = !!m.mute; m.sustain = !!m.sustain; m.forceRawMic = !!m.forceRawMic;
    return m;
  }
  let C;
  try { C = cfg(JSON.parse(localStorage.getItem(KEY))); } catch (e) { C = cfg(); }
  const save = () => { try { localStorage.setItem(KEY, JSON.stringify(C)); } catch (e) {} };

  const pipes = new Set(), done = new WeakSet(), map = new WeakMap();
  let lastIn = -100;

  /* ---------- curves ---------- */
  function satCurve(a) {
    const k = Math.max(0.0001, a * 100), n = 4096, c = new Float32Array(n);
    for (let i = 0; i < n; i++) { const x = i * 2 / n - 1; c[i] = ((Math.PI + k) * x) / (Math.PI + k * Math.abs(x)); }
    return c;
  }
  const SOFT = (() => { const n = 4096, c = new Float32Array(n);
    for (let i = 0; i < n; i++) { const x = i * 2 / n - 1; c[i] = Math.tanh(x * 1.4) * 0.98; } return c; })();
  const AIRC = (() => { const n = 2048, c = new Float32Array(n);
    for (let i = 0; i < n; i++) { const x = i * 2 / n - 1; c[i] = Math.tanh(x * 6); } return c; })();

  function sp(p, v, ctx) {
    if (!p) return; v = clamp(v, p.minValue ?? -1e9, p.maxValue ?? 1e9);
    try { p.cancelScheduledValues(ctx.currentTime); p.setTargetAtTime(v, ctx.currentTime, 0.005); }
    catch (e) { try { p.value = v; } catch (_) {} }
  }
  function applyP(p) {
    const r = C, c = r.enabled ? r : Object.assign({}, r, { lowShelfDb:0, presenceDb:0, highShelfDb:0,
      thresholdDb:-6, knee:0, ratio:1, loudness:1, gainDb:0, vol:100, drive:0, air:0, limiterDb:-0.5 });
    const n = p.n, x = p.ctx;
    sp(n.low.gain, c.lowShelfDb, x); sp(n.pres.gain, c.presenceDb, x); sp(n.high.gain, c.highShelfDb, x);
    sp(n.c1.threshold, c.thresholdDb, x); sp(n.c1.knee, c.knee, x); sp(n.c1.ratio, c.ratio, x);
    sp(n.c1.attack, c.attack, x); sp(n.c1.release, c.release, x);
    sp(n.loud.gain, c.loudness, x); sp(n.gain.gain, dbLin(c.gainDb), x); sp(n.vol.gain, c.vol / 100, x);
    sp(n.air.gain, c.air / 100, x);
    n.sat.curve = satCurve(c.drive);
    if (!c.sustain) sp(n.sus.gain, 1, x);
    sp(n.lim.threshold, c.limiterDb, x);
  }
  const applyAll = () => pipes.forEach(applyP);
  const resume = p => { if (p.ctx.state !== 'running') p.ctx.resume().catch(() => {}); };

  /* ---------- sound engine ---------- */
  function build(stream) {
    const AC = window.AudioContext || window.webkitAudioContext;
    if (!AC || !stream.getAudioTracks().length) return stream;
    let ctx; try { ctx = new AC({ latencyHint: 'interactive', sampleRate: 48000 }); } catch (e) { ctx = new AC(); }
    const f = (t, hz, q) => { const b = ctx.createBiquadFilter(); b.type = t; b.frequency.value = hz; if (q) b.Q.value = q; return b; };
    const src = ctx.createMediaStreamSource(stream);
    const hp = f('highpass', 80, 0.7), low = f('lowshelf', 200), pres = f('peaking', 3200, 1.5), high = f('highshelf', 6000);
    const lp = f('lowpass', 15000, 0.7);
    const c1 = ctx.createDynamicsCompressor(), c2 = ctx.createDynamicsCompressor();
    c2.threshold.value = -10; c2.knee.value = 5; c2.ratio.value = 12; c2.attack.value = 0.001; c2.release.value = 0.05;
    const loud = ctx.createGain(), gain = ctx.createGain(), vol = ctx.createGain(), sus = ctx.createGain(), gate = ctx.createGain();
    const sat = ctx.createWaveShaper(); sat.oversample = '4x';
    const airHp = f('highpass', 3500, 0.7), airSh = ctx.createWaveShaper(), air = ctx.createGain();
    airSh.curve = AIRC; airSh.oversample = '4x'; air.gain.value = 0.15;
    const lim = ctx.createDynamicsCompressor(); lim.knee.value = 0; lim.ratio.value = 20; lim.attack.value = 0.0001; lim.release.value = 0.01;
    const soft = ctx.createWaveShaper(); soft.curve = SOFT; soft.oversample = '4x';
    const mIn = ctx.createAnalyser(); mIn.fftSize = 1024; mIn.smoothingTimeConstant = 0.2;
    const mOut = ctx.createAnalyser(); mOut.fftSize = 1024; mOut.smoothingTimeConstant = 0.18;
    const dst = ctx.createMediaStreamDestination();

    src.connect(hp); hp.connect(mIn);
    hp.connect(low); low.connect(pres); pres.connect(high); high.connect(lp);
    lp.connect(c1); c1.connect(c2); c2.connect(loud); loud.connect(gain); gain.connect(vol);
    vol.connect(sat); sat.connect(sus);
    vol.connect(airHp); airHp.connect(airSh); airSh.connect(air); air.connect(sus);
    sus.connect(lim); lim.connect(mOut); mOut.connect(gate); gate.connect(soft); soft.connect(dst);

    const p = { ctx, n: { low, pres, high, c1, loud, gain, vol, sat, sus, lim, air, gate } };
    applyP(p); pipes.add(p); resume(p);

    const bi = new Uint8Array(mIn.fftSize), bo = new Uint8Array(mOut.fftSize);
    const rms = (a, b) => { a.getByteTimeDomainData(b); let s = 0; for (let i = 0; i < b.length; i++) { const v = (b[i] - 128) / 128; s += v * v; }
      return 20 * Math.log10(Math.max(Math.sqrt(s / b.length), 1e-6)); };
    let cur = 1, open = 1;
    p.timer = setInterval(() => {
      resume(p);
      const inDb = rms(mIn, bi); lastIn = inDb;
      const closed = C.mute || (C.gate > -80 && inDb < C.gate);
      const want = closed ? 0 : 1;
      if (want !== open) { open = want; sp(gate.gain, open, ctx); }
      if (!C.enabled || !C.sustain) { cur = 1; sp(sus.gain, 1, ctx); return; }
      if (closed) { cur = Math.max(1, cur * 0.9); sp(sus.gain, cur, ctx); return; }
      const db = rms(mOut, bo);
      if (db < C.sustainTargetDb) cur = Math.min(C.sustainMaxGain, cur * (1 + Math.min(1.2, Math.max(0.02, (C.sustainTargetDb - db) * 0.035))));
      else cur = Math.max(1, cur * 0.82);
      sp(sus.gain, cur, ctx);
    }, 100);

    const outA = dst.stream.getAudioTracks(); outA.forEach(t => done.add(t));
    stream.getTracks().forEach(t => t.addEventListener('ended', () => {
      pipes.delete(p); clearInterval(p.timer); try { ctx.close(); } catch (e) {}
    }, { once: true }));
    return new MediaStream([...outA, ...stream.getTracks().filter(t => t.kind !== 'audio')]);
  }

  /* ---------- raw mic + call hooks ---------- */
  const RAW = { echoCancellation:false, noiseSuppression:false, autoGainControl:false, googAutoGainControl:false,
    googNoiseSuppression:false, googHighpassFilter:false, googEchoCancellation:false,
    channelCount:{ ideal:1 }, sampleRate:{ ideal:48000 } };
  function norm(c) {
    if (c === true) c = { audio: true };
    if (!c || typeof c !== 'object' || !C.forceRawMic) return c;
    const n = Object.assign({}, c);
    if (n.audio === true) n.audio = {};
    if (n.audio && typeof n.audio === 'object') n.audio = Object.assign({}, n.audio, RAW);
    return n;
  }
  const wantsAudio = c => c === true || (c && typeof c === 'object' && ('audio' in c ? !!c.audio : true));
  async function wrap(orig, c, ctx) {
    let st;
    try { st = await orig.call(ctx, norm(c)); } catch (e) { st = await orig.call(ctx, c); }
    if (!wantsAudio(c)) return st;
    try { return build(st); } catch (e) { return st; }
  }
  const md = navigator.mediaDevices;
  if (md && md.getUserMedia) { const o = md.getUserMedia.bind(md); md.getUserMedia = c => wrap(o, c, md); }

  function proc(t) {
    if (!t || t.kind !== 'audio' || done.has(t)) return t;
    if (map.has(t)) return map.get(t);
    const o = build(new MediaStream([t])).getAudioTracks()[0] || t;
    map.set(t, o); return o;
  }
  function tune(s) {
    try {
      const p = s.getParameters() || {}, e = (p.encodings && p.encodings.length) ? p.encodings : [{}];
      p.encodings = e.map(x => Object.assign({}, x, { dtx:false, maxBitrate:610000, networkPriority:'high', priority:'high' }));
      s.setParameters(p).catch(() => {});
    } catch (e) {}
  }
  const PC = window.RTCPeerConnection || window.webkitRTCPeerConnection;
  if (PC && PC.prototype) {
    const at = PC.prototype.addTrack;
    PC.prototype.addTrack = function (t, ...st) {
      if (t && t.kind === 'audio') {
        const pt = proc(t);
        const s = at.call(this, pt, ...st.map(x => new MediaStream(x.getTracks().map(y => y === t ? pt : y))));
        tune(s); return s;
      }
      return at.call(this, t, ...st);
    };
    const ax = PC.prototype.addTransceiver;
    PC.prototype.addTransceiver = function (t, i) {
      if (t && t.kind === 'audio') { const r = ax.call(this, proc(t), i); tune(r.sender); return r; }
      return ax.call(this, t, i);
    };
  }
  if (window.RTCRtpSender) {
    const rt = RTCRtpSender.prototype.replaceTrack;
    RTCRtpSender.prototype.replaceTrack = function (t) {
      const n = t && t.kind === 'audio' ? proc(t) : t;
      const r = rt.call(this, n); Promise.resolve(r).then(() => tune(this)).catch(() => {}); return r;
    };
  }
  const wake = () => pipes.forEach(resume);
  ['focus', 'touchstart', 'pointerdown'].forEach(e => window.addEventListener(e, wake, { passive: true }));
  setInterval(wake, 1000);

  /* ---------- NEON DESIGN (লাল-নীল আলো) ---------- */
  const CSS = `
  @keyframes dxpulse{0%,100%{border-color:#ff1744;box-shadow:0 0 12px 2px #ff1744,0 0 30px 6px #ff174477,inset 0 0 14px #ff174455}
    50%{border-color:#2979ff;box-shadow:0 0 12px 2px #2979ff,0 0 30px 6px #2979ff77,inset 0 0 14px #2979ff55}}
  @keyframes dxtext{0%,100%{color:#ff6b86;text-shadow:0 0 8px #ff1744,0 0 18px #ff1744}
    50%{color:#7db4ff;text-shadow:0 0 8px #2979ff,0 0 18px #2979ff}}
  @keyframes dxr{0%,100%{opacity:.2;box-shadow:none}50%{opacity:1;box-shadow:0 0 12px 3px #ff1744}}
  @keyframes dxb2{0%,100%{opacity:.2;box-shadow:none}50%{opacity:1;box-shadow:0 0 12px 3px #2979ff}}
  @keyframes dxbtn{0%,100%{box-shadow:0 0 10px #ff1744}50%{box-shadow:0 0 10px #2979ff}}
  #dxwm{position:fixed;left:6px;top:6px;height:34px;display:flex;align-items:center;gap:6px;z-index:2147483646;pointer-events:none;
    padding:2px 12px 2px 2px;border-radius:20px;background:rgba(5,5,16,.78);border:2px solid #ff1744;animation:dxpulse 1.6s infinite}
  #dxwm img{width:30px;height:30px;border-radius:50%}
  #dxwm span{font:bold 10px sans-serif;white-space:nowrap;animation:dxtext 1.6s infinite}
  #dxb{position:fixed;right:10px;top:42%;width:60px;height:60px;border-radius:50%;z-index:2147483647;touch-action:none;
    background:#000 center/cover no-repeat;border:3px solid #ff1744;font-size:28px;text-align:center;line-height:54px;animation:dxpulse 1.2s infinite}
  #dxp{position:fixed;left:6px;right:6px;bottom:6px;max-height:76vh;overflow:auto;z-index:2147483647;display:none;padding:12px;
    border-radius:20px;background:linear-gradient(160deg,#140008f7,#050514f7 50%,#00122cf7);border:2px solid #ff1744;
    color:#e8eeff;font:13px sans-serif;animation:dxpulse 1.6s infinite}
  #dxp .dxl{text-align:center;height:14px;margin-bottom:6px}
  #dxp .dxl i{display:inline-block;width:10px;height:10px;border-radius:50%;margin:0 3px;background:#ff1744;animation:dxr 1s infinite}
  #dxp .dxl i:nth-child(even){background:#2979ff;animation-name:dxb2}
  #dxp .dxl i:nth-child(3n){animation-delay:.3s}#dxp .dxl i:nth-child(3n+1){animation-delay:.6s}
  #dxp .hd{display:flex;align-items:center;justify-content:center;gap:8px;margin-bottom:8px;padding:6px;border-radius:14px;
    background:linear-gradient(90deg,#ff174433,#2979ff33)}
  #dxp .hd img{width:38px;height:38px;border-radius:50%;border:2px solid #ffd75e;box-shadow:0 0 10px #ffd75e}
  #dxp .hd b{letter-spacing:1px;font-size:13px;animation:dxtext 1.6s infinite}
  #dxp small{display:block;text-align:center;margin:10px 0 3px;letter-spacing:3px;color:#9fb4ff;text-shadow:0 0 6px #2979ff}
  #dxp .g{text-align:center}
  #dxp button{padding:9px 12px;border-radius:12px;border:1px solid #ffffff44;margin:3px;font-weight:bold;color:#fff;
    background:linear-gradient(135deg,#6b0019,#0a2680)}
  #dxp button.on{background:linear-gradient(135deg,#ff1744,#2979ff);animation:dxbtn 1s infinite}
  #dxp button.big{padding:12px 18px;font-size:16px}
  #dxp .r{display:flex;align-items:center;margin:6px 0}
  #dxp .r b{width:98px;font-size:11px;color:#ffb3c1}
  #dxp .r input{flex:1;accent-color:#ff1744}
  #dxp .r span{width:46px;text-align:right;color:#9fc4ff}
  #dxlv{height:10px;border-radius:5px;background:#10101c;margin:10px 0;overflow:hidden;border:1px solid #2979ff88}
  #dxlv i{display:block;height:100%;width:0;background:linear-gradient(90deg,#2979ff,#7c4dff,#ff1744)}
  #dxvol{text-align:center;font-size:19px;font-weight:bold;margin:6px 0;animation:dxtext 1.6s infinite}`;
  function addCSS() {
    if (window.__dxCss) return; window.__dxCss = true;
    try { const sh = new CSSStyleSheet(); sh.replaceSync(CSS);
      document.adoptedStyleSheets = [...document.adoptedStyleSheets, sh]; return; } catch (e) {}
    const s = document.createElement('style'); s.textContent = CSS; document.documentElement.appendChild(s);
  }

  function mountUI() {
    if (document.getElementById('dxb')) return;
    const root = document.documentElement; if (!root) return;
    addCSS();
    const LOGO = window.__DX_LOGO || '';
    const h = (tag, attrs, ...kids) => {
      const e = document.createElement(tag);
      if (attrs) for (const k in attrs) { if (k === 'text') e.textContent = attrs[k]; else e.setAttribute(k, attrs[k]); }
      kids.forEach(x => { if (x) e.appendChild(x); });
      return e;
    };
    const logoImg = () => { const i = document.createElement('img'); i.src = LOGO; return i; };

    // লোগো ওয়াটারমার্ক (প্রতিটি ইনস্টাগ্রাম পেজে)
    const wm = h('div', { id: 'dxwm' }, LOGO ? logoImg() : null, h('span', { text: BRAND }));
    // ভাসমান বাটন
    const btn = h('div', { id: 'dxb' });
    if (LOGO) btn.style.backgroundImage = 'url(' + LOGO + ')'; else btn.textContent = '🎙';
    // প্যানেল
    const pan = h('div', { id: 'dxp' });
    const lights = h('div', { class: 'dxl' }); for (let i = 0; i < 14; i++) lights.appendChild(document.createElement('i'));
    const hd = h('div', { class: 'hd' }, LOGO ? logoImg() : null, h('b', { text: BRAND }));
    const mk = (text, cls, fn) => { const b = h('button', { text, class: cls || '' }); b.addEventListener('click', fn); return b; };
    const row = (...k) => h('div', { class: 'g' }, ...k);
    const label = t => h('small', { text: t });
    const sliders = [];
    const set = o => { C = cfg(Object.assign({}, C, o)); save(); applyAll(); refresh(); };

    const bOn = mk('', 'big', () => set({ enabled: !C.enabled }));
    const bMu = mk('', 'big', () => set({ mute: !C.mute }));
    const volTxt = h('div', { id: 'dxvol' });
    const bSu = mk('', '', () => set({ sustain: !C.sustain }));
    const bRaw = mk('', '', () => set({ forceRawMic: !C.forceRawMic }));
    const bar = document.createElement('i');
    const lv = h('div', { id: 'dxlv' }, bar);

    pan.appendChild(lights); pan.appendChild(hd);
    pan.appendChild(row(bOn, bMu));
    pan.appendChild(volTxt);
    pan.appendChild(row(mk('− VOL', 'big', () => set({ vol: C.vol - 50 })), mk('VOL +', 'big', () => set({ vol: C.vol + 50 }))));
    pan.appendChild(row(mk('− GAIN', '', () => set({ gainDb: C.gainDb - 2 })), mk('GAIN +', '', () => set({ gainDb: C.gainDb + 2 }))));
    pan.appendChild(lv);
    pan.appendChild(label('PRESET'));
    pan.appendChild(row(...Object.keys(PRESETS).map(k => mk(k, '', () => set(PRESETS[k])))));
    pan.appendChild(label('VOICE PROFILE'));
    pan.appendChild(row(...Object.keys(PROFILES).map(k => mk(k, '', () => set(Object.assign({ vol: 100, air: 15 }, PROFILES[k]))))));
    pan.appendChild(label('ADVANCED'));
    pan.appendChild(row(bSu, bRaw));

    const SL = [['gainDb','GAIN dB',0,48,1],['loudness','LOUDNESS',0.5,12,0.1],['maxBoost','MAX BOOST',1,12,0.5],
      ['drive','DRIVE',0,4,0.1],['thresholdDb','THRESHOLD',-100,0,1],['ratio','RATIO',1,20,1],
      ['limiterDb','LIMITER',-24,0,0.5],['presenceDb','CLEAR',-20,20,1],['lowShelfDb','BASS',-20,20,1],
      ['highShelfDb','TREBLE',-20,20,1],['air','AIR (ঝকঝকে)',0,50,1],['gate','নয়েজ গেট',-80,-30,1],
      ['sustainTargetDb','SUSTAIN dB',-24,-1,1],['sustainMaxGain','SUSTAIN MAX',1,12,1]];
    SL.forEach(s => {
      const inp = h('input', { type: 'range', min: s[2], max: s[3], step: s[4] });
      const out = h('span');
      inp.addEventListener('input', () => set({ [s[0]]: parseFloat(inp.value) }));
      sliders.push({ k: s[0], inp, out });
      pan.appendChild(h('div', { class: 'r' }, h('b', { text: s[1] }), inp, out));
    });

    function refresh() {
      sliders.forEach(s => { s.inp.value = C[s.k]; s.out.textContent = String(C[s.k]); });
      bOn.textContent = C.enabled ? '🔊 বুস্ট ON' : '🔈 বুস্ট OFF'; bOn.className = 'big' + (C.enabled ? ' on' : '');
      bMu.textContent = C.mute ? '🔇 মিউট ON' : '🎙 মিউট OFF'; bMu.className = 'big' + (C.mute ? ' on' : '');
      bSu.textContent = 'SUSTAIN ' + (C.sustain ? 'ON' : 'OFF'); bSu.className = C.sustain ? 'on' : '';
      bRaw.textContent = 'RAW MIC ' + (C.forceRawMic ? 'ON' : 'OFF'); bRaw.className = C.forceRawMic ? 'on' : '';
      volTxt.textContent = 'VOLUME ' + C.vol + '%  •  GAIN ' + C.gainDb + ' dB';
    }
    refresh();

    if (LOGO) root.appendChild(wm);
    root.appendChild(btn); root.appendChild(pan);

    const toggle = () => { pan.style.display = pan.style.display === 'block' ? 'none' : 'block'; };

    // ভাসমান বাটন: টেনে সরানো + ট্যাপে প্যানেল খোলা/বন্ধ
    let sx = 0, sy = 0, ox = 0, oy = 0, moved = false;
    btn.addEventListener('touchstart', e => { const t = e.touches[0]; sx = t.clientX; sy = t.clientY;
      const r = btn.getBoundingClientRect(); ox = r.left; oy = r.top; moved = false; }, { passive: true });
    btn.addEventListener('touchmove', e => { const t = e.touches[0];
      if (Math.abs(t.clientX - sx) + Math.abs(t.clientY - sy) > 8) moved = true;
      if (moved) { btn.style.left = clamp(ox + t.clientX - sx, 0, innerWidth - 60) + 'px';
        btn.style.top = clamp(oy + t.clientY - sy, 0, innerHeight - 60) + 'px'; btn.style.right = 'auto'; }
      e.preventDefault(); }, { passive: false });
    btn.addEventListener('touchend', () => { if (!moved) toggle(); });
    btn.addEventListener('click', e => { if (e.pointerType === 'mouse') toggle(); });

    // প্যানেল: হেডার ধরে টেনে যেকোনো জায়গায় সরানো
    let px = 0, py = 0, pl = 0, pt = 0, pdrag = false;
    hd.style.touchAction = 'none';
    hd.addEventListener('touchstart', e => { const t = e.touches[0]; px = t.clientX; py = t.clientY;
      const r = pan.getBoundingClientRect(); pl = r.left; pt = r.top; pdrag = true; }, { passive: true });
    hd.addEventListener('touchmove', e => {
      if (!pdrag) return; const t = e.touches[0];
      pan.style.width = Math.min(innerWidth - 12, 380) + 'px';
      pan.style.right = 'auto'; pan.style.bottom = 'auto';
      pan.style.left = clamp(pl + t.clientX - px, 0, innerWidth - 80) + 'px';
      pan.style.top = clamp(pt + t.clientY - py, 0, innerHeight - 80) + 'px';
      e.preventDefault(); }, { passive: false });
    hd.addEventListener('touchend', () => { pdrag = false; });

    setInterval(() => { if (pan.style.display === 'block') bar.style.width = clamp((lastIn + 70) / 70 * 100, 0, 100) + '%'; }, 120);
  }
  const tryMount = () => { try { mountUI(); } catch (e) {} };
  tryMount();
  document.addEventListener('DOMContentLoaded', tryMount);
  setInterval(tryMount, 1500);
})();
