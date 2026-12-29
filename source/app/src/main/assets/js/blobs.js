// Remembers the files a page makes itself, so they can still be saved after the page has let go of their address, and the names links give files.
(() => {
  const key = Symbol.for('searchup.files'); if (window[key]) return;
  const files = new Map(), names = new Map(), make = URL.createObjectURL, drop = URL.revokeObjectURL;
  URL.createObjectURL = function (o) { const u = make.apply(this, arguments); if (o instanceof Blob) files.set(u, o); return u };
  URL.revokeObjectURL = function (u) { if (files.has(u)) setTimeout(() => files.delete(u), 10000); return drop.apply(this, arguments) };
  const note = a => { try { if (a && a.hasAttribute('download') && a.href) { names.delete(a.href); names.set(a.href, a.getAttribute('download') || ''); if (names.size > 20) names.delete(names.keys().next().value) } } catch (e) {} };
  addEventListener('click', e => { const t = e.composedPath ? e.composedPath()[0] : e.target; note(t && t.closest && t.closest('a[download]')) }, true);
  // A link that was never put on the page is only heard of here.
  const A = HTMLAnchorElement.prototype, click = A.click, send = EventTarget.prototype.dispatchEvent;
  A.click = function () { note(this); return click.apply(this, arguments) };
  A.dispatchEvent = function (e) { if (e && e.type === 'click') note(this); return send.apply(this, arguments) };
  Object.defineProperty(window, key, { value: { file: u => files.get(u), name: u => names.get(u) } });
})()
