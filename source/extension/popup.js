import { clean, FIREFOX, BROWSER } from './link.js';

const app = document.getElementById('app'), local = chrome.storage.local, session = chrome.storage.session;
const say = m => chrome.runtime.sendMessage(m), web = u => /^https?:\/\//i.test(u || ''), host = u => { try { return new URL(u).hostname.replace(/^www\./, ''); } catch { return ''; } };
const paths = {
  phone: '<rect x="7" y="2.5" width="10" height="19" rx="2.6"/><path d="M11 18.5h2"/>', send: '<path d="M12 19V5.5M6 11.2l6-6 6 6"/>', check: '<path d="M5 12.8l4.6 4.6L19.2 7"/>',
  close: '<path d="M6.5 6.5l11 11M17.5 6.5l-11 11"/>', clock: '<circle cx="12" cy="12" r="8.7"/><path d="M12 7v5.2l3.4 2"/>', more: '<g fill="currentColor" stroke="none"><circle cx="5.5" cy="12" r="1.9"/><circle cx="12" cy="12" r="1.9"/><circle cx="18.5" cy="12" r="1.9"/></g>', back: '<path d="M14.5 5.5L8 12l6.5 6.5"/>', unlink: '<path d="M9.5 14.5l5-5M8 11l-2.6 2.6a3.9 3.9 0 005.5 5.5L13 16.6M11 7.6l2.1-2.2a3.9 3.9 0 015.5 5.5L16 13.4"/>',
};
const icon = (n, size = 21) => { const s = document.createElement('span'); s.style.display = 'grid'; s.append(new DOMParser().parseFromString(`<svg xmlns="http://www.w3.org/2000/svg" width="${size}" height="${size}" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">${paths[n]}</svg>`, 'image/svg+xml').documentElement); return s; };
/** Builds an element. Anything that comes from a page goes in as text, never as markup. */
function el(tag, cls, ...kids) { const e = document.createElement(tag); if (cls) e.className = cls; e.append(...kids.filter(k => k != null)); return e; }
const button = (cls, label, run, ...kids) => { const b = el('button', cls, ...kids); if (label) { b.ariaLabel = label; b.title = label; } b.onclick = run; return b; };
// Chrome keeps every site's icon. Firefox only tells those of open tabs.
let icons = new Map(), mac = false;
function face(url) {
  const box = el('span', 'icon'), img = el('img'); img.alt = ''; const src = FIREFOX ? icons.get(url) : `chrome-extension://${chrome.runtime.id}/_favicon/?pageUrl=${encodeURIComponent(url)}&size=64`, letter = host(url)[0]?.toUpperCase() || '·';
  if (!src) { box.append(letter); return box; }
  img.onerror = () => box.replaceChildren(letter); img.src = src; box.append(img); return box;
}

const logo = size => { const i = el('img', 'logo'); i.src = 'icons/logo.svg'; i.width = i.height = size; i.alt = 'SearchUP'; return i; };

let page = 'main', first = true, sent = new Set();
async function draw() {
  const { phone, queue = [] } = await local.get(['phone', 'queue']), { status = 'trying', gone } = await session.get(['status', 'gone']);
  if (!phone) return welcome(gone);
  const kids = [], tabs = await chrome.tabs.query({ currentWindow: true }), now = tabs.find(t => t.active);
  if (FIREFOX) icons = new Map(tabs.filter(t => /^(data|https):/.test(t.favIconUrl || '')).map(t => [t.url, t.favIconUrl]));
  const words = status === 'on' ? phone.name || 'Your phone' : status === 'trying' ? 'Looking for your phone…' : `${phone.name || 'Your phone'} isn’t open`;
  kids.push(el('header', '', logo(44), el('div', `pill glass ${status}`, el('i', 'dot'), el('span', '', words)), button('round glass', page === 'main' ? 'Options' : 'Back', () => { page = page === 'main' ? 'options' : 'main'; draw(); }, icon(page === 'main' ? 'more' : 'back'))));
  kids[0].children[1].setAttribute('role', 'status');
  if (page === 'options') {
    kids.push(el('section', '', el('div', 'group', button('line', '', async () => { page = 'main'; await say({ do: 'forget' }); draw(); }, icon('unlink'), el('div', 'name', 'Disconnect this phone')))),
      el('p', 'note', `You can also right-click a page or a link to send it, or press ${mac ? '⌥⇧S' : 'Alt+Shift+S'}. Tabs go straight to your phone over your own Wi-Fi, encrypted.`));
    return put(kids);
  }
  const ok = web(now?.url), waits = status !== 'on' && queue.some(q => q.url === now?.url), went = sent.has(now?.url) && !waits;
  const go = button('big' + (went ? ' sent' : ''), '', async () => { sent.add(now.url); await say({ do: 'send', tabs: [{ url: now.url, title: now.title }] }); }, icon(went ? 'check' : waits ? 'clock' : 'phone', 20), el('span', '', !ok ? 'This page can’t be sent' : went ? 'Sent' : waits ? 'Waiting for Your Phone' : 'Send to Phone'));
  go.disabled = !ok || waits || went;
  kids.push(el('div', 'card', el('div', 'site', face(now?.url || ''), el('div', '', el('div', 'title', now?.title || 'This page'), el('div', 'sub', ok ? host(now.url) : 'Only websites can go to your phone'))), go));

  const other = queue.filter(q => q.url !== now?.url);
  if (queue.length && status !== 'on') kids.push(el('section', '', el('h2', '', 'Waiting for your phone'), el('div', 'group', ...queue.map(q => el('div', 'line', face(q.url), el('div', '', el('div', 'name', q.title || q.url)), button('act quiet', `Don’t send ${q.title || q.url}`, async () => { sent.delete(q.url); await say({ do: 'unsend', id: q.id }); }, icon('close', 18))))), el('p', 'note', 'They go as soon as you open SearchUP on your phone, on the same Wi-Fi.')));
  const rest = tabs.filter(t => !t.active && web(t.url) && !(status !== 'on' && other.some(q => q.url === t.url)));
  if (rest.length) {
    const head = el('h2', '', 'Other tabs');
    if (rest.length > 1 && rest.some(t => !sent.has(t.url))) head.append(button('', '', async () => { rest.forEach(t => sent.add(t.url)); await say({ do: 'send', tabs: rest.map(t => ({ url: t.url, title: t.title })) }); }, 'Send All'));
    kids.push(el('section', '', head, el('div', 'group', ...rest.map(t => { const d = sent.has(t.url);
      const b = button('line', `Send ${t.title} to your phone`, async () => { sent.add(t.url); await say({ do: 'send', tabs: [{ url: t.url, title: t.title }] }); draw(); }, face(t.url), el('div', '', el('div', 'name', t.title), el('div', 'sub', host(t.url))), el('span', 'act' + (d ? ' done' : ''), icon(d ? 'check' : 'send', 19))); b.disabled = d; return b; }))));
  }
  put(kids);
}

