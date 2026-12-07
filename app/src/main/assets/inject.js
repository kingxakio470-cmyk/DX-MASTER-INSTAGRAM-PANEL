/* DX MASTER VPN KING - WebView Audio Panel (FIXED: no echo cancel, anti-mute, remote limiter) */
(() => {
  'use strict';

  if (window.__dxMasterAudioV2) return;
  window.__dxMasterAudioV2 = true;

  const STORE_KEY = 'dx_master_audio_v2';
  const MESSAGE = 'DX_MASTER_AUDIO_CONFIG';

  const PROFILES = {
    Clear:        { bass: 1, voice: 3, treble: 1,  gain: 3, threshold: -24, ratio: 4 },
    Warm:         { bass: 3, voice: 1, treble: 0,  gain: 2, threshold: -26, ratio: 5 },
    Deep:         { bass: 4, voice: 1, treble: -1, gain: 2, threshold: -25, ratio: 5 },
    Boom:         { bass: 5, voice: 0, treble: -2, gain: 1, threshold: -27, ratio: 6 },
    Radio:        { bass: 2, voice: 4, treble: 1,  gain: 3, threshold: -28, ratio: 6 },
    'Bass Voice': { bass: 5, voice: 0, treble: -2, gain: 1, threshold: -25, ratio: 5 },
    Smooth:       { bass: 2, voice: 2, treble: 0,  gain: 2, threshold: -23, ratio: 4 },
    'Loud Clean': { bass: 1, voice: 3, treble: 1,  gain: 4, threshold: -30, ratio: 7 },
    Stage:        { bass: 3, voice: 3, treble: 0,  gain: 3, threshold: -30, ratio: 7 },
    'Deep Boom':  { bass: 5, voice: 1, treble: -1, gain: 2, threshold: -26, ratio: 6 }
  };

  const DEFAULTS = {
    enabled: true,
    muted: false,
    profile: 'Clear',
    power: 60,
    bass: 1,
    voice: 3,
    treble: 1,
    gain: 3,
    threshold: -24,
    ratio: 4,
    remoteOn: true,   // অন্যদের আওয়াজ লিমিটারে আটকানো
    remote: 70        // অন্যদের আওয়াজ কতটা (০-১০০)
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

    // আগে সর্বোচ্চ ৮dB ছিল, এখন সর্বোচ্চ ৩০dB (সফট-ক্লিপ ও লিমিটার সহ)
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

    // Instagram যখন নিজের mute বাটন দিয়ে track.enabled বদলায়, সেটা আসল মাইকেও যাবে
    try {
      Object.defineProperty(processedTrack, 'enabled', {
        configurable: true,
        get() { return audioTracks[0].enabled; },
        set(v) { audioTracks.forEach(t => { t.enabled = !!v; }); }
      });
    } catch (_) {}

    // stop() দিলে আসল মাইকও ছাড়বে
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

  // ইকো ক্যান্সেল, নয়েজ সাপ্রেশন, অটো গেইন সব বন্ধ করে দেওয়া হচ্ছে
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

      // ব্রাউজার যদি constraints মেনে না নেয়, আবার চেষ্টা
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
    try {
      if (on) {
        r.el.muted = true;
      } else {
        r.el.muted = false;
      }
    } catch (_) {}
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

    // Instagram যেন আবার unmute করে সরাসরি জোরে বাজাতে না পারে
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

  /* ================= প্যানেল ================= */

  let panel = null;
  let shadow = null;

  const SLIDERS = [
    ['power', 'Sound Power', 0, 100, 1],
    ['gain', 'Mic Gain', 0, 8, 1],
    ['bass', 'Bass', -6, 6, 1],
    ['voice', 'Voice', -6, 6, 1],
    ['treble', 'Treble', -6, 6, 1],
    ['remote', 'Others Volume', 0, 100, 1]
  ];

  function makePanel() {
    if (panel || !document.documentElement) return;

    panel = document.createElement('div');
    panel.id = 'dx-master-audio-panel';
    panel.style.cssText =
      'position:fixed;z-index:2147483647;right:10px;bottom:85px;' +
      'width:270px;max-width:calc(100vw - 20px);' +
      'font:13px Arial,sans-serif;color:#fff;';

    shadow = panel.attachShadow({ mode: 'open' });

    shadow.innerHTML = `
      <style>
        * { box-sizing: border-box; }
        .card {
          background: linear-gradient(145deg, #101126f5, #200713f5);
          border: 1px solid #ff1744;
          border-radius: 15px;
          padding: 12px;
          box-shadow: 0 4px 22px #0009;
        }
        .head {
          display: flex; align-items: center; justify-content: space-between;
          font-weight: 800; color: #fff; margin-bottom: 9px;
        }
        .tag { color: #ff6380; font-size: 10px; }
        button, select {
          background: #202449; color: #fff;
          border: 1px solid #5262aa; border-radius: 8px;
          padding: 7px; font-weight: 700;
        }
        button { cursor: pointer; }
        .row { display: flex; gap: 7px; margin: 7px 0; }
        .row button { flex: 1; }
        .on { background: #126b43; }
        .off { background: #76213b; }
        label { display: block; margin: 9px 0 3px; color: #ddd; font-size: 11px; }
        input { width: 100%; accent-color: #ff315e; }
        .value { float: right; color: #ff8ca4; }
        .note { font-size: 10px; line-height: 1.4; color: #c6c6d5; margin-top: 9px; }
        select { width: 100%; }
        .hide { display: none; }
      </style>

      <div class="card">
        <div class="head">
          <span>👑 DX MASTER VPN KING</span>
          <span class="tag">VOICE PANEL</span>
        </div>

        <div class="row">
          <button id="power">SOUND ON</button>
          <button id="mute">MIC LIVE</button>
          <button id="fold">−</button>
        </div>

        <div id="body">
          <div class="row">
            <button id="rlim">OTHERS LIMIT ON</button>
          </div>

          <label>Voice Profile</label>
          <select id="profile">
            ${Object.keys(PROFILES).map(x => `<option>${x}</option>`).join('')}
          </select>

          ${SLIDERS.map(([id, title, min, max, step]) => `
            <label>
              ${title}
              <span class="value" id="v-${id}"></span>
            </label>
            <input id="s-${id}" type="range" min="${min}" max="${max}" step="${step}">
          `).join('')}

          <div class="note">
            এই প্যানেল আপনার মাইকের আওয়াজ জোরে করে এবং ইকো/অটো-গেইন বন্ধ রাখে।
            "Others Volume" দিয়ে অন্যদের আওয়াজ কমিয়ে রাখলে তারা যত জোরেই
            কথা বলুক আপনার আওয়াজ চাপা পড়বে না। হেডফোন ব্যবহার করলে সবচেয়ে ভালো।
          </div>
        </div>
      </div>
    `;

    document.documentElement.appendChild(panel);

    shadow.getElementById('power').onclick =
      () => saveConfig({ enabled: !config.enabled });

    shadow.getElementById('mute').onclick =
      () => saveConfig({ muted: !config.muted });

    shadow.getElementById('rlim').onclick =
      () => saveConfig({ remoteOn: !config.remoteOn });

    shadow.getElementById('fold').onclick =
      () => shadow.getElementById('body').classList.toggle('hide');

    shadow.getElementById('profile').onchange = event => {
      const profile = PROFILES[event.target.value];
      saveConfig({ profile: event.target.value, ...profile });
    };

    SLIDERS.forEach(([key]) => {
      shadow.getElementById('s-' + key).oninput = event => {
        saveConfig({ [key]: Number(event.target.value) });
      };
    });

    updatePanel();
  }

  function updatePanel() {
    if (!shadow) return;
    const c = config;

    const power = shadow.getElementById('power');
    power.textContent = c.enabled ? 'SOUND ON' : 'SOUND OFF';
    power.className = c.enabled ? 'on' : 'off';

    const mute = shadow.getElementById('mute');
    mute.textContent = c.muted ? 'MIC MUTED' : 'MIC LIVE';
    mute.className = c.muted ? 'off' : 'on';

    const rlim = shadow.getElementById('rlim');
    rlim.textContent = c.remoteOn ? 'OTHERS LIMIT ON' : 'OTHERS LIMIT OFF';
    rlim.className = c.remoteOn ? 'on' : 'off';

    const profile = shadow.getElementById('profile');
    if (profile) profile.value = c.profile;

    SLIDERS.forEach(([key]) => {
      const input = shadow.getElementById('s-' + key);
      const value = shadow.getElementById('v-' + key);
      if (input) input.value = c[key];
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
