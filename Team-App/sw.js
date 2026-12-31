// Opens a staff page at once from the phone, and works without internet. Used by Team-App/ and, through Scan-Returns/sw.js, by Scan Returns.
// The kept page is shown first; our site is asked at the same time. If it has a newer page, or wants a login, the open page is told
// and loads itself again (see "page_again" in both pages), so nobody stays on an old page (31-Dec-2026, user: "make the app faster").
// Only the page itself is kept, never data: lists always come live from the Worker.
const HOME='/Tomahawk/Team-App/',PAGE=new URL(self.registration.scope).pathname,NAME=PAGE===HOME?'team-app-':'scan-returns-',C=NAME+'4';
const FONT='/Tomahawk/assets/fonts/Manrope-var.woff2',ACCOUNT=HOME+'account.js?v=3';
// Files that never change under the same name: raise the number in C when one does.
const FIXED=PAGE===HOME?[FONT,ACCOUNT]:[FONT,ACCOUNT,PAGE+'lib/zxing-reader.js',PAGE+'lib/zxing_reader.wasm'];
const KEEP=[PAGE,...FIXED,...(PAGE===HOME?[HOME+'manifest.json',HOME+'icon-192.png']:[])];
// Never keep a login page or an error in place of the app.
const good=r=>r.ok&&!r.redirected&&r.type==='basic';
self.addEventListener('install',e=>{self.skipWaiting();e.waitUntil(caches.open(C).then(c=>Promise.all(KEEP.map(u=>fetch(u,{cache:'no-cache'}).then(r=>{if(!good(r))throw new Error(u+' '+r.status);return c.put(u,r)})))))});
self.addEventListener('activate',e=>e.waitUntil(caches.keys().then(k=>Promise.all(k.filter(x=>x.startsWith(NAME)&&x!==C).map(x=>caches.delete(x)))
  // A page opened before this file came is an older one: the home page loads itself again now, a page with work on it only when free
  .then(gone=>self.clients.claim().then(()=>gone.length?self.clients.matchAll({type:'window'}):[]).then(w=>w.forEach(x=>x.postMessage({page:PAGE===HOME?'login':'new'})))))));
async function tell(id,what){
  for(let i=0;i<10;i++){const w=id&&await self.clients.get(id);if(w)return w.postMessage({page:what});await new Promise(r=>setTimeout(r,300))}
}
// Ask our site for the page, keep it, and say so when it is not the one on the screen
async function fresh(c,key,req,shown,id){
  // no-cache: always ask our site. Without it the browser may answer from its own store with a page that is days old.
  const r=await fetch(req,{cache:'no-cache'});
  if(good(r)){const now=await r.clone().text();await c.put(key,r);if(now!==await shown)await tell(id,'new')}
  else if(r.type==='opaqueredirect'||r.redirected||r.status===401||r.status===403){await c.delete(key);await tell(id,'login')}
}
self.addEventListener('fetch',e=>{
  const u=new URL(e.request.url),nav=e.request.mode==='navigate';
  if(e.request.method!=='GET'||u.origin!==location.origin)return;
  const key=nav&&(u.pathname===PAGE||u.pathname===PAGE+'index.html')?PAGE:u.pathname+(u.pathname===HOME+'account.js'?u.search:'');
  if(!KEEP.includes(key)||(key===PAGE&&!nav))return;
  let done;e.waitUntil(new Promise(ok=>done=ok));
  e.respondWith((async()=>{
    try{
      const c=await caches.open(C),old=await c.match(key);
      // The page loads itself again because there is a newer one: our site first, the kept page only when it does not answer
      if(old&&nav&&e.request.cache!=='default'){
        const stop=new AbortController(),t=setTimeout(()=>stop.abort(),6000);
        try{const r=await fetch(e.request,{signal:stop.signal});if(good(r))c.put(key,r.clone()).catch(()=>{}).then(done);else{if(r.status<500)c.delete(key);done()}return r.status>=500?old:r}
        catch(x){done();return old}finally{clearTimeout(t)}
      }
      if(old){
        if(nav)fresh(c,key,e.request,old.clone().text(),e.resultingClientId).catch(()=>{}).then(done);
        else if(FIXED.includes(key))done();
        else fetch(e.request).then(r=>good(r)&&c.put(key,r)).catch(()=>{}).then(done);
        return old;
      }
      const r=await fetch(e.request,{cache:'no-cache'});
      if(good(r))c.put(key,r.clone()).catch(()=>{}).then(done);else done();
      return r;
    }catch(x){done();throw x}
  })());
});
