// Answers for the Ad-Shield file, which would bring blocked ads back. Tells the page's starter that all is well, so it neither
// tries again nor covers the page with a request to allow ads.
(() => {
  const all = window.adshield = window.adshield || {}, queue = Array.isArray(all.cmd) ? all.cmd : [];
  all.isAdBlockerDetected = false;
  const run = f => { try { f(all); } catch (e) {} };
  all.cmd = { push: (...l) => { l.forEach(run); return 0; } };
  for (const n of Object.getOwnPropertyNames(window)) {
    let v; try { v = window[n]; if (!v || typeof v !== 'object' || Object.getPrototypeOf(v) !== null) continue; } catch (e) { continue; }
    v.ll = true;
    if (Array.isArray(v.rr)) v.rr.forEach(f => { try { f(); } catch (e) {} });
  }
  queue.forEach(run);
})();
