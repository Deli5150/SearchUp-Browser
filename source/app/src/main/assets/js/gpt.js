// Stands in for Google's page ad kit, so pages that wait for it carry on without it.
(() => {
  const nil = new Proxy(function () {}, { get: (t, k) => k === 'then' ? undefined : k === Symbol.toPrimitive ? () => '' : k === Symbol.iterator ? function* () {} : /^get.*s$/i.test(String(k)) ? () => [] : nil, apply: () => nil, construct: () => nil });
  const old = window.googletag && window.googletag.cmd || []; const run = f => { try { f(); } catch (e) {} return 1; };
  window.googletag = new Proxy({ apiReady: true, pubadsReady: true, cmd: { push: (...l) => { l.forEach(run); return 1; } } }, { get: (t, k) => k in t ? t[k] : nil, set: (t, k, v) => { t[k] = v; return true; } });
  if (Array.isArray(old)) old.forEach(run);
})();
