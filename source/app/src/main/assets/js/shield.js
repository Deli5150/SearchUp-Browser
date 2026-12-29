// Runs before anything else on a page. Hides ad boxes and carries out the small scripts named by the filter lists.
// All of these are written here; the lists only choose one and give it plain values, which are never run as code.
function (cfg) {
  if (location.hostname !== cfg.host || window.__mb_shield) return;
  const hide = (n, v) => Object.defineProperty(window, n, { value: v, configurable: true, writable: true });
  hide('__mb_shield', 1);

  const top = self === self.top;
  if (top && cfg.css) {
    const s = new CSSStyleSheet(); s.replaceSync(cfg.css); hide('__mb_ads', s);
    const put = () => { try { if (!document.adoptedStyleSheets.includes(s)) document.adoptedStyleSheets = [...document.adoptedStyleSheets, s]; } catch (e) {} };
    put(); hide('__mb_dress', put); document.addEventListener('DOMContentLoaded', put); addEventListener('load', put);
  }

  const esc = s => s.replace(/[.*+?^${}()|[\]\\]/g, '\\$&');
  const rx = s => { if (!s) return /^/; const m = /^\/(.+)\/([gimsu]*)$/.exec(s); try { return m ? new RegExp(m[1], m[2].replace('g', '')) : new RegExp(esc(s)); } catch (e) { return /(?!)/; } };
  // A leading ! turns the test around.
  const test = s => { const no = !!s && s[0] === '!'; const r = rx(no ? s.slice(1) : s); return x => r.test(x) !== no; };
  const src = f => { try { return typeof f === 'function' ? Function.prototype.toString.call(f) : String(f); } catch (e) { return ''; } };
  const ready = f => document.readyState === 'loading' ? document.addEventListener('DOMContentLoaded', f, { once: true }) : f();
  const watch = f => ready(() => { f(); let t = 0; new MutationObserver(() => { if (!t) t = setTimeout(() => { t = 0; f(); }, 120); }).observe(document.documentElement, { childList: true, subtree: true }); });
  const noop = function () {};
  const secret = Math.random().toString(36).slice(2);
  const stop = () => { throw new ReferenceError(secret); };
  addEventListener('error', e => { if (e.message && e.message.includes(secret)) { e.preventDefault(); e.stopImmediatePropagation(); } }, true);
  const values = { undefined: undefined, false: false, true: true, null: null, '': '', noopFunc: noop, trueFunc: () => true, falseFunc: () => false, throwFunc: () => { throw ''; }, noopPromiseResolve: () => Promise.resolve(new Response()), noopPromiseReject: () => Promise.reject(), noopCallbackFunc: () => noop, noopArray: [], noopObj: {}, emptyArr: [], emptyObj: {}, '[]': [], '{}': {}, yes: 'yes', no: 'no' };
  const value = v => v in values ? values[v] : /^-?\d+(\.\d+)?$/.test(v) ? +v : v;

  // Follows a.b.c, waiting for parts the page hasn't made yet, and calls f(owner, last name).
  const reach = (path, f) => {
    const go = (o, keys) => {
      const k = keys[0]; if (keys.length === 1) return f(o, k);
      let now = o[k]; if (now instanceof Object) return go(now, keys.slice(1));
      const d = Object.getOwnPropertyDescriptor(o, k); if (d && !d.configurable) return;
      Object.defineProperty(o, k, { configurable: true, enumerable: true, get: () => now, set: v => { now = v; if (v instanceof Object) try { go(v, keys.slice(1)); } catch (e) {} } });
    };
    go(window, path.replace(/^window\./, '').split('.'));
  };

  // Removes what a path such as "a.[].b" or "a.*.b" points at.
  const has = (o, p) => { let hit = false; walk(o, p.split('.'), () => { hit = true; }); return hit; };
  const walk = (o, keys, f) => {
    if (!(o instanceof Object)) return;
    const k = keys[0];
    if (k === '[]' || k === '*' || k === '{}') { for (const x of Object.keys(o)) keys.length === 1 ? f(o, x) : walk(o[x], keys.slice(1), f); return; }
    if (k === '[-]') { if (Array.isArray(o)) for (let i = o.length - 1; i >= 0; i--) { let hit = false; walk(o[i], keys.slice(1), () => { hit = true; }); if (hit) o.splice(i, 1); } return; }
    if (!Object.prototype.hasOwnProperty.call(o, k)) return;
    keys.length === 1 ? f(o, k) : walk(o[k], keys.slice(1), f);
  };
  const prune = (o, cut, need) => {
    try {
      if (need && !need.split(/ +/).every(p => has(o, p))) return o;
      for (const p of (cut || '').split(/ +/)) if (p) walk(o, p.split('.'), (x, k) => { delete x[k]; });
    } catch (e) {}
    return o;
  };

  // One wrapper each for fetch, XHR and JSON, shared by every rule that needs it.
  const swaps = []; const parses = [];
  const edit = (url, text) => { for (const s of swaps) if (s.on(url)) try { text = s.f(text); } catch (e) {} return text; };
  const addSwap = (on, f) => {
    if (!swaps.length) {
      const real = window.fetch;
      if (real) window.fetch = new Proxy(real, { apply(t, me, a) {
        const u = String(a[0] && a[0].url || a[0]); const go = Reflect.apply(t, me, a);
        if (!swaps.some(s => s.on(u))) return go;
        return go.then(r => r.clone().text().then(x => { const y = edit(u, x); if (y === x) return r; const n = new Response(y, { status: r.status, statusText: r.statusText, headers: r.headers }); Object.defineProperties(n, { url: { value: r.url }, type: { value: r.type }, ok: { value: r.ok } }); return n; }, () => r));
      } });
      const P = XMLHttpRequest.prototype, urls = new WeakMap(), done = new WeakMap(), open = P.open;
      P.open = function (m, u) { urls.set(this, String(u)); done.delete(this); return open.apply(this, arguments); };
      for (const k of ['responseText', 'response']) {
        const d = Object.getOwnPropertyDescriptor(P, k);
        Object.defineProperty(P, k, { ...d, get() {
          const v = d.get.call(this); const u = urls.get(this);
          if (this.readyState !== 4 || !u || !swaps.some(s => s.on(u))) return v;
          let c = done.get(this); if (!c) done.set(this, c = {});
          if (k in c) return c[k];
          if (typeof v === 'string') c[k] = edit(u, v); else if (v && this.responseType === 'json') { try { c[k] = JSON.parse(edit(u, JSON.stringify(v))); } catch (e) { c[k] = v; } } else c[k] = v;
          return c[k];
        } });
      }
    }
    swaps.push({ on, f });
  };
  const jsonSwap = f => t => { if (!/^\s*[[{]/.test(t)) return t; const o = JSON.parse(t); return JSON.stringify(f(o)); };
  const onParse = f => {
    if (!parses.length) {
      const fix = o => { for (const p of parses) o = p(o); return o; };
      JSON.parse = new Proxy(JSON.parse, { apply: (t, me, a) => { const o = Reflect.apply(t, me, a); return o instanceof Object ? fix(o) : o; } });
      Response.prototype.json = new Proxy(Response.prototype.json, { apply: (t, me, a) => Reflect.apply(t, me, a).then(o => o instanceof Object ? fix(o) : o) });
    }
    parses.push(f);
  };
  const timer = (name, on) => { window[name] = new Proxy(window[name], { apply(t, me, a) { try { on(a); } catch (e) {} return Reflect.apply(t, me, a); } }); };
  // "url:x method:y" or just part of the address.
  const wants = s => { if (!s) return () => true; const bits = s.split(/ +(?=\w+:)/).map(b => { const m = /^(url|method|body|mode):(.+)$/.exec(b); return m ? [m[1], test(m[2])] : ['url', test(b)]; }); return r => bits.every(([k, t]) => t(String(r[k] || ''))); };
  const noTimer = name => (match, delay) => { const t = test(match), no = delay && delay[0] === '!', d = delay ? +delay.replace('!', '') : NaN; if (!match && !delay) return; timer(name, a => { if (t(src(a[0])) && (isNaN(d) || (+a[1] === d) !== no)) a[0] = noop; }); };
  const fastTimer = name => (match, delay, boost) => { const t = test(match), d = delay === '*' ? null : +(delay || 1000), k = Math.min(50, Math.max(0.001, +(boost || 0.05))); timer(name, a => { if ((d === null || +a[1] === d) && t(src(a[0]))) a[1] = a[1] * k; }); };
  const setItem = store => (k, v) => { const ok = { emptyArr: '[]', emptyObj: '{}', undefined: 'undefined', '$currentDate$': Date(), '$now$': String(Date.now()) }; if (v === '$remove$') window[store].removeItem(k); else window[store].setItem(k, v in ok ? ok[v] : v); };
  const attrs = f => (names, sel) => { const l = names.split(/\s*\|\s*/), s = sel || l.map(n => f === 'class' ? '.' + CSS.escape(n) : `[${n}]`).join(','); watch(() => { for (const e of document.querySelectorAll(s)) for (const n of l) f === 'class' ? e.classList.remove(n) : e.removeAttribute(n); }); };
  const text = (tag, match, swap) => { // What it wrote itself comes past again. Taking that for new text would go on forever, as it often still matches.
    const t = test(match), wrote = new WeakMap(), fix = n => { if (n.nodeName.toLowerCase() !== tag.toLowerCase()) return; const x = n.textContent; if (!x || wrote.get(n) === x || !t(x)) return; const y = swap ? swap(x) : ''; wrote.set(n, y); if (y !== x) n.textContent = y; }; const m = new MutationObserver(l => { for (const r of l) for (const n of r.addedNodes) { fix(n.nodeType === 3 && n.parentNode ? n.parentNode : n); } }); m.observe(document, { childList: true, subtree: true }); addEventListener('load', () => setTimeout(() => m.disconnect(), 3000)); };
  const replacer = (a, b) => { const m = /^\/(.+)\/([gimsu]*)$/.exec(a); const r = m ? new RegExp(m[1], m[2]) : new RegExp(esc(a), 'g'); return t => t.replace(r, b || ''); };

  const S = {
    'set-constant': (path, v) => { const x = value(v); reach(path, (o, k) => { const d = Object.getOwnPropertyDescriptor(o, k); if (d && !d.configurable) { if (d.writable) o[k] = x; return; } Object.defineProperty(o, k, { configurable: true, enumerable: true, get: () => x, set: noop }); }); },
    'abort-on-property-read': path => reach(path, (o, k) => Object.defineProperty(o, k, { configurable: true, get: stop, set: noop })),
    'abort-on-property-write': path => reach(path, (o, k) => { delete o[k]; Object.defineProperty(o, k, { configurable: true, set: stop }); }),
    'abort-current-script': (path, match, file) => { const t = test(match), u = file ? test(file) : null; reach(path, (o, k) => {
      const d = Object.getOwnPropertyDescriptor(o, k); let v = o[k];
      const check = () => { const e = document.currentScript; if (e instanceof HTMLScriptElement && (u ? u(e.src) : true) && t(e.textContent || (u ? e.src : ''))) stop(); };
      if (d && !d.configurable) return;
      Object.defineProperty(o, k, { configurable: true, get() { check(); return d && d.get ? d.get.call(this) : v; }, set(x) { check(); if (d && d.set) d.set.call(this, x); else v = x; } });
    }); },
    'addEventListener-defuser': (type, match) => { const a = test(type), b = test(match); const P = EventTarget.prototype, real = P.addEventListener; P.addEventListener = new Proxy(real, { apply(t, me, x) { let no = false; try { no = a(String(x[0])) && b(x[1] && x[1].handleEvent ? src(x[1].handleEvent) : src(x[1])); } catch (e) {} if (!no) return Reflect.apply(t, me, x); } }); },
    'no-setTimeout-if': noTimer('setTimeout'), 'no-setInterval-if': noTimer('setInterval'), 'no-requestAnimationFrame-if': m => noTimer('requestAnimationFrame')(m),
    'adjust-setTimeout': fastTimer('setTimeout'), 'adjust-setInterval': fastTimer('setInterval'),
    'json-prune': (cut, need) => onParse(o => prune(o, cut, need)),
    'json-prune-fetch-response': (cut, need, ...o) => { const i = o.indexOf('propsToMatch'); const w = wants(i < 0 ? '' : o[i + 1]); addSwap(u => w({ url: u }), jsonSwap(x => prune(x, cut, need))); },
    'trusted-replace-xhr-response': (a, b, w) => { const m = wants(w); if (a) addSwap(u => m({ url: u }), replacer(a, b)); },
    'prevent-fetch': (m, body) => { const w = wants(m); const kinds = { emptyObj: '{}', emptyArr: '[]' }; window.fetch = new Proxy(window.fetch, { apply(t, me, a) { try { const r = a[0] instanceof Request ? a[0] : { url: String(a[0]) }, o = a[1] || {}; if (w({ url: r.url, method: o.method || r.method || 'GET', body: o.body, mode: o.mode || r.mode })) return Promise.resolve(new Response(kinds[body] || '', { status: 200 })); } catch (e) {} return Reflect.apply(t, me, a); } }); },
    'no-xhr-if': m => { const w = wants(m), P = XMLHttpRequest.prototype, open = P.open, send = P.send, no = new WeakSet(); P.open = function (method, url) { if (w({ url: String(url), method })) no.add(this); else no.delete(this); return open.apply(this, arguments); }; P.send = function () { if (!no.has(this)) return send.apply(this, arguments); Object.defineProperties(this, { readyState: { value: 4 }, status: { value: 200 }, statusText: { value: 'OK' }, responseText: { value: '' }, response: { value: '' }, responseURL: { value: '' } }); setTimeout(() => { for (const e of ['readystatechange', 'load', 'loadend']) this.dispatchEvent(new Event(e)); }, 1); }; },
    'no-window-open-if': (m, d, like) => { const t = /^[01]?$/.test(m || '') ? () => true : test(m); window.open = new Proxy(window.open, { apply(f, me, a) { return t(a.join(' ')) ? (like === 'obj' ? {} : null) : Reflect.apply(f, me, a); } }); },
    'remove-attr': attrs('attr'), 'remove-class': attrs('class'),
    'remove-node-text': (tag, m) => text(tag, m), 'replace-node-text': (tag, a, b) => text(tag, a, replacer(a, b)),
    'set-attr': (sel, k, v) => watch(() => { for (const e of document.querySelectorAll(sel)) if (e.getAttribute(k) !== v && !/^on|src|href/i.test(k)) e.setAttribute(k, v || ''); }),
    'noeval': () => { window.eval = new Proxy(eval, { apply: noop }); }, 'noeval-if': m => { const t = test(m); window.eval = new Proxy(eval, { apply(f, me, a) { return t(String(a[0])) ? undefined : Reflect.apply(f, me, a); } }); },
    'nowebrtc': () => { for (const k of ['RTCPeerConnection', 'webkitRTCPeerConnection']) if (window[k]) window[k] = class { close() {} createDataChannel() {} createOffer() {} setRemoteDescription() {} }; },
    'set-cookie': (k, v, path) => { if (/^(true|false|yes|no|y|n|ok|on|off|accept(ed)?|reject(ed)?|allow(ed)?|deny|denied|necessary|essential|required|hide|hidden|closed|dismissed|\d{1,5})$/i.test(v)) document.cookie = `${k}=${v}; path=${path || '/'}`; },
    'set-local-storage-item': setItem('localStorage'), 'set-session-storage-item': setItem('sessionStorage'),
    'cookie-remover': m => { const t = test(m), go = () => { for (const c of document.cookie.split(';')) { const k = c.split('=')[0].trim(); if (k && t(k)) for (const d of ['', '; domain=' + location.hostname, '; domain=.' + location.hostname.replace(/^www\./, '')]) document.cookie = `${k}=; max-age=0; path=/${d}`; } }; go(); addEventListener('beforeunload', go); },
    'prevent-refresh': () => ready(() => document.querySelectorAll('meta[http-equiv="refresh" i]').forEach(e => e.remove())),
    'disable-newtab-links': () => document.addEventListener('click', e => { const a = e.target.closest && e.target.closest('a[target="_blank"]'); if (a) e.preventDefault(); }, true),
  };
  const same = { 'set': 'set-constant', 'trusted-set-constant': 'set-constant', 'trusted-set': 'set-constant', 'aopr': 'abort-on-property-read', 'aopw': 'abort-on-property-write', 'acs': 'abort-current-script', 'acis': 'abort-current-script', 'abort-current-inline-script': 'abort-current-script', 'aeld': 'addEventListener-defuser', 'prevent-addEventListener': 'addEventListener-defuser',
    'nostif': 'no-setTimeout-if', 'prevent-setTimeout': 'no-setTimeout-if', 'nosiif': 'no-setInterval-if', 'prevent-setInterval': 'no-setInterval-if', 'norafif': 'no-requestAnimationFrame-if', 'nano-stb': 'adjust-setTimeout', 'nano-setTimeout-booster': 'adjust-setTimeout', 'nano-sib': 'adjust-setInterval', 'nano-setInterval-booster': 'adjust-setInterval',
    'json-prune-xhr-response': 'json-prune-fetch-response', 'trusted-replace-fetch-response': 'trusted-replace-xhr-response', 'trusted-rpfr': 'trusted-replace-xhr-response', 'no-fetch-if': 'prevent-fetch', 'trusted-prevent-fetch': 'prevent-fetch', 'prevent-xhr': 'no-xhr-if', 'trusted-prevent-xhr': 'no-xhr-if', 'nowoif': 'no-window-open-if', 'window.open-defuser': 'no-window-open-if', 'prevent-window-open': 'no-window-open-if',
    'ra': 'remove-attr', 'rc': 'remove-class', 'rmnt': 'remove-node-text', 'rpnt': 'replace-node-text', 'trusted-rpnt': 'replace-node-text', 'trusted-replace-node-text': 'replace-node-text', 'refresh-defuser': 'prevent-refresh', 'remove-cookie': 'cookie-remover', 'trusted-set-cookie': 'set-cookie', 'trusted-set-local-storage-item': 'set-local-storage-item', 'prevent-eval-if': 'noeval-if' };
  for (const [name, ...args] of cfg.scripts) { const f = S[same[name] || name]; if (f) try { f(...args); } catch (e) {} }

  // Ad-Shield brings blocked ads back, and covers pages with a demand when it can't. Its starters are emptied before they run;
  // the ones built into a larger script are met by adshield.js instead.
  if (top && !cfg.soft && !/(^|\.)(html-load|error-report)\.com$/.test(location.hostname)) {
    const theirs = /^https:\/\/([\w-]+\.)*(html-load\.(com|cc)|content-loader\.com|css-load\.com|img-load\.com|error-report\.com)\//;
    const check = e => {
      if (e.src) { if (theirs.test(e.src) && (e.hasAttribute('onload') || e.hasAttribute('onerror'))) { e.removeAttribute('onload'); e.removeAttribute('onerror'); e.textContent = ''; } return; }
      // The scrambled kind names nobody, but always opens the same way.
      const t = e.textContent; if (t.length > 300 && t.length < 60000 && (/html-load\.com|error-report\.com/.test(t) && /^\s*(\/\*[^]*?\*\/\s*)?[!(]/.test(t) || /^\s*\(\(\) ?=> ?\{(var|let|const) (\w,)+\w=\(\w,\w,\w\)=>\{for\(\w=\w\|\|\w\.length/.test(t))) { e.textContent = ''; e.type = 'text/plain'; }
    };
    const m = new MutationObserver(l => { for (const r of l) for (const n of r.addedNodes) { if (n.nodeName === 'SCRIPT') check(n); else if (n.nodeType === 3 && r.target.nodeName === 'SCRIPT') check(r.target); else if (n.querySelectorAll) n.querySelectorAll('script').forEach(check); } });
    m.observe(document, { childList: true, subtree: true }); setTimeout(() => m.disconnect(), 20000);
  }

  // YouTube sends its ads inside the same answers as the videos, so they are taken out before the player reads them.
  if (/(^|\.)youtube(-nocookie|kids)?\.com$/.test(location.hostname)) {
    const gone = new Set(['adPlacements', 'adSlots', 'playerAds', 'adBreakHeartbeatParams']);
    const slot = x => x && typeof x === 'object' && (x.adSlotRenderer || x.promotedSparklesWebRenderer || x.promotedVideoRenderer || x.compactPromotedVideoRenderer || x.statementBannerRenderer || x.searchPyvRenderer
      || x.richItemRenderer && x.richItemRenderer.content && x.richItemRenderer.content.adSlotRenderer
      || x.command && x.command.reelWatchEndpoint && x.command.reelWatchEndpoint.adClientParams && x.command.reelWatchEndpoint.adClientParams.isAd);
    const clean = o => {
      const todo = [o]; let n = 0;
      while (todo.length && n++ < 200000) {
        const x = todo.pop();
        if (Array.isArray(x)) { for (let i = x.length - 1; i >= 0; i--) if (slot(x[i])) x.splice(i, 1); else if (x[i] && typeof x[i] === 'object') todo.push(x[i]); }
        else for (const k in x) if (gone.has(k)) delete x[k]; else if (x[k] && typeof x[k] === 'object') todo.push(x[k]);
      }
      return o;
    };
    const tidy = o => { try { if (o.playerResponse || o.playabilityStatus || o.contents || o.onResponseReceivedActions || o.onResponseReceivedEndpoints || o.onResponseReceivedCommands || o.entries || Array.isArray(o)) clean(o); } catch (e) {} return o; };
    onParse(tidy);
    for (const k of ['ytInitialPlayerResponse', 'ytInitialData', 'ytInitialReelWatchSequenceResponse']) { let v; try { Object.defineProperty(window, k, { configurable: true, enumerable: true, get: () => v, set: x => { v = x instanceof Object ? tidy(x) : x; } }); } catch (e) {} }
    // Whatever still gets through is run to its end.
    setInterval(() => { const p = document.querySelector('.ad-showing video'); if (p && p.duration > 0 && p.currentTime < p.duration - 0.2) p.currentTime = p.duration; const b = document.querySelector('.ytp-ad-skip-button, .ytp-ad-skip-button-modern, .ytp-skip-ad-button'); if (b) b.click(); }, 400);
  }

  // Rules that need more than a selector: "div:has-text(Sponsored):upward(2)".
  if (top && cfg.steps.length) {
    const read = s => {
      const out = []; let css = '', i = 0;
      while (i < s.length) {
        const m = /^:(has-text|upward|nth-ancestor|min-text-length|remove|style|remove-attr|remove-class|matches-css|matches-path|xpath|matches-attr|matches|others|watch-attr|if|if-not|-abp-properties|shadow|matches-css-before|matches-css-after|matches-media)\(/.exec(s.slice(i));
        if (!m) { if (out.length) { return null; } css += s[i++]; continue; }
        let d = 1, j = i + m[0].length; const a = j; while (j < s.length && d) { if (s[j] === '\\') j++; else if (s[j] === '(') d++; else if (s[j] === ')') d--; j++; }
        out.push([m[1], s.slice(a, j - 1)]); i = j;
      }
      return out.every(([k]) => /^(has-text|upward|nth-ancestor|min-text-length|remove|matches-path|remove-attr|remove-class)$/.test(k)) ? [css.trim() || '*', out] : null;
    };
    const rules = cfg.steps.map(read).filter(Boolean);
    const strict = x => x.replace(/^["']|["']$/g, '');
    const run = () => { for (const [css, ops] of rules) try {
      let l = [...document.querySelectorAll(css)]; let act = e => e.style.setProperty('display', 'none', 'important');
      for (const [k, a] of ops) {
        if (k === 'has-text') { const t = test(strict(a)); l = l.filter(e => t(e.textContent)); }
        else if (k === 'min-text-length') l = l.filter(e => e.textContent.length >= +a);
        else if (k === 'matches-path') { const t = test(a); if (!t(location.pathname + location.search)) l = []; }
        else if (k === 'upward' || k === 'nth-ancestor') l = l.map(e => { if (/^\d+$/.test(a)) { for (let i = 0; i < +a && e; i++) e = e.parentElement; return e; } return e.parentElement && e.parentElement.closest(a); }).filter(Boolean);
        else if (k === 'remove') act = e => e.remove();
        else if (k === 'remove-attr') act = e => e.removeAttribute(a);
        else if (k === 'remove-class') act = e => e.classList.remove(a);
      }
      for (const e of l) if (e !== document.body && e !== document.documentElement) act(e);
    } catch (e) {} };
    if (rules.length) watch(run);
  }
}
