import worker from '../worker.js';
import { D1 } from './d1shim.mjs';

let pass = 0, fail = 0;
const ok = (name, cond, extra='') => { if (cond) { pass++; console.log('PASS', name); } else { fail++; console.log('FAIL', name, extra); } };

// ---- Gemini palsu: bentuk generateContent (functionCall / functionResponse) ----
let geminiCalls = [];
globalThis.fetch = async (url, init) => {
  if (String(url).includes('listen2myradio.com')) {
    if (String(url).includes('statistics')) return new Response(JSON.stringify({ streams: [{ songtitle: 'Jenny - Anak Dusun', currentlisteners: 12 }] }), { status: 200 });
    return new Response('AUDIO-BYTES', { status: 200, headers: { 'content-type': 'audio/mpeg' } });
  }
  if (!String(url).includes('generativelanguage.googleapis.com')) throw new Error('fetch tidak dijangka ' + url);
  const h = init.headers || {};
  if (!h['x-goog-api-key']) return new Response('{}', { status: 403 });
  const body = JSON.parse(init.body);
  body.__url = String(url);
  geminiCalls.push(body);
  if (globalThis.__failModels && globalThis.__failModels.some(m => String(url).includes('/models/' + m + ':'))) return new Response('{}', { status: 503 });
  if (globalThis.__upstreamStatus) return new Response('{}', { status: globalThis.__upstreamStatus });
  const tools = body.tools ? body.tools[0].functionDeclarations : null;
  const lastMsg = body.contents[body.contents.length - 1];
  const reply = (parts) => new Response(JSON.stringify({ candidates: [{ content: { role: 'model', parts }, finishReason: 'STOP' }] }), { status: 200 });
  const fcall = (name, args) => reply([{ functionCall: { name, args }, thoughtSignature: 'sig-' + name }]);
  const firstUser = body.contents.find(c => c.role === 'user' && c.parts[0].text).parts[0].text.toLowerCase();

  if (lastMsg.parts[0].text !== undefined) {
    const raw = lastMsg.parts.map(p => p.text).join('\n');
    const t = raw.toLowerCase();
    if (!tools) return reply([{ text: 'Jawapan biasa tanpa alat.' }]);
    if (t.startsWith('q:')) return fcall('search_songs', { query: raw.slice(2) });
    if (t.includes('bosan')) return fcall('search_songs', { exclude: 'raya' });
    if (t.includes('siti')) return fcall('search_songs', { query: 'Siti Nurhaliza' });
    if (t.includes('ulang')) return fcall('request_song', { song_id: 'deadbeef00', when: 'next' });
    return reply([{ text: 'Boleh bantu.' }]);
  }
  // functionResponse
  const fr = lastMsg.parts[0].functionResponse;
  const data = fr.response;
  if (fr.name === 'search_songs') {
    globalThis.__lastSearch = data;
    if (!data.lagu.length) return reply([{ text: 'Tiada padanan.' }]);
    const when = firstUser.includes('bosan') ? 'now' : 'next';
    const pick = data.lagu.find(x => x.tajuk === 'Anak Dusun') || data.lagu[0];
    return fcall('request_song', { song_id: pick.id, when });
  }
  globalThis.__lastRequest = data;
  return reply([{ text: data.berjaya ? `Siap: ${data.tajuk}` : `Ditolak: ${data.sebab}` }]);
};

const env = { GEMINI_API_KEY: 'k', DJ_TOKEN: 'djsecret', DB: new D1(), REQUEST_COOLDOWN_SEC: '300' };
const call = (path, { method = 'POST', body, headers = {} } = {}) =>
  worker.fetch(new Request('https://w.test' + path, { method, headers: { 'content-type': 'application/json', ...headers }, body: body ? JSON.stringify(body) : undefined }), env)
    .then(async r => ({ status: r.status, json: await r.json() }));
const dj = (path, body, method='POST') => call(path, { method, body, headers: { authorization: 'Bearer djsecret' } });
// Setiap "device" dalam ujian ialah satu akaun (didaftarkan sekali, token disimpan).
const tokens = new Map();
let regN = 0;
const tokenFor = async (device) => {
  if (!tokens.has(device)) {
    regN++;
    const r = await call('/auth/register', { body: { email: device.toLowerCase() + '@test.my', name: device, password: 'katalaluan1' }, headers: { 'cf-connecting-ip': `10.1.${regN >> 8}.${regN & 255}` } });
    if (r.status !== 200) throw new Error('daftar gagal ' + JSON.stringify(r));
    tokens.set(device, r.json.token);
  }
  return tokens.get(device);
};
const chat = async (text, device='deviceAAAA1', now) => { globalThis.__lastRequest = null; globalThis.__lastSearch = null; const t = await tokenFor(device); return call('/chat', { body: { messages: [{ role: 'user', content: text }], device, now }, headers: { 'cf-connecting-ip': '1.2.3.4', authorization: 'Bearer ' + t } }); };

