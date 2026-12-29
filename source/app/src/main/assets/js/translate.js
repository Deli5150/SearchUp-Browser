// Works paragraph by paragraph and writes back into the same text nodes, so links and layout survive. Originals are kept for "show original".
// take: untranslated text around the screen. put: write translations back. restore: undo everything.
function (op, data) {
  const K = '__mb_tr';
  let s = window[K];
  if (!s) Object.defineProperty(window, K, { value: s = { seen: new Map(), wait: [], n: 0 }, configurable: true });
  if (op === 'sample') return document.body.innerText.replace(/\s+/g, ' ').slice(0, 1500);
  if (op === 'restore') {
    for (const [n, o] of s.seen) if (n.data === o.now) n.data = o.was;
    s.seen.clear(); s.wait = []; return '';
  }
  if (op === 'put') {
    data.forEach(([i, texts]) => {
      const g = s.wait[i];
      // The page may have changed this paragraph while it was being translated.
      if (!g || g.some(w => w.n.data !== w.cur)) return;
      g.forEach((w, k) => {
        const now = (k ? '' : w.was.match(/^\s*/)[0]) + texts[k] + (k < g.length - 1 ? '' : w.was.match(/\s*$/)[0]);
        w.n.data = now; s.seen.set(w.n, { was: w.was, now });
      });
    });
    s.wait = []; return '';
  }
  const skip = /^(SCRIPT|STYLE|NOSCRIPT|TEXTAREA|CODE|PRE|SVG|MATH|KBD|SAMP)$/i;
  const inline = e => /^(inline|contents|ruby.*)$/.test(getComputedStyle(e).display);
  const block = e => { while (e.parentElement && inline(e)) e = e.parentElement; return e; };
  const walk = document.createTreeWalker(document.body, NodeFilter.SHOW_TEXT | NodeFilter.SHOW_ELEMENT);
  const range = document.createRange();
  for (const n of s.seen.keys()) if (!n.isConnected) s.seen.delete(n);
  s.wait = [];
  let size = 0, group = [], home = null;
  const flush = () => {
    const fresh = group.some(w => { const o = s.seen.get(w.n); return !o || o.now !== w.cur; });
    if (fresh && group.some(w => /\p{L}{2}/u.test(w.was))) {
      range.setStartBefore(group[0].n); range.setEndAfter(group[group.length - 1].n);
      const r = range.getBoundingClientRect();
      if (r.width && r.bottom > -innerHeight * 0.3 && r.top < innerHeight * 1.8) { s.wait.push(group); size += group.reduce((t, w) => t + w.was.length, 0); }
    }
    group = [];
  };
  for (let n; (n = walk.nextNode()) && s.wait.length < 30 && size < 3000;) {
    if (n.nodeType === 1) { if (n.tagName === 'BR') flush(); continue; }
    const p = n.parentElement;
    if (!p || p.isContentEditable || p.closest('[translate=no],.notranslate') || skip.test(p.tagName)) continue;
    const o = s.seen.get(n), was = o && o.now === n.data ? o.was : n.data;
    // Footnote marks and lone punctuation in their own element stay where they are.
    if (p.closest('sup') || (!/\p{L}|\p{N}/u.test(was) && !(was.trim() && home === p))) { if (!/[.,;:!?)(]/.test(was) || p.closest('sup')) continue; }
    const h = block(p);
    if (h !== home) { flush(); home = h; }
    group.push({ n, was, cur: n.data, own: p !== h });
  }
  flush();
  // Whitespace is kept inside each piece so the paragraph joins up correctly.
  return JSON.stringify(s.wait.map(g => g.map(w => [w.was.replace(/\s+/g, ' '), w.own])));
}
