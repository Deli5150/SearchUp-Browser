import { pair, ask, find, hello, BROWSER, FIREFOX } from './link.js';

// storage.local   phone: {id, key, host, name}   queue: tabs for the phone   got: pages to thank for   done: pages already opened
// storage.session status: 'on' | 'off' | 'trying'
const local = chrome.storage.local, session = chrome.storage.session;
const web = url => /^https?:\/\//i.test(url || '');

// Everything that reads the store and writes it back goes through here, one at a time.
let chain = Promise.resolve();
const change = f => chain = chain.then(async () => {
  const s = { queue: [], got: [], done: [], phone: null, ...await local.get(['queue', 'got', 'done', 'phone']) };
  const next = await f(s); if (next) await local.set(next);
}).catch(console.error);

const status = s => session.set({ status: s });
async function badge() {
  const { queue = [] } = await local.get('queue');
  chrome.action.setBadgeBackgroundColor({ color: '#0A6CFF' }); chrome.action.setBadgeTextColor({ color: '#FFFFFF' });
  chrome.action.setBadgeText({ text: queue.length ? String(queue.length) : '' });
}

/** Puts tabs in line for the phone. */
async function send(tabs) {
  const good = tabs.filter(t => web(t.url)); if (!good.length) return false;
  await change(({ queue }) => ({ queue: [...queue, ...good.filter(t => !queue.some(q => q.url === t.url)).map(t => ({ id: crypto.randomUUID(), url: t.url, title: t.title || '' }))].slice(-200) }));
  badge(); nudge(); return true;
}

// ---- the line to the phone ----

let running = false, waiting = null, again = false, seek = false, boot = '', count = 0, met = false;
/** Starts talking, or, if the phone is being waited on, says there is news. */
function nudge(look = false) { again = true; if (look) { met = false; seek = true; } waiting?.abort(); if (!running) talk(); }

/** Nobody can tell when the app is opened again, so this knocks until it is, or until there is something else to do. Where nobody listens, a knock is over in a moment. */
async function back(phone) {
  const lost = Date.now(); let called = false, stop = () => {};
  (waiting = new AbortController()).signal.addEventListener('abort', () => { called = true; stop(); });
  while (!called) {
    await new Promise(r => { stop = r; setTimeout(r, Date.now() - lost < 1800000 ? 700 : 3000); });
    if (called) return false;
    const c = new AbortController(), clock = setTimeout(stop = () => c.abort(), 1500);
    const there = await hello(phone.host, phone.id, c.signal); clearTimeout(clock);
    if (there && !called) return true;
  }
  return false;
}

async function talk() {
  running = true; let failed = 0;
  // A question that is waiting for its answer doesn't count as work to the browser, which would put this script to sleep.
  // Chrome counts calls like this one. Firefox counts only events, so there it is a change to the store that comes back as one.
  const awake = setInterval(() => FIREFOX ? session.set({ beat: Date.now() }) : chrome.runtime.getPlatformInfo(), 10000);
  try {
    while (true) {
      const { phone, queue = [], got = [] } = await local.get(['phone', 'queue', 'got']);
      if (!phone) { await status('off'); break; }
      again = false; const c = waiting = new AbortController(), tabs = queue.slice(0, 50);
      const quiet = !tabs.length && !got.length && met;
      const clock = setTimeout(() => c.abort('late'), quiet ? 27000 : 6000);
      try {
        const r = await ask(phone, { n: Math.max(Date.now(), count + 1), boot, wait: quiet, got, tabs: tabs.map(({ id, url, title }) => ({ id, url, title })) }, c.signal);
        clearTimeout(clock); count = Math.max(Date.now(), count + 1); boot = r.boot; failed = 0;
        if (r.again) continue;
        await status('on'); met = true; seek = false;
        const fresh = [];
        await change(({ queue, got: g, done, phone: p }) => {
          for (const x of r.pages) if (!done.includes(x.id)) fresh.push(x);
          return { queue: queue.filter(q => !r.took.includes(q.id)), got: [...g.filter(x => !got.includes(x)), ...r.pages.map(x => x.id)], done: [...done, ...fresh.map(x => x.id)].slice(-300), ...(p && { phone: { ...p, name: r.phone } }) };
        });
        badge(); await show(fresh.filter(x => web(x.url)));
      } catch (e) {
        clearTimeout(clock);
        if (e.said === 'unknown') { await local.remove('phone'); await status('off'); await session.set({ gone: true }); break; }
        if (again) continue; // Interrupted to say something, not a failure.
        met = false; if (++failed < 2) continue;
        const look = seek; seek = false; await status(look ? 'trying' : 'off');
        // It may have another address by now, or be opened at the old one while that is being looked into.
        let there = false; const at = look ? await Promise.race([find(phone), back(phone).then(x => { there = x; })]) : null;
        if (look) waiting.abort();
        if (at) { await change(({ phone: p }) => p && { phone: { ...p, host: at } }); failed = 0; continue; }
        if (!there) { await status('off'); if (!again) await back(phone); } failed = 0;
      }
    }
  } finally { clearInterval(awake); running = false; waiting = null; }
}

