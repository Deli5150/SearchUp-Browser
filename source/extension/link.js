// What the extension and the phone say to each other. core/Wire.kt in the app is the other half of this file and explains the scheme.
export const PORT = 47615;
/** The same files make the extension for both browsers. Only the manifest differs. */
export const FIREFOX = location.protocol === 'moz-extension:', BROWSER = FIREFOX ? 'Firefox' : 'Chrome';
const LETTERS = '0123456789ABCDEFGHJKMNPQRSTVWXYZ';
const text = new TextEncoder(), S = crypto.subtle;
const b64 = b => btoa(String.fromCharCode(...new Uint8Array(b)));
const unb64 = s => Uint8Array.from(atob(s), c => c.charCodeAt(0));

/** Reads a typed code, forgiving the letters people mix up. Null if it can't be one. */
export function clean(typed) {
  const c = typed.toUpperCase().replace(/[^0-9A-Z]/g, '').replace(/O/g, '0').replace(/[IL]/g, '1');
  return c.length === 12 && [...c].every(x => LETTERS.includes(x)) ? c : null;
}

/** The phone's address, which the code starts with. */
export function hostOf(code) {
  let all = 0n;
  for (const x of code) all = all << 5n | BigInt(LETTERS.indexOf(x));
  const kind = Number(all >> 58n), at = Number(all >> 34n & 0xFFFFFFn), a = at >> 16, b = at >> 8 & 255, c = at & 255;
  return kind === 0 && a === 0 ? `192.168.${b}.${c}` : kind === 1 ? `10.${a}.${b}.${c}` : kind === 2 && a < 16 ? `172.${16 + a}.${b}.${c}` : null;
}

const hmac = async (key, data) => new Uint8Array(await S.sign('HMAC', await S.importKey('raw', key, { name: 'HMAC', hash: 'SHA-256' }, false, ['sign']), data));
const mac = (key, ...parts) => hmac(key, text.encode(parts.join('|')));
const same = (a, b) => { let d = a.length ^ b.length; for (let i = 0; i < a.length; i++) d |= a[i] ^ b[i]; return d === 0; };

async function post(host, path, body, signal) {
  const r = await fetch(`http://${host}:${PORT}${path}`, { method: 'POST', body: JSON.stringify(body), signal, credentials: 'omit' });
  const j = await r.json();
  if (!r.ok) throw Object.assign(new Error(j.no || 'refused'), { said: j.no || 'refused' });
  return j;
}

/** Meets the phone. The code proves each to the other; the key they part with is new and never crosses the network. */
export async function pair(code, name) {
  const host = hostOf(code);
  if (!host) throw Object.assign(new Error('code'), { said: 'refused' });
  const proof = new Uint8Array(await S.deriveBits({ name: 'PBKDF2', hash: 'SHA-256', salt: text.encode('mobile-browser pairing'), iterations: 200000 }, await S.importKey('raw', text.encode(code), 'PBKDF2', false, ['deriveBits']), 256));
  const own = await S.generateKey({ name: 'ECDH', namedCurve: 'P-256' }, false, ['deriveBits']);
  const pub = b64(await S.exportKey('spki', own.publicKey));
  const r = await post(host, '/pair', { name, pub, mac: b64(await mac(proof, 'browser', pub, name)) }, AbortSignal.timeout(8000));
  if (!same(unb64(r.mac), await mac(proof, 'phone', pub, r.pub, r.id))) throw Object.assign(new Error('imposter'), { said: 'refused' });
  const shared = await S.deriveBits({ name: 'ECDH', public: await S.importKey('spki', unb64(r.pub), { name: 'ECDH', namedCurve: 'P-256' }, false, []) }, own.privateKey, 256);
  const key = await hmac(await hmac(proof, shared), new Uint8Array([...text.encode('mobile-browser link'), 1]));
  return { id: r.id, key: b64(key), host };
}

/** Asks the phone one thing and returns its answer, sealed both ways. */
export async function ask(phone, message, signal) {
  const key = await S.importKey('raw', unb64(phone.key), 'AES-GCM', false, ['encrypt', 'decrypt']);
  const n = message.n, iv = crypto.getRandomValues(new Uint8Array(12));
  const ct = new Uint8Array(await S.encrypt({ name: 'AES-GCM', iv, additionalData: text.encode('up') }, key, text.encode(JSON.stringify(message))));
  const box = new Uint8Array(12 + ct.length); box.set(iv); box.set(ct, 12);
  let bytes = ''; for (const x of box) bytes += String.fromCharCode(x);
  const r = await post(phone.host, '/sync', { id: phone.id, box: btoa(bytes) }, signal);
  const back = unb64(r.box);
  return JSON.parse(new TextDecoder().decode(await S.decrypt({ name: 'AES-GCM', iv: back.slice(0, 12), additionalData: text.encode('down|' + n) }, key, back.slice(12))));
}

/** Whether the phone is at [host] with the app open. */
export const hello = async (host, id, signal) => { try { return (await (await fetch(`http://${host}:${PORT}/hello`, { signal, credentials: 'omit' })).json()).ids.includes(id); } catch { return false; } };

/** Looks for the phone among its old neighbours, for when the router has given it another address. */
export async function find(phone) {
  const near = phone.host.split('.').slice(0, 3).join('.'), all = Array.from({ length: 254 }, (_, i) => `${near}.${i + 1}`);
  let found = null;
  const look = async () => {
    while (all.length && !found) {
      const host = all.shift();
      if (await hello(host, phone.id, AbortSignal.timeout(1500))) found = host;
    }
  };
  await Promise.all(Array.from({ length: 40 }, look));
  return found;
}
