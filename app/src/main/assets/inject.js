/* DX MASTER VPN KING - Audio Engine + Draggable Neon Panel */
(() => {
  'use strict';

  if (window.__dxMasterAudioV3) return;
  window.__dxMasterAudioV3 = true;

  const STORE_KEY = 'dx_master_audio_v3';
  const POS_KEY = 'dx_master_panel_pos';
  const MESSAGE = 'DX_MASTER_AUDIO_CONFIG';

  const PROFILES = {
    Clear:      { bass: 1, voice: 3, treble: 1,  gain: 3, threshold: -24, ratio: 4 },
    Warm:       { bass: 3, voice: 1, treble: 0,  gain: 2, threshold: -26, ratio: 5 },
    Deep:       { bass: 4, voice: 1, treble: -1, gain: 2, threshold: -25, ratio: 5 },
    Boom:       { bass: 5, voice: 0, treble: -2, gain: 1, threshold: -27, ratio: 6 },
    Radio:      { bass: 2, voice: 4, treble: 1,  gain: 3, threshold: -28, ratio: 6 },
    BassVoice:  { bass: 5, voice: 0, treble: -2, gain: 1, threshold: -25, ratio: 5 },
    Smooth:     { bass: 2, voice: 2, treble: 0,  gain: 2, threshold: -23, ratio: 4 },
    LoudClean:  { bass: 1, voice: 3, treble: 1,  gain: 4, threshold: -30, ratio: 7 },
    Stage:      { bass: 3, voice: 3, treble: 0,  gain: 3, threshold: -30, ratio: 7 },
    DeepBoom:   { bass: 5, voice: 1, treble: -1, gain: 2, threshold: -26, ratio: 6 }
  };

  const PRESETS = {
    ROYAL: { power: 50, gain: 2 },
    LORD:  { power: 60, gain: 3 },
    TITAN: { power: 75, gain: 4 },
    KING:  { power: 90, gain: 5 }
  };

  const DEFAULTS = {
    enabled: true,
    muted: false,
    profile: 'Clear',
    preset: 'LORD',
    power: 60,
    bass: 1,
    voice: 3,
    treble: 1,
    gain: 3,
    threshold: -24,
    ratio: 4,
    remoteOn: true,
    remote: 70
  };

  const clamp = (v, lo, hi) => Math.min(hi, Math.max(lo, Number(v) || 0));

  let config = readConfig();
  const pipelines = new Set();
  const remotes = new Set();
  const ownStreams = new WeakSet();
  const allContexts = new Set();

  const md = navigator.mediaDevices;
  const originalGetUserMedia =
    md && md.getUserMedia ? md.getUserMedia.bind(md) : null;

  function readConfig() {
    try {
      return { ...DEFAULTS, ...JSON.parse(localStorage.getItem(STORE_KEY) || '{}') };
    } catch (_) {
      return { ...DEFAULTS };
    }
  }

  function cleanConfig(c) {
    return {
      enabled: !!c.enabled,
      muted: !!c.muted,
      profile: PROFILES[c.profile] ? c.profile : 'Clear',
      preset: PRESETS[c.preset] ? c.preset : '',
      power: clamp(c.power, 0, 100),
      bass: clamp(c.bass, -6, 6),
      voice: clamp(c.voice, -6, 6),
      treble: clamp(c.treble, -6, 6),
      gain: clamp(c.gain, 0, 8),
      threshold: clamp(c.threshold, -40, -8),
      ratio: clamp(c.ratio, 1, 20),
      remoteOn: !!c.remoteOn,
      remote: clamp(c.remote, 0, 100)
    };
  }

  function saveConfig(next) {
    config = cleanConfig({ ...config, ...next });
    try { localStorage.setItem(STORE_KEY, JSON.stringify(config)); } catch (_) {}
    pipelines.forEach(p => applyConfig(p));
    remotes.forEach(r => applyRemote(r));
    window.postMessage({ type: MESSAGE, payload: config }, '*');
    updatePanel();
  }

  function param(parameter, value, context) {
    if (!parameter) return;
    try {
      parameter.setTargetAtTime(value, context.currentTime, 0.03);
    } catch (_) {
      parameter.value = value;
    }
  }

  /* ================= আপনার মাইক ================= */

  function applyConfig(p) {
    const c = config;
    const active = c.enabled;

    param(p.bass.gain, active ? c.bass : 0, p.ctx);
    param(p.voice.gain, active ? c.voice : 0, p.ctx);
    param(p.treble.gain, active ? c.treble : 0, p.ctx);
    param(p.comp.threshold, active ? c.threshold : -12, p.ctx);
    param(p.comp.ratio, active ? c.ratio : 2, p.ctx);

    const gainDb = active ? Math.min(30, c.gain * 2.5 + c.power * 0.1) : 0;
    param(p.gain.gain, Math.pow(10, gainDb / 20), p.ctx);

    param(p.mute.gain, c.muted ? 0 : 1, p.ctx);
    param(p.limiter.threshold, -2, p.ctx);
  }

  function makeCurve(k) {
    const n = 44100;
    const curve = new Float32Array(n);
    const d = Math.tanh(k);
    for (let i = 0; i < n; i++) {
      const x = (i * 2) / n - 1;
      curve[i] = Math.tanh(k * x) / d;
    }
    return curve;
  }

  function newContext() {
    const AC = window.AudioContext || window.webkitAudioContext;
    if (!AC) return null;
    try {
      const ctx = new AC({ latencyHint: 'interactive' });
      allContexts.add(ctx);
      ctx.onstatechange = () => {
        if (ctx.state === 'suspended' || ctx.state === 'interrupted') {
          ctx.resume().catch(() => {});
        }
      };
      return ctx;
    } catch (_) {
      return null;
    }
  }

  function makePipeline(stream) {
    const audioTracks = stream.getAudioTracks();
    if (!audioTracks.length) return stream;

    const ctx = newContext();
    if (!ctx) return stream;

    if (typeof ctx.createMediaStreamDestination !== 'function') {
      ctx.close().catch(() => {});
      allContexts.delete(ctx);
      return stream;
    }

    const source = ctx.createMediaStreamSource(new MediaStream(audioTracks));

    const hp = ctx.createBiquadFilter();
    hp.type = 'highpass';
    hp.frequency.value = 75;

    const bass = ctx.createBiquadFilter();
    bass.type = 'lowshelf';
    bass.frequency.value = 180;

    const voice = ctx.createBiquadFilter();
    voice.type = 'peaking';
    voice.frequency.value = 2800;
    voice.Q.value = 1.1;

    const treble = ctx.createBiquadFilter();
    treble.type = 'highshelf';
    treble.frequency.value = 5500;

    const comp = ctx.createDynamicsCompressor();
    comp.attack.value = 0.008;
    comp.release.value = 0.12;
    comp.knee.value = 8;

    const gain = ctx.createGain();

    const shaper = ctx.createWaveShaper();
    shaper.curve = makeCurve(2);
    shaper.oversample = '4x';

    const limiter = ctx.createDynamicsCompressor();
    limiter.threshold.value = -2;
    limiter.knee.value = 0;
    limiter.ratio.value = 20;
    limiter.attack.value = 0.002;
    limiter.release.value = 0.1;

    const mute = ctx.createGain();
    const dest = ctx.createMediaStreamDestination();

    source.connect(hp);
    hp.connect(bass);
    bass.connect(voice);
    voice.connect(treble);
    treble.connect(comp);
    comp.connect(gain);
    gain.connect(shaper);
    shaper.connect(limiter);
    limiter.connect(mute);
    mute.connect(dest);

    const pipeline = { ctx, source, bass, voice, treble, comp, gain, limiter, mute };
    pipelines.add(pipeline);
    applyConfig(pipeline);

    ctx.resume().catch(() => {});

    const processedTrack = dest.stream.getAudioTracks()[0];

    const dispose = () => {
      if (!pipelines.has(pipeline)) return;
      pipelines.delete(pipeline);
      allContexts.delete(ctx);
      try { ctx.close(); } catch (_) {}
    };

    try {
      Object.defineProperty(processedTrack, 'enabled', {
        configurable: true,
        get() { return audioTracks[0].enabled; },
        set(v) { audioTracks.forEach(t => { t.enabled = !!v; }); }
      });
    } catch (_) {}

    const origStop = processedTrack.stop.bind(processedTrack);
    processedTrack.stop = () => {
      try { origStop(); } catch (_) {}
      audioTracks.forEach(t => { try { t.stop(); } catch (_) {} });
      dispose();
    };

    audioTracks.forEach(track => {
      track.addEventListener('ended', dispose, { once: true });
    });

    const output = new MediaStream([
      processedTrack,
      ...stream.getTracks().filter(t => t.kind !== 'audio')
    ]);

    ownStreams.add(output);
    return output;
  }

  function fixConstraints(constraints) {
    if (!constraints || !constraints.audio) return constraints;

    const a = constraints.audio === true ? {} : { ...constraints.audio };

    a.echoCancellation = false;
    a.noiseSuppression = false;
    a.autoGainControl = false;
    a.googEchoCancellation = false;
    a.googEchoCancellation2 = false;
    a.googAutoGainControl = false;
    a.googAutoGainControl2 = false;
    a.googNoiseSuppression = false;
    a.googNoiseSuppression2 = false;
    a.googHighpassFilter = false;
    a.channelCount = 1;

    return { ...constraints, audio: a };
  }

  if (originalGetUserMedia) {
    md.getUserMedia = async function (constraints) {
      const fixed = fixConstraints(constraints);
      const stream = await originalGetUserMedia(fixed);

      if (!constraints || !constraints.audio || !stream.getAudioTracks().length) {
        return stream;
      }

      stream.getAudioTracks().forEach(t => {
        try {
          t.applyConstraints({
            echoCancellation: false,
            noiseSuppression: false,
            autoGainControl: false
          }).catch(() => {});
        } catch (_) {}
      });

      try {
        return makePipeline(stream);
      } catch (error) {
        console.warn('[DX Audio] Processing fallback:', error);
        return stream;
      }
    };
  }

  /* ============ অন্যদের আওয়াজ লিমিটার ============ */

  let remoteCtx = null;
  const remoteMap = new WeakMap();

  function getRemoteCtx() {
    if (!remoteCtx || remoteCtx.state === 'closed') {
      remoteCtx = newContext();
    }
    return remoteCtx;
  }

  function applyRemote(r) {
    const c = config;
    const on = c.remoteOn;
    param(r.out.gain, on ? (c.remote / 100) * 3 : 0, r.ctx);
    try { r.el.muted = on; } catch (_) {}
  }

  function hookRemote(el) {
    const stream = el.srcObject;
    if (!(stream instanceof MediaStream)) return;
    if (ownStreams.has(stream)) return;
    if (!stream.getAudioTracks().length) return;

    const existing = remoteMap.get(el);
    if (existing && existing.stream === stream) return;

    if (existing) {
      try { existing.src.disconnect(); } catch (_) {}
      try { existing.out.disconnect(); } catch (_) {}
      remotes.delete(existing);
    }

    const ctx = getRemoteCtx();
    if (!ctx) return;

    let src;
    try {
      src = ctx.createMediaStreamSource(stream);
    } catch (_) {
      return;
    }

    const lim = ctx.createDynamicsCompressor();
    lim.threshold.value = -22;
    lim.knee.value = 0;
    lim.ratio.value = 20;
    lim.attack.value = 0.001;
    lim.release.value = 0.2;

    const out = ctx.createGain();

    src.connect(lim);
    lim.connect(out);
    out.connect(ctx.destination);

    const entry = { el, stream, ctx, src, out };
    remoteMap.set(el, entry);
    remotes.add(entry);

    el.addEventListener('volumechange', () => {
      if (config.remoteOn && !el.muted) el.muted = true;
    });

    applyRemote(entry);
    ctx.resume().catch(() => {});
  }

  function scanRemote() {
    document.querySelectorAll('audio, video').forEach(el => {
      try { hookRemote(el); } catch (_) {}
    });
  }

  document.addEventListener('playing', e => {
    if (e.target && (e.target.tagName === 'AUDIO' || e.target.tagName === 'VIDEO')) {
      try { hookRemote(e.target); } catch (_) {}
    }
  }, true);

  setInterval(scanRemote, 800);

  /* ============ সাউন্ড সবসময় চালু রাখা ============ */

  function resumeAll() {
    allContexts.forEach(c => {
      if (c.state !== 'running' && c.state !== 'closed') {
        c.resume().catch(() => {});
      }
    });
  }

  setInterval(resumeAll, 500);
  document.addEventListener('visibilitychange', resumeAll);
  window.addEventListener('focus', resumeAll);
  window.addEventListener('pageshow', resumeAll);
  ['pointerdown', 'touchstart', 'click', 'keydown'].forEach(ev =>
    document.addEventListener(ev, resumeAll, { passive: true, capture: true })
  );

  /* ================= নিয়ন প্যানেল ================= */

  let panel = null;
  let shadow = null;

  const SLIDERS = [
    ['gain', 'Mic Gain', 0, 8, 1],
    ['bass', 'Bass', -6, 6, 1],
    ['voice', 'Voice', -6, 6, 1],
    ['treble', 'Treble', -6, 6, 1],
    ['remote', 'Others Volume', 0, 100, 1]
  ];

  const volPercent = () => Math.round(config.power * 3);

  function loadPos() {
    try { return JSON.parse(localStorage.getItem(POS_KEY) || 'null'); } catch (_) { return null; }
  }

  function placePanel(x, y) {
    const w = panel.offsetWidth || 300;
    const maxX = Math.max(0, window.innerWidth - w);
    const maxY = Math.max(0, window.innerHeight - 50);
    panel.style.left = Math.min(maxX, Math.max(0, x)) + 'px';
    panel.style.top = Math.min(maxY, Math.max(0, y)) + 'px';
  }

  function makePanel() {
    if (panel || !document.documentElement) return;

    const logo = window.__DX_LOGO || '';

    panel = document.createElement('div');
    panel.id = 'dx-master-audio-panel';
    panel.style.cssText =
      'position:fixed;z-index:2147483647;left:10px;top:130px;' +
      'width:310px;max-width:calc(100vw - 16px);' +
      'font:13px Arial,sans-serif;color:#fff;touch-action:none;';

    shadow = panel.attachShadow({ mode: 'open' });

    shadow.innerHTML = `
      <style>
        * { box-sizing: border-box; -webkit-tap-highlight-color: transparent; }
        .card {
          background: linear-gradient(150deg, #14072bee, #2a0612ee 55%, #04143aee);
          border: 2px solid #2979ff;
          border-radius: 20px;
          padding: 10px;
          animation: neon 3s ease-in-out infinite;
        }
        @keyframes neon {
          0%,100% { border-color:#ff1744; box-shadow:0 0 14px #ff1744aa, inset 0 0 16px #ff174433; }
          50%     { border-color:#2979ff; box-shadow:0 0 18px #2979ffcc, inset 0 0 18px #2979ff44; }
        }
        .dots { display:flex; justify-content:center; gap:6px; margin-bottom:8px; }
        .dots i {
          width:9px; height:9px; border-radius:50%;
          background:#ff1744; animation: blink 1.4s infinite;
        }
        .dots i:nth-child(even) { background:#2979ff; animation-delay:.7s; }
        .dots i:nth-child(3n) { animation-delay:.35s; }
        @keyframes blink {
          0%,100% { opacity:.25; transform:scale(.8); }
          50%     { opacity:1; transform:scale(1.15); box-shadow:0 0 8px currentColor; }
        }
        .head {
          display:flex; align-items:center; gap:9px;
          padding:6px 8px; margin-bottom:8px;
          background: linear-gradient(90deg, #ffffff12, #ffffff06);
          border:1px solid #ffffff22; border-radius:14px;
          cursor:grab; touch-action:none; user-select:none;
        }
        .head:active { cursor:grabbing; }
        .logo {
          width:40px; height:40px; border-radius:50%; flex:none;
          border:2px solid #ffd54a; object-fit:cover;
          box-shadow:0 0 10px #ffd54a88;
          background:#111 center/cover no-repeat;
        }
        .title { flex:1; font-weight:800; font-size:13px; letter-spacing:.5px; color:#cfd8ff; text-shadow:0 0 8px #2979ff; }
        .sub { display:block; font-size:9px; color:#ff8ca4; letter-spacing:2px; }
        .fold { flex:none; width:32px; padding:6px 0; }
        button {
          font:700 12px Arial,sans-serif; color:#fff;
          background: linear-gradient(160deg, #5b0a24, #1c1450);
          border:1px solid #ffffff44; border-radius:12px;
          padding:9px 8px; cursor:pointer;
          transition: box-shadow .15s, background .15s, transform .1s, border-color .15s;
        }
        button:active { transform:scale(.95); }
        button.glow, button.flash {
          background: linear-gradient(160deg, #1565ff, #00b0ff);
          border-color:#9fd0ff;
          box-shadow:0 0 12px #2979ff, 0 0 26px #2979ffaa;
        }
        .row { display:flex; gap:7px; margin:7px 0; flex-wrap:wrap; justify-content:center; }
        .row button { flex:1 1 auto; }
        .big button { font-size:14px; padding:12px 6px; }
        .vol {
          text-align:center; font-size:20px; font-weight:800; margin:8px 0 2px;
          color:#9bb8ff; text-shadow:0 0 10px #2979ff;
        }
        .label {
          text-align:center; font-size:11px; letter-spacing:4px;
          color:#7f9cff; margin:12px 0 4px;
        }
        .bar { height:6px; border-radius:6px; background:#0a0f2c; border:1px solid #2979ff66; overflow:hidden; margin:6px 0; }
        .bar b { display:block; height:100%; width:0; background:linear-gradient(90deg,#ff1744,#2979ff); transition:width .2s; }
        .sl { margin:8px 0 2px; font-size:11px; color:#ddd; display:flex; justify-content:space-between; }
        .sl span:last-child { color:#8ec5ff; }
        input[type=range] { width:100%; accent-color:#2979ff; }
        #body { max-height:62vh; overflow-y:auto; overflow-x:hidden; padding-right:2px; }
        .hide { display:none; }
        .adv { display:none; }
        .adv.show { display:block; }
      </style>

      <div class="card">
        <div class="dots">${'<i></i>'.repeat(13)}</div>

        <div class="head" id="drag">
          <img class="logo" id="logo" alt="">
          <div class="title">👑 DX MASTER VPN KING 👑<span class="sub">VOICE PANEL • DRAG</span></div>
          <button class="fold" id="fold">−</button>
        </div>

        <div id="body">
          <div class="row big">
            <button id="boost" data-act="boost">🔊 বুস্ট ON</button>
            <button id="mute" data-act="mute">🎙️ মিউট OFF</button>
          </div>

          <div class="vol" id="vol">🔊 VOLUME 180%</div>
          <div class="bar"><b id="volbar"></b></div>

          <div class="row">
            <button data-act="volm" data-flash>− VOL</button>
            <button data-act="volp" data-flash>VOL +</button>
          </div>
          <div class="row">
            <button data-act="gainm" data-flash>− GAIN</button>
            <button data-act="gainp" data-flash>GAIN +</button>
          </div>

          <div class="label">PRESET</div>
          <div class="row">
            ${Object.keys(PRESETS).map(k => `<button data-preset="${k}">${k}</button>`).join('')}
          </div>

          <div class="label">VOICE PROFILE</div>
          <div class="row">
            ${Object.keys(PROFILES).map(k => `<button data-profile="${k}">${k}</button>`).join('')}
          </div>

          <div class="label">ADVANCED</div>
          <div class="row"><button id="advbtn" data-act="adv">⚙️ সেটিংস</button>
          <button id="rlim" data-act="rlim">OTHERS LIMIT ON</button></div>

          <div class="adv" id="adv">
            ${SLIDERS.map(([id, title, min, max, step]) => `
              <div class="sl"><span>${title}</span><span id="v-${id}"></span></div>
              <input id="s-${id}" type="range" min="${min}" max="${max}" step="${step}">
            `).join('')}
          </div>
        </div>
      </div>
    `;

    document.documentElement.appendChild(panel);

    const logoEl = shadow.getElementById('logo');
    if (logo) logoEl.src = logo; else logoEl.style.display = 'none';

    const flash = btn => {
      btn.classList.add('flash');
      setTimeout(() => btn.classList.remove('flash'), 350);
    };

    shadow.getElementById('fold').onclick = () =>
      shadow.getElementById('body').classList.toggle('hide');

    shadow.addEventListener('click', e => {
      const btn = e.target.closest('button');
      if (!btn) return;

      const act = btn.dataset.act;
      if (btn.hasAttribute('data-flash')) flash(btn);

      if (act === 'boost') saveConfig({ enabled: !config.enabled });
      else if (act === 'mute') saveConfig({ muted: !config.muted });
      else if (act === 'rlim') saveConfig({ remoteOn: !config.remoteOn });
      else if (act === 'volp') saveConfig({ power: config.power + 5, preset: '' });
      else if (act === 'volm') saveConfig({ power: config.power - 5, preset: '' });
      else if (act === 'gainp') saveConfig({ gain: config.gain + 1, preset: '' });
      else if (act === 'gainm') saveConfig({ gain: config.gain - 1, preset: '' });
      else if (act === 'adv') {
        const adv = shadow.getElementById('adv');
        adv.classList.toggle('show');
        btn.classList.toggle('glow', adv.classList.contains('show'));
      } else if (btn.dataset.preset) {
        saveConfig({ preset: btn.dataset.preset, ...PRESETS[btn.dataset.preset] });
      } else if (btn.dataset.profile) {
        saveConfig({ profile: btn.dataset.profile, preset: '', ...PROFILES[btn.dataset.profile] });
      }
    });

    SLIDERS.forEach(([key]) => {
      shadow.getElementById('s-' + key).oninput = event => {
        saveConfig({ [key]: Number(event.target.value) });
      };
    });

    /* ---- সরানোর (drag) অংশ ---- */
    const drag = shadow.getElementById('drag');
    let dragging = false, offX = 0, offY = 0;

    drag.addEventListener('pointerdown', e => {
      if (e.target.closest('button')) return;
      dragging = true;
      const r = panel.getBoundingClientRect();
      offX = e.clientX - r.left;
      offY = e.clientY - r.top;
      try { drag.setPointerCapture(e.pointerId); } catch (_) {}
      e.preventDefault();
    });

    drag.addEventListener('pointermove', e => {
      if (!dragging) return;
      placePanel(e.clientX - offX, e.clientY - offY);
    });

    const endDrag = () => {
      if (!dragging) return;
      dragging = false;
      try {
        localStorage.setItem(POS_KEY, JSON.stringify({
          x: parseInt(panel.style.left, 10) || 0,
          y: parseInt(panel.style.top, 10) || 0
        }));
      } catch (_) {}
    };
    drag.addEventListener('pointerup', endDrag);
    drag.addEventListener('pointercancel', endDrag);

    const saved = loadPos();
    if (saved) placePanel(saved.x, saved.y);

    window.addEventListener('resize', () =>
      placePanel(parseInt(panel.style.left, 10) || 0, parseInt(panel.style.top, 10) || 0));

    updatePanel();
  }

  function updatePanel() {
    if (!shadow) return;
    const c = config;
    const $ = id => shadow.getElementById(id);

    const boost = $('boost');
    boost.textContent = c.enabled ? '🔊 বুস্ট ON' : '🔇 বুস্ট OFF';
    boost.classList.toggle('glow', c.enabled);

    const mute = $('mute');
    mute.textContent = c.muted ? '🎙️ মিউট ON' : '🎙️ মিউট OFF';
    mute.classList.toggle('glow', c.muted);

    const rlim = $('rlim');
    rlim.textContent = c.remoteOn ? 'OTHERS LIMIT ON' : 'OTHERS LIMIT OFF';
    rlim.classList.toggle('glow', c.remoteOn);

    $('vol').textContent = '🔊 VOLUME ' + volPercent() + '%';
    $('volbar').style.width = Math.min(100, c.power) + '%';

    shadow.querySelectorAll('[data-preset]').forEach(b =>
      b.classList.toggle('glow', b.dataset.preset === c.preset));
    shadow.querySelectorAll('[data-profile]').forEach(b =>
      b.classList.toggle('glow', b.dataset.profile === c.profile));

    SLIDERS.forEach(([key]) => {
      const input = $('s-' + key);
      const value = $('v-' + key);
      if (input && input !== shadow.activeElement) input.value = c[key];
      if (value) value.textContent = String(c[key]);
    });
  }

  if (document.readyState === 'loading') {
    document.addEventListener('DOMContentLoaded', makePanel, { once: true });
  } else {
    makePanel();
  }

  new MutationObserver(() => {
    if (panel && !panel.isConnected) {
      panel = null;
      shadow = null;
      makePanel();
    }
  }).observe(document.documentElement, { childList: true });

  window.addEventListener('pageshow', () => {
    config = cleanConfig(readConfig());
    pipelines.forEach(applyConfig);
    remotes.forEach(applyRemote);
    updatePanel();
  });

  window.postMessage({ type: 'DX_MASTER_AUDIO_READY' }, '*');
})();