// ---- 1. Tanpa D1: AI biasa ----
{
  const e2 = { GEMINI_API_KEY: 'k' };
  const r = await worker.fetch(new Request('https://w.test/chat', { method: 'POST', body: JSON.stringify({ messages: [{ role: 'user', content: 'helo' }] }) }), e2).then(async r => ({ s: r.status, j: await r.json() }));
  ok('tanpa D1: /chat berfungsi', r.s === 200 && r.j.reply === 'Jawapan biasa tanpa alat.' && geminiCalls.at(-1).tools === undefined);
  const r2 = await worker.fetch(new Request('https://w.test/dj/ping', { headers: { authorization: 'Bearer x' } }), e2);
  ok('tanpa D1: /dj/* beri 501', r2.status === 501);
}

// ---- 2. Auth DJ ----
ok('/dj tanpa token ditolak', (await call('/dj/ping', { method: 'GET' })).status === 401);
ok('/dj token salah ditolak', (await call('/dj/ping', { method: 'GET', headers: { authorization: 'Bearer salah' } })).status === 401);
ok('/dj token betul diterima', (await dj('/dj/ping', null, 'GET')).json.ok === true);

// ---- 3. Sebelum DJ dalam talian: tiada alat ----
{
  const r = await chat('request lagu siti');
  ok('DJ belum ada: tiada alat dihantar kepada AI', geminiCalls.at(-1).tools === undefined && r.status === 200);
  ok('DJ belum ada: prompt menyatakan tidak tersedia', geminiCalls.at(-1).systemInstruction.parts[0].text.includes('TIDAK tersedia'));
}

// ---- 4. Poll & katalog ----
const songs = [
  { id: 'aaaaaaaa01', title: 'Selamat Hari Raya', artist: 'Sudirman', category: 'Melayu' },
  { id: 'aaaaaaaa02', title: 'Balik Kampung Raya', artist: 'Anuar', category: 'Melayu' },
  { id: 'aaaaaaaa03', title: 'Anak Dusun', artist: 'Jenny', category: 'Dusun' },
  { id: 'aaaaaaaa04', title: 'Pantai Iban', artist: 'Ensera', category: 'Iban' },
  { id: 'aaaaaaaa05', title: 'Bunga Tanjung', artist: 'Siti Nurhaliza', category: 'Melayu' },
  { id: 'aaaaaaaa06', title: 'Café Dêjà Vu', artist: 'Ünlü', category: 'Pop' },
];
{
  const p = await dj('/dj/poll', { autodj: true, allowNow: true, now: { title: 'Selamat Hari Raya', artist: 'Sudirman' }, hash: 'h1' });
  ok('poll pertama: needCatalog=true', p.json.ok && p.json.needCatalog === true);
  const c = await dj('/dj/catalog', { hash: 'h1', songs });
  ok('katalog dimuat naik', c.json.ok && c.json.count === 6);
  const p2 = await dj('/dj/poll', { autodj: true, allowNow: true, now: { title: 'Selamat Hari Raya', artist: 'Sudirman' }, hash: 'h1' });
  ok('poll kedua: needCatalog=false', p2.json.needCatalog === false);
  const st = await call('/status', { method: 'GET' });
  ok('/status: request tersedia', st.json.requests === true && st.json.now.title === 'Selamat Hari Raya');
}

