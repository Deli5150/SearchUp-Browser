// Lighter 3D, for sites that have brought the app down. LEVEL: 2 none at all, 1 as light as can be, 0.5 just without the costliest smoothing.
(() => {
  const L = LEVEL, key = Symbol.for('searchup.gentle'); if (window[key]) return; Object.defineProperty(window, key, { value: L });
  const put = (o, n, get) => { try { Object.defineProperty(o, n, { get, configurable: true }) } catch {} };
  const C = HTMLCanvasElement.prototype, was = C.getContext, is3d = t => /^(experimental-)?webgl2?$|^webgpu$/.test(t);
  if (L >= 1) {
    // Drawing from a worker would go around all of this.
    try { delete C.transferControlToOffscreen } catch {}
    put(Navigator.prototype, 'gpu', () => undefined);
  }
  if (L === 2) {
    C.getContext = function (t, ...a) { return is3d(String(t)) ? null : was.call(this, t, ...a) };
    if (window.OffscreenCanvas) { const O = OffscreenCanvas.prototype, w = O.getContext; O.getContext = function (t, ...a) { return is3d(String(t)) ? null : w.call(this, t, ...a) } }
    return;
  }
  C.getContext = function (t, o, ...a) { return is3d(String(t)) ? was.call(this, t, { ...o, antialias: false, powerPreference: 'default' }, ...a) : was.call(this, t, o, ...a) };
  for (const G of [window.WebGLRenderingContext, window.WebGL2RenderingContext]) if (G) {
    const P = G.prototype, ask = P.getParameter, most = { 0x0D33: 4096, 0x84E8: 4096, 0x851C: 2048 };
    P.getParameter = function (n) { const v = ask.call(this, n); return n === 0x8D57 ? 0 : L === 1 && most[n] ? Math.min(v, most[n]) : v };
    const many = P.renderbufferStorageMultisample; if (many) P.renderbufferStorageMultisample = function (t, n, ...a) { return many.call(this, t, 0, ...a) };
  }
  if (L < 1) return;
  const real = Object.getOwnPropertyDescriptor(window, 'devicePixelRatio')?.get; if (real) put(window, 'devicePixelRatio', () => Math.min(1, real.call(window)));
  put(Navigator.prototype, 'deviceMemory', () => 2); put(Navigator.prototype, 'hardwareConcurrency', () => 4);
  // Games that keep a quality setting are told it is on low. What they have stored stays as it is.
  const read = Storage.prototype.getItem, first = { 'inkwave.settings': '{"quality":"low"}' }, names = ['quality', 'graphics', 'graphicsQuality'];
  Storage.prototype.getItem = function (k) {
    const v = read.call(this, k); if (v == null) return Object.hasOwn(first, k) ? first[k] : v;
    if (v[0] !== '{' || v.length > 20000 || !/quality|graphics/i.test(v)) return v;
    try { const o = JSON.parse(v); let hit = false; for (const n of names) if (/^(medium|high|very ?high|ultra|max)$/i.test(o[n])) { o[n] = 'low'; hit = true } return hit ? JSON.stringify(o) : v } catch { return v }
  };
})();
