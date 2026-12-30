// Lighter 3D, for sites that have brought the app down. 2 none at all, 1 as light as can be, 0.5 just without the costliest smoothing, 0 as it is.
(() => {
  // A page inside another one goes by the site it is on.
  const all = LEVELS, host = (() => { try { const a = location.ancestorOrigins, o = a?.length ? a[a.length - 1] : location.origin; return new URL(o).hostname.replace(/^www\./, '') } catch { return '' } })();
  const L = Object.hasOwn(all, host) ? all[host] : all['*']; if (!L) return;
  const key = Symbol.for('searchup.gentle'); if (window[key]) return; Object.defineProperty(window, key, { value: L });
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
  careful();
  C.getContext = function (t, o, ...a) { return is3d(String(t)) ? was.call(this, t, { ...o, antialias: false, powerPreference: 'default' }, ...a) : was.call(this, t, o, ...a) };
  for (const G of [window.WebGLRenderingContext, window.WebGL2RenderingContext]) if (G) {
    const P = G.prototype, ask = P.getParameter, most = { 0x0D33: 4096, 0x84E8: 4096, 0x851C: 2048 };
    P.getParameter = function (n) { const v = ask.call(this, n); return n === 0x8D57 ? 0 : L === 1 && most[n] ? Math.min(v, most[n]) : v };
    const many = P.renderbufferStorageMultisample; if (many) P.renderbufferStorageMultisample = function (t, n, ...a) { return many.call(this, t, 0, ...a) };
  }
  if (L < 1) return;
  const real = Object.getOwnPropertyDescriptor(window, 'devicePixelRatio')?.get; if (real) put(window, 'devicePixelRatio', () => Math.min(1, real.call(window)));
  put(Navigator.prototype, 'deviceMemory', () => 2);
  // Games that keep a quality setting are told it is on low. What they have stored stays as it is.
  const read = Storage.prototype.getItem, first = { 'inkwave.settings': '{"quality":"low"}' }, names = ['quality', 'graphics', 'graphicsQuality'];
  Storage.prototype.getItem = function (k) {
    const v = read.call(this, k); if (v == null) return Object.hasOwn(first, k) ? first[k] : v;
    if (v[0] !== '{' || v.length > 20000 || !/quality|graphics/i.test(v)) return v;
    try { const o = JSON.parse(v); let hit = false; for (const n of names) if (/^(medium|high|very ?high|ultra|max)$/i.test(o[n])) { o[n] = 'low'; hit = true } return hit ? JSON.stringify(o) : v } catch { return v }
  };

  // Some graphics drivers fall over a shader, and the app falls with them. So on a site where that happened each one is tried out
  // elsewhere first, and the app answers which way of writing it works. Everywhere, the app is told which one is next: if it doesn't
  // live to hear about another, that was the one.
  function careful() {
    // SHADERS
    // Those that have been through all this before, and which way of writing them it was. They go straight on, and get ready in the background.
    // With a question mark, nothing has been drawn with it yet, so that is still watched.
    const sure = new Map('SURE'.split(',').filter(Boolean).map(x => x.split(':')));
    const X = XMLHttpRequest, open = X.prototype.open, send = X.prototype.send, at = /^http/.test(location.protocol) ? location.origin + '/searchup-3d-note?' : null;
    const tell = s => { if (at) try { const x = new X(); open.call(x, 'GET', at + encodeURIComponent(s), false); send.call(x); return x.status === 200 && x.responseText.length < 9 ? x.responseText : '' } catch {} return '' };
    let idle = 0; const rest = () => { clearTimeout(idle); idle = setTimeout(() => tell(''), 400) };
    const hash = s => { let a = 0x811c9dc5, b = 0x1234567; for (let i = 0; i < s.length; i++) { const c = s.charCodeAt(i); a = Math.imul(a ^ c, 0x01000193); b = Math.imul(b ^ c, 0x5bd1e995) ^ (b >>> 13) } return (a >>> 0).toString(36) + (b >>> 0).toString(36) };
    // The name can have a colour picked at random in it.
    const plain = s => s.replace(/^#define SHADER_NAME.*$/m, '');
    for (const G of [window.WebGLRenderingContext, window.WebGL2RenderingContext]) if (G) {
      const P = G.prototype, { shaderSource, compileShader, attachShader, detachShader, deleteShader, linkProgram, createShader, getShaderParameter, getShaderInfoLog, getProgramParameter, getExtension, getParameter, checkFramebufferStatus } = P;
      const src = new WeakMap(), late = new WeakSet(), parts = new WeakMap(), ids = new WeakMap(), fresh = new WeakSet(), using = new WeakMap(), met = new WeakSet(), due = new WeakMap(); let n = 0, hot = 0;
      // Asking the graphics chip would mean waiting for all it still has to do.
      const kind = new WeakMap(); P.createShader = function (t) { const s = createShader.call(this, t); if (s) kind.set(s, t); return s };
      P.shaderSource = function (s, t) { if (s) src.set(s, String(t)); return shaderSource.call(this, s, t) };
      // Put off until it is known what works. Until then it is said to be fine; if it isn't, the program it is for won't be either.
      P.compileShader = function (s) { if (s && src.has(s)) late.add(s); else compileShader.call(this, s) };
      P.getShaderParameter = function (s, k) { return s && k === 0x8B81 && late.has(s) ? true : getShaderParameter.call(this, s, k) };
      P.getShaderInfoLog = function (s) { return s && late.has(s) ? '' : getShaderInfoLog.call(this, s) };
      P.attachShader = function (p, s) { if (p && s) { if (!parts.has(p)) parts.set(p, new Map()); parts.get(p).set(s, (kind.get(s) ?? getShaderParameter.call(this, s, 0x8B4F)) === 0x8B31) } return attachShader.call(this, p, s) };
      // Shaders of its own, as the page may have let go of its by the time they are needed.
      const swap = (g, p, list, texts, wait) => {
        const own = texts.map((x, i) => { const r = createShader.call(g, i ? 0x8B30 : 0x8B31); shaderSource.call(g, r, x); compileShader.call(g, r); if (wait) getShaderParameter.call(g, r, 0x8B81); return r });
        for (const s of list) detachShader.call(g, p, s); for (const r of own) attachShader.call(g, p, r);
        linkProgram.call(g, p); if (wait) getProgramParameter.call(g, p, 0x8B82);
        for (const r of own) { detachShader.call(g, p, r); deleteShader.call(g, r) }
      };
      const name = (id, v, f) => `${id} ${++n} ${v.length},${f.length} ${/SHADER_TYPE (\S+)/.exec(f)?.[1] ?? ''} ${/SHADER_NAME (\S+)/.exec(f)?.[1] ?? ''}`;
      const settle = (g, p) => {
        const d = due.get(p); if (!d) return; due.delete(p);
        const { id, v, f, list } = d; let k = d.k ?? parseInt(tell('wait ' + id)); if (!(k >= 0)) k = 0;
        clearTimeout(idle); tell('link ' + ids.get(p) + ' v' + k); swap(g, p, list, (k ? shaders.versions(v, f)[k] : null) ?? [v, f], true);
        if (!fresh.has(p)) { fresh.add(p); hot++ } rest();
      };
      P.detachShader = function (p, s) { if (!due.has(p) && !ids.has(p)) { parts.get(p)?.delete(s); return detachShader.call(this, p, s) } settle(this, p); parts.get(p)?.delete(s) };
      P.linkProgram = function (p) {
        const list = [...parts.get(p) ?? []]; if (list.length !== 2) return linkProgram.call(this, p);
        const v = src.get(list.find(x => x[1])?.[0]) ?? '', f = src.get(list.find(x => !x[1])?.[0]) ?? '', id = hash(plain(v) + '\n' + plain(f)), been = ids.has(p) ? undefined : sure.get(id), way = parseInt(been);
        const other = way > 0 && shaders.versions(v, f)[way];
        if (way === 0 || other) {
          if (been.endsWith('?')) { ids.set(p, name(id, v, f)); fresh.add(p); hot++ } else if (other) ids.set(p, id);
          if (other) return swap(this, p, list.map(x => x[0]), other, false);
          for (const [s] of list) if (late.delete(s)) compileShader.call(this, s); return linkProgram.call(this, p);
        }
        if (!met.has(this)) { met.add(this); try { getExtension.call(this, 'WEBGL_debug_renderer_info'); tell('gpu ' + getParameter.call(this, 0x9246)) } catch {} }
        ids.set(p, name(id, v, f));
        const known = tell('ask ' + id); let k = parseInt(known);
        if (!(k >= 0)) { k = 0; if (L === 1 && known === '?') { tell('try ' + id + ' ' + v.length + ' ' + v + f); k = undefined } }
        due.set(p, { id, v, f, k, list: list.map(x => x[0]) }); if (L < 1) settle(this, p);
      };
      for (const c of ['getProgramParameter', 'getProgramInfoLog', 'getUniformLocation', 'getActiveUniform', 'getActiveAttrib', 'getAttribLocation', 'useProgram', 'validateProgram', 'getActiveUniforms', 'getUniformIndices', 'getUniformBlockIndex', 'getActiveUniformBlockParameter', 'getActiveUniformBlockName', 'uniformBlockBinding', 'getFragDataLocation', 'getTransformFeedbackVarying']) {
        const call = P[c]; if (call) P[c] = c === 'useProgram' ? function (p) { if (p) settle(this, p); using.set(this, p); return call.call(this, p) } : function (p, ...a) { if (p) settle(this, p); return call.call(this, p, ...a) };
      }
      // Drivers put off part of the work until something is drawn with it.
      for (const d of ['drawArrays', 'drawElements', 'drawArraysInstanced', 'drawElementsInstanced', 'drawRangeElements']) { const draw = P[d]; if (draw) P[d] = function (...a) {
        if (!hot) return draw.apply(this, a);
        const p = using.get(this); if (!p || !fresh.delete(p)) return draw.apply(this, a);
        hot--; clearTimeout(idle); tell('draw ' + ids.get(p)); draw.apply(this, a); checkFramebufferStatus.call(this, 0x8D40); rest();
      } }
    }
  }
})();
