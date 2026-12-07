/* DX MASTER VPN KING - WebView Audio Panel */
(() => {
  'use strict';

  if (window.__dxMasterAudioV1) return;
  window.__dxMasterAudioV1 = true;

  const STORE_KEY = 'dx_master_audio_v1';
  const MESSAGE = 'DX_MASTER_AUDIO_CONFIG';

  const PROFILES = {
    Clear: {
      bass: 1, voice: 3, treble: 1,
      gain: 3, threshold: -24, ratio: 4
    },
    Warm: {
      bass: 3, voice: 1, treble: 0,
      gain: 2, threshold: -26, ratio: 5
    },
    Deep: {
      bass: 4, voice: 1, treble: -1,
      gain: 2, threshold: -25, ratio: 5
    },
    Boom: {
      bass: 5, voice: 0, treble: -2,
      gain: 1, threshold: -27, ratio: 6
    },
    Radio: {
      bass: 2, voice: 4, treble: 1,
      gain: 3, threshold: -28, ratio: 6
    },
    'Bass Voice': {
      bass: 5, voice: 0, treble: -2,
      gain: 1, threshold: -25, ratio: 5
    },
    Smooth: {
      bass: 2, voice: 2, treble: 0,
      gain: 2, threshold: -23, ratio: 4
    },
    'Loud Clean': {
      bass: 1, voice: 3, treble: 1,
      gain: 4, threshold: -30, ratio: 7
    },
    Stage: {
      bass: 3, voice: 3, treble: 0,
      gain: 3, threshold: -30, ratio: 7
    },
    'Deep Boom': {
      bass: 5, voice: 1, treble: -1,
      gain: 2, threshold: -26, ratio: 6
    }
  };

  const DEFAULTS = {
    enabled: true,
    muted: false,
    profile: 'Clear',
    power: 35,
    bass: 1,
    voice: 3,
    treble: 1,
    gain: 3,
    threshold: -24,
    ratio: 4
  };

  const clamp = (v, lo, hi) =>
    Math.min(hi, Math.max(lo, Number(v) || 0));

  let config = readConfig();
  const pipelines = new Set();

  const originalGetUserMedia =
    navigator.mediaDevices &&
    navigator.mediaDevices.getUserMedia
      ? navigator.mediaDevices.getUserMedia.bind(
          navigator.mediaDevices
        )
      : null;

  function readConfig() {
    try {
      return {
        ...DEFAULTS,
        ...JSON.parse(
          localStorage.getItem(STORE_KEY) || '{}'
        )
      };
    } catch (_) {
      return { ...DEFAULTS };
    }
  }

  function cleanConfig(c) {
    return {
      enabled: !!c.enabled,
      muted: !!c.muted,

      profile: PROFILES[c.profile]
        ? c.profile
        : 'Clear',

      power: clamp(c.power, 0, 100),
      bass: clamp(c.bass, -6, 6),
      voice: clamp(c.voice, -6, 6),
      treble: clamp(c.treble, -6, 6),
      gain: clamp(c.gain, 0, 8),
      threshold: clamp(c.threshold, -40, -8),
      ratio: clamp(c.ratio, 1, 8)
    };
  }

  function saveConfig(next) {
    config = cleanConfig({
      ...config,
      ...next
    });

    try {
      localStorage.setItem(
        STORE_KEY,
        JSON.stringify(config)
      );
    } catch (_) {}

    pipelines.forEach(p => applyConfig(p));

    window.postMessage({
      type: MESSAGE,
      payload: config
    }, '*');

    updatePanel();
  }

  function param(parameter, value, context) {
    if (!parameter) return;

    try {
      parameter.setTargetAtTime(
        value,
        context.currentTime,
        0.03
      );
    } catch (_) {
      parameter.value = value;
    }
  }

  function applyConfig(p) {
    const c = config;
    const active = c.enabled;

    param(
      p.bass.gain,
      active ? c.bass : 0,
      p.ctx
    );

    param(
      p.voice.gain,
      active ? c.voice : 0,
      p.ctx
    );

    param(
      p.treble.gain,
      active ? c.treble : 0,
      p.ctx
    );

    param(
      p.comp.threshold,
      active ? c.threshold : -12,
      p.ctx
    );

    param(
      p.comp.ratio,
      active ? c.ratio : 2,
      p.ctx
    );

    const gainDb = active
      ? Math.min(8, c.gain + c.power * 0.035)
      : 0;

    param(
      p.gain.gain,
      Math.pow(10, gainDb / 20),
      p.ctx
    );

    param(
      p.mute.gain,
      c.muted ? 0 : 1,
      p.ctx
    );

    param(
      p.limiter.threshold,
      -3,
      p.ctx
    );
  }

  function makePipeline(stream) {
    const audioTracks = stream.getAudioTracks();

    if (!audioTracks.length) return stream;

    const AC =
      window.AudioContext ||
      window.webkitAudioContext;

    if (!AC) return stream;

    let ctx;

    try {
      ctx = new AC({
        latencyHint: 'interactive'
      });
    } catch (_) {
      return stream;
    }

    if (
      typeof ctx.createMediaStreamDestination !==
      'function'
    ) {
      ctx.close().catch(() => {});
      return stream;
    }

    const source = ctx.createMediaStreamSource(
      new MediaStream(audioTracks)
    );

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

    const limiter = ctx.createDynamicsCompressor();
    limiter.threshold.value = -3;
    limiter.knee.value = 0;
    limiter.ratio.value = 12;
    limiter.attack.value = 0.003;
    limiter.release.value = 0.08;

    const mute = ctx.createGain();
    const dest = ctx.createMediaStreamDestination();

    source.connect(hp);
    hp.connect(bass);
    bass.connect(voice);
    voice.connect(treble);
    treble.connect(comp);
    comp.connect(gain);
    gain.connect(limiter);
    limiter.connect(mute);
    mute.connect(dest);

    const pipeline = {
      ctx,
      source,
      bass,
      voice,
      treble,
      comp,
      gain,
      limiter,
      mute
    };

    pipelines.add(pipeline);
    applyConfig(pipeline);

    const resume = () => {
      if (ctx.state === 'suspended') {
        ctx.resume().catch(() => {});
      }
    };

    window.addEventListener(
      'pointerdown',
      resume,
      {
        once: true,
        passive: true
      }
    );

    resume();

    const processedTrack =
      dest.stream.getAudioTracks()[0];

    const output = new MediaStream([
      processedTrack,
      ...stream.getTracks().filter(
        track => track.kind !== 'audio'
      )
    ]);

    const dispose = () => {
      pipelines.delete(pipeline);

      try {
        ctx.close();
      } catch (_) {}
    };

    audioTracks.forEach(track => {
      track.addEventListener(
        'ended',
        dispose,
        { once: true }
      );
    });

    return output;
  }

  /*
   * Instagram-এর নিজের microphone request
   * Web Audio দিয়ে process করার চেষ্টা করে।
   * Browser-এর echo cancellation ও noise suppression
   * বন্ধ করা হচ্ছে না।
   */

  if (originalGetUserMedia) {
    navigator.mediaDevices.getUserMedia =
      async function(constraints) {

        const stream =
          await originalGetUserMedia(constraints);

        if (
          !constraints ||
          constraints.audio === false ||
          !stream.getAudioTracks().length
        ) {
          return stream;
        }

        try {
          return makePipeline(stream);
        } catch (error) {
          console.warn(
            '[DX Audio] Processing fallback:',
            error
          );

          return stream;
        }
      };
  }

  let panel = null;
  let shadow = null;

  function makePanel() {
    if (
      panel ||
      !document.documentElement
    ) {
      return;
    }

    panel = document.createElement('div');

    panel.id = 'dx-master-audio-panel';

    panel.style.cssText =
      'position:fixed;' +
      'z-index:2147483647;' +
      'right:10px;' +
      'bottom:85px;' +
      'width:270px;' +
      'max-width:calc(100vw - 20px);' +
      'font:13px Arial,sans-serif;' +
      'color:#fff;';

    shadow = panel.attachShadow({
      mode: 'open'
    });

    shadow.innerHTML = `
      <style>
        * {
          box-sizing: border-box;
        }

        .card {
          background: linear-gradient(
            145deg,
            #101126f5,
            #200713f5
          );

          border: 1px solid #ff1744;
          border-radius: 15px;
          padding: 12px;

          box-shadow: 0 4px 22px #0009;
        }

        .head {
          display: flex;
          align-items: center;
          justify-content: space-between;

          font-weight: 800;
          color: #fff;
          margin-bottom: 9px;
        }

        .tag {
          color: #ff6380;
          font-size: 10px;
        }

        button, select {
          background: #202449;
          color: #fff;
          border: 1px solid #5262aa;
          border-radius: 8px;
          padding: 7px;
          font-weight: 700;
        }

        button {
          cursor: pointer;
        }

        .row {
          display: flex;
          gap: 7px;
          margin: 7px 0;
        }

        .row button {
          flex: 1;
        }

        .on {
          background: #126b43;
        }

        .off {
          background: #76213b;
        }

        label {
          display: block;
          margin: 9px 0 3px;
          color: #ddd;
          font-size: 11px;
        }

        input {
          width: 100%;
          accent-color: #ff315e;
        }

        .value {
          float: right;
          color: #ff8ca4;
        }

        .note {
          font-size: 10px;
          line-height: 1.4;
          color: #c6c6d5;
          margin-top: 9px;
        }

        select {
          width: 100%;
        }

        .hide {
          display: none;
        }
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

          <label>Voice Profile</label>

          <select id="profile">
            ${Object.keys(PROFILES).map(
              x => `<option>${x}</option>`
            ).join('')}
          </select>

          ${
            [
              ['power', 'Sound Power', 0, 100, 1],
              ['gain', 'Mic Gain', 0, 8, 1],
              ['bass', 'Bass', -6, 6, 1],
              ['voice', 'Voice', -6, 6, 1],
              ['treble', 'Treble', -6, 6, 1]
            ].map(
              ([id, title, min, max, step]) => `
                <label>
                  ${title}
                  <span class="value" id="v-${id}"></span>
                </label>

                <input
                  id="s-${id}"
                  type="range"
                  min="${min}"
                  max="${max}"
                  step="${step}"
                >
              `
            ).join('')
          }

          <div class="note">
            এই প্যানেল তোমার মাইক্রোফোনের outgoing
            voice-এ ইফেক্ট দেয়। অপর পক্ষের শব্দ
            বাড়াতে ফোনের Media Volume ব্যবহার করো।
            হেডফোন ব্যবহার করলে echo কম হয়।
          </div>

        </div>
      </div>
    `;

    document.documentElement.appendChild(panel);

    shadow.getElementById('power').onclick =
      () => saveConfig({
        enabled: !config.enabled
      });

    shadow.getElementById('mute').onclick =
      () => saveConfig({
        muted: !config.muted
      });

    shadow.getElementById('fold').onclick =
      () => shadow
        .getElementById('body')
        .classList.toggle('hide');

    shadow.getElementById('profile').onchange =
      event => {
        const profile =
          PROFILES[event.target.value];

        saveConfig({
          profile: event.target.value,
          ...profile
        });
      };

    [
      'power',
      'gain',
      'bass',
      'voice',
      'treble'
    ].forEach(key => {

      shadow.getElementById(
        's-' + key
      ).oninput = event => {

        saveConfig({
          [key]: Number(event.target.value)
        });
      };
    });

    updatePanel();
  }

  function updatePanel() {
    if (!shadow) return;

    const c = config;

    const power =
      shadow.getElementById('power');

    power.textContent =
      c.enabled ? 'SOUND ON' : 'SOUND OFF';

    power.className =
      c.enabled ? 'on' : 'off';

    const mute =
      shadow.getElementById('mute');

    mute.textContent =
      c.muted ? 'MIC MUTED' : 'MIC LIVE';

    mute.className =
      c.muted ? 'off' : 'on';

    const profile =
      shadow.getElementById('profile');

    if (profile) {
      profile.value = c.profile;
    }

    [
      'power',
      'gain',
      'bass',
      'voice',
      'treble'
    ].forEach(key => {

      const input =
        shadow.getElementById('s-' + key);

      const value =
        shadow.getElementById('v-' + key);

      if (input) {
        input.value = c[key];
      }

      if (value) {
        value.textContent = String(c[key]);
      }
    });
  }

  if (document.readyState === 'loading') {
    document.addEventListener(
      'DOMContentLoaded',
      makePanel,
      { once: true }
    );
  } else {
    makePanel();
  }

  new MutationObserver(() => {
    if (panel && !panel.isConnected) {
      panel = null;
      shadow = null;
      makePanel();
    }
  }).observe(
    document.documentElement,
    { childList: true }
  );

  window.addEventListener('pageshow', () => {
    config = cleanConfig(readConfig());

    pipelines.forEach(applyConfig);
    updatePanel();
  });

  window.postMessage({
    type: 'DX_MASTER_AUDIO_READY'
  }, '*');

})();
