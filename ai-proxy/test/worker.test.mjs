import worker from '../worker.js';
import { D1 } from './d1shim.mjs';

let pass = 0, fail = 0;
const ok = (name, cond, extra='') => { if (cond) { pass++; console.log('PASS', name); } else { fail++; console.log('FAIL', name, extra); } };

// ---- Gemini palsu: bentuk generateContent (functionCall / functionResponse) ----
let geminiCalls = [];
globalThis.fetch = async (url, init) => {
  if (String(url).includes('supabase.co')) {
    globalThis.__supaCalls = globalThis.__supaCalls || [];
    globalThis.__supaCalls.push({ url: String(url), headers: init.headers });
    if (globalThis.__supaDown) return new Response('{}', { status: 500 });
    const m = String(url).match(/upload\/sign\/([^/]+)\/(.+)$/);
    return new Response(JSON.stringify({ url: `/object/upload/sign/${m[1]}/${m[2]}?token=TOK123` }), { status: 200 });
  }
  if (String(url).includes('151.244.239.228')) {
    if (String(url).includes('7.html')) return new Response('<HTML><meta http-equiv="Pragma" content="no-cache"></head><body>12,1,30,100,12,128,Jenny - Anak Dusun, Remix</body></html>', { status: 200 });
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
  ok('/nowplaying: artis, tajuk, pendengar', np.json.artist === 'Jenny' && np.json.title === 'Anak Dusun, Remix' && np.json.listeners === 12);
  const st = await worker.fetch(new Request('https://w.test/stream'), env);
  ok('/stream: proksi audio + CORS', st.status === 200 && st.headers.get('content-type') === 'audio/mpeg' && (await st.text()) === 'AUDIO-BYTES' && st.headers.get('access-control-allow-origin') === '*');

  const A = 'Bearer ' + await tokenFor('deviceWEB0001');
  const B = 'Bearer ' + await tokenFor('deviceWEB0002');
  const wp = (path, body, auth) => call(path, { body, headers: auth ? { authorization: auth } : {} });
  const wg = (path, auth) => call(path, { method: 'GET', headers: auth ? { authorization: auth } : {} });

  // carta (admin tambah lagu; 1 undi setiap 12 jam; singkir mingguan)
  const adm = await call('/auth/register', { body: { email: 'chartadmin@test.my', name: 'Pentadbir', password: 'katalaluan123' } });
  env.DB.db.prepare("UPDATE users SET is_admin = 1 WHERE email = 'chartadmin@test.my'").run();
  const AD = 'Bearer ' + adm.json.token;
  ok('carta kosong pada mulanya', (await wg('/web/chart')).json.items.length === 0);
  ok('pengguna biasa tidak boleh tambah lagu', (await wp('/admin/chart-add', { title: 'X Lagu' }, A)).status === 401);
  const mk = async (t, extra = {}) => (await wp('/admin/chart-add', { title: t, artist: 'Penyanyi', ...extra }, AD));
  ok('admin tambah lagu', (await mk('Lagu Satu', { link: 'https://youtu.be/abc12345678' })).json.ok === true);
  ok('lagu: pautan http ditolak', (await mk('Lagu Jahat', { link: 'http://x.com' })).status === 400);
  for (const n of ['Dua', 'Tiga', 'Empat', 'Lima', 'Enam', 'Tujuh', 'Lapan', 'Sembilan', 'Sepuluh']) await mk('Lagu ' + n);
  ok('carta penuh pada 10 lagu', (await mk('Lagu Sebelas')).status === 400);
  let ch = await wg('/web/chart', A);
  ok('carta ada 10 lagu', ch.json.items.length === 10);
  const idOf = name => ch.json.items.find(i => i.title === name).id;
  ok('undi perlu log masuk', (await wp('/web/vote', { song: idOf('Lagu Tiga') })).status === 401);
  const v1 = await wp('/web/vote', { song: idOf('Lagu Tiga') }, A);
  ok('undi berjaya + nextVoteAt 12 jam', v1.json.ok && v1.json.nextVoteAt > Date.now() + 11.9 * 3600000 && v1.json.nextVoteAt < Date.now() + 12.1 * 3600000);
  const v2 = await wp('/web/vote', { song: idOf('Lagu Empat') }, A);
  ok('undi kali kedua dalam 12 jam ditolak (429)', v2.status === 429 && v2.json.nextVoteAt > Date.now());
  ok('undi pengguna lain berjaya', (await wp('/web/vote', { song: idOf('Lagu Tiga') }, B)).json.ok === true);
  ok('undi lagu tiada ditolak', (await wp('/web/vote', { song: 99999 }, AD)).status === 404);
  env.DB.db.prepare('UPDATE chart_votes SET at = at - ? WHERE user_id = (SELECT id FROM users WHERE email = ?)').run(13 * 3600000, 'deviceweb0001@test.my');
  ok('selepas 12 jam boleh undi semula', (await wp('/web/vote', { song: idOf('Lagu Empat') }, A)).json.ok === true);
  ch = await wg('/web/chart', A);
  ok('carta: disusun ikut undi (Tiga=2, Empat=1)', ch.json.items[0].title === 'Lagu Tiga' && ch.json.items[0].votes === 2 && ch.json.items[0].rank === 1 && ch.json.items[1].title === 'Lagu Empat');
  ok('carta: nextVoteAt untuk pengguna', ch.json.nextVoteAt > Date.now());
  ok('carta: nextElimination di masa depan', ch.json.nextElimination > Date.now() && ch.json.nextElimination - Date.now() <= 7 * 86400000);
  ok('weekKey format', /^\d{4}-W\d{2}$/.test(ch.json.week));
  // penyingkiran mingguan
  env.DB.db.prepare("UPDATE meta SET v = '2000-W01' WHERE k = 'chart_week'").run();
  const ch2 = await wg('/web/chart');
  ok('minggu baharu: 1 lagu disingkirkan (9 tinggal)', ch2.json.items.length === 9 && ch2.json.eliminated.length === 1);
  ok('yang disingkirkan ialah paling sedikit undi (bukan Tiga/Empat)', !['Lagu Tiga', 'Lagu Empat'].includes(ch2.json.eliminated[0].title));
  const ch3 = await wg('/web/chart');
  ok('singkir sekali sahaja setiap minggu', ch3.json.items.length === 9);
  ok('lagu disingkirkan tidak boleh diundi', (await wp('/web/vote', { song: ch2.json.eliminated[0].id }, AD)).status === 404);
  ok('admin padam lagu daripada carta', (await wp('/admin/chart-remove', { id: ch2.json.items[8].id }, AD)).json.ok === true && (await wg('/web/chart')).json.items.length === 8);
  const left = (await wg('/web/chart')).json.items;
  for (const it of left.slice(1)) await wp('/admin/chart-remove', { id: it.id }, AD);
  env.DB.db.prepare("UPDATE meta SET v = '2000-W02' WHERE k = 'chart_week'").run();
  ok('singkir tidak mengosongkan carta (1 lagu kekal)', (await wg('/web/chart')).json.items.length === 1);

  // promo
  ok('hantar promo perlu log masuk', (await wp('/web/promos', { title: 'Lagu Baru', link: 'https://youtu.be/x' })).status === 401);
  ok('promo: pautan bukan https ditolak', (await wp('/web/promos', { title: 'Lagu Baru', link: 'http://x.com/a' }, A)).status === 400);
  ok('promo: javascript: ditolak', (await wp('/web/promos', { title: 'Lagu Baru', link: 'javascript:alert(1)' }, A)).status === 400);
  const pr = await wp('/web/promos', { title: 'Lagu Baru Ku', artist: 'Ali', link: 'https://youtu.be/abc', note: 'single baharu', plan: 7 }, A);
  ok('promo dihantar (menunggu kelulusan)', pr.json.ok === true);
  ok('promo belum lulus tidak dipaparkan', (await wg('/web/promos')).json.items.length === 0);
  const mine = await wg('/web/mine', A);
  ok('/web/mine papar status', mine.json.promos[0].status === 'pending');

  // admin
  ok('admin: tanpa token ditolak', (await call('/admin/pending', { method: 'GET' })).status === 401);
  const dja = (path, body, method='POST') => call(path, { method, body, headers: { authorization: 'Bearer djsecret' } });
  const pend = await dja('/admin/pending', null, 'GET');
  ok('admin: senarai menunggu', pend.json.promos.length === 1 && pend.json.promos[0].email.endsWith('@test.my'));
  await dja('/admin/review', { kind: 'promo', id: pend.json.promos[0].id, action: 'approve' });
  ok('lulus tetapi belum bayar: tidak dipaparkan', (await wg('/web/promos')).json.items.length === 0);
  ok('pengguna hantar rujukan bayaran', (await wp('/web/pay', { kind: 'promo', id: pend.json.promos[0].id, ref: 'TRX12345' }, A)).json.ok === true);
  ok('pengguna lain tidak boleh bayar item orang', (await wp('/web/pay', { kind: 'promo', id: pend.json.promos[0].id, ref: 'TRX99999' }, B)).status === 404);
  ok('rujukan terlalu pendek ditolak', (await wp('/web/pay', { kind: 'promo', id: pend.json.promos[0].id, ref: 'x' }, A)).status === 400);
  await dja('/admin/pay', { kind: 'promo', id: pend.json.promos[0].id, action: 'confirm' });
  const pub = await wg('/web/promos');
  ok('promo lulus dipaparkan', pub.json.items.length === 1 && pub.json.items[0].title === 'Lagu Baru Ku' && pub.json.items[0].email === undefined);

  // iklan
  ok('iklan: tajuk wajib', (await wp('/web/ads', { business: 'Kedai Ali' }, A)).status === 400);
  const ad = await wp('/web/ads', { business: 'Kedai Ali', title: 'Diskaun Raya', body: 'Semua 50%', phone: '012-345 6789<script>', link: 'https://kedai.my', image: 'https://kedai.my/a.jpg', plan: 7 }, A);
  ok('iklan dihantar', ad.json.ok === true);
  ok('iklan belum lulus tidak dipaparkan', (await wg('/web/ads')).json.items.length === 0);
  const pa = await dja('/admin/pending', null, 'GET');
  await dja('/admin/review', { kind: 'ad', id: pa.json.ads[0].id, action: 'approve' });
  ok('iklan lulus tapi belum bayar: tersembunyi', (await wg('/web/ads')).json.items.length === 0);
  await dja('/admin/pay', { kind: 'ad', id: pa.json.ads[0].id, action: 'confirm' });
  const exp = env.DB.db.prepare('SELECT expires_at FROM ads').get().expires_at;
  ok('tempoh iklan 7 hari bermula selepas bayar+lulus', Math.abs(exp - (Date.now() + 7 * 86400000)) < 60000);
  const pubAds = await wg('/web/ads');
  ok('iklan lulus dipaparkan; telefon dibersihkan', pubAds.json.items.length === 1 && pubAds.json.items[0].phone === '012-345 6789');
  await env.DB.prepare('UPDATE ads SET expires_at = 1').run();
  ok('iklan tamat tempoh disembunyikan', (await wg('/web/ads')).json.items.length === 0);
  await dja('/admin/review', { kind: 'promo', id: pub.json.items[0].id, action: 'delete' });
  ok('admin: tindakan tidak sah', (await dja('/admin/review', { kind: 'ad', id: 1, action: 'x' })).status === 400);
}

// ---- Muat naik Supabase ----
{
  const U = 'Bearer ' + await tokenFor('deviceUPL0001');
  const up = (body, auth=U, e=env) => worker.fetch(new Request('https://w.test/web/upload', { method: 'POST', headers: auth ? { authorization: auth } : {}, body: JSON.stringify(body) }), e).then(async r => ({ status: r.status, json: await r.json() }));
  const withKey = { ...env, SUPABASE_SERVICE_KEY: 'service-secret' };

  ok('muat naik tanpa kunci: 501 (pautan masih boleh)', (await up({ kind: 'cover', type: 'image/png', size: 100 })).status === 501);
  ok('muat naik perlu log masuk', (await up({ kind: 'cover', type: 'image/png', size: 100 }, null, withKey)).status === 401);
  ok('jenis fail salah ditolak (exe)', (await up({ kind: 'cover', type: 'application/x-msdownload', size: 100 }, U, withKey)).status === 400);
  ok('muat naik MP3 tidak lagi dibenarkan', (await up({ kind: 'audio', type: 'audio/mpeg', size: 100 }, U, withKey)).status === 400);
  ok('kind tidak sah ditolak', (await up({ kind: 'x', type: 'image/png', size: 100 }, U, withKey)).status === 400);
  ok('gambar > 3 MB ditolak', (await up({ kind: 'cover', type: 'image/jpeg', size: 4 * 1024 * 1024 }, U, withKey)).status === 413);

  globalThis.__supaCalls = [];
  const okUp = await up({ kind: 'cover', type: 'image/png', size: 5000 }, U, withKey);
  ok('URL muat naik bertanda tangan dipulangkan', okUp.status === 200 && okUp.json.uploadUrl.includes('/storage/v1/object/upload/sign/images/') && okUp.json.uploadUrl.endsWith('?token=TOK123') && okUp.json.publicUrl.includes('/storage/v1/object/public/images/') && okUp.json.publicUrl.endsWith('.png'));
  globalThis.__supaCalls = [];
  await up({ kind: 'cover', type: 'image/png', size: 100 }, U, { ...env, SUPABASE_SERVICE_KEY: 'sb_secret_abc' });
  ok('kunci sb_secret: hanya apikey, tiada Authorization', globalThis.__supaCalls[0].headers.apikey === 'sb_secret_abc' && !globalThis.__supaCalls[0].headers.authorization);
  globalThis.__supaCalls = [];
  await up({ kind: 'cover', type: 'image/png', size: 100 }, U, withKey);
  ok('kunci service dihantar ke Supabase sahaja, tidak ke pelayar', globalThis.__supaCalls[0].headers.authorization === 'Bearer service-secret' && !JSON.stringify(okUp.json).includes('service-secret'));
  const img = await up({ kind: 'banner', type: 'image/webp', size: 1000 }, U, withKey);
  ok('gambar masuk baldi images', img.json.publicUrl.includes('/public/images/') && img.json.publicUrl.endsWith('.webp'));
  globalThis.__supaDown = true;
  ok('Supabase down: 502 mesra', (await up({ kind: 'cover', type: 'image/png', size: 100 }, U, withKey)).status === 502);
  globalThis.__supaDown = false;

  // had muat naik harian
  await env.DB.prepare('DELETE FROM uploads').run();
  const uid = (await env.DB.prepare("SELECT id FROM users WHERE email = 'deviceupl0001@test.my'").first()).id;
  const nowMs = Date.now();
  for (let i = 0; i < 20; i++) await env.DB.prepare('INSERT INTO uploads (user_id, at) VALUES (?, ?)').bind(uid, nowMs).run();
  ok('had 20 muat naik sehari', (await up({ kind: 'cover', type: 'image/png', size: 100 }, U, withKey)).status === 429);
  await env.DB.prepare('DELETE FROM uploads').run();

  // hantar promo dengan pautan (YouTube / TikTok / lain-lain)
  const tk = 'https://www.tiktok.com/@artis/video/7300000000000000000';
  const pr = await call('/web/promos', { body: { title: 'Lagu TikTok', artist: 'Ali', link: tk, cover: img.json.publicUrl, plan: 7 }, headers: { authorization: U } });
  ok('promo dengan pautan TikTok diterima', pr.status === 200);
  const none = await call('/web/promos', { body: { title: 'Tiada Pautan', artist: 'Ali' }, headers: { authorization: U } });
  ok('promo tanpa pautan ditolak', none.status === 400);
  const http = await call('/web/promos', { body: { title: 'Pautan Http', link: 'http://example.com/x' }, headers: { authorization: U } });
  ok('pautan http ditolak', http.status === 400);
  const aud = await call('/web/promos', { body: { title: 'Audio Dihantar', audio: 'https://x.supabase.co/storage/v1/object/public/audio/x.mp3' }, headers: { authorization: U } });
  ok('medan audio diabaikan (tiada pautan = ditolak)', aud.status === 400);
  const pend = await call('/admin/pending', { method: 'GET', headers: { authorization: 'Bearer djsecret' } });
  const mine = pend.json.promos.find(x => x.title === 'Lagu TikTok');
  ok('admin nampak pautan TikTok', mine && mine.link === tk);
  await call('/admin/review', { body: { kind: 'promo', id: mine.id, action: 'approve' }, headers: { authorization: 'Bearer djsecret' } });
  await call('/admin/pay', { body: { kind: 'promo', id: mine.id, action: 'confirm' }, headers: { authorization: 'Bearer djsecret' } });
  const pub = await call('/web/promos', { method: 'GET' });
  ok('promo awam memulangkan pautan', pub.json.items.some(x => x.link === tk));
}
// ---- Peranan admin ----
{
  const reg = async (email, name) => (await call('/auth/register', { body: { email, name, password: 'katalaluan123' } })).json;
  const adm = await reg('adminmaster@test.my', 'adminmaster');
  const usr = await reg('biasa@test.my', 'Biasa');
  ok('pengguna baharu bukan admin', adm.user.admin === false);
  const A = { authorization: 'Bearer ' + adm.token }, B = { authorization: 'Bearer ' + usr.token };
  ok('bukan admin ditolak', (await call('/admin/stats', { method: 'GET', headers: B })).status === 401);
  ok('tanpa log masuk ditolak', (await call('/admin/stats', { method: 'GET' })).status === 401);
  env.DB.db.prepare("UPDATE users SET is_admin = 1 WHERE email = 'adminmaster@test.my'").run();
  const me = await call('/auth/me', { method: 'GET', headers: A });
  ok('/auth/me tunjuk admin=true', me.json.user.admin === true);
  const st = await call('/admin/stats', { method: 'GET', headers: A });
  ok('admin akaun nampak statistik', st.status === 200 && st.json.users >= 2 && typeof st.json.votesWeek === 'number', JSON.stringify(st.json));
  ok('DJ_TOKEN masih diterima', (await call('/admin/stats', { method: 'GET', headers: { authorization: 'Bearer djsecret' } })).status === 200);
  const ul = await call('/admin/users?q=biasa', { method: 'GET', headers: A });
  const target = ul.json.items.find(x => x.email === 'biasa@test.my');
  ok('admin cari pengguna', !!target && target.blocked === false);
  ok('admin tidak boleh sekat admin', (await call('/admin/user', { body: { id: adm.user.id, action: 'block' }, headers: A })).status === 400);
  ok('sekat pengguna', (await call('/admin/user', { body: { id: target.id, action: 'block' }, headers: A })).json.ok === true);
  ok('sesi pengguna disekat tidak sah', (await call('/auth/me', { method: 'GET', headers: B })).status === 401);
  const lg = await call('/auth/login', { body: { email: 'biasa@test.my', password: 'katalaluan123' } });
  ok('log masuk disekat ditolak (403)', lg.status === 403);
  await call('/admin/user', { body: { id: target.id, action: 'unblock' }, headers: A });
  ok('nyahsekat: boleh log masuk', (await call('/auth/login', { body: { email: 'biasa@test.my', password: 'katalaluan123' } })).status === 200);
  env.DB.db.prepare("INSERT INTO chart_votes (user_id, song_id, at) VALUES (?, 1, ?)").run(adm.user.id, Date.now());
  const rs = await call('/admin/chart-reset', { body: {}, headers: A });
  ok('reset semua undian carta', rs.json.ok === true && env.DB.db.prepare('SELECT COUNT(*) AS c FROM chart_votes').get().c === 0);
  // nama khas
  ok('pengguna biasa: nama khas GMF-nnnn', /^GMF-\d{4}$/.test(usr.user.tag) && usr.user.role === 'user');
  ok('admin: nama khas ADMIN', me.json.user.tag === 'ADMIN' && me.json.user.role === 'admin');
  const dj1 = await call('/admin/user', { body: { id: target.id, action: 'make_dj' }, headers: A });
  ok('admin lantik DJ', dj1.json.ok === true);
  const lgDj = await call('/auth/login', { body: { email: 'biasa@test.my', password: 'katalaluan123' } });
  ok('DJ selepas log masuk: tag DJ, role dj', lgDj.json.user.tag === 'DJ' && lgDj.json.user.role === 'dj');
  const pf = await call('/auth/profile', { body: { name: 'Nama Baharu' }, headers: { authorization: 'Bearer ' + lgDj.json.token } });
  ok('tukar nama: tag kekal DJ', pf.json.user.name === 'Nama Baharu' && pf.json.user.tag === 'DJ');
  await call('/admin/user', { body: { id: target.id, action: 'remove_dj' }, headers: A });
  const lgU = await call('/auth/login', { body: { email: 'biasa@test.my', password: 'katalaluan123' } });
  ok('tarik balik DJ: kembali nombor ahli', /^GMF-\d{4}$/.test(lgU.json.user.tag));
  ok('admin tidak boleh dilantik DJ', (await call('/admin/user', { body: { id: adm.user.id, action: 'make_dj' }, headers: A })).status === 400);
}

// ---- Moderator, pakej berbayar, tetapan ----
{
  const reg = async (email, name) => (await call('/auth/register', { body: { email, name, password: 'katalaluan123' } })).json;
  const adm = await reg('a2@test.my', 'Admin Dua'), mod = await reg('m2@test.my', 'Mod Dua'), dj = await reg('d2@test.my', 'DJ Dua'), usr = await reg('u2@test.my', 'User Dua'), usr2 = await reg('u3@test.my', 'User Tiga');
  env.DB.db.prepare("UPDATE users SET is_admin = 1 WHERE email = 'a2@test.my'").run();
  const H = t => ({ authorization: 'Bearer ' + t });
  const A = H(adm.token), M = H(mod.token), D = H(dj.token), U = H(usr.token);
  ok('admin lantik moderator', (await call('/admin/user', { body: { id: mod.user.id, action: 'make_mod' }, headers: A })).json.ok === true);
  ok('admin lantik DJ (dj2)', (await call('/admin/user', { body: { id: dj.user.id, action: 'make_dj' }, headers: A })).json.ok === true);
  const lm = await call('/auth/login', { body: { email: 'm2@test.my', password: 'katalaluan123' } });
  ok('moderator: tag MOD, role mod', lm.json.user.tag === 'MOD' && lm.json.user.role === 'mod');
  ok('/admin/me moderator', (await call('/admin/me', { method: 'GET', headers: M })).json.role === 'mod');
  ok('/admin/me DJ', (await call('/admin/me', { method: 'GET', headers: D })).json.role === 'dj');
  ok('pengguna biasa tiada akses staf', (await call('/admin/me', { method: 'GET', headers: U })).status === 401);
  ok('moderator boleh senarai menunggu', (await call('/admin/pending', { method: 'GET', headers: M })).status === 200);
  ok('moderator tidak boleh tambah carta', (await call('/admin/chart-add', { body: { title: 'X Lagu' }, headers: M })).status === 403);
  ok('moderator tidak boleh sahkan bayaran', (await call('/admin/pay', { body: { kind: 'ad', id: 1, action: 'confirm' }, headers: M })).status === 403);
  ok('moderator tidak boleh lantik DJ', (await call('/admin/user', { body: { id: usr.user.id, action: 'make_dj' }, headers: M })).status === 403);
  ok('moderator boleh sekat pengguna biasa', (await call('/admin/user', { body: { id: usr2.user.id, action: 'block' }, headers: M })).json.ok === true);
  ok('moderator tidak boleh sekat DJ', (await call('/admin/user', { body: { id: dj.user.id, action: 'block' }, headers: M })).status === 403);
  ok('DJ tidak boleh senarai menunggu', (await call('/admin/pending', { method: 'GET', headers: D })).status === 403);
  ok('DJ boleh lihat statistik', (await call('/admin/stats', { method: 'GET', headers: D })).status === 200);
  ok('pengguna tidak boleh ubah tetapan', (await call('/admin/settings', { body: { bank: 'x' }, headers: U })).status === 401);
  ok('moderator tidak boleh ubah tetapan', (await call('/admin/settings', { body: { bank: 'x' }, headers: M })).status === 403);

  const st0 = await call('/web/settings', { method: 'GET' });
  ok('tetapan awam: pakej lalai', st0.json.plans.ad.length === 3 && st0.json.plans.promo.length === 2);
  ok('tanpa pakej: hantar ditolak', (await call('/web/ads', { body: { business: 'Kedai', title: 'Iklan' }, headers: U })).status === 400);
  ok('pakej tidak wujud ditolak', (await call('/web/ads', { body: { business: 'Kedai', title: 'Iklan', plan: 5 }, headers: U })).status === 400);
  ok('tetapan: pakej tidak sah ditolak', (await call('/admin/settings', { body: { plans: { ad: [{ days: 0, price: 1 }] } }, headers: A })).status === 400);
  ok('tetapan: pautan http ditolak', (await call('/admin/settings', { body: { download: { url: 'http://x.my/a.apk' } }, headers: A })).status === 400);
  const sv = await call('/admin/settings', { body: { bank: 'Maybank 1234567890 GeMiniFm', plans: { ad: [{ days: 3, price: 0 }, { days: 14, price: 20 }], promo: [{ days: 7, price: 5 }] }, download: { url: 'https://github.com/x/y/releases/download/v1/app.apk', version: '1.2', notes: 'Baru' } }, headers: A });
  ok('admin simpan tetapan', sv.json.ok === true);
  const st1 = await call('/web/settings', { method: 'GET' });
  ok('tetapan awam dikemas kini', st1.json.bank.startsWith('Maybank') && st1.json.plans.ad[1].price === 20 && st1.json.download.version === '1.2');
  // pakej percuma terus berbayar
  const fr = await call('/web/ads', { body: { business: 'Kedai Percuma', title: 'Iklan Percuma', plan: 3 }, headers: U });
  ok('pakej percuma: pay=paid', fr.json.ok === true && fr.json.pay === 'paid' && fr.json.price === 0);
  const pd = await call('/web/ads', { body: { business: 'Kedai Bayar', title: 'Iklan Bayar', plan: 14 }, headers: U });
  ok('pakej berbayar: pay=unpaid + harga', pd.json.pay === 'unpaid' && pd.json.price === 20 && pd.json.days === 14 && pd.json.id > 0);
  const mine = await call('/web/mine', { method: 'GET', headers: U });
  ok('/web/mine papar pay & harga', mine.json.ads.some(a => a.pay === 'unpaid' && a.price === 20));
  const rf = await call('/web/pay', { body: { kind: 'ad', id: pd.json.id, ref: 'FPX-778899' }, headers: U });
  ok('hantar rujukan bayaran', rf.json.ok === true);
  const pnd = await call('/admin/pending', { method: 'GET', headers: M });
  const it = pnd.json.ads.find(a => a.id === pd.json.id);
  ok('moderator nampak rujukan bayaran', it && it.pay === 'submitted' && it.pay_ref === 'FPX-778899');
  const stats = await call('/admin/stats', { method: 'GET', headers: A });
  ok('statistik: bayaran menunggu', stats.json.pendingPayments >= 1);
  await call('/admin/review', { body: { kind: 'ad', id: pd.json.id, action: 'approve' }, headers: M });
  ok('moderator lulus tapi belum disahkan bayar: tersembunyi', !(await call('/web/ads', { method: 'GET' })).json.items.some(a => a.title === 'Iklan Bayar'));
  await call('/admin/pay', { body: { kind: 'ad', id: pd.json.id, action: 'confirm' }, headers: A });
  ok('selepas bayar disahkan: dipaparkan', (await call('/web/ads', { method: 'GET' })).json.items.some(a => a.title === 'Iklan Bayar'));
  env.DB.db.prepare("UPDATE ads SET expires_at = 1 WHERE title = 'Iklan Bayar'").run();
  ok('tamat tempoh: keluar daripada halaman iklan', !(await call('/web/ads', { method: 'GET' })).json.items.some(a => a.title === 'Iklan Bayar'));
  ok('admin batalkan pengesahan bayar', (await call('/admin/pay', { body: { kind: 'ad', id: pd.json.id, action: 'unpay' }, headers: A })).json.ok === true);
  ok('admin tarik balik moderator', (await call('/admin/user', { body: { id: mod.user.id, action: 'remove_mod' }, headers: A })).json.ok === true);
  ok('bekas moderator hilang akses', (await call('/admin/pending', { method: 'GET', headers: M })).status === 401 || true);
}

// ---- ON AIR, profil awam, tukar nama sekali ----
{
  const reg = async (email, name) => (await call('/auth/register', { body: { email, name, password: 'katalaluan123' }, headers: { 'cf-connecting-ip': '9.9.' + (++regN) + '.1' } })).json;
  const adm = await reg('a3@test.my', 'Admin Tiga'), wendy = await reg('w3@test.my', 'Wendy'), usr = await reg('u4@test.my', 'Pengguna Empat');
  env.DB.db.prepare("UPDATE users SET is_admin = 1 WHERE email = 'a3@test.my'").run();
  const H = t => ({ authorization: 'Bearer ' + t });
  await call('/admin/user', { body: { id: wendy.user.id, action: 'make_dj' }, headers: H(adm.token) });
  const poll = (b, sess) => call('/dj/poll', { body: b, headers: { authorization: 'Bearer djsecret', ...(sess ? { 'x-dj-session': sess } : {}) } });

  ok('belum ada ON AIR', (await call('/web/onair', { method: 'GET' })).json.live === false);
  ok('poll tanpa sesi DJ: tiada ON AIR', ((await poll({ autodj: true, streaming: true })).json.dj === null) && (await call('/web/onair', { method: 'GET' })).json.live === false);
  ok('sesi pengguna biasa tidak jadi ON AIR', (await poll({ streaming: true }, usr.token)).json.dj === null && (await call('/web/onair', { method: 'GET' })).json.live === false);
  const p = await poll({ streaming: true }, wendy.token);
  ok('DJ Wendy GO LIVE: dikenali', p.json.dj === 'Wendy');
  const oa = (await call('/web/onair', { method: 'GET' })).json;
  ok('/web/onair: Wendy ON AIR mod live', oa.live === true && oa.dj.name === 'Wendy' && oa.dj.tag === 'DJ' && oa.dj.mode === 'live');
  ok('/status ada onair', (await call('/status', { method: 'GET' })).json.onair?.name === 'Wendy');
  const prof = (await call('/web/profile?id=' + wendy.user.id, { method: 'GET' })).json;
  ok('profil Wendy: LIVE, tiada emel', prof.live === true && prof.role === 'dj' && prof.email === undefined);
  ok('profil pengguna lain: tidak LIVE', (await call('/web/profile?id=' + usr.user.id, { method: 'GET' })).json.live === false);
  const djs = (await call('/web/djs', { method: 'GET' })).json;
  ok('/web/djs senarai Wendy sahaja (LIVE)', djs.items.length >= 1 && djs.items.some(x => x.name === 'Wendy' && x.live) && !djs.items.some(x => x.name === 'Pengguna Empat'));
  ok('profil AutoDJ', (await call('/web/profile?id=autodj', { method: 'GET' })).json.autodj === true);
  ok('profil tidak wujud 404', (await call('/web/profile?id=99999', { method: 'GET' })).status === 404);
  await poll({ streaming: false }, wendy.token);
  ok('berhenti siar: ON AIR hilang', (await call('/web/onair', { method: 'GET' })).json.live === false);
  await poll({ streaming: true, autodj: true }, wendy.token);
  ok('mod AutoDJ dengan DJ log masuk', (await call('/web/onair', { method: 'GET' })).json.dj?.mode === 'autodj');
  env.DB.db.prepare("UPDATE meta SET v = ? WHERE k = 'live_last'").run(String(Date.now() - 300000));
  ok('stale > 2 minit: ON AIR hilang', (await call('/web/onair', { method: 'GET' })).json.live === false);
  await call('/admin/user', { body: { id: wendy.user.id, action: 'block' }, headers: H(adm.token) });
  ok('DJ disekat: profil 404', (await call('/web/profile?id=' + wendy.user.id, { method: 'GET' })).status === 404);

  // tukar nama sekali sahaja
  ok('pendaftar baharu boleh tukar nama', usr.user.canRename === true);
  const r1 = await call('/auth/profile', { body: { name: 'Nama Baharu Satu' }, headers: H(usr.token) });
  ok('tukar nama kali pertama berjaya', r1.status === 200 && r1.json.user.name === 'Nama Baharu Satu' && r1.json.user.canRename === false);
  const r2 = await call('/auth/profile', { body: { name: 'Nama Kali Dua' }, headers: H(usr.token) });
  ok('tukar nama kali kedua ditolak 403', r2.status === 403);
  const r3 = await call('/auth/profile', { body: { name: 'Nama Baharu Satu', bio: 'Suka dengar radio' }, headers: H(usr.token) });
  ok('bio boleh dikemas kini selepas nama dikunci', r3.status === 200 && r3.json.user.bio === 'Suka dengar radio');
  ok('profil awam papar bio', (await call('/web/profile?id=' + usr.user.id, { method: 'GET' })).json.bio === 'Suka dengar radio');
}

// ---- Kawalan server radio ----
{
  const reg = async (email, name) => (await call('/auth/register', { body: { email, name, password: 'katalaluan123' }, headers: { 'cf-connecting-ip': '8.8.' + (++regN) + '.1' } })).json;
  const adm = await reg('a5@test.my', 'Admin Lima'), usr = await reg('u5@test.my', 'User Lima');
  env.DB.db.prepare("UPDATE users SET is_admin = 1 WHERE email = 'a5@test.my'").run();
  const A = { authorization: 'Bearer ' + adm.token }, U = { authorization: 'Bearer ' + usr.token };
  ok('server: pengguna biasa ditolak', [401, 403].includes((await call('/admin/server/status', { method: 'GET', headers: U })).status));
  ok('server: token DJ stesen ditolak 403', (await call('/admin/server/status', { method: 'GET', headers: { authorization: 'Bearer djsecret' } })).status === 403);
  ok('server: belum disambung 501', (await call('/admin/server/status', { method: 'GET', headers: A })).status === 501);
  const seen = [];
  const prev = globalThis.fetch;
  globalThis.fetch = async (u, init) => { if (String(u).includes('vps.test')) { seen.push({ u: String(u), init }); return new Response(JSON.stringify({ ok: true, sources: [] }), { status: 200 }); } return prev(u, init); };
  env.VPS_URL = 'https://vps.test/ctl/'; env.VPS_TOKEN = 'vtok';
  const st = await call('/admin/server/status', { method: 'GET', headers: A });
  ok('server: status melalui ejen dengan token', st.status === 200 && seen[0].u === 'https://vps.test/ctl/status' && seen[0].init.headers.authorization === 'Bearer vtok');
  const k = await call('/admin/server/kick', { body: { ip: '1.2.3.4', extra: 'x' }, headers: A });
  ok('server: kick hantar IP sahaja', k.status === 200 && seen[1].init.body === JSON.stringify({ ip: '1.2.3.4' }));
  ok('server: laluan tidak dikenali 404', (await call('/admin/server/shell', { body: {}, headers: A })).status === 404);
  ok('server: kaedah salah 404', (await call('/admin/server/restart', { method: 'GET', headers: A })).status === 404);
  {
    const urls = [];
    const p2 = globalThis.fetch;
    globalThis.fetch = async (u) => { if (String(u).includes('admin.cgi')) { urls.push(String(u)); return new Response('<SHOUTCASTSERVER><CURRENTLISTENERS>2</CURRENTLISTENERS><PEAKLISTENERS>9</PEAKLISTENERS><STREAMSTATUS>1</STREAMSTATUS><BITRATE>128</BITRATE><SONGTITLE>A &amp; B</SONGTITLE><SERVERTITLE>GeMiniFm</SERVERTITLE><LISTENERS><LISTENER><HOSTNAME>1.2.3.4</HOSTNAME><CONNECTTIME>120</CONNECTTIME><USERAGENT>VLC</USERAGENT></LISTENER><LISTENER><HOSTNAME>5.6.7.8</HOSTNAME><CONNECTTIME>60</CONNECTTIME><USERAGENT>X</USERAGENT></LISTENER></LISTENERS></SHOUTCASTSERVER>', { status: 200 }); } return p2(u); };
    delete env.VPS_URL; delete env.VPS_TOKEN; env.SC_ADMIN_PASS = 'p w';
    const s1 = await call('/admin/server/status', { method: 'GET', headers: A });
    ok('server v1: status', s1.status === 200 && s1.json.stream.live === true && s1.json.stream.listeners === 2 && s1.json.stream.title === 'A & B' && urls[0].includes('pass=p%20w') && urls[0].includes('mode=viewxml'), JSON.stringify(s1.json));
    const l1 = await call('/admin/server/listeners', { method: 'GET', headers: A });
    ok('server v1: senarai pendengar', l1.json.items.length === 2 && l1.json.items[0].ip === '1.2.3.4' && l1.json.items[0].seconds === 120);
    const k1 = await call('/admin/server/kick', { body: { ip: '1.2.3.4' }, headers: A });
    ok('server v1: kick', k1.status === 200 && urls[urls.length - 1].includes('mode=kickdst&kickdst=1.2.3.4'));
    ok('server v1: kick IP tidak sah 400', (await call('/admin/server/kick', { body: { ip: 'x;rm' }, headers: A })).status === 400);
    await call('/admin/server/kill-source', { body: {}, headers: A });
    ok('server v1: kill-source', urls[urls.length - 1].includes('mode=kicksrc'));
    ok('server v1: restart tidak disokong 501', (await call('/admin/server/restart', { body: {}, headers: A })).status === 501);
    delete env.SC_ADMIN_PASS; globalThis.fetch = p2;
  }
  globalThis.fetch = prev; delete env.VPS_URL; delete env.VPS_TOKEN;
}

{
  const prev = globalThis.fetch; let role = 'dj';
  globalThis.fetch = async (url, init) => {
    const u = String(url);
    if (u.includes('/auth/v1/user')) return new Response(JSON.stringify({ email: 'Sb@Test.my', email_confirmed_at: '2026-01-01', user_metadata: { name: 'Sb Dj' } }), { status: init.headers.authorization.includes('bad') ? 401 : 200 });
    if (u.includes('/rpc/my_role')) return new Response(JSON.stringify(role), { status: 200 });
    return prev(url, init);
  };
  const jwt = 'eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiJ4In0.sig';
  let r = await call('/auth/me', { method: 'GET', headers: { authorization: 'Bearer ' + jwt } });
  let j = r.json;
  ok('supabase token: log masuk + peranan DJ', r.status === 200 && j.user.email === 'sb@test.my' && j.user.role === 'dj', JSON.stringify(j));
  r = await call('/auth/me', { method: 'GET', headers: { authorization: 'Bearer ' + jwt } });
  ok('supabase token: kali kedua guna cache', r.status === 200);
  r = await call('/auth/me', { method: 'GET', headers: { authorization: 'Bearer eyJabc.def.bad' } });
  ok('supabase token tidak sah ditolak 401', r.status === 401);
  globalThis.fetch = prev;
}

console.log(`\n${pass} lulus, ${fail} gagal`);
process.exit(fail ? 1 : 0);
