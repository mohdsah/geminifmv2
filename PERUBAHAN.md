# Perubahan v1.1.0

## Radio, notifikasi dan butang
- Perkhidmatan radio ditulis semula: satu pintu kawalan untuk app, notifikasi, widget dan headset.
- **Butang Main/Jeda/Henti** berfungsi di app, notifikasi dan widget (PendingIntent terus ke service).
- Notifikasi media sebenar (MediaStyle + MediaSession): kawalan skrin kunci, butang Bluetooth/headset.
- Audio focus (panggilan telefon), jeda bila headphone dicabut, wake lock (tidak putus bila skrin mati).
- Jeda memutuskan strim; main semula sentiasa siaran langsung terkini (bukan audio lama).
- Status "Jeda" tidak lagi salah semasa buffering; gelung metadata tidak lagi berganda.
- Buka semula app semasa radio berbunyi: paparan terus sepadan (keadaan dibaca dari service).
- Tajuk lagu terus dari strim (ICY) + polling JSON sebagai sandaran; parsing JSON yang betul;
  artis/tajuk tidak lagi berganda; query iTunes di-encode dan seni album di-cache.
- Sleep timer kini dijalankan oleh service (tidak mati jika app ditutup) dan baki masa dipaparkan.
- Equalizer terikat pada sesi audio radio sebenar, tetapan disimpan.
- Offline: tiada lagi crash (NPE), lagu semasa ditonjolkan, butang seterusnya/sebelumnya.

## Reka bentuk
- Tema hijau-hutan malam yang lembut di mata + aksen jed (bukan neon), tipografi dan jarak seragam.
- Skrin utama: seni album besar, status LIVE, butang Main besar di bawah (mudah dicapai ibu jari),
  butang Henti dan Sleep Timer, kelantangan, pintasan Equalizer/Offline/AI.
- Animasi berkelip dibuang; gelombang bunyi kini perlahan dan tenang.
- Semua skrin (Profil, AI chat bergelembung, Equalizer, Offline, Splash, Widget) diseragamkan.

## Butang yang tidak berfungsi
- Butang hubungi/sosial/nilai kini **disembunyikan automatik** jika `AppConfig` kosong.
  Isi nombor/pautan dalam `AppConfig.java` untuk memaparkannya.
- Butang Back berfungsi pada Android 16 (OnBackPressedCallback).
- "Kongsi" menggunakan pautan sebenar (`AppConfig.SHARE_URL`).
- Ikon app ditambah dalam manifest (sebelum ini tiada `android:icon`).

## Keselamatan
- `release.keystore` dan `release.properties` **dibuang dari zip ini**. Anda WAJIB menjana keystore
  baharu dan membuang yang lama daripada sejarah GitHub (kata laluan lama sudah terdedah).
- Auto-update: tiada kebenaran storan, FileProvider dihadkan, semakan kebenaran pasang,
  receiver tidak bocor, semakan SHA-256 pilihan (`sha256` dalam version.json).
- Cleartext HTTP hanya untuk listen2myradio.com; selebihnya HTTPS.
- Proxy AI: had saiz, token pilihan, ralat rangkaian dikendalikan.

## Langkah anda
1. Jana keystore baharu, letak `release.properties` + keystore di luar repo.
2. Isi `AppConfig.java` dan `AI_PROXY_URL` jika mahu.
3. Bina (Android Studio) dan uji pada peranti: kod ini tidak dapat dikompil dalam persekitaran
   semakan. Versi AGP/Gradle/Media3 dalam projek tidak saya ubah.
4. Semasa menerbitkan: naikkan `versionCode/versionName` dalam `version.json`, muat naik APK,
   dan isi `sha256` (`sha256sum GeMiniFm.apk`).

---

# v1.2.0: Request lagu melalui AI Assistant

- AI Assistant kini boleh **request lagu** dan **menukar lagu** yang sedang dimainkan oleh AutoDJ (lihat `../PANDUAN_REQUEST_PENDENGAR.md`).
- Butang pantas dalam skrin AI: *Tukar lagu ini*, *Request lagu*, *Cadangkan lagu*.
- App menghantar ID peranti rawak (untuk had request) dan lagu yang sedang didengar, supaya "lagu ini" difahami.
- `ai-proxy/worker.js` diperluas dengan pangkalan data D1, alat AI (`search_songs`, `request_song`) dan laluan `/dj/*`.
  Tanpa D1, Worker berfungsi seperti sebelum ini (AI biasa tanpa request lagu).