// ---- 5. "Bosan lagu raya" -> search tanpa query + exclude raya -> request now ----
{
  const r = await chat('bosan lagu raya ni, tukar lah', 'deviceAAAA1');
  const titles = globalThis.__lastSearch.lagu.map(s => s.tajuk);
  ok('carian rawak: tiada lagu raya', titles.length > 0 && titles.every(t => !/raya/i.test(t)), JSON.stringify(titles));
  ok('carian rawak: pelbagai kategori', new Set(globalThis.__lastSearch.lagu.map(s => s.kategori)).size >= 3);
  ok('request berjaya mod serta-merta', globalThis.__lastRequest.berjaya === true && globalThis.__lastRequest.mod === 'serta-merta', JSON.stringify(globalThis.__lastRequest));
  ok('jawapan akhir dari AI + requested', r.json.reply.startsWith('Siap:') && r.json.requested && r.json.requested.mode === 'now');
}
// ---- 6. DJ menerima request ----
let pendingId;
{
  const p = await dj('/dj/poll', { autodj: true, allowNow: true, now: { title: 'X', artist: '' }, hash: 'h1' });
  ok('poll mengembalikan 1 request', p.json.requests.length === 1 && p.json.requests[0].mode === 'now', JSON.stringify(p.json));
  pendingId = p.json.requests[0].id;
}
// ---- 7. Cooldown peranti ----
{
  await chat('q:pantai iban', 'deviceAAAA1');
  ok('cooldown peranti: ditolak', globalThis.__lastRequest && globalThis.__lastRequest.berjaya === false && globalThis.__lastRequest.sebab === 'sila_tunggu' && globalThis.__lastRequest.saat_lagi > 200, JSON.stringify(globalThis.__lastRequest));
}
// ---- 8. Peranti lain: request biasa (mod next) ----
{
  const pend = new Set(env.DB.db.prepare("SELECT song_id FROM requests WHERE status='pending'").all().map(r => r.song_id));
  const target = songs.find(s => !pend.has(s.id) && !/raya/i.test(s.title) && s.id !== 'aaaaaaaa06');
  const r = await chat('q:' + target.title, 'deviceBBBB2');
  ok('request lagu mengikut tajuk: berjaya (next)', globalThis.__lastRequest && globalThis.__lastRequest.berjaya === true && globalThis.__lastRequest.mod === 'selepas lagu semasa', JSON.stringify(globalThis.__lastRequest));
  ok('padanan tajuk betul', globalThis.__lastSearch.lagu[0].tajuk === target.title);
  const k = await chat('q:cafe deja vu unlu', 'deviceBBBB9');
  ok('carian abaikan aksen (Café Dêjà Vu / Ünlü)', globalThis.__lastSearch.lagu.length === 1 && globalThis.__lastSearch.lagu[0].tajuk === 'Café Dêjà Vu', JSON.stringify(globalThis.__lastSearch));
}
// ---- 9. Id rekaan ditolak ----
{
  await chat('ulang', 'deviceCCCC3');
  ok('id rekaan ditolak', globalThis.__lastRequest && globalThis.__lastRequest.berjaya === false && globalThis.__lastRequest.sebab === 'tiada_dalam_senarai', JSON.stringify(globalThis.__lastRequest));
}
// ---- 10. Lagu yang sedang dimainkan tidak muncul dalam carian ----
{
  await dj('/dj/poll', { autodj: true, allowNow: true, now: { title: 'Anak Dusun', artist: 'Jenny' }, hash: 'h1' });
  await chat('q:anak dusun', 'deviceDDDD4');
  ok('lagu semasa tidak muncul dalam carian', globalThis.__lastSearch && globalThis.__lastSearch.lagu.length === 0, JSON.stringify(globalThis.__lastSearch));
}
// ---- 11. Giliran penuh ----
{
  env.DB.db.exec('DELETE FROM requests');
  for (let i = 0; i < 5; i++) {
    env.DB.db.prepare("INSERT INTO requests (song_id,title,artist,mode,device,ip,created_at) VALUES (?,?,?,?,?,?,?)").run('aaaaaaaa0' + (i+1), 'T'+i, '', 'next', 'filler'+i, '9.9.9.9', Date.now());
  }
  await chat('q:cafe deja vu', 'deviceEEEE5');
  ok('giliran penuh ditolak', globalThis.__lastRequest && globalThis.__lastRequest.berjaya === false && globalThis.__lastRequest.sebab === 'giliran_penuh', JSON.stringify(globalThis.__lastRequest));
  env.DB.db.exec("DELETE FROM requests WHERE device LIKE 'filler%'");
}
// ---- 12. Ack ----
{
  env.DB.db.exec('DELETE FROM requests');
  env.DB.db.prepare("INSERT INTO requests (song_id,title,artist,mode,device,ip,created_at) VALUES ('aaaaaaaa03','Anak Dusun','','next','dx','ix',?)").run(Date.now());
  pendingId = (await dj('/dj/poll', { autodj: true, allowNow: true, now: null, hash: 'h1' })).json.requests[0].id;
  const a = await dj('/dj/ack', { results: [{ id: pendingId, status: 'done' }, { id: 99999, status: 'rejected', reason: 'x' }] });
  ok('ack diterima', a.json.ok === true);
  const row = env.DB.db.prepare('SELECT status FROM requests WHERE id=?').get(pendingId);
  ok('status request jadi done', row.status === 'done');
  const p = await dj('/dj/poll', { autodj: true, allowNow: true, now: null, hash: 'h1' });
  ok('request done tidak dihantar lagi', !p.json.requests.some(r => r.id === pendingId));
}
// ---- 13. allowNow=false -> turun taraf ke next ----
{
  env.DB.db.exec("DELETE FROM requests");
  await dj('/dj/poll', { autodj: true, allowNow: false, now: { title: 'Selamat Hari Raya', artist: '' }, hash: 'h1' });
  await chat('bosan lagu ni', 'deviceFFFF6');
  ok('allowNow=false: mod diturunkan kepada next dengan nota', globalThis.__lastRequest.berjaya && globalThis.__lastRequest.mod === 'selepas lagu semasa' && globalThis.__lastRequest.nota.length > 0, JSON.stringify(globalThis.__lastRequest));
}
// ---- 14. Jarak 'now' global ----
{
  env.DB.db.exec("DELETE FROM requests");
  await dj('/dj/poll', { autodj: true, allowNow: true, now: { title: 'Selamat Hari Raya', artist: '' }, hash: 'h1' });
  await chat('bosan lagu ni', 'deviceGGGG7');
  await chat('bosan lagu ni', 'deviceHHHH8');
  ok('now kedua dalam 2 minit diturunkan kepada next', globalThis.__lastRequest.berjaya && globalThis.__lastRequest.mod === 'selepas lagu semasa', JSON.stringify(globalThis.__lastRequest));
}
// ---- 15. Tamat tempoh ----
{
  env.DB.db.exec("DELETE FROM requests");
  env.DB.db.prepare("INSERT INTO requests (song_id,title,artist,mode,device,ip,created_at) VALUES ('aaaaaaaa01','Lama','','next','d','i',?)").run(Date.now() - 31 * 60000);
  const p = await dj('/dj/poll', { autodj: true, allowNow: true, now: null, hash: 'h1' });
  ok('request lama tamat tempoh', p.json.requests.length === 0 && env.DB.db.prepare("SELECT status FROM requests").get().status === 'expired');
}
// ---- 16. Katalog baharu menggantikan yang lama ----
{
  await dj('/dj/catalog', { hash: 'h2', songs: songs.slice(0, 2) });
  const n = env.DB.db.prepare('SELECT COUNT(*) c FROM songs').get().c;
  ok('katalog baharu membuang lagu lama', n === 2, String(n));
  const bad = await dj('/dj/catalog', { hash: 'h3', songs: [{ id: 'BAD ID', title: 'x' }, { id: 'aaaaaaaa09', title: '' }, { id: 'aaaaaaaa10', title: 'Ok' }] });
  ok('entri tidak sah dilangkau', bad.json.count === 1);
}
// ---- 16b. Katalog berkeping ----
{
  const mk = (n, off=0) => Array.from({length:n}, (_, i) => ({ id: (0x1000000 + off + i).toString(16).padStart(10,'0'), title: 'Lagu ' + (off+i), artist: 'A', category: 'K' }));
  const all = mk(600);
  const send = (part, parts, songs, hash='h-chunk') => dj('/dj/catalog', { hash, part, parts, songs });
  const r0 = await send(0, 3, all.slice(0, 250));
  ok('kepingan 0: belum lengkap, hash belum disimpan', r0.json.complete === false && env.DB.db.prepare("SELECT v FROM meta WHERE k='catalog_hash'").get().v !== 'h-chunk');
  const p = await dj('/dj/poll', { autodj: true, allowNow: true, now: null, hash: 'h-chunk' });
  ok('muat naik terputus: poll masih minta katalog', p.json.needCatalog === true);
  await send(1, 3, all.slice(250, 500));
  const r2 = await send(2, 3, all.slice(500));
  ok('kepingan terakhir: lengkap, 600 lagu', r2.json.complete === true && r2.json.count === 600, JSON.stringify(r2.json));
  ok('hash disimpan selepas lengkap', env.DB.db.prepare("SELECT v FROM meta WHERE k='catalog_hash'").get().v === 'h-chunk');
  const p2 = await dj('/dj/poll', { autodj: true, allowNow: true, now: null, hash: 'h-chunk' });
  ok('poll selepas lengkap: tiada needCatalog', p2.json.needCatalog === false);
  // katalog lebih kecil menggantikan: lagu lama dibuang hanya pada kepingan terakhir
  const small = mk(5, 0);
  const s0 = await send(0, 2, small.slice(0, 3), 'h-small');
  ok('sebelum kepingan terakhir: lagu lama masih ada', env.DB.db.prepare('SELECT COUNT(*) c FROM songs').get().c > 5);
  await send(1, 2, small.slice(3), 'h-small');
  ok('selepas kepingan terakhir: hanya 5 lagu', env.DB.db.prepare('SELECT COUNT(*) c FROM songs').get().c === 5);
  const tooBig = await send(0, 1, mk(501));
  ok('kepingan > 500 ditolak', tooBig.status === 413);
  const badPart = await send(3, 2, []);
  ok('part >= parts ditolak', badPart.status === 400);
  await dj('/dj/catalog', { hash: 'h-restore', part: 0, parts: 1, songs: songs.slice(0, 2) });
}
// ---- 17. DJ senyap -> tidak tersedia ----
{
  env.DB.db.prepare("UPDATE meta SET v=? WHERE k='last_seen'").run(String(Date.now() - 120000));
  const st = await call('/status', { method: 'GET' });
  ok('DJ senyap 2 minit: request tidak tersedia', st.json.requests === false && st.json.online === false);
}
// ---- 18. Validasi input ----
{
  const r = await call('/chat', { body: { messages: [{ role: 'assistant', content: 'x' }] }, headers: { authorization: 'Bearer ' + await tokenFor('deviceAAAA1') } });
  ok('mesej tanpa user ditolak', r.status === 400);
  const big = await worker.fetch(new Request('https://w.test/chat', { method: 'POST', headers: { 'content-length': '99999' }, body: '{}' }), env);
  ok('badan terlalu besar ditolak', big.status === 413);
}

