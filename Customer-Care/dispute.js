/* Raise dispute (Naimuddin, 29-Dec-2026): one screen for a problem that Field Operations reported on the Scan Returns page.
   Used by the Customer Care Dashboard and by Shopify Orders. Neither courier has an API for complaints, so the office files
   them by hand: text + photos are ready here, number and status are saved here. Worker: ccProblemList / Files / Update.
   TMDispute.load() · .of([awb, ...]) → the problem or undefined · .open(awb, onClose) · .label(x) · .tag(x) · .STATUS */
window.TMDispute = (function () {
  var list = [], files = {}, now = null, after = null, box = null;
  var STATUS = { to_file: 'To file', filed: 'Filed', accepted: 'Accepted', rejected: 'Rejected', not_needed: 'Not needed' };
  var COURIER = {
    Delhivery: { url: 'https://one.delhivery.com/', back: 'https://one.delhivery.com/shipments/reverse/',   // back = the page of one pickup, address from Naimuddin. The one for RTO parcels is not known
      where: 'On Delhivery One: Disputes > Lost & Damages Claims > New Claim', days: 3,
      proof: ['Photos: at least 2. Item and defect clear, one with AWB and barcode readable. Review in 3 to 5 days', 'Or one MP4 video up to 100 MB, no cuts, item and label in the same clip. Review in 2 days', 'GST invoice (PDF) is optional but helps'] },   // claim within 72 hours of delivery (help.delhivery.com)
    Ekart: { url: 'https://app.elite.ekartlogistics.in/escalations/ALL', where: 'On Ekart Elite: Create New Escalation > Reverse Shipment' }
  };
  var PROBLEM = { 'Wrong product': 'Wrong product received', 'Item missing': 'Item missing from the parcel', Damaged: 'Product received damaged', 'Empty box': 'Empty box received' };
  var CSS = '.dsp-tag{display:inline-block;margin-top:5px;padding:3px 9px;border:0;border-radius:7px;background:#dc2626;color:#fff;font:inherit;font-size:11.5px;font-weight:700;line-height:1.35;text-align:left;cursor:pointer}.dsp-tag.done{background:var(--surface2);color:var(--text2)}' +
    '#dsp{position:fixed;inset:0;z-index:210;overflow-y:auto;padding:24px clamp(8px,2.5vw,36px);background:rgba(0,0,0,.6)}#dsp[hidden],#dsp [hidden]{display:none!important}#dsp *{box-sizing:border-box}' +
    '.dsp-c{background:var(--surface);color:var(--text);border:1px solid var(--border);border-radius:14px;padding:clamp(14px,2vw,22px);font-size:14px}.dsp-h{display:flex;align-items:flex-start;gap:12px}.dsp-h>div{flex:1;min-width:0}.dsp-h h3{margin:0;font-size:17px;overflow-wrap:anywhere}.dsp-m{color:var(--text2);font-size:13px;margin:4px 0 0;overflow-wrap:anywhere}' +
    '.dsp-due{margin-top:12px;padding:10px 14px;border-radius:10px;background:var(--surface2);font-weight:600}.dsp-due.late{background:#dc2626;color:#fff}' +
    '.dsp-g{display:grid;grid-template-columns:repeat(auto-fit,minmax(min(100%,300px),1fr));gap:4px 28px}.dsp-g>div{min-width:0}.dsp-g h4{font-size:13px;margin:16px 0 6px}' +
    '.dsp-l{display:grid;grid-template-columns:auto minmax(0,1fr);gap:6px 16px;margin:0;padding:12px 14px;border-radius:10px;border:1px solid #dc262666}.dsp-l dt{color:var(--text2)}.dsp-l dd{margin:0;font-weight:600;overflow-wrap:anywhere}' +
    '#dsp textarea{display:block;width:100%;min-height:250px;padding:12px;border-radius:10px;border:1px solid var(--border);background:var(--surface2);color:var(--text);font:inherit;line-height:1.5;resize:vertical}' +
    '.dsp-p{display:flex;flex-wrap:wrap;gap:8px}.dsp-p img{width:104px;height:104px;object-fit:cover;border-radius:10px;border:1px solid var(--border);cursor:zoom-in}.dsp-p img.big{width:100%;height:auto;max-height:80vh;object-fit:contain;cursor:zoom-out}' +
    '.dsp-a{display:flex;flex-wrap:wrap;gap:8px}#dsp button,#dsp a{display:inline-flex;align-items:center;justify-content:center;min-height:44px;padding:0 14px;border-radius:9px;border:1px solid var(--border);background:var(--surface);color:var(--text);font:inherit;font-size:13px;font-weight:700;text-decoration:none;cursor:pointer}#dsp button:hover,#dsp a:hover{border-color:#F5A800}#dsp button:disabled{opacity:.55;cursor:default}#dsp .on{background:#F5A800;border-color:#F5A800;color:#181818}#dsp .dsp-x{width:44px;flex:none;padding:0}' +
    '#dsp input{flex:1 1 170px;min-width:0;min-height:44px;padding:0 12px;border-radius:9px;border:1px solid var(--border);background:var(--surface);color:var(--text);font:inherit}';

  function esc(s) { return String(s == null ? '' : s).replace(/[&<>"']/g, function (c) { return { '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]; }); }
  function when(t) {
    if (!t) return '';
    var s = String(t), d = new Date(/^\d{4}-\d{2}-\d{2} \d{2}:/.test(s) ? s.replace(' ', 'T') + 'Z' : s);   // D1 times are UTC
    return isNaN(d) ? '' : d.toLocaleString('en-IN', { day: '2-digit', month: 'short', hour: '2-digit', minute: '2-digit' });
  }
  function el(id) { return document.getElementById(id); }
  function may() { return window.TM_ROLE === 'admin' || window.TM_ROLE === 'manager'; }
  function post(action, body) {
    var s = window.TM_getSession() || {};
    return fetch(window.TM_WORKER + '?action=' + action, { method: 'POST', headers: { 'Content-Type': 'application/json', 'X-Tomahawk-Session': s.token || '' },
      body: JSON.stringify(Object.assign({ action: action }, body)) }).then(function (r) { return r.json(); });
  }
  async function load() { try { var r = await post('ccProblemList', {}); if (r && r.ok) list = r.rows || []; } catch (e) { /* keep the last list */ } }
  function of(awbs) {
    var want = awbs.filter(Boolean).map(function (a) { return String(a).toUpperCase(); });
    var on = list.filter(function (x) { return x.status !== 'not_needed' && want.indexOf(x.awb) !== -1; });
    return on.filter(function (x) { return x.status === 'to_file'; })[0] || on[0];
  }
  // Still open (to file, or filed and no answer yet) = the case waits: no Received, no Good / Bad, no next step (Naimuddin, 29-Dec-2026)
  function held(awbs) { var x = of(awbs); return x && (x.status === 'to_file' || x.status === 'filed') ? x : undefined; }
  function holdText(x) { return x.status === 'to_file' ? 'Raise dispute' : 'Waiting for ' + (x.courier || 'the courier') + '\u2019s answer'; }
  function label(x) { return x.status !== 'to_file' ? 'Dispute: ' + STATUS[x.status] : may() ? 'Raise dispute' : 'See problem'; }
  function tag(x) {
    return '<button type="button" class="dsp-tag' + (x.status === 'to_file' ? '' : ' done') + '" data-dispute="' + esc(x.awb) + '" title="See what the scanner entered">Problem: ' + esc(x.kind) + (x.status === 'to_file' ? '' : ' · ' + STATUS[x.status]) + '</button>';
  }
  // What the office is asked when the scanner left no note: without it the claim is weak
  var ASK = { 'Wrong product': 'What came inside instead?', 'Item missing': 'What is missing?', Damaged: 'What is damaged?' };
  function day(t) { var w = when(t), y = String(t || '').slice(0, 4); return w && w.replace(',', ' ' + y + ','); }
  function text(x) {   // the AI's sentences on top (Worker: ccProblemText), our own facts below
    return (x.claim_text ? [x.claim_text, ''] : []).concat(['Tracking number: ' + x.awb, 'Our reference: ' + x.request, 'Problem: ' + (PROBLEM[x.kind] || 'Problem with the received parcel'), 'Expected in the parcel: ' + (x.product || 'see order'),
      x.found && !x.claim_text ? 'Found by our team: ' + x.found : null, 'Received at our warehouse: ' + day(x.delivered_at), 'Problem noted: ' + day(x.reported_at), x.note && !x.claim_text ? 'Details: ' + x.note : null, 'Photos: ' + x.photos + ' attached', '',
      x.claim_text ? null : 'Please check and settle this claim.', x.claim_text ? null : '', 'Regards,', 'Industrial Tools & Hardware (TOMAHAWK)', 'onlinesales@bullet.co.in | +91 8928949415']).filter(function (l) { return l !== null; }).join('\n');
  }
  function close() { box.hidden = true; box.innerHTML = ''; now = null; files = {}; if (after) after(); }
  function open(awb, onClose) {
    now = list.filter(function (x) { return x.awb === awb; })[0]; if (!now) return;
    after = onClose || null;
    if (!box) {
      var st = document.createElement('style'); st.textContent = CSS; document.head.appendChild(st);
      box = document.createElement('div'); box.id = 'dsp'; box.setAttribute('role', 'dialog'); box.setAttribute('aria-modal', 'true'); box.setAttribute('aria-labelledby', 'dsp-t');
      document.body.appendChild(box);
      box.addEventListener('click', function (e) { if (e.target === box) close(); });
      window.addEventListener('keydown', function (e) { if (e.key === 'Escape' && !box.hidden) { e.stopImmediatePropagation(); close(); } }, true);
    }
    box.hidden = false; draw(); box.scrollTop = 0; el('dsp-x').focus();
  }
  function draw() {
    var x = now, c = COURIER[x.courier] || {};
    var row = function (k, v) { return '<dt>' + k + '</dt><dd>' + esc(v) + '</dd>'; };
    box.innerHTML = '<div class="dsp-c"><div class="dsp-h"><div><h3 id="dsp-t">Raise dispute with ' + esc(x.courier || 'the courier') + '</h3><p class="dsp-m"><b>' + esc(x.request) + '</b> · ' + esc([x.customer, x.product, x.awb].filter(Boolean).join(' · ')) + '</p></div><button type="button" class="dsp-x" id="dsp-x" aria-label="Close">&#10005;</button></div>' +
      '<div id="dsp-due" hidden></div>' +
      '<div class="dsp-g"><div><h4>Entered by the scanner</h4><dl class="dsp-l">' + row('Problem', x.kind) + row('Note', x.note || 'No note') + row('By', (x.reported_by || 'Not known') + ', ' + when(x.reported_at)) + row('Parcel', x.type || '') + '</dl>' +
        (may() && !x.note && ASK[x.kind] ? '<h4><label for="dsp-found">' + ASK[x.kind] + '</label></h4><div class="dsp-a"><input id="dsp-found" maxlength="300" placeholder="Hindi or English, the AI puts it into the text" value="' + esc(x.found || '') + '"><button type="button" id="dsp-add">Add to text</button></div>' +
          '<p class="dsp-m" id="dsp-weak"' + (x.found ? ' hidden' : ' style="color:#dc2626;font-weight:600"') + '>The scanner left no note. Without this the claim is weak.</p>' : '') +
        '<h4>Text for the courier</h4><textarea id="dsp-text" spellcheck="false" aria-label="Text for the courier"></textarea>' +
        '<div class="dsp-a" style="margin-top:8px;align-items:center"><button type="button" class="on" id="dsp-copy">Copy text</button>' + (may() ? '<button type="button" id="dsp-again">&#10024; Write again</button>' : '') + '<button type="button" id="dsp-undo" hidden>Undo</button><span class="dsp-m" id="dsp-ai" role="status" style="margin:0"></span></div></div>' +
      '<div><h4>Photos</h4><div class="dsp-p" id="dsp-p">Loading photos…</div><div class="dsp-a" style="margin-top:10px"><button type="button" id="dsp-dl" disabled>Download photos</button>' +
        (c.url ? '<a class="on" target="_blank" rel="noopener" href="' + (c.back && x.source === 'Customer Care' && x.type === 'Customer return' ? c.back + encodeURIComponent(x.awb) : c.url) + '">Open ' + esc(x.courier) + '</a>' : '') + '</div><p class="dsp-m">' + esc(c.where || 'Send the text and photos to ' + (x.courier || 'the courier') + '.') + '</p>' + (c.proof ? '<ul class="dsp-m" style="padding-left:18px">' + c.proof.map(function (p) { return '<li>' + esc(p) + '</li>'; }).join('') + '</ul>' : '') +
        '<h4>Complaint number</h4>' + (may() ? '<div class="dsp-a"><input id="dsp-no" maxlength="60" aria-label="Complaint number" placeholder="Paste it here after filing" value="' + esc(x.complaint_no || '') + '"><button type="button" id="dsp-save">Save</button></div>' : '<div>' + esc(x.complaint_no || 'Not filed yet') + '</div>') +
        '<h4>Status</h4><div class="dsp-a">' + (may() ? Object.keys(STATUS).map(function (k) { return '<button type="button" data-st="' + k + '" aria-pressed="' + (x.status === k) + '"' + (x.status === k ? ' class="on"' : '') + '>' + STATUS[k] + '</button>'; }).join('') : esc(STATUS[x.status])) + '</div>' +
        '<p class="dsp-m">The case waits until the courier has answered: Accepted, Rejected or Not needed.</p>' +
        '<p class="dsp-m" id="dsp-msg" role="status">' + (x.status_by ? 'Last change by ' + esc(x.status_by) + ', ' + esc(when(x.status_at)) : '') + '</p></div></div></div>';
    el('dsp-text').value = auto = text(x); due(x);
    el('dsp-x').onclick = close;
    el('dsp-copy').onclick = function () { var b = this; navigator.clipboard.writeText(el('dsp-text').value).then(function () { b.textContent = 'Copied \u2713'; setTimeout(function () { b.textContent = 'Copy text'; }, 1500); }); };
    if (may()) {
      el('dsp-again').onclick = function () { write({ force: true }); };
      if (el('dsp-found')) {
        el('dsp-add').onclick = function () { if (el('dsp-found').value.trim() || x.found) write({ found: el('dsp-found').value }); else el('dsp-found').focus(); };
        el('dsp-found').onkeydown = function (e) { if (e.key === 'Enter') { e.preventDefault(); el('dsp-add').click(); } };
      }
      if (!x.claim_text) write({});
      el('dsp-save').onclick = function () { save({ complaint_no: el('dsp-no').value }); };
      box.querySelectorAll('[data-st]').forEach(function (b) { b.onclick = function () { save({ status: b.dataset.st, complaint_no: el('dsp-no').value }); }; });
    }
    photos(x);
  }
  // Saves in the background (Naimuddin, 29-Dec-2026): the screen stays usable, only the line under the status buttons
  // speaks. One after the other, so two quick clicks arrive in order. Not saved = shown in red, typed text stays.
  var queue = Promise.resolve(), waiting = 0;
  function say(t, bad) { var m = el('dsp-msg'); if (!m) return; m.textContent = t; m.style.color = bad ? '#dc2626' : ''; m.style.fontWeight = bad ? '700' : ''; }
  function mark(st) { box.querySelectorAll('[data-st]').forEach(function (b) { var on = b.dataset.st === st; b.classList.toggle('on', on); b.setAttribute('aria-pressed', on); }); }
  function lost(x, why) {   // the screen is already closed: a red note that stays until it is pressed
    var d = document.createElement('button'); d.type = 'button'; d.setAttribute('role', 'alert');
    d.style.cssText = 'position:fixed;left:50%;bottom:24px;transform:translateX(-50%);z-index:220;max-width:92vw;padding:12px 18px;border:0;border-radius:10px;background:#dc2626;color:#fff;font:inherit;font-weight:700;cursor:pointer';
    d.textContent = 'Dispute for ' + x.request + ' was not saved. ' + why + ' \u2715'; d.onclick = function () { d.remove(); }; document.body.appendChild(d);
  }
  function save(body) {
    var x = now, done = after;
    if (body.status) mark(body.status);
    waiting++; say('Saving\u2026');
    queue = queue.then(async function () {
      try {
        var r = await post('ccProblemUpdate', Object.assign({ awb: x.awb }, body));
        if (!r.ok) throw new Error(r.error || 'Try again.');
        list.concat(x).forEach(function (y) { if (y.awb === x.awb) { y.status = r.status; y.complaint_no = r.complaint_no; y.status_by = window.TM_USER || ''; y.status_at = new Date().toISOString(); } });
        waiting--;
        if (now !== x) { if (done) try { done(); } catch (e) { console.warn('dispute', e); } return; }   // closed meanwhile: the page behind shows the new status
        var no = el('dsp-no');
        if (no.value === body.complaint_no) no.value = r.complaint_no || '';   // not when the person typed on
        if (!waiting) { mark(x.status); due(x); say('Saved \u2713 ' + when(x.status_at)); }
      } catch (e) {
        waiting--;
        var why = /fetch|network|json/i.test(e.message) ? 'Check the internet and try again.' : e.message;
        if (now === x) { if (!waiting) mark(x.status); say('Not saved. ' + why, true); } else lost(x, why);
      }
    });
  }
  // The AI writes the claim in the background; the fixed text stands there until then, and stays when the AI fails.
  // A text the person changed is replaced only when they press a button, and Undo brings it back.
  var auto = '', turn = 0;
  async function write(body) {
    var x = now, my = ++turn, asked = 'found' in body || body.force, info = function (t, bad) { var m = el('dsp-ai'); m.textContent = t; m.style.color = bad ? '#dc2626' : ''; };
    info('AI is writing\u2026');
    var r; try { r = await post('ccProblemText', Object.assign({ awb: x.awb }, body)); } catch (e) { r = { error: 'Check the internet and try again.' }; }
    if (r.ok && my === turn) list.concat(x).forEach(function (y) { if (y.awb === x.awb) { y.found = r.found; y.claim_text = r.claim_text; } });
    if (now !== x || my !== turn) return;
    if (!r.ok) return info('Not written. ' + (r.error || 'Try again.'), true);
    var t = el('dsp-text'), was = t.value, own = was !== auto;
    if (el('dsp-weak')) el('dsp-weak').hidden = !!x.found;
    if (own && !asked) return info('');
    t.value = auto = text(x);
    el('dsp-undo').hidden = !own; el('dsp-undo').onclick = function () { t.value = was; this.hidden = true; info('Your own text is back'); };
    info(r.note ? r.note + (x.claim_text ? ' The last text stays.' : ' The text has only the facts.') : 'Written by AI. Read it once before you paste it', !!r.note);
  }
  function due(x) {   // the "File before" line, gone once it is filed
    var c = COURIER[x.courier] || {}, end = c.days && x.status === 'to_file' ? Date.parse(x.delivered_at) + c.days * 864e5 : 0, left = end - Date.now(), d = el('dsp-due');
    d.hidden = !end; d.className = 'dsp-due' + (left < 864e5 ? ' late' : '');
    d.textContent = left > 0 ? 'File before ' + when(new Date(end).toISOString()) : 'Over 72 hours old: the courier may refuse';
  }
  async function photos(x) {
    try {
      if (!files[x.awb]) { var r = await post('ccProblemFiles', { awb: x.awb }); if (!r.ok) throw new Error(r.error); files[x.awb] = r.files.filter(function (f) { return f.url; }); }
    } catch (e) { if (now === x) el('dsp-p').textContent = 'Photos could not be loaded.'; return; }
    if (now !== x) return;
    var fs = files[x.awb], dl = el('dsp-dl');
    el('dsp-p').innerHTML = fs.map(function (f, i) { return '<img src="' + esc(f.url) + '" alt="Photo ' + (i + 1) + '">'; }).join('') || 'Photos could not be loaded.';
    el('dsp-p').querySelectorAll('img').forEach(function (im) { im.onclick = function () { im.classList.toggle('big'); }; });
    dl.disabled = !fs.length;
    dl.onclick = async function () {
      dl.disabled = true;
      try {
        for (var i = 0; i < fs.length; i++) {
          var u = URL.createObjectURL(await (await fetch(fs[i].url)).blob()), a = document.createElement('a');
          a.href = u; a.download = fs[i].name; a.click(); setTimeout(URL.revokeObjectURL, 5000, u);
        }
      } catch (e) { if (now === x) el('dsp-msg').textContent = 'The photos were not downloaded. Try again.'; }
      dl.disabled = false;
    };
  }
  // The tag's own style is needed before the screen is opened the first time
  var t = document.createElement('style'); t.textContent = CSS.slice(0, CSS.indexOf('#dsp{')); document.head.appendChild(t);
  return { load: load, of: of, held: held, holdText: holdText, open: open, label: label, tag: tag, STATUS: STATUS, isOpen: function () { return !!box && !box.hidden; } };
})();
