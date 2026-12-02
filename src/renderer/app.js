'use strict';
/* global wyl, skinview3d, t, applyI18n, setLang, modDesc, LANG */

const $ = (s) => document.querySelector(s);
const $$ = (s) => [...document.querySelectorAll(s)];

let state = null;
let viewer = null;
let playing = false;

function esc(s) {
  return String(s == null ? '' : s).replace(/[&<>"']/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));
}

function toast(text, err = false) {
  const t = document.createElement('div');
  t.className = 'toast' + (err ? ' err' : '');
  t.textContent = text;
  $('#toasts').appendChild(t);
  setTimeout(() => t.remove(), err ? 9000 : 6000);
}

function fmtMem(mb) {
  return mb >= 1024 ? `${(mb / 1024).toFixed(mb % 1024 ? 1 : 0)} GB` : `${mb} MB`;
}

/* ---------- Navigace a okno ---------- */
$$('.nav[data-page]').forEach((b) =>
  b.addEventListener('click', () => {
    $$('.nav[data-page]').forEach((x) => x.classList.toggle('active', x === b));
    $$('.page').forEach((p) => p.classList.toggle('active', p.id === 'page-' + b.dataset.page));
    if (b.dataset.page === 'mods') renderCustomMods();
    if (b.dataset.page === 'skins') openSkins();
    if (b.dataset.page === 'server') refreshStatus();
  })
);
$('#serverCard').addEventListener('click', () => $('.nav[data-page="server"]').click());
$$('.nav[data-link]').forEach((b) => b.addEventListener('click', () => state && wyl.external(state.config.links[b.dataset.link])));
$$('[data-win]').forEach((b) => b.addEventListener('click', () => wyl.windowAction(b.dataset.win)));
$$('[data-open]').forEach((b) => b.addEventListener('click', () => wyl.open(b.dataset.open)));

/* ---------- Účet ---------- */
function renderAccount() {
  const acc = state.account;
  const box = $('#account');
  if (!acc) {
    box.innerHTML = `<button class="btn" id="accLogin" style="width:100%">${esc(t('login.side'))}</button>`;
    $('#accLogin').onclick = showLogin;
    $('#skinName').textContent = '';
    return;
  }
  box.innerHTML = `
    <img src="https://mc-heads.net/avatar/${esc(acc.uuid)}/36" alt="">
    <div style="min-width:0;flex:1">
      <div class="name">${esc(acc.name)}</div>
      <button class="logout" id="logoutBtn">${esc(t('login.logout'))}</button>
    </div>
    <button class="acc-switch" id="accSwitch" title="${esc(t('acc.switch'))}" aria-label="${esc(t('acc.switch'))}">⇄</button>
    <div class="acc-menu" id="accMenu" hidden></div>`;
  $('#logoutBtn').onclick = async () => {
    const next = await wyl.logout();
    afterAccountChange(next);
    if (!next) showLogin();
  };
  $('#accSwitch').onclick = (e) => {
    e.stopPropagation();
    toggleAccMenu();
  };
  $('#skinName').textContent = acc.name;
}

function afterAccountChange(acc) {
  state.account = acc || null;
  sk.loaded = false;
  renderAccount();
  loadSkin();
  if (acc && $('#page-skins').classList.contains('active')) openSkins();
}

async function toggleAccMenu() {
  const menu = $('#accMenu');
  if (!menu) return;
  if (!menu.hidden) { menu.hidden = true; return; }
  const list = await wyl.accounts().catch(() => []);
  const others = list.filter((a) => !a.active);
  menu.innerHTML = `
    <div class="acc-menu-title">${esc(t('acc.title'))}</div>
    ${others.map((a) => `
      <div class="acc-item">
        <button class="acc-pick" data-uuid="${esc(a.uuid)}"><img src="https://mc-heads.net/avatar/${esc(a.uuid)}/24" alt=""><span>${esc(a.name)}</span></button>
        <button class="acc-del" data-del="${esc(a.uuid)}" title="${esc(t('acc.remove'))}">✕</button>
      </div>`).join('') || `<div class="acc-empty">${esc(t('acc.none'))}</div>`}
    <button class="acc-add" id="accAdd">＋ ${esc(t('acc.add'))}</button>`;
  menu.hidden = false;
  menu.querySelectorAll('[data-uuid]').forEach((b) => (b.onclick = async () => {
    menu.hidden = true;
    if (playing) toast(t('acc.afterGame'));
    const acc = await wyl.switchAccount(b.dataset.uuid);
    afterAccountChange(acc);
    toast(t('acc.switched', { name: acc.name }));
  }));
  menu.querySelectorAll('[data-del]').forEach((b) => (b.onclick = async (e) => {
    e.stopPropagation();
    const acc = await wyl.removeAccount(b.dataset.del);
    afterAccountChange(acc);
  }));
  $('#accAdd').onclick = () => {
    menu.hidden = true;
    showLogin();
  };
}

document.addEventListener('click', (e) => {
  const menu = $('#accMenu');
  if (menu && !menu.hidden && !e.target.closest('#accMenu')) menu.hidden = true;
});

function showLogin() {
  $('#loginOverlay').hidden = false;
  $('#loginClose').hidden = !state.account;
  $('#loginError').textContent = '';
  $('#loginInfo').textContent = state.config.loginReady ? t('login.info') : t('login.notReady');
  $('#loginBtn').disabled = !state.config.loginReady;
}

$('#loginClose').addEventListener('click', () => {
  $('#loginOverlay').hidden = true;
});

$('#loginBtn').addEventListener('click', async () => {
  $('#loginBtn').disabled = true;
  $('#loginError').textContent = '';
  try {
    state.account = await wyl.login();
    $('#loginOverlay').hidden = true;
    renderAccount();
    loadSkin();
    sk.loaded = false;
    if ($('#page-skins').classList.contains('active')) openSkins();
    toast(t('login.welcome', { name: state.account.name }));
  } catch (e) {
    $('#loginError').textContent = cleanErr(e);
  } finally {
    $('#loginBtn').disabled = false;
    setProgress({ stage: 'idle' });
  }
});

function cleanErr(e) {
  return String((e && e.message) || e).replace(/^Error invoking remote method '[^']+': (Error: )?/, '');
}

/* ---------- 3D skin ---------- */
async function loadSkin() {
  const canvas = $('#skin');
  try {
    if (!viewer) {
      viewer = new skinview3d.SkinViewer({ canvas, width: 260, height: 360 });
      viewer.zoom = 0.85;
      viewer.fov = 40;
      viewer.autoRotate = true;
      viewer.autoRotateSpeed = 0.6;
      viewer.animation = new skinview3d.IdleAnimation();
      viewer.controls.enableZoom = false;
    }
    const data = state.account ? await wyl.skin() : null;
    if (data) await viewer.loadSkin(data.url, { model: data.variant === 'SLIM' ? 'slim' : 'default' });
    else await viewer.loadSkin(null);
  } catch {
    /* skin není nutný */
  }
}

/* ---------- Skin a plášť ---------- */
const sk = { viewer: null, variant: 'classic', pending: null, current: null, busy: false, loaded: false };

function loadImage(src) {
  return new Promise((res, rej) => {
    const i = new Image();
    i.onload = () => res(i);
    i.onerror = rej;
    i.src = src;
  });
}

/** Plochý pohled zepředu (16×32 px) pro náhledy uložených skinů. */
async function drawFront(canvas, src, slim) {
  const img = await loadImage(src);
  const legacy = img.height === 32;
  canvas.width = 16;
  canvas.height = 32;
  const c = canvas.getContext('2d');
  c.imageSmoothingEnabled = false;
  const part = (sx, sy, w, h, dx, dy, mirror) => {
    if (!mirror) return c.drawImage(img, sx, sy, w, h, dx, dy, w, h);
    c.save();
    c.translate(dx + w, dy);
    c.scale(-1, 1);
    c.drawImage(img, sx, sy, w, h, 0, 0, w, h);
    c.restore();
  };
  const aw = slim ? 3 : 4;
  const ax = slim ? 1 : 0;
  part(8, 8, 8, 8, 4, 0); // hlava
  part(20, 20, 8, 12, 4, 8); // tělo
  part(44, 20, aw, 12, ax, 8); // pravá ruka
  if (legacy) part(44, 20, aw, 12, 12, 8, true);
  else part(36, 52, aw, 12, 12, 8); // levá ruka
  part(4, 20, 4, 12, 4, 20); // pravá noha
  if (legacy) part(4, 20, 4, 12, 8, 20, true);
  else part(20, 52, 4, 12, 8, 20); // levá noha
  part(40, 8, 8, 8, 4, 0); // vrstva hlavy
  if (!legacy) {
    part(20, 36, 8, 12, 4, 8);
    part(44, 36, aw, 12, ax, 8);
    part(52, 52, aw, 12, 12, 8);
    part(4, 36, 4, 12, 4, 20);
    part(4, 52, 4, 12, 8, 20);
  }
}

async function drawCape(canvas, src) {
  const img = await loadImage(src);
  const k = img.width / 64; // HD pláště
  canvas.width = 10;
  canvas.height = 16;
  const c = canvas.getContext('2d');
  c.imageSmoothingEnabled = false;
  c.drawImage(img, 1 * k, 1 * k, 10 * k, 16 * k, 0, 0, 10, 16);
}

function skinState(text, pending) {
  const e = $('#skinsState');
  e.textContent = text;
  e.classList.toggle('pending', Boolean(pending));
}

function setVariant(v) {
  sk.variant = v === 'slim' ? 'slim' : 'classic';
  $$('#variantBox .vbtn').forEach((b) => b.classList.toggle('active', b.dataset.variant === sk.variant));
}

async function showSkinPreview() {
  if (!sk.viewer) {
    sk.viewer = new skinview3d.SkinViewer({ canvas: $('#skinEdit'), width: 240, height: 320 });
    sk.viewer.zoom = 0.8;
    sk.viewer.fov = 40;
    sk.viewer.animation = new skinview3d.WalkingAnimation();
    sk.viewer.animation.speed = 0.6;
    sk.viewer.controls.enableZoom = false;
  }
  const src = sk.pending ? sk.pending.dataUrl : sk.current && sk.current.skin;
  try {
    await sk.viewer.loadSkin(src || null, { model: sk.variant === 'slim' ? 'slim' : 'default' });
    const cape = sk.current && (sk.current.capes || []).find((c) => c.active);
    if (cape && cape.dataUrl) await sk.viewer.loadCape(cape.dataUrl);
    else sk.viewer.loadCape(null);
  } catch {
    /* náhled není nutný */
  }
}

function skinFail(r) {
  if (r && r.code === 'LOGIN') {
    state.account = null;
    renderAccount();
    showLogin();
  }
  toast((r && r.error) || t('toast.error'), true);
}

function renderCapes() {
  const capes = (sk.current && sk.current.capes) || [];
  const box = $('#capeList');
  if (!capes.length) {
    box.innerHTML = `<p class="muted small" style="margin:0">${esc(t('skin.noCape'))}</p>`;
    return;
  }
  const none = !capes.some((c) => c.active);
  box.innerHTML =
    `<button class="cape ${none ? 'active' : ''}" data-cape=""><span class="none">✕</span>${esc(t('skin.capeNone'))}</button>` +
    capes.map((c) => `<button class="cape ${c.active ? 'active' : ''}" data-cape="${esc(c.id)}"><canvas></canvas>${esc(c.name)}</button>`).join('');
  capes.forEach((c, i) => c.dataUrl && drawCape(box.querySelectorAll('canvas')[i], c.dataUrl).catch(() => {}));
  $$('#capeList [data-cape]').forEach((b) =>
    b.addEventListener('click', async () => {
      if (sk.busy || b.classList.contains('active')) return;
      sk.busy = true;
      $$('#capeList .cape').forEach((x) => (x.disabled = true));
      const r = await wyl.skins.cape(b.dataset.cape || null);
      sk.busy = false;
      if (!r.ok) {
        renderCapes();
        return skinFail(r);
      }
      sk.current = { ...sk.current, capes: r.capes };
      renderCapes();
      showSkinPreview();
      toast(b.dataset.cape ? t('skin.capeSet') : t('skin.capeHidden'));
    })
  );
}

function renderLibrary(list) {
  sk.library = list || sk.library || [];
  const box = $('#skinLib');
  if (!sk.library.length) {
    box.innerHTML = `<p class="muted">${esc(t('skin.libEmpty'))}</p>`;
    return;
  }
  box.innerHTML = sk.library
    .map((s) => `<div class="lib-item" data-id="${esc(s.id)}" title="${esc(s.name)} (${s.variant === 'slim' ? t('skin.slimShort') : t('skin.classicShort')} ${t('skin.body')})">
        <canvas></canvas><div class="lname">${esc(s.name)}</div>
        <button class="del" data-del="${esc(s.id)}" title="${esc(t('skin.del'))}">✕</button></div>`)
    .join('');
  sk.library.forEach((s, i) => drawFront(box.querySelectorAll('canvas')[i], s.dataUrl, s.variant === 'slim').catch(() => {}));
  $$('#skinLib .lib-item').forEach((el) =>
    el.addEventListener('click', async (e) => {
      if (e.target.closest('[data-del]')) return;
      await applySkin({ libraryId: el.dataset.id });
    })
  );
  $$('#skinLib [data-del]').forEach((b) =>
    b.addEventListener('click', async () => {
      const r = await wyl.skins.remove(b.dataset.del);
      if (r.ok) renderLibrary(r.library);
    })
  );
}

function clearPending() {
  sk.pending = null;
  $('#skinApply').disabled = true;
  $('#skinReset').hidden = true;
  $('#skinTitle').value = '';
  if (sk.current) setVariant(sk.current.variant);
  skinState(t('skin.current'));
}

async function applySkin(opts) {
  if (sk.busy) return;
  sk.busy = true;
  $('#skinApply').disabled = true;
  skinState(t('skin.setting'), true);
  const r = await wyl.skins.apply(opts);
  sk.busy = false;
  if (!r.ok) {
    skinState(sk.pending ? t('skin.notSet') : t('skin.current'), Boolean(sk.pending));
    $('#skinApply').disabled = !sk.pending;
    return skinFail(r);
  }
  sk.current = r;
  renderLibrary(r.library);
  clearPending();
  showSkinPreview();
  loadSkin();
  toast(t('skin.done'));
}

async function openSkins(force) {
  if (!state.account) {
    skinState(t('skin.loginFirst'));
    return;
  }
  if (sk.loaded && !force) return;
  skinState(t('skin.loading'));
  const r = await wyl.skins.state();
  if (!r.ok) {
    skinState(t('skin.loadFail'));
    return skinFail(r);
  }
  sk.loaded = true;
  sk.current = r;
  setVariant(r.variant);
  skinState(t('skin.current'));
  renderCapes();
  renderLibrary(r.library);
  showSkinPreview();
}

$$('#variantBox .vbtn').forEach((b) =>
  b.addEventListener('click', () => {
    setVariant(b.dataset.variant);
    if (!sk.pending) {
      // změna postavy u aktuálního skinu = znovu nahrát stejný obrázek
      $('#skinApply').disabled = !(sk.current && sk.current.skin) || sk.variant === sk.current.variant;
    }
    showSkinPreview();
  })
);

$('#skinPick').addEventListener('click', async () => {
  const r = await wyl.skins.pick();
  if (!r.ok) return toast(r.error, true);
  if (r.canceled) return;
  sk.pending = r;
  $('#skinTitle').value = r.name;
  $('#skinApply').disabled = false;
  $('#skinReset').hidden = false;
  skinState(t('skin.preview'), true);
  showSkinPreview();
});

$('#skinReset').addEventListener('click', () => {
  clearPending();
  showSkinPreview();
});

$('#skinApply').addEventListener('click', () => {
  if (sk.pending) {
    return applySkin({ data: sk.pending.data, variant: sk.variant, name: $('#skinTitle').value.trim() || sk.pending.name, save: $('#skinSave').checked });
  }
  // jen změna postavy u aktuálního skinu
  if (sk.current && sk.current.skin) {
    applySkin({ data: sk.current.skin.split(',')[1], variant: sk.variant });
  }
});

$('#skinSaveCurrent').addEventListener('click', async () => {
  const r = await wyl.skins.saveCurrent();
  if (!r.ok) return skinFail(r);
  renderLibrary(r.library);
  toast(t('skin.savedCurrent'));
});

/* ---------- Stav serveru a novinky ---------- */
let lastStatus = null;
async function refreshStatus() {
  const s = await wyl.status();
  lastStatus = s;
  renderStatus();
}

function renderStatus() {
  const s = lastStatus;
  if (!s) return;
  $('#statusDot').className = 'status-dot ' + (s.online ? 'on' : 'off');
  $('#serverSub').textContent = s.online ? t('status.online', { players: s.players, max: s.max, ping: s.ping }) : t('status.offline');
  renderServerPage();
}

/* ---------- Stránka Server ---------- */
const LINKS = [
  ['web', '🌐', 'link.web'],
  ['map', '🗺️', 'link.map'],
  ['vote', '🗳️', 'link.vote'],
  ['rules', '📜', 'link.rules'],
  ['wiki', '📖', 'link.wiki'],
  ['events', '🎉', 'link.events'],
  ['shop', '💎', 'link.shop'],
  ['discord', '💬', 'link.discord'],
  ['team', '🛡️', 'link.team'],
  ['banlist', '⛔', 'link.banlist']
];

function renderServerPage() {
  const s = lastStatus || {};
  $('#srvIp').textContent = state.config.server.host;
  $('#srvDot').className = 'status-dot ' + (s.online ? 'on' : 'off');
  $('#srvState').textContent = s.online ? t('server.statusOn') : t('server.statusOff');
  $('#srvMotd').textContent = s.online ? s.motd || '' : '';
  $('#srvPlayers').textContent = s.online ? `${s.players}/${s.max}` : '–';
  $('#srvPing').textContent = s.online ? `${s.ping} ms` : '–';
  $('#srvVersion').textContent = s.online ? (s.version || '').replace(/^[A-Za-z]+\s+/, '') || state.config.minecraft : state.config.minecraft;
  const list = s.list || [];
  $('#srvList').innerHTML = !s.online
    ? `<p class="muted">${esc(t('status.offline'))}</p>`
    : list.length
    ? list.map((n) => `<div class="pl"><img src="https://mc-heads.net/avatar/${encodeURIComponent(n)}/32" alt=""><span>${esc(n)}</span></div>`).join('') +
      (s.players > list.length ? `<div class="pl more">+${s.players - list.length}</div>` : '')
    : `<p class="muted">${esc(s.players ? t('server.hidden') : t('server.nobody'))}</p>`;
  const links = state.config.links || {};
  $('#srvLinks').innerHTML = LINKS.filter(([k]) => links[k])
    .map(([k, ico, key]) => `<button class="srv-link" data-url="${esc(links[k])}"><span class="ico">${ico}</span>${esc(t(key))}</button>`)
    .join('');
  const votes = state.config.voteSites || [];
  $('#srvVotes').innerHTML = votes
    .map((v) => `<button class="vote" data-url="${esc(v.url)}" style="--c:${esc(v.color || '#7a5cff')}"><span class="code">${esc(v.code || '')}</span>${esc(v.name)}</button>`)
    .join('');
  $$('#page-server [data-url]').forEach((b) => (b.onclick = () => wyl.external(b.dataset.url)));
}

$('#srvCopy').addEventListener('click', async () => {
  await wyl.copy(state.config.server.host);
  toast(t('server.copied'));
});

function renderNews() {
  const list = state.config.news || [];
  $('#news').innerHTML = list.length
    ? list
        .slice(0, 8)
        .map(
          (n) => `<div class="news-item">
            <div class="date">${esc(n.date || '')}</div>
            <div class="title">${esc(n.title || '')}</div>
            <div class="text">${esc(n.text || '')}${n.url ? ` <a href="#" data-url="${esc(n.url)}">${esc(t('home.more'))}</a>` : ''}</div>
          </div>`
        )
        .join('')
    : `<div class="news-item"><div class="text">${esc(t('home.noNews'))}</div></div>`;
  $$('#news a[data-url]').forEach((a) => a.addEventListener('click', (e) => (e.preventDefault(), wyl.external(a.dataset.url))));
}

/* ---------- Hraní ---------- */
const STAGES = { start: 0, meta: 0.02, client: 0.05, libraries: 0.1, assets: 0.3, mods: 0.6, pack: 0.65, intro: 0.7, java: 0.85, launch: 1 };
let lastProgress = null;

function setProgress(p) {
  lastProgress = p;
  const fill = $('#progressFill');
  const text = $('#progressText');
  if (!p || p.stage === 'idle') {
    fill.classList.remove('indeterminate');
    fill.style.width = '0';
    text.textContent = playing ? t('home.running') : t('home.ready');
    return;
  }
  if (p.stage === 'error') {
    fill.classList.remove('indeterminate');
    fill.style.width = '0';
    text.textContent = p.text;
    return;
  }
  const part = p.total ? p.done / p.total : 0;
  const base = STAGES[p.stage] ?? 0;
  const keys = Object.keys(STAGES);
  const next = STAGES[keys[keys.indexOf(p.stage) + 1]] ?? 1;
  fill.classList.toggle('indeterminate', p.stage === 'login' || p.stage === 'starting');
  fill.style.width = `${Math.round((base + (next - base) * part) * 100)}%`;
  // text podle fáze v jazyce launcheru (z hlavního procesu chodí česky)
  const label = I18N.cs['stage.' + p.stage] ? t('stage.' + p.stage) : p.text;
  text.textContent = p.total > 1 ? `${label} ${p.done}/${p.total}` : label;
}

$('#playBtn').addEventListener('click', async () => {
  if (!state.account) return showLogin();
  $('#playBtn').disabled = true;
  $('#playBtn span').textContent = t('play.starting');
  const r = await wyl.play();
  if (!r || !r.ok) {
    $('#playBtn').disabled = false;
    $('#playBtn span').textContent = t('play.play');
    if (r && r.code === 'LOGIN') {
      state.account = null;
      renderAccount();
      showLogin();
    }
    if (r && r.error) toast(r.error, true);
  }
});

wyl.onProgress(setProgress);
// Upozornění z hlavního procesu: buď text, nebo { key, vars } k překladu.
wyl.onNotice((n) => toast(typeof n === 'string' ? n : t(n.key, n.vars)));
wyl.onAccount((acc) => {
  state.account = acc;
  renderAccount();
});
wyl.onGameState((g) => {
  playing = g.running;
  $('#playBtn').disabled = g.running;
  $('#playBtn span').textContent = g.running ? t('play.running') : t('play.play');
  setProgress({ stage: 'idle' });
  if (!g.running && g.crash) showCrash(g.crash);
  else if (!g.running && g.code && g.code !== 0) toast(t('toast.crash'), true);
});

// Hra spadla: vysvětlit proč a nabídnout opravu jedním kliknutím.
const CRASH_FIX = { 'ram-start': 'ram', memory: 'intro', intro: 'intro', shaders: 'shaders', graphics: 'shaders', mods: 'repair', unknown: 'repair' };
function showCrash(c) {
  const kind = I18N.cs['crash.' + c.kind] ? c.kind : 'unknown';
  $('#crashText').textContent = t('crash.' + kind);
  const fix = CRASH_FIX[kind];
  const btn = $('#crashFix');
  btn.hidden = !fix;
  btn.textContent = t('crash.fix.' + fix);
  btn.dataset.fix = fix;
  $('#crashCode').textContent = c.code != null ? t('crash.code', { code: c.code }) : '';
  $('#crashOverlay').hidden = false;
}
$('#crashClose').addEventListener('click', () => { $('#crashOverlay').hidden = true; });
$('#crashCopy').addEventListener('click', async () => {
  await wyl.copyLog();
  toast(t('crash.copied'));
});
$('#crashLogs').addEventListener('click', () => wyl.open('logs'));
$('#crashFix').addEventListener('click', async () => {
  const fix = $('#crashFix').dataset.fix;
  if (fix === 'repair') await wyl.repair();
  else {
    const st = await wyl.crashFix(fix);
    if (st && state.settings) Object.assign(state.settings, st);
  }
  $('#crashOverlay').hidden = true;
  toast(t('crash.fixed'));
  renderAll();
});
let lastUpdate = null;
function renderUpdate() {
  const u = lastUpdate;
  if (!u) return;
  $('#updateBar').hidden = false;
  if (u.state === 'ready') {
    $('#updateText').textContent = t('upd.ready', { version: u.version });
    $('#updateBtn').hidden = false;
  } else {
    $('#updateText').textContent = t('upd.downloading', { pct: u.percent != null ? ` (${u.percent} %)` : '' });
  }
}
wyl.onUpdate((u) => {
  lastUpdate = u;
  renderUpdate();
});
$('#updateBtn').addEventListener('click', () => wyl.installUpdate());

/* ---------- Mody ---------- */
function modOn(m) {
  const opt = state.settings.optionalMods || {};
  if (m.required) return true;
  if (m.id in opt) return opt[m.id];
  if (m.default === false) return false;
  return !(m.weakPc === false && state.weakPc);
}

async function setModOn(id, on) {
  const optionalMods = { ...(state.settings.optionalMods || {}), [id]: on };
  state.settings = { ...state.settings, ...(await wyl.setSettings({ optionalMods })) };
}

function renderMods() {
  $('#modList').innerHTML = state.config.mods
    .map((m) => {
      const on = modOn(m);
      const control = m.required
        ? `<span class="lock">${esc(t('mods.required'))}</span>`
        : `<label class="switch"><input type="checkbox" data-mod="${esc(m.id)}" ${on ? 'checked' : ''}><span></span></label>`;
      return `<div class="mod"><div class="info"><div class="mname">${esc(m.name)}</div><div class="mdesc">${esc(modDesc(m))}</div></div>${control}</div>`;
    })
    .join('');
  $$('#modList input[data-mod]').forEach((i) =>
    i.addEventListener('change', async () => {
      await setModOn(i.dataset.mod, i.checked);
      if (i.dataset.mod === 'reimagined-intro') $('#introOn').checked = $('#quickIntro').checked = i.checked;
      toast(t('mods.changed'));
    })
  );
}

async function renderCustomMods(list) {
  const mods = list || (await wyl.customMods());
  $('#customList').innerHTML = mods.length
    ? mods
        .map((m) => `<div class="mod"><div class="info"><div class="mname">${esc(m)}</div></div><button class="btn small danger" data-rm="${esc(m)}">${esc(t('mods.remove'))}</button></div>`)
        .join('')
    : `<p class="muted">${esc(t('mods.noCustom'))}</p>`;
  $$('#customList [data-rm]').forEach((b) => b.addEventListener('click', async () => renderCustomMods(await wyl.removeJar(b.dataset.rm))));
}

$('#addJar').addEventListener('click', async () => renderCustomMods(await wyl.addJar()));

async function doSearch() {
  const q = $('#modSearch').value.trim();
  if (!q) return;
  $('#searchList').innerHTML = `<p class="muted">${esc(t('mods.searching'))}</p>`;
  try {
    const hits = await wyl.searchMods(q);
    $('#searchList').innerHTML = hits.length
      ? hits
          .map(
            (h) => `<div class="mod">${h.icon ? `<img src="${esc(h.icon)}" alt="">` : ''}<div class="info"><div class="mname">${esc(h.name)}</div><div class="mdesc">${esc(h.desc)}</div></div><button class="btn small" data-add="${esc(h.id)}">${esc(t('mods.add'))}</button></div>`
          )
          .join('')
      : `<p class="muted">${esc(t('mods.nothing'))}</p>`;
    $$('#searchList [data-add]').forEach((b) =>
      b.addEventListener('click', async () => {
        b.disabled = true;
        b.textContent = t('mods.downloading');
        try {
          renderCustomMods(await wyl.addModrinth(b.dataset.add));
          b.textContent = t('mods.added');
        } catch (e) {
          toast(cleanErr(e), true);
          b.disabled = false;
          b.textContent = t('mods.add');
        }
      })
    );
  } catch (e) {
    $('#searchList').innerHTML = `<p class="muted">${esc(t('mods.searchFail', { err: cleanErr(e) }))}</p>`;
  }
}
$('#modSearchBtn').addEventListener('click', doSearch);
$('#modSearch').addEventListener('keydown', (e) => e.key === 'Enter' && doSearch());

/* ---------- Nastavení ---------- */
function renderSettings() {
  const s = state.settings;
  const ram = $('#ram');
  ram.max = Math.max(4096, Math.floor((state.totalMemoryMb * 0.75) / 512) * 512);
  ram.value = s.memoryMb;
  $('#ramVal').textContent = fmtMem(+ram.value);
  $('#ramRec').textContent = fmtMem(state.recommendedMemoryMb);
  $('#ramTotal').textContent = fmtMem(state.totalMemoryMb);
  ram.oninput = () => ($('#ramVal').textContent = fmtMem(+ram.value));
  ram.onchange = () => wyl.setSettings({ memoryMb: +ram.value });

  $('#gpuTier').textContent = t('gpu.' + state.gpuTier);
  const setShader = async (v) => {
    if (v !== 'off') state.settings.lastShaderPreset = v;
    state.settings.shaderPreset = v;
    $('#shader').value = v;
    $('#quickShaders').checked = v !== 'off';
    await wyl.setSettings({ shaderPreset: v });
  };
  $('#shader').value = s.shaderPreset || 'auto';
  $('#quickShaders').checked = (s.shaderPreset || 'auto') !== 'off';
  $('#shader').onchange = () => setShader($('#shader').value);
  $('#quickShaders').onchange = () => {
    setShader($('#quickShaders').checked ? state.settings.lastShaderPreset || 'auto' : 'off');
    toast($('#quickShaders').checked ? t('toast.shadersOn') : t('toast.shadersOff'));
  };

  const intro = (state.config.mods || []).find((m) => m.id === 'reimagined-intro');
  $('#introSetting').hidden = !intro;
  $('#introPackSetting').hidden = !intro;
  $('#quickIntroBox').hidden = !intro;
  if (intro) {
    $('#introOn').checked = $('#quickIntro').checked = modOn(intro);
    const setIntro = async (on) => {
      await setModOn('reimagined-intro', on);
      $('#introOn').checked = $('#quickIntro').checked = on;
      renderMods();
      $('#introPackSetting').classList.toggle('dim', !on);
      toast(on ? t('toast.introOn') : t('toast.introOff'));
    };
    $('#introOn').onchange = () => setIntro($('#introOn').checked);
    $('#quickIntro').onchange = () => setIntro($('#quickIntro').checked);
    $('#introPackSetting').classList.toggle('dim', !modOn(intro));
    $('#introPack').value = s.introPack || 'wylvarion';
    $('#introPack').onchange = () => wyl.setSettings({ introPack: $('#introPack').value });
  }

  $('#resolution').value = s.width && s.height ? `${s.width}x${s.height}` : '';
  $('#resolution').onchange = () => {
    const [w, h] = ($('#resolution').value || 'x').split('x');
    wyl.setSettings({ width: +w || null, height: +h || null });
  };
  $('#fullscreen').checked = Boolean(s.fullscreen);
  $('#fullscreen').onchange = () => wyl.setSettings({ fullscreen: $('#fullscreen').checked });

  $('#repairBtn').onclick = async () => {
    await wyl.repair();
    toast(t('set.repairDone'));
  };

  $$('#langBox .lang').forEach((b) => {
    b.classList.toggle('active', b.dataset.lang === LANG);
    b.onclick = () => changeLang(b.dataset.lang);
  });

  $('#autoJoin').checked = Boolean(s.autoJoin);
  $('#autoJoin').onchange = () => wyl.setSettings({ autoJoin: $('#autoJoin').checked });

  $('#afterLaunch').value = s.afterLaunch || 'hide';
  $('#afterLaunch').onchange = () => wyl.setSettings({ afterLaunch: $('#afterLaunch').value });

  $('#rootPath').textContent = s.root;
  $('#chooseRoot').onclick = async () => {
    const r = await wyl.chooseRoot();
    if (r) {
      state.settings.root = r;
      $('#rootPath').textContent = r;
      toast(t('set.rootChanged'));
    }
  };
  $('#about').textContent = t('about', { version: state.version, mc: state.config.minecraft });
  $$('.mcver').forEach((e) => (e.textContent = state.config.minecraft));
}

/* ---------- Jazyk ---------- */
function renderAll() {
  applyI18n();
  renderAccount();
  renderNews();
  renderMods();
  renderSettings();
  renderStatus();
  renderServerPage();
  renderUpdate();
  if (sk.loaded) {
    renderCapes();
    renderLibrary();
    skinState(sk.pending ? t('skin.preview') : t('skin.current'), Boolean(sk.pending));
  } else if (!state.account) skinState(t('skin.loginFirst'));
  $('#playBtn span').textContent = playing ? t('play.running') : t('play.play');
  setProgress(lastProgress && lastProgress.stage !== 'idle' ? lastProgress : { stage: 'idle' });
  if (!$('#loginOverlay').hidden) showLogin();
}

async function changeLang(l) {
  if (l === LANG) return;
  setLang(l);
  state.settings = { ...state.settings, ...(await wyl.setSettings({ lang: l })) };
  renderAll();
  toast(t('toast.langChanged'));
}

/* ---------- Start ---------- */
(async function init() {
  state = await wyl.state();
  setLang(state.settings.lang || state.lang || 'cs');
  $('#serverName').textContent = state.config.server.host;
  renderAll();
  loadSkin();
  refreshStatus();
  setInterval(refreshStatus, 30000);
  if (state.running) {
    playing = true;
    $('#playBtn').disabled = true;
    $('#playBtn span').textContent = t('play.running');
  }
  if (!state.account) showLogin();
  if (!state.settings.firstRunDone) {
    toast(t('toast.tip'));
    wyl.setSettings({ firstRunDone: true });
  }
})();
