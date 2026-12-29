function (op, arg) {
  const all = [...document.querySelectorAll('video,audio')].filter(m => m.currentSrc);
  const m = all.find(x => !x.paused) || all.find(x => x.currentTime > 0.01) || all[0];
  if (!m) return;
  if (op === 'toggle') m.paused ? m.play() : m.pause();
  if (op === 'play' && m.paused) m.play().catch(() => {});
  // The web view restarts what it stopped for being out of sight. After the little window is closed, that is not wanted.
  if (op === 'hush') { m.pause(); document.addEventListener('visibilitychange', () => { const no = () => m.pause(); no(); m.addEventListener('play', no); setTimeout(() => m.removeEventListener('play', no), 700); }, { once: true }); }
  if (op === 'pause') all.forEach(x => x.pause());
  if (op === 'skip') m.currentTime += arg;
  if (op === 'rate') m.playbackRate = arg;
  // Full screen needs a real touch. Wait for the one the app is about to send, and keep it from the page's own handlers.
  if (op === 'full') {
    const kinds = ['touchstart', 'touchend', 'pointerdown', 'pointerup', 'mousedown', 'mouseup', 'click'];
    const v = m.tagName === 'VIDEO' ? m : all.find(x => x.tagName === 'VIDEO');
    if (!v) return;
    let sent = false;
    const on = e => {
      e.stopImmediatePropagation(); if (e.cancelable) e.preventDefault();
      if (e.type === 'touchend' || e.type === 'click') { kinds.forEach(k => k !== 'click' && removeEventListener(k, on, true)); setTimeout(off, 350); if (sent) return; sent = true; (v.requestFullscreen ? v.requestFullscreen() : Promise.reject()).catch(() => {}); }
    };
    const off = () => kinds.forEach(k => removeEventListener(k, on, true));
    kinds.forEach(k => addEventListener(k, on, { capture: true, passive: false }));
    setTimeout(off, 1200);
    const r = v.getBoundingClientRect(), mid = (a, b, max) => Math.min(max - 5, Math.max(5, (a + b) / 2)) / max;
    return JSON.stringify([mid(r.left, r.right, innerWidth), mid(r.top, r.bottom, innerHeight)]);
  }
}