/** Opens what came from the phone, in front. */
async function show(pages) {
  if (!pages.length) return;
  const win = await chrome.windows.getLastFocused({ windowTypes: ['normal'] }).catch(() => null);
  if (!win) { await chrome.windows.create({ url: pages.map(p => p.url), focused: true }); return; }
  for (const [i, p] of pages.entries()) await chrome.tabs.create({ windowId: win.id, url: p.url, active: i === pages.length - 1 });
  chrome.windows.update(win.id, { focused: true, drawAttention: true });
}

// ---- ways in ----

if (FIREFOX) chrome.storage.session.onChanged.addListener(() => {}); // Hears the beat above.

chrome.runtime.onMessage.addListener((m, from, reply) => {
  if (from.id !== chrome.runtime.id) return;
  (async () => {
    if (m.do === 'wake') { session.remove('gone'); nudge(true); return true; }
    if (m.do === 'send') return send(m.tabs);
    if (m.do === 'unsend') { await change(({ queue }) => ({ queue: queue.filter(q => q.id !== m.id) })); badge(); return true; }
    if (m.do === 'forget') { await local.remove(['phone', 'got']); waiting?.abort(); await status('off'); return true; }
    if (m.do === 'pair') {
      const system = { mac: 'Mac', win: 'Windows', linux: 'Linux', cros: 'Chromebook' }[(await chrome.runtime.getPlatformInfo()).os] || 'my computer';
      try { const phone = await pair(m.code, `${BROWSER} on ${system}`); await change(() => ({ phone, got: [] })); await session.remove('gone'); boot = ''; met = false; nudge(); return { ok: true }; }
      catch (e) { return { ok: false, why: e.said ? 'code' : 'reach' }; }
    }
  })().then(reply);
  return true;
});

chrome.runtime.onInstalled.addListener(({ reason }) => {
  chrome.contextMenus.removeAll(() => {
    chrome.contextMenus.create({ id: 'page', title: 'Send this page to your phone', contexts: ['page', 'action'] });
    chrome.contextMenus.create({ id: 'link', title: 'Send link to your phone', contexts: ['link'] });
  });
  if (reason === 'install' && !FIREFOX) chrome.action.openPopup?.().catch(() => {}); // Firefox allows it only after a click.
});
/** Where there is no popup to show it, the icon itself says whether that worked. */
async function wave(ok) { chrome.action.setBadgeBackgroundColor({ color: ok ? '#34C759' : '#D92B20' }); await chrome.action.setBadgeText({ text: ok ? '✓' : '!' }); setTimeout(badge, 1400); }
chrome.contextMenus.onClicked.addListener(async (i, tab) => wave(await send([i.menuItemId === 'link' ? { url: i.linkUrl, title: i.selectionText || '' } : tab])));
chrome.commands.onCommand.addListener(async (c, tab) => { if (c === 'send' && tab) wave(await send([tab])); });

// The phone can't call, so the talk above goes on for as long as there is one. This starts it again should the browser have ended it.
chrome.alarms.create('try', { periodInMinutes: 0.5 });
chrome.alarms.onAlarm.addListener(() => { if (!running) talk(); });
chrome.runtime.onStartup.addListener(() => nudge(true));
badge(); if (!running) talk();
