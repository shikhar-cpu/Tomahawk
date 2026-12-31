/* Repair slip, 4x6 inch, one page per product. ONE layout for two places: Dashboard > Print Repair Slip, and the Repair Needed
   page of the staff app (Scan-Returns/?view=repair, d.short = without mobile and address). Moved out of the Dashboard on 31-Dec-2026.
   Raise ?v= in both pages when this file changes. */
function slipPdfTools() {
  if (window.jspdf) return Promise.resolve();
  return new Promise(function (ok, no) {
    var s = document.createElement('script');
    s.src = 'https://cdnjs.cloudflare.com/ajax/libs/jspdf/2.5.1/jspdf.umd.min.js';
    s.onload = function () { ok(); }; s.onerror = function () { s.remove(); no(new Error("couldn't load the PDF tools")); };
    document.head.appendChild(s);
  });
}
// ══ REPAIR SLIP PDF (15-Dec-2026) — 4×6 inch thermal label, 1 slip per page.
// Pure black only (thermal printers print grey badly). list = [{ id, warranty,
// name, phone, awb, received, address, product, issue, says }].
// Helvetica has no Hindi: such text is drawn on a canvas and placed as an image.
function cleanSlipText(t) {
  return String(t == null ? '' : t)
    .replace(/[\u2018\u2019]/g, "'").replace(/[\u201c\u201d]/g, '"').replace(/[\u2013\u2014]/g, '-').replace(/\u2026/g, '...').replace(/\u20b9/g, 'Rs ')
    .replace(/[\u{1F000}-\u{1FAFF}\u{2600}-\u{27BF}\ufe0f]/gu, '')      // emojis
    .replace(/\s+/g, ' ').trim();
}
async function buildRepairSlipsPdf(list, logoPng) {
  await slipPdfTools();
  var PW = 288, PH = 432, doc = new window.jspdf.jsPDF({ unit: 'pt', format: [PW, PH] });
  var L = 12, R = PW - 12, W = R - L, P = 8, MID = L + 160;       // P = cell padding, MID = column divider
  var cv = document.createElement('canvas'), g = cv.getContext('2d'), CS = 5;   // CS = canvas px per pt
  function font(st, sz) { doc.setFont('helvetica', st); doc.setFontSize(sz); }
  function latin(t) { return /^[\x20-\xff]*$/.test(t); }
  function cssFont(st, sz) { return (st === 'bold' ? '700 ' : '400 ') + sz * CS + "px Arial, 'Nirmala UI', 'Noto Sans Devanagari', sans-serif"; }
  function widthOf(t, st, sz) {
    if (latin(t)) { font(st, sz); return doc.getTextWidth(t); }
    g.font = cssFont(st, sz); return g.measureText(t).width / CS;
  }
  // Word wrap; a single word longer than the line is broken.
  function wrap(t, w, st, sz) {
    var out = [], cur = '';
    t.split(' ').forEach(function (word) {
      var next = cur ? cur + ' ' + word : word;
      if (widthOf(next, st, sz) <= w) { cur = next; return; }
      if (cur) out.push(cur);
      cur = word;
      while (widthOf(cur, st, sz) > w) {
        var n = cur.length - 1;
        while (n > 1 && widthOf(cur.slice(0, n), st, sz) > w) n--;
        out.push(cur.slice(0, n)); cur = cur.slice(n);
      }
    });
    if (cur) out.push(cur);
    return out.length ? out : ['-'];
  }
  function lines(t, w, st, sz, max) {
    var a = wrap(cleanSlipText(t) || '-', w, st, sz);
    if (a.length > max) {
      a = a.slice(0, max); var z = a[max - 1];
      while (z && widthOf(z + '...', st, sz) > w) z = z.slice(0, -1);
      a[max - 1] = z.trim() + '...';
    }
    return a;
  }
  function put(t, x, y, st, sz) {
    if (latin(t)) { font(st, sz); doc.text(t, x, y); return; }
    g.font = cssFont(st, sz);
    cv.width = Math.ceil(g.measureText(t).width) + 2 * CS; cv.height = Math.ceil(sz * 1.6 * CS);
    g.font = cssFont(st, sz); g.fillStyle = '#000'; g.fillText(t, 0, sz * 1.15 * CS);
    doc.addImage(cv.toDataURL('image/png'), 'PNG', x, y - sz * 1.15, cv.width / CS, cv.height / CS, undefined, 'FAST');
  }
  // Label on top, bold value under it. Long values shrink to fit before being cut.
  function cell(k, v, x, y, w, sz, max) {
    v = cleanSlipText(v) || '-'; max = max || 1; w -= 2 * P;
    font('normal', 7); doc.text(k.toUpperCase(), x + P, y + 11);
    while (sz > 7.5 && wrap(v, w, 'bold', sz).length > max) sz -= 0.5;
    lines(v, w, 'bold', sz, max).forEach(function (s, i) { put(s, x + P, y + 13 + sz * 0.95 + i * (sz + 2), 'bold', sz); });
  }
  function hr(y) { doc.line(L, y, R, y); }
  list.forEach(function (d, n) {
    if (n) doc.addPage([PW, PH]);
    doc.setTextColor(0, 0, 0); doc.setDrawColor(0, 0, 0); doc.setFillColor(0, 0, 0);
    // Header
    if (logoPng) doc.addImage(logoPng, 'PNG', L, 12, 112, 21, 'logo', 'FAST');
    font('bold', 14); doc.text('REPAIR SLIP', R, 28, { align: 'right' });
    // Black band: Request ID + warranty
    doc.rect(L, 40, W, 34, 'F'); doc.setTextColor(255, 255, 255);
    var war = String(d.warranty || '').toUpperCase(), ws = war ? widthOf(war, 'bold', 8.5) + 10 : 0, is = 20;
    while (is > 9 && widthOf(String(d.id), 'bold', is) > W - 2 * P - ws) is -= 0.5;
    font('bold', is); doc.text(String(d.id), L + P, 57 + is * 0.35);
    if (war) { font('bold', 8.5); doc.text(war, R - P, 60, { align: 'right' }); }
    doc.setTextColor(0, 0, 0);
    // Details grid
    doc.setLineWidth(0.8);
    var top = 171;   // the product row starts here
    if (d.short) {   // printed from the staff phone: customer's name only, no mobile and no address
      cell('Customer', d.name, L, 74, 160, 11); cell('Received on', d.received, MID, 74, R - MID, 11); hr(104);
      cell('Reverse pickup AWB', d.awb, L, 104, 160, 10); cell('Sent for repair', d.sent, MID, 104, R - MID, 10); hr(133);
      doc.line(MID, 74, MID, 133); top = 133;
    } else {
    cell('Customer', d.name, L, 74, 160, 11); cell('Mobile', d.phone, MID, 74, R - MID, 11); hr(104);
    cell('Reverse pickup AWB', d.awb, L, 104, 160, 10); cell('Received on', d.received, MID, 104, R - MID, 10); hr(133);
    doc.line(MID, 74, MID, 133);
    cell('Address', d.address, L, 133, W, 9, 2); hr(171);
    }
    cell('Product', d.product, L, top, W, 13); hr(top + 33);
    // Issue: problem type, then the customer's own words
    font('normal', 7); doc.text('ISSUE', L + P, top + 44);
    var h = lines(d.issue, W - 2 * P, 'bold', 13, 2);
    h.forEach(function (s, i) { put(s, L + P, top + 58 + i * 14.5, 'bold', 13); });
    var sy = top + 59 + h.length * 14.5;
    if (cleanSlipText(d.says)) lines(d.says, W - 2 * P, 'normal', 9.5, (h.length > 1 ? 4 : 5) + (d.short ? 3 : 0)).forEach(function (s, i) { put(s, L + P, sy + i * 12, 'normal', 9.5); });
    // Technician part, filled by hand
    doc.setLineWidth(0.8); hr(304); hr(320); font('bold', 8); doc.text('FOR TECHNICIAN', PW / 2, 315, { align: 'center' });
    var cw = W / 3; doc.setLineWidth(1);
    ['Repaired', 'Replace', 'Not repaired'].forEach(function (s, i) {
      doc.rect(L + i * cw + P, 326, 11, 11); font('bold', 9.5); doc.text(s, L + i * cw + P + 16, 335); });
    doc.setLineWidth(0.8); hr(343); doc.line(L + cw, 320, L + cw, 343); doc.line(L + 2 * cw, 320, L + 2 * cw, 343);
    font('normal', 7); doc.text('WORK DONE', L + P, 353); hr(370);
    doc.text('PARTS USED', L + P, 380); hr(396);
    doc.text('TECHNICIAN', L + P, 406); doc.text('DATE', MID + P, 406); doc.line(MID, 396, MID, 420);
    doc.setLineWidth(1.4); doc.rect(L, 40, W, 380);
  });
  return doc.output('blob');
}

// Tomahawk logo (the header's inline SVG) → black PNG for the PDF header.
function logoPngFromHeader() {
  var svg = document.querySelector('.logo-svg-wrap svg');
  if (!svg) return Promise.resolve(null);
  var src = svg.outerHTML.replace(/fill:\s*currentColor/, 'fill:#111111')
    .replace(/height:\s*54px;?/, '').replace('<svg ', '<svg width="750" height="140" ');
  return new Promise(function (resolve) {
    var img = new Image();
    img.onload = function () {
      var cv = document.createElement('canvas'); cv.width = 750; cv.height = 140;
      cv.getContext('2d').drawImage(img, 0, 0, 750, 140);
      resolve(cv.toDataURL('image/png'));
    };
    img.onerror = function () { resolve(null); };     // no logo → title still prints
    img.src = 'data:image/svg+xml;charset=utf-8,' + encodeURIComponent(src);
  });
}