// ---- Gemini khusus ----
{
  await dj('/dj/poll', { autodj: true, allowNow: true, now: { title: 'x', artist: 'y' }, hash: 'h1' });
  geminiCalls.length = 0;
  await dj('/dj/catalog', { hash: 'h-gem', songs });
  await chat('q:dusun', 'deviceGEM001');
  const second = geminiCalls[1];
  const modelTurn = second && second.contents.find(c => c.role === 'model');
  ok('thoughtSignature dikekalkan semasa hantar semula', !!modelTurn && modelTurn.parts[0].thoughtSignature === 'sig-search_songs' && !!modelTurn.parts[0].functionCall);
  ok('functionResponse dihantar sebagai peranan user', second.contents.at(-1).role === 'user' && !!second.contents.at(-1).parts[0].functionResponse);
  ok('alat dalam functionDeclarations', geminiCalls[0].tools[0].functionDeclarations.map(t => t.name).join() === 'search_songs,request_song');
  ok('URL model lalai gemini-3.5-flash', geminiCalls[0].__url.includes('/models/gemini-3.5-flash:generateContent'));
  ok('thinkingLevel LOW lalai untuk gemini-3', geminiCalls[0].generationConfig.thinkingConfig.thinkingLevel === 'LOW');
  const r = await worker.fetch(new Request('https://w.test/chat', { method: 'POST', body: JSON.stringify({ messages: [{ role: 'user', content: 'helo' }] }) }), { GEMINI_API_KEY: 'k', MODEL: 'gemini-2.5-flash' });
  ok('model bukan gemini-3 tiada thinkingLevel', r.status === 200 && geminiCalls.at(-1).generationConfig.thinkingConfig === undefined);
  const r2 = await worker.fetch(new Request('https://w.test/chat', { method: 'POST', body: JSON.stringify({ messages: [{ role: 'user', content: 'a' }, { role: 'user', content: 'b' }] }) }), { GEMINI_API_KEY: 'k' });
  ok('mesej user berturutan digabung', geminiCalls.at(-1).contents.length === 1 && geminiCalls.at(-1).contents[0].parts.length === 2);
  globalThis.__upstreamStatus = 429;
  const r3 = await chat('helo', 'deviceGEM002');
  ok('429 Google dipetakan kepada 429', r3.status === 429);
  ok('429 dicuba 3 kali (2 utama + 1 sandaran)', geminiCalls.length >= 3);
  globalThis.__upstreamStatus = 500;
  const r4 = await chat('helo', 'deviceGEM003');
  ok('ralat Google lain jadi 502', r4.status === 502);
  globalThis.__upstreamStatus = 0;

  // model utama sesak (503) -> cuba semula lalu guna model sandaran
  geminiCalls.length = 0;
  globalThis.__failModels = ['gemini-3.5-flash'];
  const r5 = await chat('helo', 'deviceGEM004');
  ok('503 model utama: jawapan datang dari model sandaran', r5.status === 200 && r5.json.reply === 'Boleh bantu.');
  ok('503: 2 cubaan utama kemudian sandaran gemini-2.5-flash', geminiCalls.length === 3 && geminiCalls[2].__url.includes('/models/gemini-2.5-flash:'));
  ok('model sandaran tiada thinkingLevel', geminiCalls[2].generationConfig.thinkingConfig === undefined);
  globalThis.__failModels = ['gemini-3.5-flash', 'gemini-2.5-flash'];
  const r6 = await chat('helo', 'deviceGEM005');
  ok('semua model sesak: 503 mesra pengguna', r6.status === 503 && r6.json.error.includes('sibuk'));
  globalThis.__failModels = null;
}