- Fail lapuk daripada projek lama dibuang (termasuk `values-night/` yang menimpa tema baharu dengan warna cyan lama).

- AI proxy kini menggunakan **Google Gemini** (`GEMINI_API_KEY`, lalai `gemini-3.5-flash`, `THINKING_LEVEL` pilihan) dan bukan Anthropic.
- URL Worker lalai `https://geminifm.geminifmr.workers.dev` sudah ditetapkan dalam app pendengar (`AI_PROXY_URL`) dan app DJ (`RequestSettings.DEFAULT_URL`).
- Worker cuba semula model utama dua kali lalu beralih ke model sandaran (`FALLBACK_MODEL`) jika Google membalas 429/500/503/504.

# Ciri DJ: sejarah, notifikasi, larangan dan had

- **Sejarah request** (app DJ → Request pendengar → *Sejarah request*): lagu, masa, 4 aksara terakhir ID peranti (tanpa nama), dan status Diterima / Ditolak / Tamat tempoh / Menunggu beserta sebab.
- **Notifikasi** pada telefon DJ setiap kali request diterima atau ditolak (kanal "Request pendengar"; senyap jika kebenaran notifikasi tidak diberi).
- **Lagu/perkataan dilarang**: padan pada tajuk, artis atau kategori. Lagu itu tidak muncul dalam carian AI dan request terus ditolak (`lagu_dilarang`).
- **Had request sehari** bagi seorang pendengar (0 = tiada had). Ditolak dengan `had_harian`.
- Worker: laluan baharu `GET /dj/history?limit=N` (token DJ); `/dj/poll` menerima `limits:{blocked,daily}`. 66 ujian lulus.
- **Penting:** Worker mesti dikemas kini (`ai-proxy/worker.js`) sebelum app DJ baharu digunakan.

# Akaun pendengar (daftar / log masuk)

- Radio boleh didengar **tanpa akaun**. **AI Assistant** dan **Equalizer** memerlukan akaun (tetamu nampak ajakan log masuk/daftar).
- Skrin baharu: Log masuk/Daftar, Profil (tukar nama, log keluar, padam akaun). Menu laci: "Akaun / Log masuk"; nama pengguna dipaparkan pada pengepala laci.
- Worker: `/auth/register`, `/auth/login`, `/auth/me`, `/auth/logout`, `/auth/profile`, `/auth/delete`. `/chat` kini mewajibkan token sesi (`401 login_required`) apabila D1 dipasang. Matikan dengan pemboleh ubah `REQUIRE_LOGIN=0`.
- Kata laluan: PBKDF2-SHA256 + garam rawak (tidak disimpan teks biasa). Token sesi: hanya hash disimpan, sah 90 hari. Had percubaan gagal (10 / 15 minit), had pendaftaran 10/jam/IP, had AI 100 mesej/hari/akaun (`CHAT_DAILY_LIMIT`).
- Had cooldown/request kini mengikut akaun (bukan peranti). App DJ memaparkan nama akaun dalam sejarah request.
- Tiada pengesahan e-mel dan tiada "lupa kata laluan" (tiada perkhidmatan e-mel); pengguna boleh daftar semula dengan e-mel lain atau minta DJ/admin menetapkan semula.
- Sekatan Equalizer dibuat dalam app (APK yang diubah suai boleh memintasnya); sekatan AI dikuatkuasakan di server.
- 87 ujian Worker lulus.

# Laman web (folder `web/`)

- Laman statik untuk Netlify: pemain radio web (strim dipadankan oleh Worker kerana strim asal `http://`), carta undian mingguan (5 undi/minggu/akaun), promosi lagu baharu, iklan bisnes, akaun (sama dengan app), panel admin (`admin.html`, log masuk dengan DJ_TOKEN).
- Worker: `/stream`, `/nowplaying`, `/web/chart|songs|vote|promos|ads|mine`, `/admin/pending|review`, CORS. Jadual D1 baharu: `promos`, `ads`, `votes`. 118 ujian lulus.
- Promo dan iklan perlu kelulusan admin; iklan ada tempoh tayangan (lalai 30 hari). Pautan mesti https://; YouTube dipaparkan sebagai pemain terbenam.
- Pemboleh ubah pilihan Worker: `STREAM_URL`, `STATUS_URL` (lalai strim listen2myradio).
