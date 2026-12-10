# Proksi AI + jambatan request lagu GeMiniFm (Cloudflare Worker)

Satu fail (`worker.js`) melayan dua perkara:
1. **AI Assistant** untuk app pendengar (`POST /chat`), API key Gemini disimpan di sini, bukan dalam APK.
2. **Request lagu** antara pendengar dan AutoDJ (`/dj/*` untuk app DJ), menggunakan pangkalan data **D1**.

Penyediaan langkah demi langkah (boleh dibuat di pelayar telefon): `../../PANDUAN_REQUEST_PENDENGAR.md`.

## Variable dan binding
| Nama | Jenis | Wajib | Keterangan |
|---|---|---|---|
| `GEMINI_API_KEY` | Secret | ya | API key dari aistudio.google.com |
| `DB` | D1 binding | untuk request lagu | Tanpa ini, Worker hanya AI biasa |
| `DJ_TOKEN` | Secret | untuk request lagu | Kata laluan app DJ (header `Authorization: Bearer`) |
| `APP_TOKEN` | Secret | tidak | Jika ditetapkan, app pendengar mesti hantar header `X-App-Token` (`AI_APP_TOKEN` dalam app) |
| `MODEL` | Variable | tidak | Lalai `gemini-3.5-flash` |
| `FALLBACK_MODEL` | Variable | tidak | Model sandaran jika model utama sesak (503/429); lalai `gemini-2.5-flash` |
| `THINKING_LEVEL` | Variable | tidak | `MINIMAL`/`LOW`/`MEDIUM`/`HIGH` (model gemini-3*; lalai `LOW`) |
| `REQUEST_COOLDOWN_SEC` | Variable | tidak | Jarak antara request satu pendengar, lalai 300 |

## Laluan
| Laluan | Siapa | Keterangan |
|---|---|---|
| `POST /chat` | pendengar | `{messages:[{role,content}], device, now:{title,artist}}` → `{reply, requested}` |
| `GET /status` | sesiapa | `{requests, online, autodj, pending, now}` |
| `GET /dj/ping` | app DJ | semak token |
| `POST /dj/poll` | app DJ | `{autodj, allowNow, now, hash}` → `{needCatalog, requests:[{id,song,mode,title,artist,at}]}` |
| `POST /dj/catalog` | app DJ | `{hash, part, parts, songs:[{id,title,artist,category}]}` (kepingan ≤ 500 lagu, maksimum 2000 jumlah) |
| `POST /dj/ack` | app DJ | `{results:[{id,status:"done"|"rejected",reason}]}` |

## Bagaimana AI "request lagu"
Gemini diberi dua alat yang dijalankan **di Worker**: `search_songs` (cari dalam senarai AutoDJ; tanpa query = cadangan rawak
pelbagai kategori, boleh `exclude` perkataan seperti "raya") dan `request_song` (hanya id sah daripada carian).
Semua peraturan (cooldown, had giliran, lagu semasa, tukar serta-merta) dikuatkuasakan dalam kod Worker, bukan oleh AI.

## Ujian
Memerlukan Node 22+ (menggunakan `node:sqlite` sebagai pengganti D1 dan Gemini palsu):

    cd ai-proxy && npm test      # 43 ujian

## Keselamatan dan had
- Skop AI dikunci kepada GeMiniFm; sejarah 10 mesej terakhir, setiap mesej ≤ 500 aksara, badan permintaan ≤ 12 KB.
- Tambah **Cloudflare Rate Limiting** pada `/chat` dan tetapkan had belanja di Google AI Studio.
- Pelan percuma Workers mempunyai had CPU 10 ms/permintaan; katalog dihantar berkeping 250 lagu supaya setiap permintaan ringan.

## Larangan, had harian dan sejarah (DJ)

- `POST /dj/poll` kini menerima `limits: { blocked: "raya, remix", daily: 5 }` (disimpan dalam jadual `meta`, kunci `blocked` dan `daily`).
- Lagu yang `search`-nya mengandungi perkataan dilarang disisih daripada `search_songs` dan ditolak oleh `request_song` (`lagu_dilarang`).
- `daily` > 0: bilangan request (pending/done) satu peranti dalam 24 jam; lebihan ditolak (`had_harian`).
- `GET /dj/history?limit=50` (Bearer DJ_TOKEN): `{items:[{id,title,artist,mode,status,reason,at,who}]}`; `who` = 4 aksara terakhir ID peranti.

## Akaun pendengar

Jadual D1 `users`, `sessions`, `auth_fail`, `usage` dicipta automatik. `/chat` memerlukan `Authorization: Bearer <token>` daripada `/auth/login` atau `/auth/register`.
Pemboleh ubah pilihan: `REQUIRE_LOGIN` (0 = tutup), `CHAT_DAILY_LIMIT` (lalai 100), `PBKDF2_ITER` (lalai 30000; jangan lebih 100000 pada pelan percuma).
