// Staff app preview: opens the page without internet. Scope is this folder only, no other app is affected.
// Internet first, so the newest page always wins; the kept copy is used only when our site does not answer.
const C='team-app-test-1',PAGE='/Tomahawk/Team-App-test/',FONT='/Tomahawk/assets/fonts/Manrope-var.woff2';
const KEEP=[PAGE,FONT,PAGE+'manifest.webmanifest',PAGE+'icon-192.png'];
// Never keep a login page or an error in place of the app.
const good=r=>r.ok&&!r.redirected&&r.type==='basic';
self.addEventListener('install',e=>{self.skipWaiting();e.waitUntil(caches.open(C).then(c=>Promise.all(KEEP.map(u=>fetch(u,{cache:'no-cache'}).then(r=>{if(!good(r))throw new Error(u+' '+r.status);return c.put(u,r)})))))});
self.addEventListener('activate',e=>e.waitUntil(caches.keys().then(k=>Promise.all(k.filter(x=>x.startsWith('team-app-test-')&&x!==C).map(x=>caches.delete(x)))).then(()=>self.clients.claim())));
self.addEventListener('fetch',e=>{
  const u=new URL(e.request.url);
  if(e.request.method!=='GET'||u.origin!==location.origin)return;
  const key=e.request.mode==='navigate'&&(u.pathname===PAGE||u.pathname===PAGE+'index.html')?PAGE:u.pathname;
  if(!KEEP.includes(key))return;
  e.respondWith((async()=>{
    const c=await caches.open(C),old=await c.match(key),stop=new AbortController();
    const t=old&&setTimeout(()=>stop.abort(),6000);
    try{const r=await fetch(e.request,{signal:stop.signal});
      if(good(r))e.waitUntil(c.put(key,r.clone()));
      return r.status>=500&&old?old:r}
    catch(x){if(old)return old;throw x}finally{clearTimeout(t)}
  })());
});
