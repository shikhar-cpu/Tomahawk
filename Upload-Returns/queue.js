// Return slip photos wait here on the phone and go up by themselves, so the next slip can be photographed at once (1-Jan-2027).
// Loaded by Upload-Returns/ and by the staff home (Team-App/), so photos also go up while the person is on the home page.
// Worker: rslipUpload { save: 1 } keeps the photo, rslipNext reads the waiting ones, one by one. When this file changes, raise ?v= in both pages.
window.ReturnsQueue = (() => {
  'use strict';
  const API = 'https://tomahawk-returns.naimuddin.workers.dev', KEEP = 2 * 864e5;
  const sess = () => { try { return JSON.parse(localStorage.getItem('tm_session_v1') || 'null') || {}; } catch (e) { return {}; } };
  const me = () => String(sess().username || '').toLowerCase();
  const nap = ms => new Promise(ok => setTimeout(ok, ms));
  let Q = [], tell = () => {}, mem = false, up = false, reading = false, again = false;

  // The phone's own storage. Without it (private window, phone full) the photos live in the open page only: mem = true.
  const db = new Promise(ok => { try { const r = indexedDB.open('returns-photos', 1); r.onupgradeneeded = () => r.result.createObjectStore('q', { keyPath: 'id' }); r.onsuccess = () => ok(r.result); r.onerror = r.onblocked = () => ok(null); } catch (e) { ok(null); } });
  const run = async (mode, f) => { const d = await db; if (!d) throw new Error('no storage'); return new Promise((ok, no) => { const t = d.transaction('q', mode), r = f(t.objectStore('q')); t.oncomplete = () => ok(r.result); t.onerror = t.onabort = () => no(t.error || new Error('storage')); }); };
  const put = x => run('readwrite', s => s.put(x)).then(() => true, () => false), del = id => run('readwrite', s => s.delete(id)).catch(() => {});

  const ready = run('readonly', s => s.getAll()).catch(() => []).then(l => {
    for (const x of l || []) if (x.state === 'saved' && Date.now() - x.at > KEEP) del(x.id); else if (!Q.some(y => y.id === x.id)) Q.push(x);
    Q.sort((a, b) => a.at - b.at);
  });
  const mine = () => Q.filter(x => x.user === me()), waiting = () => mine().filter(x => x.state === 'wait');

  async function api(action, body, ms) {
    const c = new AbortController(), t = setTimeout(() => c.abort(), ms);
    try {
      const r = await fetch(API + '?action=' + action, { method: 'POST', signal: c.signal, headers: { 'Content-Type': 'application/json', 'X-Tomahawk-Session': sess().token }, body: JSON.stringify({ action, ...body }) });
      return { http: r.status, ...await r.json() };
    } catch (e) { return { ok: false, net: 1 }; } finally { clearTimeout(t); }
  }
  // Photos go up in the order they were taken. No network: they stay, and the next start() takes them.
  async function send() {
    if (up) return; up = true;
    try {
      for (let x; sess().token && (x = waiting()[0]);) {
        const r = await api('rslipUpload', { upload_id: x.id, save: 1, photo: x.photo }, 60000);
        if (r.ok) { x.state = 'saved'; x.savedAt = Date.now(); delete x.photo; if (!x.mem) put(x); tell(); read(); }
        else if (r.http === 400) { x.state = 'bad'; x.err = r.error || ''; if (!x.mem) put(x); tell(); }
        else break;
      }
    } finally { up = false; mem = Q.some(x => x.mem && x.state === 'wait'); tell(); }
  }
  async function read() {
    if (reading) { again = true; return; } reading = true;
    try {
      for (let miss = 0; sess().token && miss < 3;) {
        again = false;
        const r = await api('rslipNext', {}, 180000);
        if (!r.ok) { miss++; await nap(3000); continue; }
        miss = 0; tell(); if (!r.left && !again) break;
        if (r.wait) await nap(4000);
      }
    } finally { reading = false; }
  }
  const start = async () => { await ready; if (sess().token && waiting().length && navigator.onLine) send(); };
  async function add(photo, thumb) {
    await ready;
    const id = crypto.randomUUID ? crypto.randomUUID() : 'u' + Date.now() + Math.random().toString(36).slice(2) + 'xxxx', last = Q[Q.length - 1];
    const x = { id, user: me(), photo, thumb, at: Math.max(Date.now(), last ? last.at + 1 : 0), state: 'wait' };
    Q.push(x); tell();
    if (!await put(x)) { x.mem = mem = true; tell(); }
    if (navigator.storage && navigator.storage.persist) navigator.storage.persist().catch(() => {});
    start(); return x;
  }
  const remove = id => { Q = Q.filter(x => x.id !== id); del(id); tell(); };
  const retry = id => { const x = Q.find(y => y.id === id); if (x) { x.state = 'wait'; start(); tell(); } };
  addEventListener('online', start); addEventListener('pageshow', start);
  document.addEventListener('visibilitychange', () => { if (!document.hidden) start(); });
  setInterval(start, 15000); start();
  return { add, remove, retry, start, read, list: mine, waiting, ready, onlyHere: () => mem, on: f => { tell = f; } };
})();
