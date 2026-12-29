// Hands a file the page can reach to the app, in pieces.
function (id, act, url, from, size) {
  const key = Symbol.for('searchup.taking'), all = window[key] || (Object.defineProperty(window, key, { value: {} }), window[key]);
  const each = f => { const look = w => { let r; try { r = f(w[Symbol.for('searchup.files')]); if (r) return r; for (let i = 0; i < w.frames.length; i++) if ((r = look(w.frames[i]))) return r } catch (e) {} }; return look(window) };
  if (act === 'name') return each(s => s && s.name(url)) || '';
  if (act === 'start') {
    const t = all[id] = { s: 'wait' }, got = b => { t.b = b; t.s = 'ok' }, mine = each(s => s && s.file(url));
    if (mine) got(mine); else fetch(url).then(r => r.ok ? r.blob() : Promise.reject(r.status)).then(got).catch(() => { t.s = 'no' });
    return '';
  }
  const t = all[id]; if (!t) return '{"s":"no"}';
  if (act === 'drop') { delete all[id]; return '' }
  if (act === 'state') return JSON.stringify({ s: t.s, size: t.b ? t.b.size : 0, type: t.b ? t.b.type : '' });
  if (act === 'read') {
    t.part = null; const r = new FileReader();
    r.onload = () => { t.part = r.result.slice(r.result.indexOf(',') + 1) }; r.onerror = () => { t.part = '!' };
    r.readAsDataURL(t.b.slice(from, from + size)); return '';
  }
  if (act === 'part') return t.part;
}