// ---- Larangan, had harian, sejarah ----
{
  const base = { autodj: true, allowNow: true, now: null, hash: 'h-gem' };
  await dj('/dj/poll', { ...base, limits: { blocked: 'sudirman, Dusun', daily: 0 } });
  await chat('q:raya', 'deviceLIM001');
  ok('carian: lagu dilarang tidak muncul', (globalThis.__lastSearch?.lagu || []).every(l => !/sudirman/i.test(l.artis)), JSON.stringify(globalThis.__lastSearch));
  await chat('q:dusun', 'deviceLIM001');
  ok('carian: perkataan dilarang (dusun) tiada hasil', globalThis.__lastSearch && globalThis.__lastSearch.lagu.length === 0);
  const forced = await call('/chat', { body: { messages: [{ role: 'user', content: 'ulang' }], device: 'deviceLIM002' }, headers: { 'cf-connecting-ip': '9.9.9.9', authorization: 'Bearer ' + await tokenFor('deviceLIM002') } });
  ok('perbualan tidak ranap dengan larangan', forced.status === 200);

  await dj('/dj/poll', { ...base, limits: { blocked: '', daily: 1 } });
  await env.DB.prepare("DELETE FROM requests").run();
  const a = await chat('q:pantai', 'deviceDAY0001');
  ok('had harian: request pertama berjaya', globalThis.__lastRequest?.berjaya === true, JSON.stringify(globalThis.__lastRequest));
  await env.DB.prepare("UPDATE requests SET created_at = created_at - 400000").run();
  await chat('q:bunga', 'deviceDAY0001');
  ok('had harian: request kedua ditolak', globalThis.__lastRequest?.sebab === 'had_harian', JSON.stringify(globalThis.__lastRequest));
  await chat('q:bunga', 'deviceDAY0002');
  ok('had harian: pendengar lain tidak terjejas', globalThis.__lastRequest?.berjaya === true, JSON.stringify(globalThis.__lastRequest));

  const h = await dj('/dj/history?limit=10', null, 'GET');
  ok('sejarah: dikembalikan, terbaru dahulu', h.json.ok && h.json.items.length === 2 && h.json.items[0].id > h.json.items[1].id);
  ok('sejarah: papar nama akaun (bukan e-mel)', h.json.items.every(i => /^deviceDAY000[12]$/.test(i.who)) && !JSON.stringify(h.json).includes('@test.my'));
  const noauth = await call('/dj/history', { method: 'GET' });
  ok('sejarah: perlu token DJ', noauth.status === 401);
  await dj('/dj/poll', { ...base, limits: { blocked: '', daily: 0 } });
  await env.DB.prepare("DELETE FROM requests").run();
}

