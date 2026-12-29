// Element picking for Zap and Inspect. x and y are fractions of what's visible, so pinch zoom doesn't matter.
function (op, x, y, chrome) {
  const vv = visualViewport, K = '__mb_pick';
  let e = window[K];
  if (op === 'clear') { window[K] = null; return ''; }
  if (op === 'at') e = document.elementFromPoint(vv.offsetLeft + x * vv.width, vv.offsetTop + y * vv.height);
  if (op === 'parent' && e && e.parentElement && e.parentElement !== document.documentElement) e = e.parentElement;
  if (op === 'child' && e && e.firstElementChild) e = e.firstElementChild;
  if (!e) return '';
  Object.defineProperty(window, K, { value: e, configurable: true, writable: true });
  const q = s => { try { return document.querySelectorAll(s).length; } catch (_) { return 0; } };
  const stable = s => s && !/\d{4,}|[^\w-]/.test(s);
  const part = n => {
    if (stable(n.id) && q('#' + CSS.escape(n.id)) === 1) return '#' + CSS.escape(n.id);
    let s = n.tagName.toLowerCase();
    const cl = [...n.classList].filter(stable).slice(0, 2);
    if (cl.length) s += cl.map(c => '.' + CSS.escape(c)).join('');
    const same = n.parentElement ? [...n.parentElement.children].filter(k => k.matches(s)) : [];
    if (same.length > 1) s += `:nth-child(${[...n.parentElement.children].indexOf(n) + 1})`;
    return s;
  };
  let sel = part(e);
  for (let p = e.parentElement; p && p !== document.documentElement && !sel.startsWith('#') && q(sel) !== 1; p = p.parentElement) sel = part(p) + ' > ' + sel;
  const r = e.getBoundingClientRect(), s = getComputedStyle(e), n = v => Math.round(parseFloat(v) * 100) / 100 || 0;
  const four = p => ['Top', 'Right', 'Bottom', 'Left'].map(d => n(s[p + d] !== undefined ? s[p + d] : s[p + d + 'Width']));
  // Painted from the back to the front, so that every way of writing a colour is understood, also see-through ones.
  const paint = new OffscreenCanvas(1, 1).getContext('2d', { willReadFrequently: true }), all = [];
  const mix = list => { for (const c of list) { paint.fillStyle = c; paint.fillRect(0, 0, 1, 1); } const [r, g, b] = paint.getImageData(0, 0, 1, 1).data; return `rgb(${r}, ${g}, ${b})`; };
  for (let k = e; k; k = k.parentElement) all.unshift(getComputedStyle(k).backgroundColor);
  const bg = mix(['#fff', ...all]), ink = mix([bg, s.color]);
  return JSON.stringify({
    selector: sel, name: e.tagName.toLowerCase() + (e.id ? '#' + e.id : '') + [...e.classList].slice(0, 2).map(c => '.' + c).join(''),
    text: (e.innerText || e.alt || '').trim().slice(0, 80), root: e === document.body,
    rect: [(r.left - vv.offsetLeft) / vv.width, (r.top - vv.offsetTop) / vv.height, r.width / vv.width, r.height / vv.height],
    w: n(r.width), h: n(r.height), margin: four('margin'), padding: four('padding'),
    border: ['Top', 'Right', 'Bottom', 'Left'].map(d => n(s['border' + d + 'Width'])),
    font: s.fontFamily, size: s.fontSize, weight: s.fontWeight, line: s.lineHeight, color: ink, bg, display: s.display, position: s.position,
    role: e.getAttribute('role') || '', label: e.getAttribute('aria-label') || e.alt || ''
  });
}
