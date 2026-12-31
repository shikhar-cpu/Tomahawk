// When this file changes, raise ?v= in the pages that load it and in sw.js.
// Shared by the staff pages (Team-App, Scan Returns): initials for the profile icon, where the logo goes, and Log out (31-Dec-2026).
window.TomahawkAccount = (() => {
  const HOME = '/Tomahawk/Team-App/', KEY = 'tm_session_v1', TEAM = location.hostname === 'team.tomahawk.tools';
  // "Vijay Kumar" = VK, "Vijay" = VI
  const initials = n => { const w = String(n || '').trim().split(/\s+/).filter(Boolean); return (w.length > 1 ? [...w[0]][0] + [...w[w.length - 1]][0] : [...(w[0] || '')].slice(0, 2).join('')).toUpperCase(); };
  // Every name starts with a capital letter, also a login name like "naimuddin"
  const nice = n => String(n || '').trim().replace(/(^|\s)(\S)/g, (m, a, b) => a + b.toUpperCase());
  // Admin and Manager: the portal's main page. Everyone else: the staff home.
  const logo = role => role === 'admin' || role === 'manager' ? '/Tomahawk/' : HOME;
  const get = (u, o) => { const c = new AbortController(), t = setTimeout(() => c.abort(), 8000); return fetch(u, { ...o, signal: c.signal }).finally(() => clearTimeout(t)); };
  // Both logins end: our own session and the team site's. With only the first, the next page signed the same person in again.
  // Gives false when there is no connection, because then the person is still logged in.
  async function logout() {
    if (!navigator.onLine) return false;
    if (TEAM) try { await get(HOME + 'ping.json?t=' + Date.now(), { cache: 'no-store' }); } catch (e) { return false; }
    let s = null; try { s = JSON.parse(localStorage.getItem(KEY) || 'null'); } catch (e) {}
    if (s && s.token) await get('https://tomahawk-returns.naimuddin.workers.dev?action=logout', { method: 'POST',
      headers: { 'Content-Type': 'application/json', 'X-Tomahawk-Session': s.token }, body: '{"action":"logout"}' }).catch(() => {});
    localStorage.removeItem(KEY);
    try { sessionStorage.clear(); } catch (e) {}
    // The pages kept on the phone go too, so the login page opens at once
    try { for (const k of await caches.keys()) if (/^(team-app|scan-returns)-\d/.test(k)) { const c = await caches.open(k); await c.delete(HOME); await c.delete('/Tomahawk/Scan-Returns/'); } } catch (e) {}
    if (!TEAM) { location.replace('/Tomahawk/'); return true; }
    let out = false;
    try { await get('/logout', { credentials: 'same-origin', cache: 'no-store' }); out = (await get('/Tomahawk/_sso', { credentials: 'same-origin', cache: 'no-store' })).status === 401; } catch (e) {}
    location.replace(out ? HOME : '/logout');   // HOME asks for the login and comes back to the staff home after it
    return true;
  }
  // Which version is on the screen: the time our site last changed this page. The kept page carries its own time, so this is
  // never a guess. The page asks our site when it is opened, when the person comes back to it, and every minute after that:
  // the app stays open in the background for hours, so "at the next opening" was not enough (31-Dec-2026).
  // idle() says whether the page may load itself again now; onState gets 'latest' or 'new'.
  const shown = Date.parse(document.lastModified), started = Date.now();
  const again = () => { const k = 'version_again'; try { if (Date.now() - (+sessionStorage.getItem(k) || 0) < 60000) return; sessionStorage.setItem(k, Date.now()); } catch (e) { return; } location.reload(); };
  const versionText = () => shown && shown < started - 2000 ? new Date(shown).toLocaleString('en-IN', { timeZone: 'Asia/Kolkata', day: 'numeric', month: 'short', hour: 'numeric', minute: '2-digit', hour12: true }).replace(/ (am|pm)$/i, m => m.toUpperCase()) : '';
  function watch(idle, onState) {
    let last = 0, asking = false;
    const look = async () => {
      if (asking || document.hidden || !navigator.onLine || Date.now() - last < 20000) return;
      asking = true; last = Date.now();
      try {
        const r = await get(location.pathname, { method: 'HEAD', cache: 'no-cache', credentials: 'same-origin' });
        const live = r.ok && !r.redirected ? Date.parse(r.headers.get('last-modified')) : NaN;
        if (live && shown) { const newer = live > shown + 1500; if (onState) onState(newer ? 'new' : 'latest'); if (newer && idle()) again(); }
      } catch (e) {} finally { asking = false; }
    };
    look(); setInterval(look, 60000);
    document.addEventListener('visibilitychange', look); addEventListener('pageshow', look); addEventListener('online', look);
  }
  return { initials, nice, logo, logout, watch, versionText };
})();
