'use strict';
(function () {
  const API = window.GEMINI_CONFIG.API;
  const $ = (s, r) => (r || document).querySelector(s);
  const store = {
    get(k) { try { return localStorage.getItem(k) || ''; } catch (e) { return ''; } },
    set(k, v) { try { localStorage.setItem(k, v); } catch (e) {} },
    del(k) { try { localStorage.removeItem(k); } catch (e) {} },
  };

  // Elemen selamat: semua teks pengguna guna textContent (tiada innerHTML).
  function h(tag, attrs, ...kids) {
    const el = document.createElement(tag);
    for (const [k, v] of Object.entries(attrs || {})) {
      if (v == null || v === false) continue;
      if (k === 'class') el.className = v;
      else if (k.startsWith('on')) el.addEventListener(k.slice(2), v);
      else if (k === 'href' || k === 'src') { if (/^(https:|tel:|#|logo\.jpg)/.test(v)) el.setAttribute(k, v); }
      else el.setAttribute(k, v);
    }
    for (const kid of kids.flat()) if (kid != null && kid !== false) el.append(kid.nodeType ? kid : document.createTextNode(String(kid)));
    return el;
  }
  const clear = el => { while (el.firstChild) el.removeChild(el.firstChild); return el; };

  // ---------- API & sesi ----------
  const session = {
    token: () => store.get('gm_token'),
    name: () => store.get('gm_name'),
    email: () => store.get('gm_email'),
    in: () => !!store.get('gm_token'),
    save(r) { store.set('gm_token', r.token || session.token()); store.set('gm_name', r.user.name); store.set('gm_email', r.user.email); },
    clear() { store.del('gm_token'); store.del('gm_name'); store.del('gm_email'); },
  };

  async function api(path, body) {
    const headers = {};
    if (session.token()) headers.Authorization = 'Bearer ' + session.token();
    const opt = { headers };
    if (body !== undefined) { opt.method = 'POST'; headers['Content-Type'] = 'application/json'; opt.body = JSON.stringify(body); }
    let res;
    try { res = await fetch(API + path, opt); } catch (e) { throw new Error('Gagal menyambung. Semak sambungan internet.'); }
    let data = {};
    try { data = await res.json(); } catch (e) {}
    if (res.status === 401 && session.in() && !path.startsWith('/auth/login')) { session.clear(); renderNav(); }
    if (!res.ok) throw new Error(data.error || 'Ralat pelayan (' + res.status + ')');
    return data;
  }

  const note = (kind, text) => h('div', { class: 'msg ' + kind, role: kind === 'err' ? 'alert' : 'status' }, text);

  function needLogin(what) {
    return h('div', { class: 'card' }, h('p', {}, what + ' memerlukan akaun (percuma).'), h('a', { class: 'btn', href: '#/akaun' }, 'Log masuk / Daftar'));
  }

  // ---------- Pemain ----------
  const audio = $('#audio'), playBtn = $('#playBtn');
  let playing = false;
  function setPlaying(p) { playing = p; playBtn.textContent = p ? '❚❚' : '▶'; }
  playBtn.addEventListener('click', async () => {
    if (playing) { audio.pause(); audio.removeAttribute('src'); audio.load(); setPlaying(false); return; }
    audio.src = API + '/stream?t=' + Date.now();
    try { await audio.play(); setPlaying(true); } catch (e) { setPlaying(false); $('#pArtist').textContent = 'Tidak dapat memainkan strim. Cuba lagi.'; }
  });
  audio.addEventListener('error', () => { if (audio.getAttribute('src')) { setPlaying(false); $('#pArtist').textContent = 'Strim terputus. Tekan main semula.'; } });
  $('#vol').addEventListener('input', e => { audio.volume = +e.target.value; });
  audio.volume = 0.9;

  let now = { artist: '', title: '', listeners: null };
  async function pollNow() {
    try {
      now = await (await fetch(API + '/nowplaying')).json();
      $('#pTitle').textContent = now.title || 'GeMiniFm';
      $('#pArtist').textContent = now.artist || (playing ? 'Siaran langsung' : 'Tekan main untuk mendengar siaran langsung');
      const t = $('#npTitle'), a = $('#npArtist');
      if (t) t.textContent = now.title || 'GeMiniFm';
      if (a) a.textContent = now.artist || '';
    } catch (e) {}
  }
  setInterval(pollNow, 15000);

  // ---------- Paparan ----------
  const views = {};

  views[''] = async el => {
    clear(el).append(
      h('div', { class: 'card hero' },
        h('img', { src: 'logo.jpg', alt: '' }),
        h('div', { class: 'meta' },
          h('span', { class: 'live' }, h('i'), 'Siaran langsung'),
          h('div', { class: 'np-title', id: 'npTitle' }, now.title || 'GeMiniFm'),
          h('div', { class: 'np-artist', id: 'npArtist' }, now.artist || ''),
          h('p', { class: 'sub' }, 'Radio Online Borneo. Undi lagu kegemaran anda, dengar lagu baharu dan lihat iklan bisnes tempatan.'))),
      h('h2', {}, 'Teroka'),
      h('div', { class: 'grid' },
        h('a', { class: 'card', href: '#/carta', style: 'text-decoration:none;color:inherit' }, h('b', {}, '🏆 Carta Lagu'), h('p', { class: 'sub' }, 'Undi 5 lagu kegemaran setiap minggu.')),
        h('a', { class: 'card', href: '#/promo', style: 'text-decoration:none;color:inherit' }, h('b', {}, '🎵 Lagu Baru'), h('p', { class: 'sub' }, 'Promosi lagu baharu daripada artis.')),
        h('a', { class: 'card', href: '#/iklan', style: 'text-decoration:none;color:inherit' }, h('b', {}, '📣 Iklan Bisnes'), h('p', { class: 'sub' }, 'Pasang iklan bisnes anda di sini.'))));
    pollNow();
  };

  // --- Carta ---
  let chartWeek = 'current';
  views.carta = async el => {
    clear(el).append(h('h1', {}, '🏆 Carta Lagu Mingguan'), h('p', { class: 'sub' }, 'Setiap pendengar berdaftar boleh mengundi sehingga 5 lagu seminggu. Carta bermula semula setiap Isnin.'));
    const tabs = h('div', { class: 'tabs' },
      h('button', { class: 'btn ' + (chartWeek === 'current' ? '' : 'ghost') + ' sm', onclick: () => { chartWeek = 'current'; views.carta(el); } }, 'Minggu ini'),
      h('button', { class: 'btn ' + (chartWeek === 'previous' ? '' : 'ghost') + ' sm', onclick: () => { chartWeek = 'previous'; views.carta(el); } }, 'Minggu lepas'));
    const body = h('div', {}, 'Memuatkan…');
    el.append(tabs, body);
    let d;
    try { d = await api('/web/chart?week=' + chartWeek); } catch (e) { clear(body).append(note('err', e.message)); return; }
    const mine = new Set(d.mine || []);
    let left = d.votesLeft;
    clear(body);
    if (session.in() && chartWeek === 'current') body.append(h('p', { class: 'sub' }, 'Baki undian anda minggu ini: ' + left));
    const list = h('ul', { class: 'list' });
    if (!d.items.length) list.append(h('li', { class: 'empty' }, 'Belum ada undian. Jadilah yang pertama!'));
    d.items.forEach((it, i) => list.append(songRow(it, i + 1, mine, chartWeek === 'current', () => views.carta(el))));
    body.append(list);
    if (chartWeek === 'current') {
      body.append(h('h2', {}, 'Cari lagu untuk diundi'));
      if (!session.in()) { body.append(needLogin('Mengundi')); return; }
      const q = h('input', { type: 'search', placeholder: 'Taip tajuk atau artis…', 'aria-label': 'Cari lagu' });
      const res = h('ul', { class: 'list', style: 'margin-top:10px' });
      let timer;
      const run = async () => {
        try {
          const r = await api('/web/songs?q=' + encodeURIComponent(q.value.trim()));
          clear(res);
          if (!r.items.length) res.append(h('li', { class: 'empty' }, 'Tiada lagu dijumpai.'));
          r.items.forEach(it => res.append(songRow(it, null, mine, true, () => views.carta(el))));
        } catch (e) { clear(res).append(note('err', e.message)); }
      };
      q.addEventListener('input', () => { clearTimeout(timer); timer = setTimeout(run, 300); });
      body.append(q, res);
      run();
    }
  };

  function songRow(it, rank, mine, canVote, refresh) {
    const voted = mine.has(it.ref);
    const btn = h('button', { class: 'btn sm ' + (voted ? 'ghost' : ''), onclick: async ev => {
      ev.target.disabled = true;
      try { await api('/web/vote', { ref: it.ref, remove: voted }); refresh(); }
      catch (e) { ev.target.disabled = false; alert(e.message); }
    } }, voted ? 'Tarik balik' : '👍 Undi');
    return h('li', { class: 'row' },
      rank ? h('div', { class: 'rank' + (rank <= 3 ? ' top' : '') }, rank) : null,
      h('div', { class: 't' }, h('b', {}, it.title), h('span', {}, it.artist || '')),
      it.votes != null ? h('div', { class: 'votes' }, it.votes + ' undi') : null,
      canVote && session.in() ? btn : null);
  }

  // --- Promo ---
  function ytId(u) {
    try {
      const x = new URL(u);
      if (x.hostname === 'youtu.be') return x.pathname.slice(1, 12);
      if (/(^|\.)youtube\.com$/.test(x.hostname)) {
        if (x.searchParams.get('v')) return x.searchParams.get('v').slice(0, 11);
        const m = x.pathname.match(/^\/(shorts|embed)\/([\w-]{11})/);
        if (m) return m[2];
      }
    } catch (e) {}
    return '';
  }

  views.promo = async el => {
    clear(el).append(h('h1', {}, '🎵 Lagu Baru'), h('p', { class: 'sub' }, 'Lagu baharu yang dipromosikan oleh artis. Hantar lagu anda; ia dipaparkan selepas diluluskan admin.'));
    const list = h('div', { class: 'grid' }, 'Memuatkan…');
    el.append(list);
    try {
      const d = await api('/web/promos');
      clear(list);
      if (!d.items.length) list.append(h('div', { class: 'empty' }, 'Belum ada lagu baharu.'));
      for (const p of d.items) {
        const id = ytId(p.link);
        list.append(h('div', { class: 'card promo' },
          p.cover ? h('img', { src: p.cover, alt: '', style: 'width:100%;max-height:180px;object-fit:cover;border-radius:12px;margin-bottom:10px', loading: 'lazy', referrerpolicy: 'no-referrer' }) : null,
          h('h3', {}, p.title), h('div', { class: 'sub' }, p.artist), p.note ? h('p', {}, p.note) : null,
          id ? h('iframe', { class: 'embed', src: 'https://www.youtube-nocookie.com/embed/' + id, allow: 'encrypted-media', loading: 'lazy', title: p.title, referrerpolicy: 'no-referrer' })
             : h('a', { class: 'btn sm', href: p.link, target: '_blank', rel: 'noopener noreferrer' }, '▶ Dengar')));
      }
    } catch (e) { clear(list).append(note('err', e.message)); }
    el.append(h('h2', {}, 'Hantar lagu anda'));
    el.append(session.in() ? promoForm() : needLogin('Menghantar lagu'));
  };

  function field(label, input) { return [h('label', {}, label), input]; }

  function promoForm() {
    const f = { title: h('input', { maxlength: 80 }), artist: h('input', { maxlength: 60 }), link: h('input', { type: 'url', placeholder: 'https://youtu.be/…' }), cover: h('input', { type: 'url', placeholder: 'https://… (pilihan)' }), note: h('textarea', { maxlength: 300 }) };
    const out = h('div');
    const btn = h('button', { class: 'btn', style: 'margin-top:14px', onclick: async () => {
      btn.disabled = true; clear(out);
      try {
        const r = await api('/web/promos', { title: f.title.value, artist: f.artist.value, link: f.link.value, cover: f.cover.value, note: f.note.value });
        out.append(note('ok', r.message)); Object.values(f).forEach(i => { i.value = ''; });
      } catch (e) { out.append(note('err', e.message)); }
      btn.disabled = false;
    } }, 'Hantar untuk kelulusan');
    return h('div', { class: 'card' }, field('Tajuk lagu', f.title), field('Artis', f.artist), field('Pautan lagu (YouTube, Spotify, SoundCloud)', f.link), field('Pautan gambar sampul', f.cover), field('Nota ringkas', f.note), btn, out);
  }

  // --- Iklan ---
  views.iklan = async el => {
    clear(el).append(h('h1', {}, '📣 Iklan Bisnes'), h('p', { class: 'sub' }, 'Bisnes tempatan yang menyokong GeMiniFm.'));
    const list = h('div', { class: 'grid' }, 'Memuatkan…');
    el.append(list);
    try {
      const d = await api('/web/ads');
      clear(list);
      if (!d.items.length) list.append(h('div', { class: 'empty' }, 'Belum ada iklan. Pasang iklan pertama anda!'));
      for (const a of d.items) {
        list.append(h('div', { class: 'card ad' },
          a.image ? h('img', { src: a.image, alt: '', loading: 'lazy', referrerpolicy: 'no-referrer' }) : null,
          h('div', { class: 'biz' }, a.business), h('h3', {}, a.title), a.body ? h('p', {}, a.body) : null,
          h('div', { style: 'display:flex;gap:8px;flex-wrap:wrap' },
            a.phone ? h('a', { class: 'btn sm', href: 'tel:' + a.phone.replace(/[^0-9+]/g, '') }, '📞 ' + a.phone) : null,
            a.link ? h('a', { class: 'btn sm ghost', href: a.link, target: '_blank', rel: 'noopener noreferrer' }, 'Layari') : null)));
      }
    } catch (e) { clear(list).append(note('err', e.message)); }
    el.append(h('h2', {}, 'Pasang iklan'));
    el.append(session.in() ? adForm() : needLogin('Memasang iklan'));
  };

  function adForm() {
    const f = { business: h('input', { maxlength: 60 }), title: h('input', { maxlength: 80 }), body: h('textarea', { maxlength: 500 }), phone: h('input', { type: 'tel', maxlength: 20 }), link: h('input', { type: 'url', placeholder: 'https://…' }), image: h('input', { type: 'url', placeholder: 'https://… (pilihan)' }) };
    const out = h('div');
    const btn = h('button', { class: 'btn', style: 'margin-top:14px', onclick: async () => {
      btn.disabled = true; clear(out);
      try {
        const r = await api('/web/ads', Object.fromEntries(Object.entries(f).map(([k, v]) => [k, v.value])));
        out.append(note('ok', r.message)); Object.values(f).forEach(i => { i.value = ''; });
      } catch (e) { out.append(note('err', e.message)); }
      btn.disabled = false;
    } }, 'Hantar untuk kelulusan');
    return h('div', { class: 'card' }, field('Nama bisnes', f.business), field('Tajuk iklan', f.title), field('Butiran', f.body), field('No. telefon', f.phone), field('Pautan laman / media sosial', f.link), field('Pautan gambar iklan', f.image), btn, out,
      h('p', { class: 'sub', style: 'margin-top:12px' }, 'Iklan dipaparkan selepas diluluskan admin dan mempunyai tempoh tayangan.'));
  }

  // --- Akaun ---
  let regMode = false;
  views.akaun = async el => {
    clear(el);
    if (session.in()) return profile(el);
    const f = { name: h('input', { maxlength: 30, autocomplete: 'name' }), email: h('input', { type: 'email', autocomplete: 'email' }), pass: h('input', { type: 'password', autocomplete: regMode ? 'new-password' : 'current-password' }) };
    const out = h('div');
    const submit = h('button', { class: 'btn', style: 'margin-top:14px;width:100%', onclick: async () => {
      submit.disabled = true; clear(out);
      try {
        const r = regMode ? await api('/auth/register', { name: f.name.value, email: f.email.value, password: f.pass.value })
                          : await api('/auth/login', { email: f.email.value, password: f.pass.value });
        session.save(r); renderNav(); location.hash = '#/';
      } catch (e) { out.append(note('err', e.message)); submit.disabled = false; }
    } }, regMode ? 'Daftar akaun' : 'Log masuk');
    el.append(h('h1', {}, regMode ? 'Daftar akaun' : 'Log masuk'),
      h('p', { class: 'sub' }, 'Akaun yang sama digunakan di app GeMiniFm dan laman web ini.'),
      h('div', { class: 'card', style: 'max-width:440px' },
        regMode ? field('Nama paparan', f.name) : null, field('E-mel', f.email), field(regMode ? 'Kata laluan (min. 8 aksara)' : 'Kata laluan', f.pass), submit, out,
        h('p', { style: 'text-align:center' }, h('a', { href: '#/akaun', onclick: ev => { ev.preventDefault(); regMode = !regMode; views.akaun(el); } }, regMode ? 'Sudah ada akaun? Log masuk' : 'Belum ada akaun? Daftar'))));
  };

  async function profile(el) {
    const name = h('input', { value: session.name(), maxlength: 30 });
    const out = h('div');
    const mineBox = h('div', {}, 'Memuatkan…');
    el.append(h('h1', {}, 'Akaun saya'), h('p', { class: 'sub' }, session.email()),
      h('div', { class: 'card', style: 'max-width:440px' }, field('Nama paparan', name),
        h('div', { style: 'display:flex;gap:8px;margin-top:14px;flex-wrap:wrap' },
          h('button', { class: 'btn', onclick: async () => { clear(out); try { const r = await api('/auth/profile', { name: name.value }); session.save(r); renderNav(); out.append(note('ok', 'Disimpan.')); } catch (e) { out.append(note('err', e.message)); } } }, 'Simpan nama'),
          h('button', { class: 'btn ghost', onclick: async () => { try { await api('/auth/logout', {}); } catch (e) {} session.clear(); renderNav(); views.akaun(el); } }, 'Log keluar'),
          h('button', { class: 'btn danger', onclick: async () => {
            const pw = prompt('Padam akaun secara kekal? Masukkan kata laluan untuk mengesahkan.');
            if (!pw) return;
            try { await api('/auth/delete', { password: pw }); session.clear(); renderNav(); views.akaun(el); } catch (e) { alert(e.message); }
          } }, 'Padam akaun')), out),
      h('h2', {}, 'Penghantaran saya'), mineBox);
    try {
      const d = await api('/web/mine');
      clear(mineBox);
      const label = { pending: 'Menunggu', approved: 'Diluluskan', rejected: 'Ditolak' };
      const rows = [...d.promos.map(p => ['Lagu', p.title, p.status]), ...d.ads.map(a => ['Iklan', a.business + ' — ' + a.title, a.status])];
      if (!rows.length) mineBox.append(h('div', { class: 'empty' }, 'Belum ada penghantaran.'));
      const ul = h('ul', { class: 'list' });
      rows.forEach(r => ul.append(h('li', { class: 'row' }, h('div', { class: 't' }, h('b', {}, r[1]), h('span', {}, r[0])), h('span', { class: 'badge ' + r[2] }, label[r[2]] || r[2]))));
      mineBox.append(ul);
    } catch (e) { clear(mineBox).append(note('err', e.message)); }
  }

  // ---------- Penghala ----------
  function renderNav() {
    const a = $('#navAcc');
    a.textContent = session.in() ? '👤 ' + (session.name() || 'Akaun') : 'Log masuk';
  }
  async function route() {
    const r = (location.hash.replace(/^#\/?/, '') || '').split('?')[0];
    const key = views[r] ? r : '';
    document.querySelectorAll('main section').forEach(s => { s.hidden = s.id !== 'v-' + (key || 'home'); });
    document.querySelectorAll('#nav a').forEach(a => a.classList.toggle('on', a.dataset.r === key));
    window.scrollTo(0, 0);
    await views[key]($('#v-' + (key || 'home')));
  }
  window.addEventListener('hashchange', route);
  renderNav();
  route();
  pollNow();
})();