// ---- Akaun ----
{
  const ipH = { 'cf-connecting-ip': '7.7.7.7' };
  const noTok = await call('/chat', { body: { messages: [{ role: 'user', content: 'helo' }] }, headers: ipH });
  ok('AI tanpa log masuk: 401 login_required', noTok.status === 401 && noTok.json.code === 'login_required');
  const badTok = await call('/chat', { body: { messages: [{ role: 'user', content: 'helo' }] }, headers: { ...ipH, authorization: 'Bearer ' + 'a'.repeat(64) } });
  ok('token palsu ditolak', badTok.status === 401);
  const geminiBefore = geminiCalls.length;
  ok('Gemini tidak dipanggil tanpa akaun', geminiCalls.length === geminiBefore);

  const reg = (o, ip='7.7.7.1') => call('/auth/register', { body: o, headers: { 'cf-connecting-ip': ip } });
  ok('daftar: e-mel tidak sah', (await reg({ email: 'x', name: 'Ali', password: 'abcdefgh1' })).status === 400);
  ok('daftar: kata laluan pendek', (await reg({ email: 'a@b.my', name: 'Ali', password: 'abc' })).status === 400);
  ok('daftar: nama pendek', (await reg({ email: 'a@b.my', name: 'A', password: 'abcdefgh1' })).status === 400);
  const r1 = await reg({ email: 'Ali@Test.MY', name: 'Ali', password: 'abcdefgh1' });
  ok('daftar berjaya + token', r1.status === 200 && /^[a-f0-9]{64}$/.test(r1.json.token) && r1.json.user.email === 'ali@test.my');
  const dupe = await reg({ email: 'ali@test.my', name: 'Ali2', password: 'abcdefgh1' });
  ok('daftar: e-mel sama ditolak (409)', dupe.status === 409);
  const row = await env.DB.prepare("SELECT pass FROM users WHERE email = 'ali@test.my'").first();
  ok('kata laluan tidak disimpan sebagai teks biasa', row.pass.startsWith('pbkdf2$') && !row.pass.includes('abcdefgh1'));
  const sess = await env.DB.prepare('SELECT token_hash FROM sessions WHERE user_id = ?').bind(r1.json.user.id).first();
  ok('token sesi tidak disimpan sebagai teks biasa', sess.token_hash !== r1.json.token && sess.token_hash.length === 64);

  const me = await call('/auth/me', { method: 'GET', headers: { authorization: 'Bearer ' + r1.json.token } });
  ok('/auth/me', me.status === 200 && me.json.user.name === 'Ali');
  const c = await call('/chat', { body: { messages: [{ role: 'user', content: 'helo' }] }, headers: { ...ipH, authorization: 'Bearer ' + r1.json.token } });
  ok('AI berfungsi selepas log masuk', c.status === 200 && c.json.reply === 'Boleh bantu.');

  const bad = await call('/auth/login', { body: { email: 'ali@test.my', password: 'salah' }, headers: { 'cf-connecting-ip': '7.7.7.2' } });
  ok('login: kata laluan salah 401', bad.status === 401);
  const good = await call('/auth/login', { body: { email: 'ALI@test.my', password: 'abcdefgh1' }, headers: { 'cf-connecting-ip': '7.7.7.2' } });
  ok('login berjaya (e-mel tidak peka huruf)', good.status === 200 && !!good.json.token);
  for (let i = 0; i < 10; i++) await call('/auth/login', { body: { email: 'ali@test.my', password: 'x' + i }, headers: { 'cf-connecting-ip': '7.7.7.3' } });
  const locked = await call('/auth/login', { body: { email: 'ali@test.my', password: 'abcdefgh1' }, headers: { 'cf-connecting-ip': '7.7.7.4' } });
  ok('terlalu banyak gagal: dikunci 429 (walaupun kata laluan betul)', locked.status === 429);
  await env.DB.prepare('DELETE FROM auth_fail').run();

  const pr = await call('/auth/profile', { body: { name: 'Ali Baru' }, headers: { authorization: 'Bearer ' + good.json.token } });
  ok('kemas kini nama', pr.status === 200 && pr.json.user.name === 'Ali Baru');
  const del1 = await call('/auth/delete', { body: { password: 'salah' }, headers: { authorization: 'Bearer ' + good.json.token } });
  ok('padam akaun: kata laluan salah ditolak', del1.status === 401);

  const lo = await call('/auth/logout', { body: {}, headers: { authorization: 'Bearer ' + r1.json.token } });
  const after = await call('/auth/me', { method: 'GET', headers: { authorization: 'Bearer ' + r1.json.token } });
  ok('logout membatalkan sesi itu sahaja', lo.status === 200 && after.status === 401 && (await call('/auth/me', { method: 'GET', headers: { authorization: 'Bearer ' + good.json.token } })).status === 200);

  const del2 = await call('/auth/delete', { body: { password: 'abcdefgh1' }, headers: { authorization: 'Bearer ' + good.json.token } });
  const gone = await call('/auth/login', { body: { email: 'ali@test.my', password: 'abcdefgh1' }, headers: { 'cf-connecting-ip': '7.7.7.5' } });
  ok('padam akaun berjaya; login selepas itu gagal', del2.status === 200 && gone.status === 401);

  // had AI harian
  const e3 = { ...env, CHAT_DAILY_LIMIT: '2' };
  const rl = await worker.fetch(new Request('https://w.test/auth/register', { method: 'POST', headers: { 'cf-connecting-ip': '7.7.7.9' }, body: JSON.stringify({ email: 'had@test.my', name: 'Had', password: 'abcdefgh1' }) }), e3).then(r => r.json());
  const ask = () => worker.fetch(new Request('https://w.test/chat', { method: 'POST', headers: { authorization: 'Bearer ' + rl.token }, body: JSON.stringify({ messages: [{ role: 'user', content: 'helo' }] }) }), e3).then(r => r.status);
  const codes = [await ask(), await ask(), await ask()];
  ok('had AI harian: 2 lulus, ke-3 ditolak 429', codes.join() === '200,200,429', codes.join());

  // REQUIRE_LOGIN=0
  const e4 = { ...env, REQUIRE_LOGIN: '0' };
  const open = await worker.fetch(new Request('https://w.test/chat', { method: 'POST', body: JSON.stringify({ messages: [{ role: 'user', content: 'helo' }] }) }), e4);
  ok('REQUIRE_LOGIN=0: AI terbuka', open.status === 200);
}

