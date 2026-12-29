// Shows the page's video alone, edge to edge, for picture in picture, and puts everything back afterwards.
function (on) {
  if (window.__mb_float) { window.__mb_float.undo(); delete window.__mb_float; }
  if (!on) return;
  const find = r => [...r.querySelectorAll('*')].flatMap(e => e.tagName === 'VIDEO' ? [e] : e.shadowRoot ? find(e.shadowRoot) : []);
  const all = find(document).filter(v => v.readyState > 0);
  const size = v => { const r = v.getBoundingClientRect(); return r.width * r.height; };
  const v = all.filter(x => !x.paused).sort((a, b) => size(b) - size(a))[0] || all.sort((a, b) => size(b) - size(a))[0];
  if (!v) return;
  const undo = [], y = scrollY, x = scrollX;
  const put = (e, rules) => { const old = e.getAttribute('style'); undo.push(() => old === null ? e.removeAttribute('style') : e.setAttribute('style', old)); for (const k in rules) e.style.setProperty(k, rules[k], 'important'); };
  // Any of these on a parent would pin the video to that parent instead of the window.
  for (let e = v.assignedSlot || v.parentNode; e; e = e.assignedSlot || e.parentNode || e.host) {
    if (e instanceof ShadowRoot) { e = e.host; }
    if (!(e instanceof HTMLElement)) continue;
    put(e, { transform: 'none', filter: 'none', 'backdrop-filter': 'none', perspective: 'none', contain: 'none', 'container-type': 'normal', 'will-change': 'auto', 'clip-path': 'none', mask: 'none', overflow: 'visible', opacity: '1', 'content-visibility': 'visible', translate: 'none', scale: 'none', rotate: 'none', transition: 'none', animation: 'none', 'z-index': 'auto', visibility: 'hidden', ...(getComputedStyle(e).display === 'none' ? { display: 'block' } : {}) });
  }
  put(v, { position: 'fixed', inset: '0', left: '0', top: '0', width: '100%', height: '100%', 'max-width': 'none', 'max-height': 'none', 'min-width': '0', 'min-height': '0', margin: '0', padding: '0', border: '0', 'border-radius': '0', transform: 'none', 'object-fit': 'contain', background: '#000', visibility: 'visible', opacity: '1', 'z-index': '2147483647', transition: 'none', clip: 'auto', 'clip-path': 'none' });
  const sheet = new CSSStyleSheet(); sheet.replaceSync('html,body{background:#000!important}body *{visibility:hidden!important}::-webkit-scrollbar{display:none!important}');
  // Everything else goes dark. The video's own inline rule is as strong, so it is named here to win.
  v.setAttribute('data-mb-float', ''); undo.push(() => v.removeAttribute('data-mb-float'));
  sheet.insertRule('video[data-mb-float]{visibility:visible!important}', sheet.cssRules.length);
  document.adoptedStyleSheets = [...document.adoptedStyleSheets, sheet]; undo.push(() => { document.adoptedStyleSheets = document.adoptedStyleSheets.filter(s => s !== sheet); });
  const controls = v.controls; v.controls = false; undo.push(() => { v.controls = controls; });
  // Sites stop their video when they think they are out of sight. Here only the person decides that.
  let want = true; const quiet = e => e.stopImmediatePropagation(); const kinds = ['visibilitychange', 'webkitvisibilitychange', 'blur', 'pagehide', 'freeze', 'resize'];
  for (const k of kinds) { addEventListener(k, quiet, true); document.addEventListener(k, quiet, true); }
  undo.push(() => { for (const k of kinds) { removeEventListener(k, quiet, true); document.removeEventListener(k, quiet, true); } });
  // The page also goes on believing the window has its old size, or some players rearrange themselves, or stop, on seeing it shrink.
  for (const k of ['outerWidth', 'outerHeight']) { const n = window[k], d = Object.getOwnPropertyDescriptor(window, k); try { Object.defineProperty(window, k, { get: () => n, configurable: true }); undo.push(() => d ? Object.defineProperty(window, k, d) : delete window[k]); } catch (e) {} }
  const again = () => { if (want && !v.ended) setTimeout(() => { if (want && v.paused) v.play().catch(() => {}); }, 60); };
  v.addEventListener('pause', again); undo.push(() => { want = false; v.removeEventListener('pause', again); });
  // Players set their own size again whenever the window changes.
  const keep = new MutationObserver(() => { if (v.style.position !== 'fixed' || v.style.width !== '100%') { v.style.setProperty('position', 'fixed', 'important'); for (const k of ['width', 'height']) v.style.setProperty(k, '100%', 'important'); for (const k of ['left', 'top']) v.style.setProperty(k, '0', 'important'); } });
  keep.observe(v, { attributes: true, attributeFilter: ['style'] }); undo.push(() => keep.disconnect());
  if (v.paused) v.play().catch(() => {});
  const tool = { undo: () => { undo.reverse().forEach(f => { try { f(); } catch (e) {} }); scrollTo(x, y); dispatchEvent(new Event('resize')); }, playing: () => want && !v.ended, toggle: () => { want = v.paused; v.paused ? v.play().catch(() => {}) : v.pause(); return want ? 'playing' : 'paused'; } };
  Object.defineProperty(window, '__mb_float', { value: tool, configurable: true });
  return JSON.stringify([v.videoWidth, v.videoHeight]);
}
