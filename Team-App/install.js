// Lets the pages staff land on (Scan Returns, the portal home for Field Operations) install the same app as Team-App/.
// Chrome only offers "Install" on a page that links an app file, and it then tells us through beforeinstallprompt.
(function () {
  if (matchMedia('(display-mode: standalone)').matches || navigator.standalone) return;   // already inside the app
  if (!document.querySelector('link[rel=manifest]')) {
    const l = document.createElement('link');
    l.rel = 'manifest'; l.crossOrigin = 'use-credentials'; l.href = '/Tomahawk/Team-App/manifest.json';
    document.head.append(l);
  }
  let bar = null;
  const hide = () => { if (bar) bar.remove(); bar = null; };
  addEventListener('appinstalled', hide);
  addEventListener('beforeinstallprompt', e => {
    if (!matchMedia('(pointer: coarse)').matches) return;   // phones and tablets only
    e.preventDefault(); hide();
    bar = document.createElement('div');
    bar.style.cssText = 'padding:12px 16px 0';
    const b = document.createElement('button');
    b.type = 'button'; b.id = 'install-app';
    b.textContent = document.documentElement.lang === 'hi' ? 'ऐप इंस्टॉल करें' : 'Install the app on this phone';
    b.style.cssText = 'display:block;width:100%;min-height:48px;border:0;border-radius:10px;background:#181818;color:#F7A600;font:700 16px Manrope,sans-serif;cursor:pointer';
    b.onclick = async () => { const c = e; hide(); try { await c.prompt(); } catch (x) {} };
    bar.append(b);
    const h = document.querySelector('header');
    if (h) h.after(bar); else document.body.prepend(bar);
  });
})();
