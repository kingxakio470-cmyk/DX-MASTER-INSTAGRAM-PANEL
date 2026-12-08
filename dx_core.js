/* DX MASTER VPN KING - Core Runtime v1
 * APK-এর ভিতরে (assets/dx_core.js) থাকে। প্রতিটি Extension ZIP-এর আগে এটা চলে।
 *
 * কাজ:
 *  1. মাইক পাইপলাইন একটাই (একাধিক ZIP একসাথে থাকলেও getUserMedia ভাঙে না)
 *  2. মাইক হারিয়ে গেলে নিজে আবার চালু করে (auto-heal)
 *  3. AudioContext সবসময় চালু রাখে
 *  4. পাঠানো অডিওর bitrate বাড়ায়
 *  5. সবার শেষে নিরাপদ লিমিটার (আওয়াজ ফেটে যাওয়া / কানের ক্ষতি ঠেকায়)
 *  6. অন্যদের আওয়াজে কখনো হাত দেয় না
 *
 * ZIP-এর জন্য API:
 *   DX.audio.addMicProcessor(name, (ctx, input) => outputNode, order)
 *   DX.audio.setConfig({ echoCancellation, noiseSuppression, autoGainControl, sendBitrate })
 *   DX.storage.get(key, default) / DX.storage.set(key, value)   (প্রতি ZIP-এর আলাদা, DX_EXT.id দিয়ে)
 *   DX.url(DX_EXT, 'file.png')  -> ZIP-এর ভিতরের ফাইলের URL
 */
