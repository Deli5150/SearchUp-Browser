// A video without a cover of its own shows its first frame until it is played, instead of an empty box.
(() => {
  const key = Symbol.for('searchup.still'); if (window[key]) return; Object.defineProperty(window, key, { value: true });
  // Small enough that the rest of the app, which counts from 0.01, still takes the video for one that was never played.
  const AT = 0.001, ours = new WeakSet();
  const bare = v => v instanceof HTMLVideoElement && v.isConnected && !v.getAttribute('poster') && !v.autoplay && v.paused && !v.srcObject;
  const show = v => {
    if (!bare(v) || ours.has(v) || v.seeking || v.currentTime !== 0 || v.readyState < 1 || !isFinite(v.duration) || v.duration < 0.1) return;
    // A player that feeds the video by hand has to have put the start in first, or this would wait for it for ever.
    if (/^blob:/.test(v.currentSrc) && !(v.buffered.length && v.buffered.start(0) <= AT)) return;
    ours.add(v); v.currentTime = AT;
  };
  // The page's own code goes first: it may be about to play the video, or to go on where it was left.
  const ready = e => { const v = e.target; if (bare(v)) setTimeout(show, 60, v) };
  // The page never asked for this little jump, so it doesn't hear of it.
  const quiet = e => {
    const v = e.target; if (!ours.has(v)) return;
    if (Math.abs(v.currentTime - AT) > 0.0005 || !v.paused) { ours.delete(v); return }
    e.stopImmediatePropagation(); if (e.type === 'seeked') setTimeout(() => ours.delete(v), 300);
  };
  // Some pages load nothing before the video is played. Once it can be seen, just enough for the first frame is fetched, unless data is being saved.
  const seen = 'IntersectionObserver' in window && new IntersectionObserver(all => { for (const s of all) if (s.isIntersecting) { seen.unobserve(s.target); if (bare(s.target) && s.target.readyState === 0) s.target.preload = 'metadata' } });
  const idle = e => { const v = e.target; if (seen && bare(v) && v.readyState === 0 && v.preload === 'none' && !(navigator.connection && navigator.connection.saveData)) seen.observe(v) };
  const listen = on => {
    for (const k of ['loadedmetadata', 'loadeddata']) on.addEventListener(k, ready, true);
    for (const k of ['seeking', 'seeked', 'timeupdate']) on.addEventListener(k, quiet, true);
    on.addEventListener('suspend', idle, true);
  };
  listen(window);
  // What happens to a video inside a component isn't heard outside it.
  const attach = Element.prototype.attachShadow;
  Element.prototype.attachShadow = function () { const root = attach.apply(this, arguments); listen(root); return root };
})()