function put(kids) {
  // Lists keep their place when they're drawn again.
  const at = [...app.querySelectorAll('.group')].map(g => g.scrollTop); app.dataset.page = page; app.replaceChildren(...kids);
  [...app.querySelectorAll('.group')].forEach((g, i) => g.scrollTop = at[i] || 0);
  if (first) { [...app.children].forEach((k, i) => { k.classList.add('in'); k.style.animationDelay = `${i * 45}ms`; }); first = false; }
}

function welcome(gone) {
  if (app.dataset.page === 'welcome') return;
  const wrong = el('p', 'wrong'); wrong.setAttribute('role', 'alert'); if (gone) wrong.textContent = 'This browser was disconnected on your phone.';
  const field = el('input', 'code'); Object.assign(field, { placeholder: 'XXXX XXXX XXXX', maxLength: 16, autocomplete: 'off', spellcheck: false, ariaLabel: 'Code from your phone' });
  const go = button('big', '', connect, 'Connect'); go.disabled = true;
  field.oninput = () => { const v = field.value.toUpperCase().replace(/[^0-9A-Z]/g, '').slice(0, 12); field.value = v.match(/.{1,4}/g)?.join(' ') || ''; go.disabled = !clean(v); wrong.textContent = ''; };
  field.onkeydown = e => { if (e.key === 'Enter' && !go.disabled) connect(); };
  async function connect() {
    go.disabled = field.disabled = true; go.textContent = 'Connecting…'; const r = await say({ do: 'pair', code: clean(field.value) });
    if (r?.ok) { app.dataset.page = ''; first = true; return draw(); }
    field.disabled = false; go.disabled = false; go.textContent = 'Connect'; field.classList.remove('shake'); void field.offsetWidth; field.classList.add('shake'); field.focus();
    wrong.textContent = r?.why === 'code' ? 'That code didn’t work. Check it, or get a new one on your phone.' : 'Couldn’t reach your phone. Keep SearchUP open, with both on the same Wi-Fi.';
  }
  const step = (n, ...t) => el('li', 'line', el('span', 'step', String(n)), el('div', '', ...t)), bold = t => el('b', '', t);
  put([el('div', 'hello', logo(76), el('h1', '', 'SearchUP'), el('p', '', `Send tabs between ${BROWSER} and your phone, straight over your own Wi-Fi.`)),
    el('ol', 'group', step(1, 'Open SearchUP on your phone'), step(2, 'Go to ', bold('Settings'), ', then ', bold('Computers')), step(3, 'Tap ', bold('Connect a Browser'), ' and type the code')),
    el('div', 'card', field, wrong, go)]);
  app.dataset.page = 'welcome'; field.focus();
}

chrome.storage.onChanged.addListener(c => { if (c.queue || c.phone || c.status || c.gone) { if (c.phone && !c.phone.newValue) app.dataset.page = ''; if (!(app.dataset.page === 'welcome' && c.phone?.newValue)) draw(); } });
session.set({ status: (await session.get('status')).status === 'on' ? 'on' : 'trying' });
mac = (await chrome.runtime.getPlatformInfo()).os === 'mac';
await draw(); say({ do: 'wake' });
