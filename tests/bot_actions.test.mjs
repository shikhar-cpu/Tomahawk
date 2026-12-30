// Care bot powers, with a stub database. Nothing live is touched: node tests/bot_actions.test.mjs
import assert from 'node:assert/strict';
import { readFileSync, writeFileSync, mkdtempSync, rmSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join, dirname } from 'node:path';
import { fileURLToPath, pathToFileURL } from 'node:url';

const root = join(dirname(fileURLToPath(import.meta.url)), '..');
const dir = mkdtempSync(join(tmpdir(), 'botw-'));
const copy = join(dir, 'w.mjs');
writeFileSync(copy, readFileSync(join(root, 'worker.js'), 'utf8') +
  '\nexport { srCloseRequest, srMcfRequest, srAction };\n');
const w = await import(pathToFileURL(copy).href);
globalThis.fetch = async () => { throw new Error('tests never go to the network'); };

const BOT = { username: 'selfhelp=bot', role: 'manager' };
const STAFF = { username: 'faique', role: 'manager' };
const SK = { username: 'shikhar', role: 'manager' };
const SAY = { instructed_by: 'shikhar', instruction: 'close WRN-261201-01, part already sent' };

function world(over = {}) {
  const s = { notes: [], call: false, pay: false, forward: null, mcf: [], writes: [], inserted: [], ...over };
  s.row = {
    claim_id: 'WRN-261201-01', status: 'new', foc_state: 'sent_mcf', foc_part: 'TBA-X', foc_why: 'Amazon MCF', case_id: null,
    issue_type: 'Missing part / accessory', description: 'battery missing', warranty_status: 'Under warranty', name: 'A',
    phone: '9000000000', address: 'x street', pincode: '400001', city: 'Mumbai', state: 'MH', order_id: '', events_json: '[]',
    call_tries: 0, ...over.row
  };
  const answer = (sql, args) => {
    if (/^\s*(CREATE|ALTER|PRAGMA)/i.test(sql)) return [];
    if (/^\s*(UPDATE|INSERT|DELETE)/i.test(sql)) {
      s.writes.push({ sql, args });
      if (/INSERT INTO cc_mcf_requests/.test(sql)) s.inserted.push(args);
      if (/events_json = \?/.test(sql)) s.row.events_json = args[0];
      return [];
    }
    if (/FROM cc_calls/.test(sql)) return s.call ? [{ x: 1 }] : [];
    if (/FROM cc_notes/.test(sql)) return s.notes.map(note => ({ note }));
    if (/SELECT 1 AS x FROM repair_payments/.test(sql)) return s.pay ? [{ x: 1 }] : [];
    if (/FROM repair_payments/.test(sql)) return [];
    if (/SELECT order_id FROM delhivery_orders WHERE COALESCE\(direction/.test(sql)) return s.forward ? [s.forward] : [];
    if (/FROM cc_mcf_requests/.test(sql)) return /status IN \('queued', 'sending'\)/.test(sql) ? s.mcf.filter(m => m.status === 'queued') : s.mcf;
    if (/FROM tm_settings/.test(sql)) return [{ value: JSON.stringify({ at: new Date().toISOString(), stock: {} }) }];
    if (/FROM warranty_claims WHERE claim_id/.test(sql)) return [s.row];
    return [];
  };
  const stmt = (sql, args = []) => ({
    bind: (...a) => stmt(sql, a),
    first: async () => answer(sql, args)[0] || null,
    all: async () => ({ results: answer(sql, args) }),
    run: async () => { answer(sql, args); return { meta: { changes: 1 } }; }
  });
  s.bindings = { DB: { prepare: sql => stmt(sql), batch: async list => Promise.all(list.map(x => x.run())) } };
  s.history = () => JSON.parse(s.row.events_json).map(e => e.note || '').join('\n');
  s.closed = () => s.writes.some(x => /SET close_reason/.test(x.sql));
  return s;
}
const close = (s, user, more = {}) => w.srCloseRequest(s.bindings, user, { claim_id: s.row.claim_id, reason: 'solved', ...more });
const amazon = (s, user, more = {}) => w.srMcfRequest(s.bindings, user, { claim_id: s.row.claim_id, parts: [{ sku: 'TBA-X', qty: 1, value: 500 }], ...more });

const tests = {
  async 'bot without a full instruction cannot close an Amazon-part request'() {
    for (const more of [{}, { instructed_by: 'faique', instruction: SAY.instruction }, { instructed_by: 'shikhar' }, { instructed_by: 'shikhar', instruction: '  ' }]) {
      const s = world(); const r = await close(s, BOT, more);
      assert.equal(r.ok, false); assert.match(r.error, /Only Shikhar/); assert.equal(s.closed(), false);
    }
  },
  async 'staff sending the bot fields get nothing extra'() {
    const s = world(); assert.equal((await close(s, STAFF, SAY)).ok, false); assert.equal(s.closed(), false);
  },
  async 'bot with instruction closes, history says so, no WhatsApp'() {
    const s = world(); const r = await close(s, BOT, SAY);
    assert.equal(r.ok, true); assert.equal(r.whatsapp, false); assert.equal(r.whatsapp_note, 'not ticked');
    assert.match(s.history(), /closed by care bot on Shikhar's instruction: "close WRN-261201-01, part already sent"/);
  },
  async 'Shikhar himself closes as before'() {
    const s = world(); assert.equal((await close(s, SK, { whatsapp: false })).ok, true); assert.doesNotMatch(s.history(), /care bot/);
  },
  async 'safety complaint: refused without a connected call, allowed with one'() {
    for (const over of [{ row: { description: 'charger got very hot, smoke came' } }, { row: { issue_type: 'Burning smell' } }, { notes: ['customer got a shock'] }]) {
      const s = world(over); const r = await close(s, BOT, SAY);
      assert.equal(r.ok, false); assert.match(r.error, /connected call/); assert.equal(s.closed(), false);
      assert.equal((await close(world({ ...over, call: true }), BOT, SAY)).ok, true);
    }
  },
  async 'safety complaint: bot cannot resolve or mark not covered either'() {
    for (const kind of ['resolve', 'not_covered']) {
      const s = world({ row: { foc_state: null, description: 'spark from motor' } });
      const r = await w.srAction(s.bindings, BOT, { claim_id: s.row.claim_id, kind, message: 'x', ...SAY });
      assert.equal(r.ok, false); assert.match(r.error, /connected call/);
    }
  },
  async 'money stays with a person'() {
    const s = world({ pay: true }); const r = await close(s, BOT, { ...SAY, confirm_refund: true });
    assert.equal(r.ok, false); assert.match(r.error, /payment/); assert.equal(s.closed(), false);
    const s2 = world({ row: { claim_id: 'DRN-261201-01' } }); const r2 = await close(s2, BOT, { ...SAY, reason: 'refund' });
    assert.equal(r2.ok, false); assert.match(r2.error, /refund/i);
  },
  async 'hold by Shikhar still stops the bot'() {
    const s = world({ row: { events_json: JSON.stringify([{ kind: 'waiting', on: 'hold' }]) } });
    assert.match((await close(s, BOT, SAY)).error, /On hold/);
    assert.match((await amazon(s, BOT, SAY)).error, /On hold/);
  },
  async 'Amazon: bot without instruction is still refused'() {
    const s = world({ row: { foc_state: null } }); const r = await amazon(s, BOT);
    assert.equal(r.error, 'A person has to ask for this'); assert.equal(s.inserted.length, 0);
  },
  async 'Amazon: bot with instruction queues and writes it in history'() {
    const s = world({ row: { foc_state: null } }); const r = await amazon(s, BOT, SAY);
    assert.deepEqual(r, { ok: true }); assert.equal(s.inserted.length, 1);
    assert.match(s.history(), /asked by care bot on Shikhar's instruction/);
  },
  async 'Amazon: never a second part for the bot'() {
    for (const [over, more, why] of [
      [{ row: { foc_state: null } }, { send_another: true }, /by a person/],
      [{ row: { foc_state: null } }, { allow_second: true }, /by a person/],
      [{}, {}, /already sent/],
      [{ row: { foc_state: null }, forward: { order_id: 'FWRN-261201-01' } }, {}, /already exists/],
      [{ row: { foc_state: null }, mcf: [{ part_sku: 'TBA-X', status: 'sent', order_ref: 'o1' }] }, {}, /already sent by Amazon/]]) {
      const s = world(over); const r = await amazon(s, BOT, { ...SAY, ...more });
      assert.equal(r.ok, false); assert.match(r.error, why); assert.equal(s.inserted.length, 0);
    }
  },
  async 'courier approve records the instruction; the automatic job text is unchanged'() {
    const go = async more => {
      const s = world({ row: { foc_state: null } });
      const r = await w.srAction(s.bindings, BOT, { claim_id: s.row.claim_id, kind: 'approve', case_id: 'FWRN-261201-01', foc: true, ...more });
      assert.equal(r.ok, true); return JSON.parse(s.row.events_json).find(e => e.kind === 'approve').note;
    };
    assert.match(await go(SAY), /booked by care bot on Shikhar's instruction/);
    assert.equal(await go({ message: 'FOC part sent: x (self-help, auto)' }), 'FOC part sent: x (self-help, auto)');
    assert.equal(await go({}), null);
  }
};

let bad = 0;
console.error = () => {};
for (const [name, fn] of Object.entries(tests)) {
  try { await fn(); console.log('ok   ' + name); }
  catch (e) { bad++; console.log('FAIL ' + name + '\n     ' + String(e.message).split('\n').slice(0, 4).join('\n     ')); }
}
rmSync(dir, { recursive: true, force: true });
process.exit(bad ? 1 : 0);
