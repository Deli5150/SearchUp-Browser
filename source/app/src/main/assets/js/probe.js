// Periodic look at the page. Everything returned is untrusted page data.
function () {
  const media = [...document.querySelectorAll('video,audio')].filter(m => m.currentSrc && m.duration > 5 && !m.muted);
  const m = media.find(x => !x.paused) || media.find(x => x.currentTime > 0.01);
  const dirty = [...document.querySelectorAll('textarea,input')].some(i =>
    (i.tagName === 'TEXTAREA' || /^(text|email|tel|number|url)$/.test(i.type)) &&
    i.value.length > 2 && i.value !== i.defaultValue && !/search|^q$/i.test(i.name + i.id + i.getAttribute('role')) && i.offsetParent);
  const words = [...document.querySelectorAll('article p, main p, [role=main] p, #content p')].reduce((n, p) => n + p.textContent.length, 0);
  // A bar of the page's own along the bottom, such as a player or a row of tabs. It stays put while the rest scrolls.
  const W = innerWidth, H = innerHeight, root = document.documentElement;
  const up = e => e.assignedSlot || e.parentElement || (e.getRootNode().host || null);
  // The colour seen at [e]: everything it lies on, painted from the back to the front. Sites write colours in many ways, such as
  // oklch() or color(srgb …), and make some see-through. Painting them leaves it to the web engine to understand them all.
  const paint = new OffscreenCanvas(1, 1).getContext('2d', { willReadFrequently: true });
  const scheme = getComputedStyle(root).colorScheme, night = /dark/.test(scheme) && (!/light/.test(scheme) || matchMedia('(prefers-color-scheme: dark)').matches);
  const shade = e => {
    const css = e => getComputedStyle(e).backgroundColor, all = [];
    // Beside and below what a page has, its own colour goes on: that of the root, or the body's when the root has none.
    if ((!e || e === root) && document.body && /, 0\)$/.test(css(root))) e = document.body;
    for (; e; e = up(e)) all.push(css(e));
    for (const c of [night ? '#121212' : '#fff', ...all.reverse()]) { paint.fillStyle = c; paint.fillRect(0, 0, 1, 1); }
    const [r, g, b] = paint.getImageData(0, 0, 1, 1).data; return `rgb(${r}, ${g}, ${b})`;
  };
  const bg = shade(document.elementFromPoint(W / 2, 2));
  // Everything at a point, from the top down, also inside a page's own components.
  const stack = (x, y, from = document, seen = new Set()) => from.elementsFromPoint(x, y).flatMap(e => seen.has(e) ? [] : seen.add(e) && e.shadowRoot ? [...stack(x, y, e.shadowRoot, seen), e] : [e]);
  const wide = r => r.width >= W * 0.45 && r.height >= 28 && r.height <= H * 0.4;
  const still = [document.body, root].some(e => e && /hidden|clip/.test(getComputedStyle(e).overflowY)) || document.scrollingElement.scrollHeight <= H + 4;
  // The bar [e] is part of, 'loose' for something small that floats by itself, or null for a piece of the page.
  const bar = e => {
    let found = null;
    for (; e && e !== document.body && e !== root; e = up(e)) {
      const r = e.getBoundingClientRect(), s = getComputedStyle(e);
      if (wide(r)) found = e;
      if (/fixed|sticky/.test(s.position)) return found || (r.height <= H * 0.4 ? 'loose' : null);
      if (/auto|scroll/.test(s.overflowY) && e.scrollHeight > e.clientHeight + 4) return null;
    }
    // Pages laid out like an app don't scroll as a whole, so whatever is down there stays there.
    return still ? found : null;
  };
  const at = (x, y) => { for (const e of stack(x, y)) { const b = bar(e); if (b !== 'loose') return b; } return null; };
  let foot = null;
  look: for (const y of [6, 24, 42, 60, 78]) for (const x of [0.5, 0.2, 0.8]) if (foot = at(W * x, H - y)) break look;
  // A row of tabs that slides out of sight while scrolling comes back, so its place is kept.
  const key = Symbol.for('foot'), was = window[key], had = was && was.bar.deref();
  let gone = false;
  if (!foot && had && had.isConnected) {
    const r = had.getBoundingClientRect();
    if (wide(r) && r.height <= 100 && r.top >= H - r.height && r.top < H + 200 && had.querySelectorAll('a,button,[role=button],[role=tab]').length >= 3) { foot = had; gone = true; }
  }
  // The colour under the buttons runs on from the page's bottom corner, and not from a round button or a bubble that floats there.
  let under = shade(foot ? stack(4, H - 3).find(e => bar(e) !== 'loose') : document.elementFromPoint(W / 2, H - 50));
  // Its colour is kept as well, or it would change every time the bar comes and goes.
  if (gone) under = was.under; else if (foot) window[key] = { bar: new WeakRef(foot), under };
  const canvas = [...document.querySelectorAll('canvas')].some(c => { const r = c.getBoundingClientRect(); return r.width >= W * 0.7 && r.height >= H * 0.6; });
  const icon = [...document.querySelectorAll('link[rel~="icon"],link[rel="apple-touch-icon"]')].pop();
  return JSON.stringify({
    media: m ? { playing: !m.paused, rate: m.playbackRate, video: m.tagName === 'VIDEO' } : null,
    dirty, article: words > 1200, bg, icon: icon ? icon.href : null, lang: document.documentElement.lang || '',
    under, foot: !!foot, canvas, file: !/html|xml$/.test(document.contentType)
  });
}
