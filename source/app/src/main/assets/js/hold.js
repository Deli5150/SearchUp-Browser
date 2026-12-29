// What picture or video is under a finger, when a site has laid something else over it. x and y run from 0 to 1.
function (x, y) {
  const v = window.visualViewport || { width: innerWidth, height: innerHeight, offsetLeft: 0, offsetTop: 0 };
  const px = v.offsetLeft + x * v.width, py = v.offsetTop + y * v.height;
  if (String(getSelection())) return null;
  const c = document.caretRangeFromPoint && document.caretRangeFromPoint(px, py);
  if (c && c.startContainer.nodeType === 3) { const r = document.createRange(); r.selectNodeContents(c.startContainer); for (const b of r.getClientRects()) if (px >= b.left && px <= b.right && py >= b.top && py <= b.bottom) return null }
  const under = (root, out, n) => { for (const e of root.elementsFromPoint(px, py)) { if (out.includes(e)) continue; if (e.shadowRoot && n < 6) under(e.shadowRoot, out, n + 1); out.push(e) } return out };
  let link = null;
  for (const e of under(document, [], 0).slice(0, 24)) {
    const a = e.closest('a[href]'); if (a && !link && /^http/.test(a.href)) link = a.href;
    const at = u => { try { return new URL(u, document.baseURI).href } catch (e) { return null } };
    if (e.tagName === 'VIDEO') { const s = e.currentSrc || e.src || (e.querySelector('source') || {}).src; return JSON.stringify({ video: s ? at(s) : '', link }) }
    if (e.tagName === 'IMG' && (e.currentSrc || e.src)) return JSON.stringify({ image: at(e.currentSrc || e.src), link });
    if (e === document.body || e === document.documentElement) break;
    const s = getComputedStyle(e), m = /url\("([^"]+)"\)/.exec(s.backgroundImage), b = e.getBoundingClientRect();
    if (m && b.width > 60 && b.height > 60) return JSON.stringify({ image: at(m[1]), link });
    // Whatever lies under something solid can't be seen, so it isn't what was meant.
    const solid = /^rgba?\(([^)]+)\)$/.exec(s.backgroundColor); if (solid) { const p = solid[1].split(/[ ,/]+/); if (p.length < 4 || +p[3] > 0.9) break }
  }
  return null;
}