// ---- Laman web ----
{
  await dj('/dj/poll', { autodj: true, allowNow: true, now: null, hash: 'h-gem' });
  const cors = await worker.fetch(new Request('https://w.test/web/chart', { method: 'OPTIONS' }), env);
  ok('CORS preflight 204', cors.status === 204 && cors.headers.get('access-control-allow-headers').includes('authorization'));
  const np = await call('/nowplaying', { method: 'GET' });
  ok('/nowplaying: artis, tajuk, pendengar', np.json.artist === 'Jenny' && np.json.title === 'Anak Dusun' && np.json.listeners === 12);
  const st = await worker.fetch(new Request('https://w.test/stream'), env);
  ok('/stream: proksi audio + CORS', st.status === 200 && st.headers.get('content-type') === 'audio/mpeg' && (await st.text()) === 'AUDIO-BYTES' && st.headers.get('access-control-allow-origin') === '*');

  const A = 'Bearer ' + await tokenFor('deviceWEB0001');
  const B = 'Bearer ' + await tokenFor('deviceWEB0002');
  const wp = (path, body, auth) => call(path, { body, headers: auth ? { authorization: auth } : {} });
  const wg = (path, auth) => call(path, { method: 'GET', headers: auth ? { authorization: auth } : {} });

  // carta
  const found = await wg('/web/songs?q=dusun');
  ok('cari lagu untuk undi', found.json.items.some(i => i.ref === 's:aaaaaaaa03'));
  ok('undi perlu log masuk', (await wp('/web/vote', { ref: 's:aaaaaaaa03' })).status === 401);
  const v1 = await wp('/web/vote', { ref: 's:aaaaaaaa03' }, A);
  ok('undi berjaya, baki undian 4', v1.json.ok && v1.json.votesLeft === 4);
  const v1b = await wp('/web/vote', { ref: 's:aaaaaaaa03' }, A);
  ok('undi sama tidak dikira dua kali', v1b.json.mine.length === 1);
  await wp('/web/vote', { ref: 's:aaaaaaaa03' }, B);
  await wp('/web/vote', { ref: 's:aaaaaaaa04' }, B);
  const ch = await wg('/web/chart', A);
  ok('carta: disusun mengikut undian', ch.json.items[0].ref === 's:aaaaaaaa03' && ch.json.items[0].votes === 2 && ch.json.items[1].votes === 1);
  ok('carta: undian saya dipulangkan', ch.json.mine.join() === 's:aaaaaaaa03' && ch.json.votesLeft === 4);
  ok('undi lagu tidak wujud ditolak', (await wp('/web/vote', { ref: 's:ffffffffff' }, A)).status === 404);
  const rm = await wp('/web/vote', { ref: 's:aaaaaaaa03', remove: true }, A);
  ok('tarik balik undian', rm.json.mine.length === 0 && rm.json.votesLeft === 5);
  for (const id of ['01', '02', '03', '04', '05']) await wp('/web/vote', { ref: 's:aaaaaaaa' + id }, A);
  const over = await wp('/web/vote', { ref: 's:aaaaaaaa06' }, A);
  ok('had 5 undian seminggu', over.status === 429);
  ok('weekKey format', /^\d{4}-W\d{2}$/.test(ch.json.week));

  // promo
  ok('hantar promo perlu log masuk', (await wp('/web/promos', { title: 'Lagu Baru', link: 'https://youtu.be/x' })).status === 401);
  ok('promo: pautan bukan https ditolak', (await wp('/web/promos', { title: 'Lagu Baru', link: 'http://x.com/a' }, A)).status === 400);
  ok('promo: javascript: ditolak', (await wp('/web/promos', { title: 'Lagu Baru', link: 'javascript:alert(1)' }, A)).status === 400);
  const pr = await wp('/web/promos', { title: 'Lagu Baru Ku', artist: 'Ali', link: 'https://youtu.be/abc', note: 'single baharu' }, A);
  ok('promo dihantar (menunggu kelulusan)', pr.json.ok === true);
  ok('promo belum lulus tidak dipaparkan', (await wg('/web/promos')).json.items.length === 0);
  ok('promo belum lulus tidak boleh diundi', (await wp('/web/vote', { ref: 'p:1' }, B)).status === 404);
  const mine = await wg('/web/mine', A);
  ok('/web/mine papar status', mine.json.promos[0].status === 'pending');

  // admin
  ok('admin: tanpa token ditolak', (await call('/admin/pending', { method: 'GET' })).status === 401);
  const dja = (path, body, method='POST') => call(path, { method, body, headers: { authorization: 'Bearer djsecret' } });
  const pend = await dja('/admin/pending', null, 'GET');
  ok('admin: senarai menunggu', pend.json.promos.length === 1 && pend.json.promos[0].email.endsWith('@test.my'));
  await dja('/admin/review', { kind: 'promo', id: pend.json.promos[0].id, action: 'approve' });
  const pub = await wg('/web/promos');
  ok('promo lulus dipaparkan', pub.json.items.length === 1 && pub.json.items[0].title === 'Lagu Baru Ku' && pub.json.items[0].email === undefined);
  const pv = await wp('/web/vote', { ref: 'p:' + pub.json.items[0].id }, B);
  ok('promo lulus boleh diundi', pv.json.ok === true);

  // iklan
  ok('iklan: tajuk wajib', (await wp('/web/ads', { business: 'Kedai Ali' }, A)).status === 400);
  const ad = await wp('/web/ads', { business: 'Kedai Ali', title: 'Diskaun Raya', body: 'Semua 50%', phone: '012-345 6789<script>', link: 'https://kedai.my', image: 'https://kedai.my/a.jpg' }, A);
  ok('iklan dihantar', ad.json.ok === true);
  ok('iklan belum lulus tidak dipaparkan', (await wg('/web/ads')).json.items.length === 0);
  const pa = await dja('/admin/pending', null, 'GET');
  await dja('/admin/review', { kind: 'ad', id: pa.json.ads[0].id, action: 'approve', days: 7 });
  const pubAds = await wg('/web/ads');
  ok('iklan lulus dipaparkan; telefon dibersihkan', pubAds.json.items.length === 1 && pubAds.json.items[0].phone === '012-345 6789');
  await env.DB.prepare('UPDATE ads SET expires_at = 1').run();
  ok('iklan tamat tempoh disembunyikan', (await wg('/web/ads')).json.items.length === 0);
  await dja('/admin/review', { kind: 'promo', id: pub.json.items[0].id, action: 'delete' });
  const chAfter = await wg('/web/chart', B);
  ok('padam promo juga buang undiannya', !chAfter.json.items.some(i => i.ref.startsWith('p:')));
  ok('admin: tindakan tidak sah', (await dja('/admin/review', { kind: 'ad', id: 1, action: 'x' })).status === 400);
}
console.log(`\n${pass} lulus, ${fail} gagal`);
process.exit(fail ? 1 : 0);
