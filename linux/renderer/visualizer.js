// Feynos Music for Linux, Windows and macOS — music visualizers, drawn from the audio itself.
// The same styles, with the same maths, are in the Android and Apple TV apps.
'use strict';

const VIS_STYLES = ['off', 'bars', 'wave', 'circle', 'mirror', 'orb', 'galaxy', 'tunnel', 'aurora', 'ridges'];
const VIS_LABEL = {
  off: 'Off', bars: 'Bars', wave: 'Wave', circle: 'Circle', mirror: 'Mirror',
  orb: 'Orb', galaxy: 'Galaxy', tunnel: 'Tunnel', aurora: 'Aurora', ridges: 'Ridges',
};
const BANDS = 64;

const Visualizer = {
  canvas: null,
  raf: 0,
  shown: new Float32Array(BANDS),
  // Shared motion state: time, beat pulse, rotation, and per-style memory.
  t: 0, last: 0, bassAvg: 0, lastBeat: -1, pulse: 0, rot: 0,
  particles: [], rings: [], lastRing: 0, history: [], lastHist: 0,

  next(style) {
    return VIS_STYLES[(VIS_STYLES.indexOf(style) + 1) % VIS_STYLES.length];
  },

  attach(canvas) {
    this.stop();
    this.canvas = canvas;
    const loop = () => {
      this.draw();
      this.raf = requestAnimationFrame(loop);
    };
    this.raf = requestAnimationFrame(loop);
  },

  stop() {
    cancelAnimationFrame(this.raf);
    this.raf = 0;
    this.canvas = null;
  },

  bands(an, freq) {
    an.getByteFrequencyData(freq);
    const out = new Float32Array(BANDS);
    const rate = (Player.ctx && Player.ctx.sampleRate) || 44100;
    const n = freq.length;
    const lo = 40, hi = Math.min(16000, rate / 2);
    for (let b = 0; b < BANDS; b++) {
      const f0 = lo * Math.pow(hi / lo, b / BANDS), f1 = lo * Math.pow(hi / lo, (b + 1) / BANDS);
      const i0 = Math.max(1, Math.floor((f0 / (rate / 2)) * n));
      const i1 = Math.max(i0 + 1, Math.floor((f1 / (rate / 2)) * n));
      let peak = 0;
      for (let i = i0; i < i1 && i < n; i++) peak = Math.max(peak, freq[i]);
      out[b] = peak / 255;
    }
    return out;
  },

  /** Hue (0–360) of a #rrggbb colour, so the colourful styles start from the theme's accent. */
  hueOf(hex) {
    const m = /^#?([0-9a-f]{6})$/i.exec(hex || '');
    if (!m) return 270;
    const v = parseInt(m[1], 16);
    const r = (v >> 16) / 255, g = ((v >> 8) & 255) / 255, b = (v & 255) / 255;
    const max = Math.max(r, g, b), min = Math.min(r, g, b), d = max - min;
    if (!d) return 270;
    let h = max === r ? ((g - b) / d) % 6 : max === g ? (b - r) / d + 2 : (r - g) / d + 4;
    return (h * 60 + 360) % 360;
  },

  /** Moves the shared state on by one frame: smoothing, beat detection, rotation. */
  step(target, dt) {
    const n = BANDS;
    for (let i = 0; i < n; i++) {
      const t = target[i], s = this.shown[i];
      this.shown[i] = t > s ? s + (t - s) * 0.6 : s - (s - t) * 0.12;
    }
    let bass = 0;
    const nb = Math.max(1, n >> 3);
    for (let i = 0; i < nb; i++) bass += target[i];
    bass /= nb;
    this.bass = bass;
    this.bassAvg = this.bassAvg * 0.95 + bass * 0.05;
    this.level = this.shown.reduce((a, b) => a + b, 0) / n;
    this.beat = bass > this.bassAvg * 1.3 && bass > 0.25 && this.t - this.lastBeat > 0.28;
    if (this.beat) {
      this.lastBeat = this.t;
      this.pulse = 1;
    }
    this.pulse *= Math.exp(-dt * 4);
    this.rot += dt * (0.15 + this.level * 0.8);
  },

  /** Band value with the bass in the middle and the treble at both ends (p from 0 to 1). */
  mirrored(p) {
    const d = Math.abs(p - 0.5) * 2;
    return this.shown[Math.min(BANDS - 1, Math.floor(d * (BANDS - 1)))];
  },

  draw() {
    const c = this.canvas;
    if (!c || !c.isConnected) return this.stop();
    const dpr = window.devicePixelRatio || 1;
    const w = c.clientWidth * dpr, h = c.clientHeight * dpr;
    if (c.width !== w || c.height !== h) {
      c.width = w;
      c.height = h;
    }
    const now = performance.now() / 1000;
    const dt = this.last ? Math.min(0.1, now - this.last) : 1 / 60;
    this.last = now;
    this.t += dt;
    const g = c.getContext('2d');
    g.clearRect(0, 0, w, h);
    const style = Settings.visualizer;
    const css = getComputedStyle(document.documentElement);
    const accent = css.getPropertyValue('--accent').trim() || '#a970ff';
    const hue = this.hueOf(accent);
    const local = !Player.remote && Player.isPlaying();
    const an = local ? Player.analyserNode() : null;
    let target = new Float32Array(BANDS);
    let wave = null;
    if (an) {
      target = this.bands(an, new Uint8Array(an.frequencyBinCount));
      wave = new Float32Array(an.fftSize);
      an.getFloatTimeDomainData(wave);
    }
    this.step(target, dt);
    g.save();
    const fn = this['draw_' + style];
    if (fn) fn.call(this, g, w, h, dpr, { accent, hue, wave, dt });
    g.restore();
  },

  draw_bars(g, w, h, dpr, { accent }) {
    const grad = g.createLinearGradient(0, h, 0, 0);
    grad.addColorStop(0, accent);
    grad.addColorStop(1, '#ffffff');
    const gap = (w / BANDS) * 0.25, bw = w / BANDS - gap;
    g.fillStyle = grad;
    for (let i = 0; i < BANDS; i++) {
      const bh = Math.max(3 * dpr, this.shown[i] * h * 0.9);
      const x = i * (bw + gap) + gap / 2;
      g.beginPath();
      g.roundRect(x, h - bh, bw, bh, bw / 2);
      g.fill();
    }
  },

  draw_wave(g, w, h, dpr, { accent, wave }) {
    g.lineJoin = 'round';
    for (const [lw, alpha] of [[14 * dpr, 0.3], [4 * dpr, 1]]) {
      g.beginPath();
      g.lineWidth = lw;
      g.strokeStyle = accent;
      g.globalAlpha = alpha;
      const pts = 256;
      for (let i = 0; i < pts; i++) {
        const v = wave ? wave[Math.floor((i / pts) * Math.min(wave.length, 1024))] : 0;
        const x = (w * i) / (pts - 1), y = h / 2 - v * h * 0.45 * (0.6 + this.level);
        if (i) g.lineTo(x, y); else g.moveTo(x, y);
      }
      g.stroke();
    }
  },

  draw_circle(g, w, h, dpr, { accent }) {
    const cx = w / 2, cy = h / 2, m = Math.min(w, h);
    const r0 = m * 0.23, maxLen = m * 0.25, n = BANDS * 2;
    g.strokeStyle = accent;
    g.lineCap = 'round';
    g.lineWidth = 6 * dpr;
    for (let i = 0; i < n; i++) {
      const v = this.shown[i < BANDS ? i : n - 1 - i];
      const a = (2 * Math.PI * i) / n - Math.PI / 2, len = 4 * dpr + v * maxLen;
      g.beginPath();
      g.moveTo(cx + Math.cos(a) * r0, cy + Math.sin(a) * r0);
      g.lineTo(cx + Math.cos(a) * (r0 + len), cy + Math.sin(a) * (r0 + len));
      g.stroke();
    }
  },

  /** Bars growing up and down from the middle, bass in the centre, in a sweep of colour. */
  draw_mirror(g, w, h, dpr, { hue }) {
    const n = BANDS * 2, bw = w / n, mid = h / 2;
    g.shadowBlur = 14 * dpr;
    for (let i = 0; i < n; i++) {
      const p = (i + 0.5) / n, v = this.mirrored(p);
      const d = Math.abs(p - 0.5) * 2;
      const bh = Math.max(2 * dpr, v * h * 0.45);
      const col = `hsl(${(hue + d * 140) % 360},85%,${60 + this.pulse * 15}%)`;
      g.fillStyle = col;
      g.shadowColor = col;
      g.beginPath();
      g.roundRect(i * bw + bw * 0.15, mid - bh, bw * 0.7, bh * 2, bw * 0.35);
      g.fill();
    }
  },

  /** Three soft shapes breathing with the music and turning against each other. */
  draw_orb(g, w, h, dpr, { hue }) {
    const cx = w / 2, cy = h / 2, m = Math.min(w, h);
    const r0 = m * 0.24 * (1 + this.pulse * 0.08);
    const N = BANDS * 2;
    g.globalCompositeOperation = 'lighter';
    for (let k = 2; k >= 0; k--) {
      const dir = k % 2 ? -1 : 1;
      const pts = [];
      for (let i = 0; i < N; i++) {
        const v = this.mirrored(i / N);
        const a = (2 * Math.PI * i) / N + this.rot * dir * (1 + k * 0.5);
        const r = r0 * (1 - k * 0.12) + v * m * 0.2 * (1 - k * 0.25);
        pts.push([cx + Math.cos(a) * r, cy + Math.sin(a) * r]);
      }
      g.beginPath();
      for (let i = 0; i <= N; i++) {
        const p = pts[i % N], q = pts[(i + 1) % N];
        const mx = (p[0] + q[0]) / 2, my = (p[1] + q[1]) / 2;
        if (i === 0) g.moveTo(mx, my); else g.quadraticCurveTo(p[0], p[1], mx, my);
      }
      g.closePath();
      const hk = (hue + k * 45) % 360;
      const fill = g.createRadialGradient(cx, cy, 0, cx, cy, r0 * 1.6);
      fill.addColorStop(0, `hsla(${hk},90%,65%,0.28)`);
      fill.addColorStop(1, `hsla(${hk},90%,45%,0.04)`);
      g.fillStyle = fill;
      g.fill();
      g.lineWidth = (3 - k) * dpr;
      g.strokeStyle = `hsla(${hk},95%,78%,0.9)`;
      g.shadowBlur = 20 * dpr;
      g.shadowColor = `hsl(${hk},95%,60%)`;
      g.stroke();
    }
  },

  /** Stars streaming out of the centre, faster on loud parts and bursting on the beat. */
  draw_galaxy(g, w, h, dpr, { hue, dt }) {
    const cx = w / 2, cy = h / 2, m = Math.max(w, h);
    const spawn = (2 + this.level * 10 + (this.beat ? 40 : 0)) * dt * 60;
    for (let i = 0; i < spawn && this.particles.length < 600; i++) {
      this.particles.push({ a: Math.random() * Math.PI * 2, d: Math.random() * 0.02, s: 0.12 + Math.random() * 0.3, hue: Math.random() * 70 });
    }
    const speed = 0.5 + this.level * 3 + this.pulse * 3;
    const glow = g.createRadialGradient(cx, cy, 0, cx, cy, m * 0.18 * (1 + this.bass));
    glow.addColorStop(0, `hsla(${hue},90%,70%,${0.35 + this.pulse * 0.3})`);
    glow.addColorStop(1, `hsla(${hue},90%,50%,0)`);
    g.fillStyle = glow;
    g.fillRect(0, 0, w, h);
    g.globalCompositeOperation = 'lighter';
    this.particles = this.particles.filter((p) => {
      p.d += p.s * dt * speed * (0.3 + p.d * 2);
      p.a += dt * 0.35 * (1 - Math.min(1, p.d));
      if (p.d > 0.8) return false;
      const x = cx + Math.cos(p.a) * p.d * m, y = cy + Math.sin(p.a) * p.d * m;
      const r = (0.0015 + p.d * 0.006) * m * (1 + this.pulse * 0.6);
      g.fillStyle = `hsla(${(hue + p.hue) % 360},90%,${70 + p.d * 30}%,${Math.min(1, p.d * 5)})`;
      g.beginPath();
      g.arc(x, y, r, 0, Math.PI * 2);
      g.fill();
      return true;
    });
  },

  /** Rings rushing towards you, each shaped by the sound at the moment it was sent. */
  draw_tunnel(g, w, h, dpr, { hue, dt }) {
    const cx = w / 2, cy = h / 2, m = Math.hypot(w, h) / 2;
    if (this.beat || this.t - this.lastRing > 0.15) {
      this.lastRing = this.t;
      this.rings.push({ age: 0, shape: Array.from(this.shown), spin: this.rot, hue: this.beat ? 40 : 0 });
    }
    const N = BANDS * 2;
    g.lineJoin = 'round';
    this.rings = this.rings.filter((r) => {
      r.age += dt * (1 + this.level * 1.5);
      const R = m * 0.03 * Math.exp(r.age * 2.2);
      if (R > m * 1.1) return false;
      const f = R / m;
      g.beginPath();
      for (let i = 0; i <= N; i++) {
        const j = i % N, d = Math.abs(j / N - 0.5) * 2;
        const v = r.shape[Math.min(BANDS - 1, Math.floor(d * (BANDS - 1)))];
        const a = (2 * Math.PI * j) / N + r.spin;
        const rr = R * (1 + v * 0.35);
        const x = cx + Math.cos(a) * rr, y = cy + Math.sin(a) * rr;
        if (i) g.lineTo(x, y); else g.moveTo(x, y);
      }
      g.lineWidth = (1 + f * 10) * dpr;
      g.strokeStyle = `hsla(${(hue + r.hue + f * 80) % 360},90%,65%,${Math.min(1, f * 4) * (1.1 - f)})`;
      g.stroke();
      return true;
    });
  },

  /** Layers of coloured light drifting like the northern lights, lifted by bass, mids and treble. */
  draw_aurora(g, w, h, dpr, { hue }) {
    g.globalCompositeOperation = 'lighter';
    const layers = 4, per = BANDS / layers, steps = 96;
    for (let k = 0; k < layers; k++) {
      let lv = 0;
      for (let i = 0; i < per; i++) lv += this.shown[k * per + i];
      lv /= per;
      const amp = h * (0.04 + lv * 0.2 + this.pulse * 0.03);
      const base = h * (0.38 + k * 0.1);
      const ys = [];
      for (let s = 0; s <= steps; s++) {
        const x = s / steps;
        ys.push(base + Math.sin(x * Math.PI * 2 * (1 + k * 0.5) + this.t * (0.6 + k * 0.3)) * amp
          + Math.sin(x * Math.PI * 2 * 3.1 + this.t * 1.3 + k) * amp * 0.4);
      }
      const hk = (hue + k * 35) % 360;
      const grad = g.createLinearGradient(0, base - amp, 0, base + h * 0.4);
      grad.addColorStop(0, `hsla(${hk},90%,65%,0.4)`);
      grad.addColorStop(1, `hsla(${hk},90%,40%,0)`);
      g.beginPath();
      ys.forEach((y, s) => (s ? g.lineTo((w * s) / steps, y) : g.moveTo(0, y)));
      g.lineTo(w, h);
      g.lineTo(0, h);
      g.closePath();
      g.fillStyle = grad;
      g.fill();
      g.beginPath();
      ys.forEach((y, s) => (s ? g.lineTo((w * s) / steps, y) : g.moveTo(0, y)));
      g.lineWidth = 2 * dpr;
      g.strokeStyle = `hsla(${hk},100%,80%,0.85)`;
      g.stroke();
    }
  },

  /** Rows of past sound lined up like mountain ridges, newest at the front. */
  draw_ridges(g, w, h, dpr, { accent }) {
    if (this.t - this.lastHist > 0.06 || !this.history.length) {
      this.lastHist = this.t;
      this.history.push(Array.from(this.shown));
      if (this.history.length > 28) this.history.shift();
    }
    const L = 28, P = 80;
    g.lineJoin = 'round';
    g.lineWidth = 2 * dpr;
    for (let j = 0; j < this.history.length; j++) {
      const row = this.history[j];
      const depth = (j + L - this.history.length) / (L - 1); // 0 far, 1 near
      const base = h * (0.14 + depth * 0.8), sx = 0.5 + depth * 0.5;
      const x0 = w * (1 - sx) / 2, span = w * sx;
      g.beginPath();
      g.moveTo(x0, base);
      for (let p = 0; p <= P; p++) {
        const q = p / P, d = Math.abs(q - 0.5) * 2;
        const v = row[Math.min(BANDS - 1, Math.floor(d * (BANDS - 1)))];
        const env = Math.pow(Math.sin(q * Math.PI), 1.5);
        g.lineTo(x0 + span * q, base - v * h * 0.3 * sx * env);
      }
      g.lineTo(x0 + span, base);
      g.fillStyle = '#08080c';
      g.fill();
      g.globalAlpha = 0.25 + depth * 0.75;
      g.strokeStyle = depth > 0.9 ? '#ffffff' : accent;
      g.stroke();
      g.globalAlpha = 1;
    }
  },
};
