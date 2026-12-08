'use strict';
(function () {
  const API = window.GEMINI_CONFIG.API;
  const $ = s => document.querySelector(s);
  const KEY = 'gm_admin';
  const get = () => { try { return sessionStorage.getItem(KEY) || ''; } catch (e) { return ''; } };
  function h(tag, attrs, ...kids) {
    const el = document.createElement(tag);
    for (const [k, v] of Object.entries(attrs || {})) {
      if (v == null || v === false) continue;
      if (k === 'class') el.className = v; else if (k.startsWith('on')) el.addEventListener(k.slice(2), v);
      else if (k === 'href') { if (/^https:/.test(v)) el.setAttribute(k, v); } else el.setAttribute(k, v);
    }
    for (const kid of kids.flat()) if (kid != null && kid !== false) el.append(kid.nodeType ? kid : document.createTextNode(String(kid)));
    return el;
  }
  const clear = el => { while (el.firstChild) el.removeChild(el.firstChild); return el; };

  async function call(path, body) {
    const opt = { headers: { Authorization: 'Bearer ' + get() } };
    if (body) { opt.method = 'POST'; opt.headers['Content-Type'] = 'application/json'; opt.body = JSON.stringify(body); }
    const res = await fetch(API + path, opt);
    const d = await res.json().catch(() => ({}));
    if (!res.ok) throw new Error(d.error || 'Ralat ' + res.status);
    return d;
  }
  const show = (kind, t) => { clear($('#msg')).append(h('div', { class: 'msg ' + kind }, t)); };

  function card(kind, it, lines, pending) {
    const days = h('input', { type: 'number', value: 30, min: 1, max: 365, style: 'width:90px' });
    const act = async a => {
      try { await call('/admin/review', { kind, id: it.id, action: a, days: +days.value }); await load(); show('ok', 'Selesai.'); }
      catch (e) { show('err', e.message); }
    };
    return h('div', { class: 'card' }, lines,
      h('div', { style: 'display:flex;gap:8px;flex-wrap:wrap;align-items:center;margin-top:12px' },
        pending ? h('button', { class: 'btn sm', onclick: () => act('approve') }, 'Lulus') : null,
        pending && kind === 'ad' ? [days, h('span', { class: 'sub', style: 'margin:0' }, 'hari')] : null,
        pending ? h('button', { class: 'btn ghost sm', onclick: () => act('reject') }, 'Tolak') : null,
        h('button', { class: 'btn danger sm', onclick: () => { if (confirm('Padam kekal?')) act('delete'); } }, 'Padam')));
  }
  const link = u => u ? h('div', {}, h('a', { href: u, target: '_blank', rel: 'noopener noreferrer' }, u)) : null;

  async function load() {
    const d = await call('/admin/pending');
    const pp = clear($('#pp')), pa = clear($('#pa')), lv = clear($('#live'));
    if (!d.promos.length) pp.append(h('div', { class: 'empty' }, 'Tiada.'));
    d.promos.forEach(p => pp.append(card('promo', p, [h('b', {}, p.title), h('div', { class: 'sub' }, p.artist), p.note ? h('p', {}, p.note) : null, link(p.link), h('div', { class: 'sub' }, 'Oleh: ' + p.user + ' (' + p.email + ')')], true)));
    if (!d.ads.length) pa.append(h('div', { class: 'empty' }, 'Tiada.'));
    d.ads.forEach(a => pa.append(card('ad', a, [h('div', { class: 'biz' }, a.business), h('b', {}, a.title), h('p', {}, a.body), a.phone ? h('div', {}, a.phone) : null, link(a.link), link(a.image), h('div', { class: 'sub' }, 'Oleh: ' + a.user + ' (' + a.email + ')')], true)));
    const [lp, la] = await Promise.all([fetch(API + '/web/promos').then(r => r.json()), fetch(API + '/web/ads').then(r => r.json())]);
    lp.items.forEach(p => lv.append(card('promo', p, [h('span', { class: 'badge approved' }, 'Lagu'), h('b', {}, ' ' + p.title), h('div', { class: 'sub' }, p.artist)], false)));
    la.items.forEach(a => lv.append(card('ad', a, [h('span', { class: 'badge approved' }, 'Iklan'), h('b', {}, ' ' + a.business), h('div', { class: 'sub' }, a.title + ' · tamat ' + new Date(a.expires_at).toLocaleDateString('ms-MY'))], false)));
    if (!lp.items.length && !la.items.length) lv.append(h('div', { class: 'empty' }, 'Tiada.'));
  }

  async function enter() {
    try { await load(); $('#login').hidden = true; $('#panel').hidden = false; }
    catch (e) { try { sessionStorage.removeItem(KEY); } catch (x) {} clear($('#lerr')).append(h('div', { class: 'msg err' }, e.message)); }
  }
  $('#go').addEventListener('click', () => { try { sessionStorage.setItem(KEY, $('#tok').value.trim()); } catch (e) {} enter(); });
  $('#out').addEventListener('click', () => { try { sessionStorage.removeItem(KEY); } catch (e) {} location.reload(); });
  if (get()) enter();
})();
