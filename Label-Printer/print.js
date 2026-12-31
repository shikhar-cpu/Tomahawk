// Lets a page print on the TSC DA220 when it is open inside our Android app (Label-Printer/android). 31-Dec-2026.
//   if (TomahawkPrint.available) { const r = await TomahawkPrint.pdf(blob, { copies: 1, job: 'repair-1234' }); if (!r.ok) show(r.message) }
// pdf(): Blob, ArrayBuffer or base64 text. The PDF page must be the size of the label roll. Never throws.
// The same job name prints only once, unless reprint: true.
// r = { ok, sure, already, message }   ok true = printed (sure false: the printer did not confirm it)
//   ok false + sure true = nothing came out, trying again is safe   ok false + sure false = unclear, look at the printer first
(function () {
  const app = window.TomahawkPrinter, open = {};
  let n = 0;
  window.onTomahawkPrint = (id, r) => { const f = open[id]; delete open[id]; if (f) f(r); };
  async function text64(x) {
    if (typeof x === 'string') return x.replace(/^data:[^,]*,/, '');
    const u = new Uint8Array(x instanceof ArrayBuffer ? x : await x.arrayBuffer());
    let s = '';
    for (let i = 0; i < u.length; i += 32768) s += String.fromCharCode.apply(null, u.subarray(i, i + 32768));
    return btoa(s);
  }
  window.TomahawkPrint = {
    available: !!app,
    printer: () => app ? app.printer() : '',      // '' = not set up on this phone yet
    settings: () => { if (app) app.settings(); },
    async pdf(file, opt) {
      if (!app) return { ok: false, sure: true, message: 'Printing works only in the Tomahawk Field Android app' };
      const copies = Math.max(1, Math.min(200, Math.round(opt && opt.copies) || 1));
      try {
        const b = await text64(file), id = 'p' + Date.now() + '-' + (++n);
        return await new Promise(done => {
          const t = setTimeout(() => { delete open[id]; done({ ok: false, sure: false, message: 'The printer gave no answer. Check if the label came out before printing again.' }); }, 60000 + copies * 4000);
          open[id] = r => { clearTimeout(t); done(r); };
          app.print(id, b, copies, String(opt && opt.job || '').slice(0, 80), !!(opt && opt.reprint));
        });
      } catch (e) { return { ok: false, sure: true, message: 'The label could not be prepared: ' + (e && e.message || e) }; }
    }
  };
})();