(() => {
  'use strict';
  if (window.DX) return;

  const PREFIX = 'dx_core_v1:';
  const log = (...a) => console.log('[DX]', ...a);
  const warn = (...a) => console.warn('[DX]', ...a);

  /* ---------- storage ---------- */
  const storage = {
    get(key, def) {
      try {
        const v = localStorage.getItem(PREFIX + key);
        return v === null ? def : JSON.parse(v);
      } catch (_) { return def; }
    },
    set(key, value) {
      try { localStorage.setItem(PREFIX + key, JSON.stringify(value)); } catch (_) {}
    }
  };

  /* ---------- config ---------- */
  const config = Object.assign({
    echoCancellation: false,
    noiseSuppression: false,
    autoGainControl: false,
    sendBitrate: 128000,
    limiterDb: -3
  }, storage.get('config', {}));

  const processors = [];
  const micContexts = new Set();
  const clamp = (v, lo, hi) => Math.min(hi, Math.max(lo, Number(v) || 0));

  const DX = {
    version: '1.0',
    log,
    storage,
    url(ext, path) {
      return '/__dx__/' + encodeURIComponent(ext && ext.id) + '/' + String(path).replace(/^\/+/, '');
    },
    audio: {
      config,
      setConfig(o) {
        Object.assign(config, o || {});
        config.sendBitrate = clamp(config.sendBitrate, 16000, 510000);
        config.limiterDb = clamp(config.limiterDb, -12, -1);
        storage.set('config', config);
      },
      addMicProcessor(name, fn, order) {
        if (typeof fn !== 'function') return;
        const i = processors.findIndex(p => p.name === name);
        if (i >= 0) processors.splice(i, 1);
        processors.push({ name, fn, order: Number.isFinite(order) ? order : 100 });
        processors.sort((a, b) => a.order - b.order);
        log('mic processor added:', name);
      },
      removeMicProcessor(name) {
        const i = processors.findIndex(p => p.name === name);
        if (i >= 0) processors.splice(i, 1);
      }
    }
  };
  window.DX = DX;

  /* ---------- AudioContext সবসময় চালু ---------- */
  function newContext() {
    const AC = window.AudioContext || window.webkitAudioContext;
    if (!AC) return null;
    try {
      const ctx = new AC({ latencyHint: 'interactive' });
      micContexts.add(ctx);
      ctx.onstatechange = () => {
        if (ctx.state === 'suspended' || ctx.state === 'interrupted') ctx.resume().catch(() => {});
      };
      return ctx;
    } catch (_) { return null; }
  }

  function resumeAll() {
    micContexts.forEach(c => {
      if (c.state === 'closed') micContexts.delete(c);
      else if (c.state !== 'running') c.resume().catch(() => {});
    });
  }
  setInterval(resumeAll, 1000);
  ['visibilitychange', 'focus', 'pageshow'].forEach(e =>
    (e === 'visibilitychange' ? document : window).addEventListener(e, resumeAll));
  ['pointerdown', 'touchstart', 'click'].forEach(e =>
    document.addEventListener(e, resumeAll, { passive: true, capture: true }));

  /* ---------- মাইক পাইপলাইন ---------- */
  const md = navigator.mediaDevices;
  const origGUM = md && md.getUserMedia ? md.getUserMedia.bind(md) : null;

  function fixConstraints(constraints) {
    const a = constraints.audio === true ? {} : Object.assign({}, constraints.audio);
    a.echoCancellation = !!config.echoCancellation;
    a.noiseSuppression = !!config.noiseSuppression;
    a.autoGainControl = !!config.autoGainControl;
    return Object.assign({}, constraints, { audio: a });
  }

  function buildPipeline(stream, usedConstraints) {
    const audioTracks = stream.getAudioTracks();
    if (!audioTracks.length) return stream;

    const ctx = newContext();
    if (!ctx || typeof ctx.createMediaStreamDestination !== 'function') return stream;

    const entry = ctx.createGain();
    let node = entry;

    for (const p of processors) {
      try {
        const out = p.fn(ctx, node);
        if (out && typeof out.connect === 'function') node = out;
      } catch (e) {
        warn('processor failed, skipped:', p.name, e);
      }
    }

    // সবার শেষে নিরাপদ লিমিটার
    const limiter = ctx.createDynamicsCompressor();
    limiter.threshold.value = config.limiterDb;
    limiter.knee.value = 0;
    limiter.ratio.value = 20;
    limiter.attack.value = 0.002;
    limiter.release.value = 0.1;

    const dest = ctx.createMediaStreamDestination();
    node.connect(limiter);
    limiter.connect(dest);

    let stopped = false;
    let healing = false;
    let currentSource = null;
    let sourceTracks = [];

    function attach(s) {
      try { if (currentSource) currentSource.disconnect(); } catch (_) {}
      sourceTracks = s.getAudioTracks();
      currentSource = ctx.createMediaStreamSource(new MediaStream(sourceTracks));
      currentSource.connect(entry);
      sourceTracks.forEach(t => {
        t.addEventListener('ended', () => { if (!stopped) heal(); }, { once: true });
      });
    }

    // মাইক হারিয়ে গেলে আবার চালু করার চেষ্টা (৮ বার)
    async function heal() {
      if (healing || stopped || !origGUM) return;
      healing = true;
      for (let i = 0; i < 8 && !stopped; i++) {
        try {
          const s = await origGUM(usedConstraints);
          attach(s);
          log('mic restored');
          healing = false;
          return;
        } catch (_) {
          await new Promise(r => setTimeout(r, 1000));
        }
      }
      healing = false;
      warn('mic could not be restored');
    }

    attach(stream);
    ctx.resume().catch(() => {});

    const out = dest.stream.getAudioTracks()[0];

    // পেজ যখন track.enabled বদলায় (মিউট/আনমিউট), সেটা আসল মাইকে পৌঁছায়
    try {
      Object.defineProperty(out, 'enabled', {
        configurable: true,
        get() { return sourceTracks.length ? sourceTracks[0].enabled : true; },
        set(v) { sourceTracks.forEach(t => { t.enabled = !!v; }); }
      });
    } catch (_) {}

    const origStop = out.stop.bind(out);
    out.stop = () => {
      stopped = true;
      try { origStop(); } catch (_) {}
      sourceTracks.forEach(t => { try { t.stop(); } catch (_) {} });
      micContexts.delete(ctx);
      try { ctx.close(); } catch (_) {}
    };

    return new MediaStream([out, ...stream.getTracks().filter(t => t.kind !== 'audio')]);
  }

  if (origGUM) {
    md.getUserMedia = async function (constraints) {
      if (!constraints || !constraints.audio) return origGUM(constraints);

      const fixed = fixConstraints(constraints);
      let stream, used = fixed;
      try {
        stream = await origGUM(fixed);
      } catch (e) {
        if (e && e.name === 'OverconstrainedError') {
          used = constraints;
          stream = await origGUM(constraints);
        } else {
          throw e;
        }
      }

      if (!processors.length) return stream;

      try {
        return buildPipeline(stream, used);
      } catch (e) {
        warn('pipeline fallback:', e);
        return stream;
      }
    };
  }

  /* ---------- পাঠানো অডিওর bitrate ---------- */
  function tuneSenders(pc) {
    try {
      pc.getSenders().forEach(s => {
        if (!s.track || s.track.kind !== 'audio') return;
        const p = s.getParameters();
        if (!p.encodings || !p.encodings.length) p.encodings = [{}];
        p.encodings[0].maxBitrate = config.sendBitrate;
        s.setParameters(p).catch(() => {});
      });
    } catch (_) {}
  }

  const PC = window.RTCPeerConnection;
  if (PC && PC.prototype) {
    ['setLocalDescription', 'setRemoteDescription'].forEach(name => {
      const orig = PC.prototype[name];
      if (typeof orig !== 'function') return;
      PC.prototype[name] = function (...args) {
        const r = orig.apply(this, args);
        Promise.resolve(r).then(() => tuneSenders(this), () => {});
        return r;
      };
    });
  }

  log('core ready v' + DX.version);
})();
