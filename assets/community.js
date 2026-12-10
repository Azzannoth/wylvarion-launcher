/* Wylvarion — komunita: Hráči a profily, Síň slávy, Novinky (blog), Updaty, Influencer, Hrát, přihlášení Minecraft účtem. */
(function () {
  'use strict';
  const API = (typeof CONFIG !== 'undefined' && CONFIG.apiBase) || 'api';
  const esc = (s) => (typeof escapeHtml === 'function' ? escapeHtml(s) : String(s ?? '').replace(/[&<>"']/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c])));
  const $ = (s, r = document) => r.querySelector(s);
  const num = (n, d = 0) => (n == null ? '–' : Number(n).toLocaleString('cs-CZ', { maximumFractionDigits: d, minimumFractionDigits: 0 }));
  const head = (n, s = 64) => `https://mc-heads.net/avatar/${encodeURIComponent(n)}/${s}`;
  const date = (ms) => (ms ? new Date(ms).toLocaleDateString('cs-CZ', { day: 'numeric', month: 'numeric', year: 'numeric' }) : '–');
  const longDate = (ms) => new Date(ms).toLocaleDateString('cs-CZ', { day: 'numeric', month: 'long', year: 'numeric' });
  function ago(ms) {
    if (!ms) return '–';
    const rtf = new Intl.RelativeTimeFormat('cs', { numeric: 'auto' });
    let v = (ms - Date.now()) / 1000;
    for (const [n, u] of [[60, 'second'], [60, 'minute'], [24, 'hour'], [30, 'day'], [12, 'month'], [Infinity, 'year']]) {
      if (Math.abs(v) < n) return rtf.format(Math.round(v), u);
      v /= n;
    }
  }
  async function getJSON(url) {
    const r = await fetch(url, { credentials: 'same-origin' });
    const d = await r.json().catch(() => ({}));
    if (!r.ok || d.ok === false) throw Object.assign(new Error(d.error || 'Chyba'), { data: d, status: r.status });
    return d;
  }
  async function postJSON(url, body) {
    const r = await fetch(url, { method: 'POST', credentials: 'same-origin', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(body) });
    const d = await r.json().catch(() => ({}));
    return { ok: r.ok && d.ok !== false, ...d };
  }
  const hydrate = (el) => { try { if (typeof hydrateMcIcons === 'function') hydrateMcIcons(el); } catch (e) { /* ikony nejsou nutné */ } };
  const setHash = (h) => { if (history.replaceState) history.replaceState(null, '', h); };

  /* =================== ODZNAKY =================== */
  const RAR = { l: 'Legendární', e: 'Epický', r: 'Vzácný', c: 'Běžný' };
  const bdgMini = (p) => (p.bt && p.bt.length ? `<span class="bd-mini">${p.bt.map((b) => `<i class="bd-r-${b.r}" title="${esc(b.name)} · ${RAR[b.r]}">${b.icon}</i>`).join('')}${p.bc > p.bt.length ? `<em>+${p.bc - p.bt.length}</em>` : ''}</span>` : '');
  const pct = (b) => (b.p ? Math.min(100, Math.round((b.p[0] / b.p[1]) * 100)) : 0);
  const fmtP = (b) => (b.p ? `${num(Math.floor(b.p[0]))} / ${num(b.p[1])}` : '');
  function badgeCard(b) {
    return `<div class="pf-badge bd-r-${b.r}${b.has ? ' is-on' : ''}" title="${esc(b.desc)}">
      <span class="bd-ic">${b.icon}</span><b>${esc(b.name)}</b><small>${esc(b.desc)}</small>
      <i class="bd-rar">${RAR[b.r]}</i>
      ${!b.has && b.p ? `<span class="bd-bar"><span style="width:${pct(b)}%"></span></span><em class="bd-num">${fmtP(b)}</em>` : ''}
      ${!b.has && !b.p ? '<em class="bd-num">🔒 Zamčeno</em>' : ''}
    </div>`;
  }
  function badgeSection(p) {
    const rank = { l: 4, e: 3, r: 2, c: 1 };
    const list = [...p.badges].sort((a, b) => (b.has - a.has) || (a.has ? rank[b.r] - rank[a.r] : pct(b) - pct(a)));
    const got = p.badges.filter((b) => b.has);
    const per = ['l', 'e', 'r', 'c'].map((r) => `<span class="bd-cnt bd-r-${r}"><b>${got.filter((b) => b.r === r).length}</b>/${p.badges.filter((b) => b.r === r).length} ${RAR[r]}</span>`).join('');
    const next = p.badges.filter((b) => !b.has && b.p).sort((a, b) => pct(b) - pct(a)).slice(0, 3);
    return `<div class="bd-wrap" id="pfBadges">
      <div class="bd-head">
        <div><h4 class="pf-h">🏅 Odznaky <em>${got.length} / ${p.badges.length}</em></h4>
        <div class="bd-total"><span style="width:${Math.round((got.length / p.badges.length) * 100)}%"></span></div>
        <div class="bd-cnts">${per}</div></div>
        <div class="bd-filter">${[['all', 'Vše'], ['on', 'Získané'], ['off', 'Chybí']].map(([k, l], i) => `<button type="button" class="wq-chip${i ? '' : ' is-active'}" data-bdf="${k}">${l}</button>`).join('')}</div>
      </div>
      ${next.length ? `<div class="bd-next"><small>Nejblíž k dalšímu odznaku:</small>${next.map((b) => `<span class="bd-r-${b.r}"><i>${b.icon}</i><b>${esc(b.name)}</b><span class="bd-bar"><span style="width:${pct(b)}%"></span></span><em>${pct(b)} %</em></span>`).join('')}</div>` : ''}
      <div class="pf-badges">${list.map(badgeCard).join('')}</div>
    </div>`;
  }

  /* =================== HRÁČI =================== */
  const playerRow = (p, extra) => `
    <button type="button" class="cm-player" data-hr="${esc(p.name)}">
      <span class="cm-head"><img src="${head(p.name, 64)}" alt="" loading="lazy">${p.online ? '<i class="cm-dot" title="Online"></i>' : ''}</span>
      <span class="cm-pmain"><b>${esc(p.name)}</b><small>${extra(p)}</small>${bdgMini(p)}</span>
    </button>`;
  /* =================== KOMUNITNÍ QUESTY =================== */
  function leftTxt(end) {
    const s = end - Date.now() / 1000;
    if (s <= 0) return 'končí';
    const d = Math.floor(s / 86400), h = Math.floor((s % 86400) / 3600), m = Math.floor((s % 3600) / 60);
    return d ? `${d} d ${h} h` : h ? `${h} h ${m} min` : `${m} min`;
  }
  const CQT = { mobkill: 'Zabíjení mobů', blockbreak: 'Těžení bloků', blockplace: 'Pokládání bloků', catchfish: 'Rybaření', fish: 'Rybaření', donate: 'Darování itemů', craft: 'Craftění', smelt: 'Pečení v peci', movement: 'Nachozené bloky', experience: 'Získané XP', consume: 'Snědené jídlo', breed: 'Množení zvířat', tame: 'Ochočení zvířat', shear: 'Stříhání ovcí', milk: 'Dojení', enchant: 'Enchantování', playerkill: 'Zabití hráčů' };
  async function cqRender() {
    const box = $('#hrHome');
    if (!box) return;
    let el = $('#cqBox');
    if (!el) { el = document.createElement('div'); el.id = 'cqBox'; box.parentNode.insertBefore(el, box); }
    try {
      const d = await getJSON(`${API}/cquests.php`);
      if (!d.connected || (!d.active.length && !d.past.length)) { el.innerHTML = ''; return; }
      const act = d.active.map((q) => {
        const goal = q.objectives.reduce((a, o) => a + o.goal, 0), done = q.objectives.reduce((a, o) => a + Math.min(o.done, o.goal), 0);
        const pc = goal ? Math.min(100, Math.round((done / goal) * 100)) : 0;
        return `<div class="cq-card">
          <div class="cq-top"><div><span class="cq-live">● Probíhá</span><h4>${esc(q.name)}</h4>${q.desc ? `<p>${esc(q.desc)}</p>` : ''}</div>
            <div class="cq-time"><small>Zbývá</small><b>${leftTxt(q.end)}</b></div></div>
          ${q.objectives.map((o) => { const p = o.goal ? Math.min(100, (o.done / o.goal) * 100) : 0; return `<div class="cq-obj"><span>${esc(CQT[o.desc] || o.desc || 'Cíl')}</span><em>${num(o.done)} / ${num(o.goal)}</em><div class="bd-bar cq-bar"><span style="width:${p}%"></span></div></div>`; }).join('')}
          <div class="cq-meta"><b>${pc} %</b> splněno · zapojilo se <b>${num(q.count)}</b> hráčů</div>
          ${q.top.length ? `<div class="cq-top10">${q.top.map((p, i) => `<button type="button" class="cq-pl${i < 3 ? ' cq-p' + (i + 1) : ''}" data-hr="${esc(p.name)}"><span>${i + 1}.</span><img src="${head(p.name, 32)}" alt="" loading="lazy"><b>${esc(p.name)}</b><em>${num(p.amount)}</em></button>`).join('')}</div>` : ''}
        </div>`;
      }).join('');
      const past = d.past.length ? `<div class="cq-past"><small>Poslední komunitní questy</small>${d.past.map((h) => `<span><b>${esc(h.name)}</b> ${h.goal && h.done >= h.goal ? '✅ splněno' : `${num(h.goal ? Math.round((h.done / h.goal) * 100) : 0)} %`} · ${num(h.count)} hráčů${h.best ? ` · nejvíc <button type="button" class="linkish" data-hr="${esc(h.best)}">${esc(h.best)}</button>` : ''}</span>`).join('')}</div>` : '';
      el.innerHTML = `<div class="cm-block cq-wrap"><h3>🤝 Komunitní questy <em>${num(d.stats.players)} hráčů přispělo · ${num(d.stats.quests)} questů</em></h3>
        ${act || '<div class="cm-empty small">Teď neběží žádný komunitní quest. Sleduj chat na serveru!</div>'}${past}
        <p class="cm-note">Do komunitních questů přispívá celý server dohromady – na serveru napiš <b>/cq</b>. Data se aktualizují zhruba každých pár minut.</p></div>`;
    } catch (e) { el.innerHTML = ''; }
  }
  async function hrHome() {
    const box = $('#hrHome');
    if (!box) return;
    cqRender();
    box.innerHTML = '<div class="wp-loading">Načítám hráče…</div>';
    try {
      const d = await getJSON(`${API}/players.php?home=1`);
      if (!d.connected) {
        box.innerHTML = `<div class="cm-empty"><b>Statistiky hráčů se právě propojují se serverem.</b><span>Profil kteréhokoli hráče si ale už můžeš vyhledat výš – uvidíš jeho skin, hlasy a tresty.</span></div>`;
        return;
      }
      const sec = (title, list, extra, empty) => `<div class="cm-block"><h3>${title}</h3>${list.length ? `<div class="cm-pgrid">${list.map((p) => playerRow(p, extra)).join('')}</div>` : `<div class="cm-empty small">${empty}</div>`}</div>`;
      box.innerHTML =
        sec(`<span class="cm-live"></span>Právě online <em>${d.online.length}</em>`, d.online, (p) => `${num(p.hours)} h odehráno`, 'Teď nikdo nehraje.') +
        sec('Naposledy aktivní', d.recent, (p) => (p.online ? 'Online' : ago(p.last)), '') +
        sec('Noví hráči', d.newest, (p) => `poprvé ${ago(p.first)}`, '') +
        `<p class="cm-note">Na Wylvarionu hrálo už <b>${num(d.count)}</b> hráčů.</p>`;
    } catch (e) {
      box.innerHTML = '<div class="cm-empty">Hráče se teď nepodařilo načíst.</div>';
    }
  }
  let sugTimer = null;
  function hrSuggest(q) {
    const box = $('#hrSuggest');
    clearTimeout(sugTimer);
    if (!q) { box.hidden = true; return; }
    sugTimer = setTimeout(async () => {
      try {
        const d = await getJSON(`${API}/players.php?q=${encodeURIComponent(q)}`);
        box.innerHTML = d.players.map((p) => playerRow(p, (x) => (x.online ? 'Online' : `${num(x.hours)} h · ${ago(x.last)}`))).join('') || `<div class="cm-sug-empty">Žádný hráč „${esc(q)}“. Enterem zkusíš otevřít profil i tak.</div>`;
        box.hidden = false;
      } catch (e) { box.hidden = true; }
    }, 180);
  }

  const FRAME_LABEL = {};
  async function openProfile(nick) {
    if (!nick) return;
    if (typeof showPanel === 'function' && !$('#panel-hraci').classList.contains('is-active')) showPanel('hraci');
    $('#hrList').hidden = true;
    const box = $('#hrProfile');
    box.hidden = false;
    box.innerHTML = `<div class="wp-loading"><img src="${head(nick, 64)}" alt="">Načítám profil…</div>`;
    setHash('#hraci/' + encodeURIComponent(nick));
    $('#hrHeading').textContent = nick;
    $('#hrSub').textContent = 'Veřejný profil hráče';
    window.scrollTo(0, 0);
    try {
      const p = await getJSON(`${API}/players.php?nick=${encodeURIComponent(nick)}`);
      renderProfile(p);
    } catch (e) {
      box.innerHTML = `<button type="button" class="wiki-back-btn" data-hr-back>← Zpět na hráče</button><div class="cm-empty"><b>${esc(e.message || 'Profil se nepodařilo načíst.')}</b></div>`;
    }
  }
  function closeProfile() {
    $('#hrProfile').hidden = true;
    $('#hrList').hidden = false;
    $('#hrHeading').textContent = 'Hráči';
    $('#hrSub').textContent = 'Vyhledej si profil kteréhokoli hráče Wylvarionu – odehraný čas, statistiky, odznaky a další.';
    setHash('#hraci');
  }
  function renderProfile(p) {
    const s = p.stats || {};
    const pun = p.punishments || {};
    const state = pun.active === 'BAN' ? ['ban', 'Zabanován'] : pun.active === 'MUTE' ? ['mute', 'Umlčen'] : ['clean', pun.total ? `${pun.total}× trestán` : 'Bez trestu'];
    const kd = s.deaths ? (s.kills / Math.max(1, s.deaths)).toFixed(2) : (s.kills ? String(s.kills) : '–');
    const card = (ic, label, val, sub) => `<div class="pf-stat"><span class="pf-ic">${ic}</span><div><small>${label}</small><b>${val}</b>${sub ? `<em>${sub}</em>` : ''}</div></div>`;
    const stats = p.stats ? [
      card('⏳', 'Odehráno', s.hours != null && p.connected ? `${num(Math.floor(s.hours))} h` : '–', s.hours != null && p.connected ? `${num(Math.round((s.hours % 1) * 60))} min` : 'po propojení se serverem'),
      card('📅', 'Na serveru od', date(s.first), s.first ? ago(s.first) : ''),
      card('🟢', 'Naposledy online', p.online ? 'Právě hraje' : ago(s.last), p.online ? '' : date(s.last)),
      card('💰', 'Peníze', s.money != null ? num(s.money, 0) : '–', ''),
      card('⚔️', 'Zabití hráčů', num(s.kills), `K/D ${kd}`),
      card('💀', 'Úmrtí', num(s.deaths), ''),
      card('🐉', 'Zabití mobů', num(s.mobs), ''),
      card('🗳️', 'Hlasy', p.votes ? num(p.votes.month) : '0', p.votes ? `tento měsíc · celkem ${num(p.votes.total)}` : 'tento měsíc'),
      card('🎣', 'Chycené ryby', num(s.fish), ''),
      card('🧭', 'Nachozeno', s.km != null ? `${num(s.km, 1)} km` : '–', ''),
      card('📜', 'Splněné questy', s.quests != null ? num(s.quests) : '–', s.qrank ? `rank ${esc(s.qrank.toUpperCase())}` : ''),
      card('🤝', 'Komunitní questy', s.cq != null ? num(s.cq) : '–', s.cqn ? `bodů · ${num(s.cqn)} questů` : 'zatím bez příspěvku'),
      card('✦', 'Výpravy Prastarých', s.vyp != null ? num(s.vyp) : '–', (s.quests || 0) >= 1000 ? 'odemčeno' : 'odemkne se po 1000 questech'),
    ].join('') : `<div class="cm-empty small" style="grid-column:1/-1">Statistiky tohoto hráče zatím nemáme.</div>`;
    const got = p.badges.filter((b) => b.has).length;
    const show = (p.showcase || []).length ? `<button type="button" class="bd-show" data-bd-jump title="Zobrazit všechny odznaky">${p.showcase.map((b) => `<span class="bd-r-${b.r}" title="${esc(b.name)} · ${RAR[b.r]}"><i>${b.icon}</i><b>${esc(b.name)}</b></span>`).join('')}<em>${got} odznaků →</em></button>` : '';
    $('#hrProfile').innerHTML = `
      <button type="button" class="wiki-back-btn" data-hr-back>← Zpět na hráče</button>
      <div class="pf-hero">
        <div class="pf-skin frame-${esc(p.frame)}"><img src="https://mc-heads.net/body/${encodeURIComponent(p.name)}/260" alt="Skin hráče ${esc(p.name)}"></div>
        <div class="pf-info">
          <div class="pf-tags">
            ${p.online ? '<span class="pf-tag online">● Online</span>' : ''}
            ${p.team ? `<span class="pf-tag team">🛡️ ${esc(p.team)}</span>` : ''}
            ${p.sponsor ? '<span class="pf-tag sponsor">💎 Sponzor</span>' : ''}
            ${p.creator ? '<span class="pf-tag creator">🎥 Tvůrce</span>' : ''}
            <span class="pf-tag st-${state[0]}">${state[1]}</span>
          </div>
          <h3 class="pf-name">${esc(p.name)}</h3>
          ${show}
          ${p.bio ? `<p class="pf-bio">„${esc(p.bio)}“</p>` : (p.own ? '<p class="pf-bio muted">Zatím nemáš žádné bio. Napiš něco o sobě!</p>' : '')}
          <div class="pf-actions">
            ${p.own ? '<button type="button" class="wb-btn" data-pf-edit>Upravit profil</button>' : ''}
            ${pun.total ? `<button type="button" class="btn btn-ghost btn-sm" data-pf-bans="${esc(p.name)}">Historie trestů</button>` : ''}
            <button type="button" class="btn btn-ghost btn-sm" data-pf-share>Kopírovat odkaz</button>
          </div>
        </div>
      </div>
      ${badgeSection(p)}
      <h4 class="pf-h">Statistiky</h4>
      <div class="pf-stats">${stats}</div>
      ${!p.own ? '<p class="cm-note">Je to tvůj profil? <button type="button" class="linkish" data-open-mclogin>Přihlas se Minecraft účtem</button> a můžeš si napsat bio a vybrat rámeček.</p>' : ''}
      <div class="wp-overlay" id="pfEdit" hidden><div class="wp-modal pf-edit">
        <button class="wp-close" type="button" data-pf-close aria-label="Zavřít">×</button>
        <h3>Upravit profil</h3>
        <label>Bio <small>(max. 160 znaků, musí dodržovat pravidla serveru)</small></label>
        <textarea id="pfBio" maxlength="160" rows="3" placeholder="Oblíbená hláška, vtip nebo něco o tobě…">${esc(p.bio || '')}</textarea>
        <label>Rámeček avataru</label>
        <div class="pf-frames">${p.frames.map((f) => `<button type="button" class="pf-frame frame-${f.id}${f.id === p.frame ? ' is-sel' : ''}" data-frame="${f.id}" ${f.unlocked ? '' : 'disabled'} title="${f.unlocked ? '' : 'Zatím zamčeno'}"><img src="${head(p.name, 64)}" alt=""><span>${esc(f.name)}${f.unlocked ? '' : ' 🔒'}</span></button>`).join('')}</div>
        <div class="rt-form-foot"><span class="rt-msg" id="pfMsg"></span><button type="button" class="wb-btn" data-pf-save>Uložit</button></div>
      </div></div>`;
    const box = $('#hrProfile');
    box.querySelectorAll('[data-frame]').forEach((b) => b.addEventListener('click', () => {
      box.querySelectorAll('[data-frame]').forEach((x) => x.classList.toggle('is-sel', x === b));
    }));
    box.querySelector('[data-bd-jump]')?.addEventListener('click', () => $('#pfBadges')?.scrollIntoView({ behavior: 'smooth', block: 'start' }));
    box.querySelectorAll('[data-bdf]').forEach((btn) => btn.addEventListener('click', () => {
      box.querySelectorAll('[data-bdf]').forEach((x) => x.classList.toggle('is-active', x === btn));
      const f = btn.dataset.bdf;
      box.querySelectorAll('.pf-badges .pf-badge').forEach((c) => { c.hidden = f === 'on' ? !c.classList.contains('is-on') : f === 'off' ? c.classList.contains('is-on') : false; });
    }));
    box.querySelector('[data-pf-edit]')?.addEventListener('click', () => { $('#pfEdit').hidden = false; });
    box.querySelector('[data-pf-close]')?.addEventListener('click', () => { $('#pfEdit').hidden = true; });
    box.querySelector('[data-pf-save]')?.addEventListener('click', async () => {
      const frame = box.querySelector('.pf-frame.is-sel')?.dataset.frame || 'basic';
      const r = await postJSON(`${API}/players.php`, { bio: $('#pfBio').value, frame });
      if (!r.ok) { $('#pfMsg').textContent = r.error || 'Uložení se nepovedlo.'; return; }
      openProfile(p.name);
    });
    box.querySelector('[data-pf-share]')?.addEventListener('click', (e) => {
      navigator.clipboard?.writeText(`${location.origin}/#hraci/${encodeURIComponent(p.name)}`);
      e.target.textContent = 'Zkopírováno ✓';
    });
    box.querySelector('[data-pf-bans]')?.addEventListener('click', () => {
      if (typeof showPanel === 'function') showPanel('banlist');
      const q = $('#wbQ');
      if (q) { q.value = p.name; $('#wbSearch')?.dispatchEvent(new Event('submit', { cancelable: true })); }
    });
  }

  /* =================== SÍŇ SLÁVY =================== */
  const SL = [
    { id: 'play', label: '⏳ Odehraný čas', fmt: (v) => `${num(Math.floor(v / 72000))} h ${num(Math.floor((v % 72000) / 1200))} min`, title: 'Hráči, kteří odehráli nejvíc' },
    { id: 'money', label: '💰 Peníze', fmt: (v) => num(v, 0), title: 'Nejbohatší hráči' },
    { id: 'votes', label: '🗳️ Hlasy', fmt: (v) => `${num(v)} hlasů`, title: 'Nejvíc hlasů pro server celkem' },
    { id: 'kills', label: '⚔️ Zabití hráčů', fmt: (v) => `${num(v)} zabití`, title: 'Nejlepší bojovníci' },
    { id: 'mobs', label: '🐉 Zabití mobů', fmt: (v) => `${num(v)} mobů`, title: 'Největší lovci' },
    { id: 'fish', label: '🎣 Rybaření', fmt: (v) => `${num(v)} ryb`, title: 'Nejlepší rybáři' },
    { id: 'quests', label: '📜 Questy', fmt: (v) => `${num(v)} questů`, title: 'Nejvíc splněných questů' },
    { id: 'cq', url: 'cquests.php?top=1', label: '🤝 Komunita', fmt: (v) => `${num(v)} bodů`, title: 'Největší přispěvatelé do komunitních questů' },
    { id: 'badges', label: '🏅 Odznaky', fmt: (v) => `${num(v)} odznaků`, title: 'Největší sběratelé odznaků' },
    { id: 'vyp', label: '✦ Výpravy', fmt: (v) => `${num(v)} výprav`, title: 'Nejvíc splněných Výprav Prastarých' },
  ];
  let slCur = 'play';
  async function slRender() {
    const tabs = $('#slTabs');
    if (!tabs) return;
    tabs.innerHTML = SL.map((t) => `<button type="button" class="wq-chip${t.id === slCur ? ' is-active' : ''}" data-sl="${t.id}">${t.label}</button>`).join('');
    const def = SL.find((t) => t.id === slCur);
    const box = $('#slMount');
    box.innerHTML = '<div class="wp-loading">Načítám žebříček…</div>';
    try {
      const d = await getJSON(`${API}/${def.url || `players.php?top=${slCur}`}`);
      if (!d.top.length) {
        box.innerHTML = `<div class="cm-empty"><b>${d.connected === false ? 'Žebříčky se právě propojují se serverem.' : 'Zatím tu nikdo není.'}</b><span>${d.connected === false ? 'Jakmile server pošle statistiky, objeví se tu nejlepší hráči.' : ''}</span></div>`;
        return;
      }
      const top3 = d.top.slice(0, 3);
      const order = [1, 0, 2].filter((i) => top3[i]);
      box.innerHTML = `<h3 class="sl-title">${def.title}</h3>
        <div class="sl-podium">${order.map((i) => { const r = top3[i]; return `
          <button type="button" class="sl-pod p${i + 1}" data-hr="${esc(r.name)}">
            <img src="https://mc-heads.net/body/${encodeURIComponent(r.name)}/150" alt="" loading="lazy">
            <span class="sl-place">${i + 1}</span><b>${esc(r.name)}</b><small>${def.fmt(r.value)}</small>${r.bt ? bdgMini({ bt: r.bt.slice(0, 3), bc: r.value }) : ''}
          </button>`; }).join('')}</div>
        <div class="sl-list">${d.top.slice(3).map((r, k) => `
          <button type="button" class="sl-row" data-hr="${esc(r.name)}"><span class="sl-n">${k + 4}</span><img src="${head(r.name, 48)}" alt="" loading="lazy"><b>${esc(r.name)}</b>${r.online ? '<i class="cm-dot"></i>' : ''}${r.bt ? bdgMini({ bt: r.bt, bc: r.value }) : ''}<em>${def.fmt(r.value)}</em></button>`).join('')}</div>`;
    } catch (e) {
      box.innerHTML = '<div class="cm-empty">Žebříček se teď nepodařilo načíst.</div>';
    }
  }

  /* =================== NOVINKY (BLOG) =================== */
  function md(text) {
    const lines = esc(text).split(/\r?\n/);
    let html = '', list = false, para = [];
    const inline = (s) => s
      .replace(/!\[([^\]]*)\]\((https:\/\/[^)\s]+)\)/g, '<img src="$2" alt="$1" loading="lazy">')
      .replace(/\[([^\]]+)\]\((https?:\/\/[^)\s]+|#[\w/-]+)\)/g, (m, t, u) => `<a href="${u}"${u.startsWith('#') ? '' : ' target="_blank" rel="noopener"'}>${t}</a>`)
      .replace(/\*\*([^*]+)\*\*/g, '<strong>$1</strong>')
      .replace(/(^|[\s(])\*([^*\s][^*]*)\*/g, '$1<em>$2</em>');
    const flush = () => { if (para.length) { html += `<p>${inline(para.join('<br>'))}</p>`; para = []; } };
    for (const raw of lines) {
      const l = raw.trim();
      if (/^#{1,3}\s/.test(l)) { flush(); if (list) { html += '</ul>'; list = false; } const lv = Math.min(4, l.match(/^#+/)[0].length + 2); html += `<h${lv}>${inline(l.replace(/^#+\s/, ''))}</h${lv}>`; continue; }
      if (/^[-•]\s/.test(l)) { flush(); if (!list) { html += '<ul>'; list = true; } html += `<li>${inline(l.slice(2))}</li>`; continue; }
      if (list && l === '') { html += '</ul>'; list = false; continue; }
      if (l === '') { flush(); continue; }
      if (list) { html += '</ul>'; list = false; }
      para.push(l);
    }
    flush();
    if (list) html += '</ul>';
    return html;
  }
  const icon = (n) => (typeof mcImg === 'function' ? mcImg(n) : '');
  async function nwList() {
    const box = $('#nwMount');
    if (!box) return;
    box.innerHTML = '<div class="wp-loading">Načítám novinky…</div>';
    try {
      const d = await getJSON(`${API}/posts.php`);
      const [first, ...rest] = d.posts;
      const card = (p, big) => `
        <button type="button" class="nw-card${big ? ' is-big' : ''}" data-nw="${esc(p.id)}" style="--t:${esc(p.color)}">
          ${p.cover ? `<span class="nw-cover" style="background-image:url('${esc(p.cover)}')"></span>` : ''}
          <span class="nw-meta"><span class="nw-tag">${icon(p.icon)}${esc(p.tag)}</span><span>${longDate(p.time)}</span>${big ? '<span class="nw-new">Nejnovější</span>' : ''}</span>
          <b>${esc(p.title)}</b>
          <p>${esc(p.excerpt)}</p>
          <span class="nw-foot"><span>${p.readMin} min čtení</span><span>${p.reactions.reduce((a, r) => a + r.count, 0) ? `${p.reactions.filter((r) => r.count).slice(0, 3).map((r) => r.emoji).join('')} ${p.reactions.reduce((a, r) => a + r.count, 0)}` : ''} ${p.commentCount ? `💬 ${p.commentCount}` : ''}</span><span class="wq-arrow">Číst →</span></span>
        </button>`;
      box.innerHTML = `${d.staff ? '<div class="nw-admin"><button type="button" class="wb-btn" data-nw-new>+ Nový článek</button></div>' : ''}
        ${first ? card(first, true) : '<div class="cm-empty">Zatím žádné novinky.</div>'}
        <div class="nw-grid">${rest.map((p) => card(p, false)).join('')}</div>`;
      hydrate(box);
      box.querySelector('[data-nw-new]')?.addEventListener('click', () => nwEditor(null));
    } catch (e) {
      box.innerHTML = '<div class="cm-empty">Novinky se teď nepodařilo načíst.</div>';
    }
  }
  async function nwOpen(id) {
    if (typeof showPanel === 'function' && !$('#panel-novinky').classList.contains('is-active')) showPanel('novinky');
    const box = $('#nwMount');
    box.innerHTML = '<div class="wp-loading">Načítám článek…</div>';
    setHash('#novinky/' + encodeURIComponent(id));
    window.scrollTo(0, 0);
    try {
      const d = await getJSON(`${API}/posts.php?id=${encodeURIComponent(id)}`);
      const p = d.post;
      const login = `${API}/discord-login.php?ret=novinky`;
      box.innerHTML = `
        <button type="button" class="wiki-back-btn" data-nw-back>← Všechny novinky</button>
        <article class="nw-article" style="--t:${esc(p.color)}">
          ${p.cover ? `<img class="nw-acover" src="${esc(p.cover)}" alt="">` : ''}
          <div class="nw-meta"><span class="nw-tag">${icon(p.icon)}${esc(p.tag)}</span><span>${longDate(p.time)}</span><span>${p.readMin} min čtení</span></div>
          <h1>${esc(p.title)}</h1>
          <div class="nw-author"><img src="${head(p.author === 'Wylvarion Team' ? 'MHF_Chest' : p.author, 40)}" alt="">${esc(p.author)}</div>
          <div class="nw-body">${md(p.body)}</div>
          ${p.go && p.go.wiki ? `<button type="button" class="wb-btn" data-wiki-go="${esc(p.go.wiki)}">Otevřít ve Wiki →</button>` : ''}
          ${p.go && p.go.panel ? `<button type="button" class="wb-btn" data-tab-link="${esc(p.go.panel)}">Přejít →</button>` : ''}
          ${d.staff ? `<div class="nw-admin"><button type="button" class="btn btn-ghost btn-sm" data-nw-edit>Upravit článek</button>${d.admin ? '<button type="button" class="btn btn-ghost btn-sm prof-danger" data-nw-del>Smazat</button>' : ''}</div>` : ''}
          <div class="nw-react">${p.reactions.map((r) => `<button type="button" class="nw-r${r.mine ? ' is-mine' : ''}" data-react="${r.emoji}">${r.emoji}<b>${r.count || ''}</b></button>`).join('')}</div>
        </article>
        <div class="nw-nav">${d.newer ? `<button type="button" data-nw="${esc(d.newer.id)}"><small>← Novější</small>${esc(d.newer.title)}</button>` : '<span></span>'}${d.older ? `<button type="button" data-nw="${esc(d.older.id)}" class="r"><small>Starší →</small>${esc(d.older.title)}</button>` : ''}</div>
        <section class="nw-comments">
          <h3>Komentáře <em>${p.comments.length}</em></h3>
          ${d.me ? `<form class="rt-form nw-cform" id="nwCForm"><div class="rt-form-head"><img src="${esc(d.me.avatar)}" alt=""><div><b>${esc(d.me.name)}</b><span>Napiš komentář</span></div></div>
            <textarea name="text" maxlength="600" rows="3" placeholder="Co na to říkáš?"></textarea>
            <div class="rt-form-foot"><span class="rt-msg" id="nwMsg"></span><button type="submit" class="wb-btn">Odeslat</button></div></form>`
            : d.gate === 'login'
              ? `<div class="rt-gate"><b>Chceš komentovat nebo reagovat?</b><span>Komentovat a reagovat mohou hráči s rolí Člen a vyšší na našem Discordu.</span><a class="dc-btn" href="${login}">Přihlásit přes Discord</a></div>`
              : `<div class="rt-gate"><b>${d.gate === 'not_member' ? 'Nejsi na našem Discordu' : 'Chybí ti role Člen'}</b><span>Komentovat a reagovat mohou jen hráči s rolí Člen a vyšší na našem Discordu. Získáš ji ověřením na serveru, pak se přihlas znovu.</span><div class="nw-logins"><a class="btn btn-ghost btn-sm" href="https://discord.gg/Q7PUz7ARsS" target="_blank" rel="noopener">Připojit se na Discord</a><a class="dc-btn" href="${login}">Přihlásit znovu</a></div></div>`}
          <div class="rt-list">${p.comments.slice().reverse().map((c) => `
            <div class="rt-item"><img src="${esc(c.avatar)}" alt="" loading="lazy"><div class="rt-item-main">
              <div class="rt-item-top"><b>${esc(c.name)}</b><small>${ago(c.time)}</small></div><p>${esc(c.text).replace(/\n/g, '<br>')}</p></div>
              ${c.mine || d.admin ? `<button type="button" class="rt-remove" data-cdel="${esc(c.id)}" title="Smazat">×</button>` : ''}</div>`).join('') || '<div class="cm-empty small">Zatím žádné komentáře. Buď první!</div>'}</div>
        </section>`;
      hydrate(box);
      box.querySelectorAll('[data-react]').forEach((b) => b.addEventListener('click', async () => {
        if (!d.me) { box.querySelector('.nw-comments')?.scrollIntoView({ behavior: 'smooth', block: 'center' }); return; }
        const r = await postJSON(`${API}/posts.php`, { action: 'react', id: p.id, emoji: b.dataset.react });
        if (r.ok) nwOpen(p.id);
      }));
      $('#nwCForm')?.addEventListener('submit', async (e) => {
        e.preventDefault();
        const btn = e.target.querySelector('[type=submit]');
        btn.disabled = true;
        const r = await postJSON(`${API}/posts.php`, { action: 'comment', id: p.id, text: e.target.text.value });
        btn.disabled = false;
        if (!r.ok) { $('#nwMsg').textContent = r.error || 'Odeslání se nepovedlo.'; return; }
        nwOpen(p.id);
      });
      box.querySelectorAll('[data-cdel]').forEach((b) => b.addEventListener('click', async () => {
        if (!confirm('Smazat komentář?')) return;
        await postJSON(`${API}/posts.php`, { action: 'delcomment', id: p.id, cid: b.dataset.cdel });
        nwOpen(p.id);
      }));
      box.querySelector('[data-nw-edit]')?.addEventListener('click', () => nwEditor(p));
      box.querySelector('[data-nw-del]')?.addEventListener('click', async () => {
        if (!confirm('Opravdu smazat celý článek?')) return;
        await postJSON(`${API}/posts.php`, { action: 'delete', id: p.id });
        nwList(); setHash('#novinky');
      });
    } catch (e) {
      box.innerHTML = `<button type="button" class="wiki-back-btn" data-nw-back>← Všechny novinky</button><div class="cm-empty">${esc(e.message || 'Článek se nepodařilo načíst.')}</div>`;
    }
  }
  function nwEditor(p) {
    let o = $('#nwEditor');
    if (!o) { o = document.createElement('div'); o.id = 'nwEditor'; o.className = 'wp-overlay'; document.body.appendChild(o); }
    p = p || { title: '', tag: 'Novinka', color: '#a855f7', icon: 'paper', excerpt: '', body: '', cover: '' };
    o.innerHTML = `<div class="wp-modal nw-editor"><button class="wp-close" type="button" data-x>×</button>
      <h3>${p.id ? 'Upravit článek' : 'Nový článek'}</h3>
      <label>Nadpis</label><input id="neTitle" maxlength="120" value="${esc(p.title)}">
      <div class="ne-row"><div><label>Štítek</label><input id="neTag" maxlength="24" value="${esc(p.tag)}"></div><div><label>Barva</label><input id="neColor" type="color" value="${esc(p.color)}"></div><div><label>Ikona (MC item)</label><input id="neIcon" value="${esc(p.icon)}"></div></div>
      <label>Obrázek nahoře (https odkaz, nepovinné)</label><input id="neCover" value="${esc(p.cover || '')}" placeholder="https://…">
      <label>Krátký popis na kartu (nepovinné)</label><input id="neExcerpt" maxlength="220" value="${esc(p.excerpt)}">
      <label>Text <small>## nadpis, **tučně**, *kurzíva*, - odrážka, [odkaz](https://…), ![obrázek](https://…)</small></label>
      <textarea id="neBody" rows="14">${esc(p.body || '')}</textarea>
      <div class="rt-form-foot"><span class="rt-msg" id="neMsg"></span><button type="button" class="wb-btn" data-save>Uložit a zveřejnit</button></div></div>`;
    o.hidden = false;
    document.body.classList.add('wp-open');
    const close = () => { o.hidden = true; document.body.classList.remove('wp-open'); };
    o.querySelector('[data-x]').onclick = close;
    o.querySelector('[data-save]').onclick = async () => {
      const r = await postJSON(`${API}/posts.php`, { action: 'save', post: { id: p.id, title: $('#neTitle').value, tag: $('#neTag').value, color: $('#neColor').value, icon: $('#neIcon').value, cover: $('#neCover').value, excerpt: $('#neExcerpt').value, body: $('#neBody').value } });
      if (!r.ok) { $('#neMsg').textContent = r.error || 'Uložení se nepovedlo.'; return; }
      close();
      nwOpen(r.id);
    };
  }

  /* =================== UPDATY =================== */
  const KIND = { new: ['✨', 'Novinka'], fix: ['🔧', 'Oprava'], change: ['🔄', 'Změna'], remove: ['🗑️', 'Odebráno'] };
  let upCat = 'Vše';
  let upData = null;
  async function upLoad() {
    try { upData = await getJSON(`${API}/updates.php`); upRender(); } catch (e) { $('#upMount').innerHTML = '<div class="cm-empty">Updaty se teď nepodařilo načíst.</div>'; }
  }
  function upRender() {
    const box = $('#upMount');
    if (!box || !upData) return;
    const d = upData;
    const counts = { 'Vše': d.items.length };
    d.cats.forEach((c) => { counts[c] = d.items.filter((i) => i.cat === c).length; });
    const items = d.items.filter((i) => upCat === 'Vše' || i.cat === upCat);
    const months = {};
    items.forEach((i) => { const k = new Date(i.time).toLocaleDateString('cs-CZ', { month: 'long', year: 'numeric' }); (months[k] = months[k] || []).push(i); });
    box.innerHTML = `
      <div class="wq-bar"><div class="wq-chips">${['Vše', ...d.cats].map((c) => `<button type="button" class="wq-chip${c === upCat ? ' is-active' : ''}" data-up="${c}">${c} <span class="wb-count">${counts[c] || 0}</span></button>`).join('')}</div></div>
      ${d.staff ? `<form class="rt-form up-add" id="upAdd"><b>Přidat změnu</b><div class="ne-row">
        <select name="cat">${d.cats.map((c) => `<option>${c}</option>`).join('')}</select>
        <select name="kind">${Object.entries(KIND).map(([k, v]) => `<option value="${k}">${v[0]} ${v[1]}</option>`).join('')}</select></div>
        <input name="text" maxlength="300" placeholder="Co se změnilo…"><div class="rt-form-foot"><span class="rt-msg" id="upMsg"></span><button class="wb-btn" type="submit">Přidat</button></div></form>` : ''}
      ${Object.entries(months).map(([m, list]) => {
        const byCat = {};
        list.forEach((i) => { (byCat[i.cat] = byCat[i.cat] || []).push(i); });
        return `<div class="up-month"><h3>${m.charAt(0).toUpperCase() + m.slice(1)} <em>${list.length} změn</em></h3>
          ${Object.entries(byCat).map(([c, l]) => `<div class="up-cat"><h4>${esc(c)} <em>${l.length} změn</em></h4>
            ${l.map((i) => `<div class="up-item"><span class="up-k" title="${KIND[i.kind]?.[1] || ''}">${KIND[i.kind]?.[0] || '•'}</span><p>${esc(i.text)}</p><small>${new Date(i.time).toLocaleDateString('cs-CZ', { day: 'numeric', month: 'numeric' })}</small>${d.admin ? `<button type="button" class="rt-remove" data-updel="${i.id}">×</button>` : ''}</div>`).join('')}</div>`).join('')}</div>`;
      }).join('') || '<div class="cm-empty">V této kategorii zatím nic není.</div>'}`;
    $('#upAdd')?.addEventListener('submit', async (e) => {
      e.preventDefault();
      const f = e.target;
      const r = await postJSON(`${API}/updates.php`, { action: 'add', cat: f.cat.value, kind: f.kind.value, text: f.text.value });
      if (!r.ok) { $('#upMsg').textContent = r.error || 'Nepovedlo se.'; return; }
      upLoad();
    });
    box.querySelectorAll('[data-updel]').forEach((b) => b.addEventListener('click', async () => {
      if (!confirm('Smazat tuhle změnu?')) return;
      await postJSON(`${API}/updates.php`, { action: 'delete', id: b.dataset.updel });
      upLoad();
    }));
  }

  /* =================== INFLUENCER =================== */
  function inRender() {
    const box = $('#inMount');
    if (!box || typeof INFLUENCERS === 'undefined') return;
    const I = INFLUENCERS;
    const li = (arr) => arr.map((r) => `<li>${esc(r)}</li>`).join('');
    box.innerHTML = `
      <div class="in-top">
      <h3 class="sl-title">Naši tvůrci</h3>
      ${I.creators.length ? `<div class="in-creators">${I.creators.map((c) => { const t = I.tiers.find((x) => x.id === c.type) || {}; return `
        <div class="in-creator rt-card" data-rate="${esc(c.nick)}" tabindex="0" role="button" aria-label="Hodnocení – ${esc(c.nick)}" style="--c:${t.color || '#a855f7'}">
          <span class="rt-chip" data-rt-sum="${esc(c.nick.toLowerCase())}"><span class="rt-star">★</span><b>–</b></span>
          <img src="https://mc-heads.net/body/${encodeURIComponent(c.nick)}/140" alt="" loading="lazy"><b>${esc(c.nick)}</b><span>${esc(t.name || 'Tvůrce')}</span>
          <em class="in-rate">★ Ohodnotit</em>
          <a class="in-plink" href="#hraci/${encodeURIComponent(c.nick)}" data-hr="${esc(c.nick)}">👤 Profil hráče</a>
          ${c.code ? `<a class="in-code" data-copy="${esc(c.code)}" title="Kliknutím zkopíruješ – zadej ho při nákupu v obchodě">🎟️ Kód: ${esc(c.code)}</a>` : ''}
          ${(c.links && c.links.length) ? `<span class="in-clinks">${c.links.map((l) => `<a class="in-clink" href="${esc(l.url)}" target="_blank" rel="noopener">${esc(l.name)} ↗</a>`).join('')}</span>` : (c.url ? `<a class="in-clink" href="${esc(c.url)}" target="_blank" rel="noopener">Kanál ↗</a>` : '')}
        </div>`; }).join('')}</div>
        <p class="cm-note">Líbí se ti obsah některého tvůrce? Klikni na jeho kartu a ohodnoť ho hvězdičkami (přihlášení přes Discord).</p>`
        : '<div class="cm-empty"><b>Zatím tu nikdo není.</b><span>Buď první tvůrce Wylvarionu a získej GOD VIP natrvalo!</span></div>'}
      </div>
      ${I.highlight ? `<div class="in-god"><div class="in-god-ic">👑</div><div><b>${esc(I.highlight.title)}</b><span>${esc(I.highlight.text)}</span></div></div>` : ''}
      ${I.ladder ? `<div class="in-ladder"><h3 class="sl-title">Postup tvůrce</h3><div class="in-lsteps">${I.ladder.map((l, k) => `
        <div class="in-lstep" style="--c:${esc(l.color || '#a855f7')}"><span class="in-lnum">${k + 1}</span><div class="in-lic">${l.icon}</div><b>${esc(l.name)}</b><em>${esc(l.when)}</em><p>${esc(l.text)}</p></div>${k < I.ladder.length - 1 ? '<span class="in-larrow">➜</span>' : ''}`).join('')}</div>
        <p class="cm-note">O povýšení na CELESTIAL a ETERNAL rozhoduje admin team podle toho, jak dlouho a jak kvalitně tvoříš. Není to nárok, ale odměna za snahu.</p></div>` : ''}
      <div class="in-hero"><div><b>Jak zažádat o rank tvůrce</b><span>Vyber si, co děláš, splň podmínky a pošli žádost o spolupráci přímo tady na webu. Stačí být na našem Discordu – role Člen není potřeba.</span></div>
        <button type="button" class="wb-btn" data-sp-open>Podat žádost o spolupráci</button></div>
      ${I.common_req ? `<div class="in-common">
        <div class="in-box"><h4>📋 Podmínky pro všechny tvůrce</h4><ul>${li(I.common_req)}</ul></div>
        <div class="in-box in-good"><h4>🎁 Co dostane každý tvůrce</h4><ul class="in-perks">${li(I.common_perks || [])}</ul></div></div>` : ''}
      <div class="in-grid">${I.tiers.map((t) => `
        <div class="in-card" style="--c:${t.color}"><div class="in-ic">${t.icon}</div><h3>${esc(t.name)}</h3>
          <h4>Podmínky navíc</h4><ul>${li(t.req)}</ul>
          <h4>Co získáš</h4><ul class="in-perks">${t.perks.map((r) => `<li${/GOD VIP/i.test(r) ? ' class="in-vip"' : ''}>${esc(r)}</li>`).join('')}</ul></div>`).join('')}</div>
      ${I.rules ? `<div class="in-rules"><h3 class="sl-title">Pravidla pro tvůrce</h3><p class="cm-note">Rank tvůrce je odměna, ne nárok. Kdo pravidla nedodržuje, o rank i GOD VIP přijde.</p>
        <div class="in-rgrid">${I.rules.map((r) => `<div class="in-rule"><span>${r.icon}</span><div><b>${esc(r.title)}</b><p>${esc(r.text)}</p></div></div>`).join('')}</div></div>` : ''}
      <div class="in-steps"><h3 class="sl-title">Jak to probíhá</h3><ol>
        <li><b>Natoč obsah</b><span>Reels, klipy, shorts, videa nebo streamy z Wylvarionu.</span></li>
        <li><b>Pošli žádost</b><span>V Žádostech → Spolupráce vyplň odkazy na svůj kanál a obsah. Stačí být na našem Discordu.</span></li>
        <li><b>Schválení</b><span>Admin team projde tvůj obsah a ozve se ti obvykle do pár dní.</span></li>
        <li><b>Rank a GOD VIP</b><span>Dostaneš rank tvůrce a GOD VIP natrvalo, dokud rank máš.</span></li></ol>
        <p class="cm-note">Odesláním žádosti souhlasíš s pravidly pro tvůrce výše.</p></div>
`;
    if (I.creators.length && typeof loadRatingSummary === 'function') loadRatingSummary();
  }


  /* =================== ŽÁDOST O SPOLUPRÁCI (tvůrci) =================== */
  function spOpenTab() {
    if (typeof showPanel === 'function') showPanel('zadosti');
    document.querySelector('.zadost-tab[data-zadost-tab="spoluprace"]')?.click();
  }
  async function spGate() {
    const gate = $('#spGate'), form = $('#spolupraceForm');
    if (!gate || !form) return;
    let st = { logged: false, inGuild: false };
    try { st = await getJSON(`${API}/relay-spoluprace.php`); } catch (e) { /* nepřihlášen */ }
    const login = `<a class="dc-btn" href="${API}/discord-login.php?ret=zadosti" data-sp-login>Přihlásit přes Discord</a>`;
    const join = `<a class="btn btn-ghost btn-sm" href="https://discord.gg/Q7PUz7ARsS" target="_blank" rel="noopener">Připojit se na Discord</a>`;
    if (st.inGuild) { gate.style.display = 'none'; form.style.display = ''; return; }
    form.style.display = 'none';
    gate.style.display = '';
    gate.innerHTML = st.logged
      ? `<b>Nejsi na našem Discordu</b><p>Žádost o spolupráci může poslat každý, kdo je na našem Discord serveru (role Člen není potřeba). Připoj se a pak se přihlas znovu.</p><div class="nw-logins">${join}${login}</div>`
      : `<b>Přihlas se přes Discord</b><p>Žádost o spolupráci může poslat každý, kdo je na našem Discord serveru – role Člen není potřeba. Přihlášení trvá pár vteřin.</p><div class="nw-logins">${login}${join}</div>`;
    gate.querySelectorAll('[data-sp-login]').forEach((a) => a.addEventListener('click', () => { try { sessionStorage.setItem('wylSpTab', '1'); } catch (e) { /* nic */ } }));
  }
  $('#spolupraceForm')?.addEventListener('submit', async (e) => {
    e.preventDefault();
    const f = e.target, ok = $('#spOk'), err = $('#spErr'), btn = $('#spSubmit');
    ok.style.display = 'none'; err.style.display = 'none';
    btn.disabled = true; btn.textContent = 'Odesílám…';
    const data = Object.fromEntries(new FormData(f).entries());
    const r = await postJSON(`${API}/relay-spoluprace.php`, data);
    btn.disabled = false; btn.textContent = 'Odeslat žádost o spolupráci';
    if (r.ok) { ok.style.display = 'block'; f.reset(); return; }
    err.textContent = r.error === 'discord_required' ? 'Nejdřív se přihlas přes Discord a připoj se na náš server.' : r.error === 'too_many' ? 'Moc žádostí za krátkou dobu, zkus to prosím později.' : 'Odeslání se nepovedlo. Zkus to prosím znovu.';
    err.style.display = 'block';
    if (r.error === 'discord_required') spGate();
  });
  document.querySelector('.zadost-tab[data-zadost-tab="spoluprace"]')?.addEventListener('click', spGate);
  document.addEventListener('click', (e) => { if (e.target.closest('[data-sp-open]')) { e.preventDefault(); spOpenTab(); spGate(); } }, true);
  window.addEventListener('load', () => setTimeout(() => {
    let f = null; try { f = sessionStorage.getItem('wylSpTab'); sessionStorage.removeItem('wylSpTab'); } catch (e) { /* nic */ }
    if (f) { spOpenTab(); spGate(); }
  }, 400));

  /* =================== ADMIN TEAM: banner + sociální sítě =================== */
  const SOC = {
    discord: ['Discord', 'M20.3 4.4A19.8 19.8 0 0 0 15.4 3l-.6 1.3a18.3 18.3 0 0 0-5.5 0L8.6 3a19.7 19.7 0 0 0-4.9 1.5C.6 9.1-.3 13.6.1 18.1a19.9 19.9 0 0 0 6 3l1.3-2a13 13 0 0 1-2-1l.5-.4a14.2 14.2 0 0 0 12.2 0l.5.4-2 1 1.3 2a19.8 19.8 0 0 0 6-3c.5-5.2-.8-9.7-3.6-13.7ZM8 15.3c-1.2 0-2.2-1.1-2.2-2.4S6.8 10.5 8 10.5s2.2 1.1 2.2 2.4-1 2.4-2.2 2.4Zm8 0c-1.2 0-2.2-1.1-2.2-2.4s1-2.4 2.2-2.4 2.2 1.1 2.2 2.4-1 2.4-2.2 2.4Z'],
    youtube: ['YouTube', 'M23.5 6.2a3 3 0 0 0-2.1-2.1C19.5 3.6 12 3.6 12 3.6s-7.5 0-9.4.5A3 3 0 0 0 .5 6.2 31 31 0 0 0 0 12a31 31 0 0 0 .5 5.8 3 3 0 0 0 2.1 2.1c1.9.5 9.4.5 9.4.5s7.5 0 9.4-.5a3 3 0 0 0 2.1-2.1A31 31 0 0 0 24 12a31 31 0 0 0-.5-5.8ZM9.6 15.6V8.4l6.3 3.6-6.3 3.6Z'],
    twitch: ['Twitch', 'M2.1 0 .5 4.2v16.7h5.8V24h3.2l3.2-3.1h4.7l6.2-6.3V0H2.1Zm19.4 13.6-3.6 3.7h-5.8L9 20.4v-3.1H4.2V2.1h17.3v11.5ZM17.9 6.3v6.3h-2.1V6.3h2.1Zm-5.8 0v6.3H10V6.3h2.1Z'],
    tiktok: ['TikTok', 'M19.6 6.7a4.8 4.8 0 0 1-3.8-4.3V2h-3.4v13.7a2.9 2.9 0 1 1-2-2.8V9.5a6.3 6.3 0 1 0 5.4 6.2V8.8a8.2 8.2 0 0 0 4.8 1.5V6.9l-1-.2Z'],
    instagram: ['Instagram', 'M12 2.2c3.2 0 3.6 0 4.8.1 3.2.1 4.8 1.7 4.9 4.9.1 1.3.1 1.6.1 4.8s0 3.6-.1 4.8c-.1 3.2-1.7 4.8-4.9 4.9-1.3.1-1.6.1-4.8.1s-3.6 0-4.8-.1c-3.3-.1-4.8-1.7-4.9-4.9C2.2 15.6 2.2 15.2 2.2 12s0-3.6.1-4.8C2.4 3.9 3.9 2.4 7.2 2.3 8.4 2.2 8.8 2.2 12 2.2Zm0 4.6a5.2 5.2 0 1 0 0 10.4 5.2 5.2 0 0 0 0-10.4Zm0 8.6a3.4 3.4 0 1 1 0-6.8 3.4 3.4 0 0 1 0 6.8Zm5.4-9.9a1.2 1.2 0 1 0 0 2.4 1.2 1.2 0 0 0 0-2.4Z'],
  };
  function teamDecorate() {
    const mount = $('#teamMount');
    if (!mount) return;
    if (!$('#teamJoin')) {
      const b = document.createElement('div');
      b.id = 'teamJoin';
      b.className = 'tj-banner';
      b.innerHTML = `<div class="tj-text"><b>Přidej se do našeho teamu!</b><span>Hledáme stále nové členy. Rád pomáháš hráčům, staváš nebo vymýšlíš eventy? Podej si přihlášku.</span>
        <button type="button" class="wb-btn" data-tab-link="zadosti">Mám na to!</button></div><img src="https://mc-heads.net/body/MHF_Steve/220" alt="" class="tj-img">`;
      mount.parentNode.insertBefore(b, mount);
    }
    if (typeof TEAM === 'undefined') return;
    TEAM.forEach((g) => g.members.forEach((m) => {
      if (!m.socials) return;
      const card = mount.querySelector(`[data-rate="${CSS.escape(m.nick)}"]`);
      if (!card || card.querySelector('.tj-soc')) return;
      const links = Object.entries(m.socials).filter(([k, u]) => SOC[k] && /^https:\/\//.test(u));
      if (!links.length) return;
      const div = document.createElement('div');
      div.className = 'tj-soc';
      div.innerHTML = links.map(([k, u]) => `<a href="${esc(u)}" target="_blank" rel="noopener" title="${SOC[k][0]}" aria-label="${SOC[k][0]}"><svg viewBox="0 0 24 24"><path d="${SOC[k][1]}"/></svg></a>`).join('');
      card.appendChild(div);
    }));
  }

  /* =================== PŘIHLÁŠENÍ MINECRAFT ÚČTEM =================== */
  let mcMode = 'password';
  function openMcLogin() {
    let o = $('#mcLogin');
    if (!o) { o = document.createElement('div'); o.id = 'mcLogin'; o.className = 'wp-overlay'; document.body.appendChild(o); }
    o.innerHTML = `<div class="wp-modal mc-login"><button class="wp-close" type="button" data-x>×</button>
      <img class="mc-logo" src="assets/wylvarion-crest.png" alt="">
      <h3>Přihlášení Minecraft účtem</h3>
      <p class="mc-sub">Přihlas se heslem, které používáš na serveru, nebo kódem přímo ze hry.</p>
      <div class="mc-tabs"><button type="button" data-m="password" class="${mcMode === 'password' ? 'is-active' : ''}">🔑 Heslem</button><button type="button" data-m="code" class="${mcMode === 'code' ? 'is-active' : ''}">🎮 Kódem ve hře</button></div>
      <form id="mcForm" autocomplete="on">
        <label>Minecraft nick</label><input name="nick" maxlength="17" required autocomplete="username" placeholder="Tvůj nick ve hře">
        ${mcMode === 'password'
          ? '<label>Heslo ze serveru</label><input name="password" type="password" required autocomplete="current-password" placeholder="Heslo z /login">'
          : '<div class="mc-hint">Na serveru napiš <code>/web</code>. Ukáže se ti kód, který tady zadáš. Platí 10 minut.</div><label>Kód ze hry</label><input name="code" maxlength="6" required placeholder="např. K7P2QX" style="text-transform:uppercase;letter-spacing:4px;font-weight:800">'}
        <label class="mc-remember"><input type="checkbox" name="remember" checked> Zůstat přihlášen <small>na tomto zařízení 30 dní</small></label>
        <button type="submit" class="wb-btn">Přihlásit se</button>
        <div class="rt-msg" id="mcMsg"></div>
      </form>
      <p class="mc-foot">Heslo se odešle šifrovaně přímo serveru, web ho nikde neukládá.</p></div>`;
    o.hidden = false;
    document.body.classList.add('wp-open');
    const close = () => { o.hidden = true; document.body.classList.remove('wp-open'); };
    o.querySelector('[data-x]').onclick = close;
    o.onclick = (e) => { if (e.target === o) close(); };
    o.querySelectorAll('[data-m]').forEach((b) => (b.onclick = () => { mcMode = b.dataset.m; openMcLogin(); }));
    $('#mcForm').onsubmit = async (e) => {
      e.preventDefault();
      const f = e.target, msg = $('#mcMsg'), btn = f.querySelector('[type=submit]');
      msg.textContent = '';
      btn.disabled = true;
      btn.textContent = 'Ověřuji…';
      const body = { action: mcMode, nick: f.nick.value.trim(), remember: f.remember.checked };
      if (mcMode === 'password') body.password = f.password.value; else body.code = f.code.value.trim();
      try {
        const r = await postJSON(`${API}/mc-login.php`, body);
        if (!r.ok) throw new Error(r.error || 'Přihlášení se nepovedlo.');
        if (r.job) {
          for (let i = 0; i < 20; i++) {
            await new Promise((res) => setTimeout(res, 1000));
            const s = await (await fetch(`${API}/mc-login.php?job=${r.job}`, { credentials: 'same-origin' })).json();
            if (s.done) { if (!s.ok) throw new Error(s.error); return location.reload(); }
          }
          throw new Error('Server neodpověděl. Zkus to prosím znovu, nebo použij kód ze hry.');
        }
        location.reload();
      } catch (err) {
        msg.textContent = err.message;
        btn.disabled = false;
        btn.textContent = 'Přihlásit se';
      }
    };
  }
  window.openMcLogin = openMcLogin;
  // Tlačítko v okně přihlášení webu
  if (typeof authModalHTML === 'function') {
    const orig = authModalHTML;
    window.authModalHTML = function () {
      const html = orig.apply(this, arguments);
      if (typeof AUTH !== 'undefined' && AUTH.user) return html;
      return html.replace('<div class="auth-tabs">', `<button type="button" class="wb-btn mc-auth-btn" data-open-mclogin>🎮 Přihlásit Minecraft účtem</button><div class="auth-or">nebo webovým účtem</div><div class="auth-tabs">`);
    };
  }

  /* =================== Domov: novinky z blogu =================== */
  if (typeof buildHomeNews === 'function') {
    window.buildHomeNews = async function () {
      const m = document.getElementById('newsMount');
      if (!m) return;
      try {
        const d = await getJSON(`${API}/posts.php`);
        m.innerHTML = d.posts.slice(0, 6).map((n) => `
          <article class="news-card" tabindex="0" data-nw="${esc(n.id)}" style="--t:${esc(n.color)}">
            <div class="news-top"><span class="news-tag">${icon(n.icon)}${esc(n.tag)}</span><span class="news-date">${date(n.time)}</span></div>
            <h3>${esc(n.title)}</h3><p>${esc(n.excerpt)}</p><span class="news-more">Číst celé →</span>
          </article>`).join('');
        if (!$('#homeAllNews')) m.insertAdjacentHTML('afterend', '<div class="nw-all" id="homeAllNews"><button type="button" class="btn btn-ghost" data-tab-link="novinky">Všechny novinky →</button></div>');
        hydrate(m);
      } catch (e) { /* zůstanou původní novinky */ }
    };
    try { window.buildHomeNews(); } catch (e) { /* nic */ }
  }

  /* =================== Události a směrování =================== */
  window.openPlayerProfile = (key) => openProfile(key);
  document.addEventListener('click', (e) => {
    const t = e.target;
    const hr = t.closest('[data-hr]');
    if (hr) { e.preventDefault(); $('#hrSuggest') && ($('#hrSuggest').hidden = true); openProfile(hr.dataset.hr); return; }
    if (t.closest('[data-hr-back]')) { closeProfile(); hrHome(); return; }
    const nw = t.closest('[data-nw]');
    if (nw) { e.preventDefault(); e.stopPropagation(); nwOpen(nw.dataset.nw); return; }
    if (t.closest('[data-nw-back]')) { nwList(); setHash('#novinky'); return; }
    if (t.closest('[data-open-mclogin]')) { e.preventDefault(); if (typeof closeAuth === 'function') try { closeAuth(); } catch (x) { /* nic */ } openMcLogin(); return; }
    const sl = t.closest('[data-sl]');
    if (sl) { slCur = sl.dataset.sl; slRender(); return; }
    const up = t.closest('[data-up]');
    if (up) { upCat = up.dataset.up; upRender(); return; }
    const cp = t.closest('[data-copy]');
    if (cp) { navigator.clipboard?.writeText(cp.dataset.copy); const old = cp.textContent; cp.textContent = 'Zkopírováno ✓'; setTimeout(() => (cp.textContent = old), 1600); return; }
    const tl = t.closest('[data-tab-link]');
    if (tl && !tl.closest('#navLinks') && !tl.dataset.boundTab && typeof showPanel === 'function') { e.preventDefault(); showPanel(tl.dataset.tabLink); onPanel(tl.dataset.tabLink); return; }
    const wg = t.closest('[data-wiki-go]');
    if (wg && wg.closest('#panel-novinky') && typeof openWikiArticle === 'function') { showPanel('wiki'); openWikiArticle(wg.dataset.wikiGo); }
  }, true);
  document.addEventListener('keydown', (e) => {
    if (e.key === 'Escape') ['#mcLogin', '#nwEditor', '#pfEdit'].forEach((s) => { const o = $(s); if (o && !o.hidden) { o.hidden = true; document.body.classList.remove('wp-open'); } });
    if (e.key === 'Enter' && e.target.matches?.('.news-card[data-nw]')) nwOpen(e.target.dataset.nw);
  });
  $('#hrSearch')?.addEventListener('submit', (e) => { e.preventDefault(); const q = $('#hrQ').value.trim(); if (q) openProfile(q); });
  $('#hrQ')?.addEventListener('input', (e) => hrSuggest(e.target.value.trim()));
  document.addEventListener('click', (e) => { if (!e.target.closest('.cm-search-wrap') && $('#hrSuggest')) $('#hrSuggest').hidden = true; });

  const loaded = {};
  function onPanel(name) {
    if (name === 'hraci' && !location.hash.startsWith('#hraci/')) { closeProfile(); if (!loaded.hr) { loaded.hr = 1; } hrHome(); }
    if (name === 'slava') slRender();
    if (name === 'novinky' && !location.hash.startsWith('#novinky/')) nwList();
    if (name === 'updaty') upLoad();
    if (name === 'influencer') inRender();
    if (name === 'team') setTimeout(teamDecorate, 50);
  }
  document.querySelectorAll('#navLinks [data-tab-link]').forEach((el) => el.addEventListener('click', () => setTimeout(() => onPanel(el.dataset.tabLink), 0)));

  // app.js při startu přepíše adresu na #home – původní odkaz si vezmeme z jeho startHash
  const START_HASH = (typeof startHash !== 'undefined' && startHash) || location.hash;
  let routed = false;
  function route() {
    const h = decodeURIComponent((routed ? location.hash : START_HASH).slice(1));
    routed = true;
    const [panel, sub] = [h.split('/')[0].split('?')[0], h.split('/').slice(1).join('/')];
    if (panel === 'hraci' && sub) { showPanel('hraci'); openProfile(sub); return; }
    if (panel === 'novinky' && sub) { showPanel('novinky'); nwOpen(sub); return; }
    if (['hraci', 'slava', 'novinky', 'updaty', 'influencer', 'hrat'].includes(panel)) { showPanel(panel); onPanel(panel); }
    if (panel === 'team') teamDecorate();
  }
  const start = () => setTimeout(route, 60);
  if (document.readyState === 'complete') start(); else window.addEventListener('load', start);
  teamDecorate();
})();

/* =================== PATRONI (Sponzoring) =================== */
(function () {
  'use strict';
  const API = (typeof CONFIG !== 'undefined' && CONFIG.apiBase) || 'api';
  const esc = (s) => String(s ?? '').replace(/[&<>"']/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));
  const kc = (n) => `${Number(n || 0).toLocaleString('cs-CZ', { maximumFractionDigits: 0 })} Kč`;
  const head = (n, s = 48) => `https://mc-heads.net/avatar/${encodeURIComponent(n)}/${s}`;
  const body = (n, s = 150) => `https://mc-heads.net/body/${encodeURIComponent(n)}/${s}`;
  const when = (t) => {
    if (!t) return '';
    const d = new Date(String(t).replace(' ', 'T'));
    if (isNaN(d)) return '';
    const s = (Date.now() - d.getTime()) / 1000;
    const rtf = new Intl.RelativeTimeFormat('cs', { numeric: 'auto' });
    if (s < 3600) return rtf.format(-Math.max(1, Math.round(s / 60)), 'minute');
    if (s < 86400) return rtf.format(-Math.round(s / 3600), 'hour');
    if (s < 86400 * 30) return rtf.format(-Math.round(s / 86400), 'day');
    return d.toLocaleDateString('cs-CZ', { day: 'numeric', month: 'numeric', year: 'numeric' });
  };
  const MONTHS = ['leden', 'únor', 'březen', 'duben', 'květen', 'červen', 'červenec', 'srpen', 'září', 'říjen', 'listopad', 'prosinec'];
  let data = null;
  let tab = 'top';
  let shownCount = 16;

  const badge = (id) => {
    const t = data.tiers.find((x) => x.id === id);
    return t ? `<span class="pt-badge pt-${t.id}">${esc(t.name)}</span>` : '';
  };
  const podium = (list) => {
    const top3 = list.slice(0, 3);
    const order = [1, 0, 2].filter((i) => top3[i]);
    return `<div class="sl-podium pt-podium">${order.map((i) => { const r = top3[i]; return `
      <button type="button" class="sl-pod p${i + 1}" data-hr="${esc(r.name)}">
        <img src="${body(r.name)}" alt="" loading="lazy">
        <span class="sl-place">${i + 1}</span><b>${esc(r.name)}</b>
        ${r.tier ? badge(r.tier) : ''}
      </button>`; }).join('')}</div>`;
  };
  const rows = (list, from) => `<div class="sl-list">${list.map((r, k) => `
    <button type="button" class="sl-row" data-hr="${esc(r.name)}"><span class="sl-n">${k + from}</span><img src="${head(r.name)}" alt="" loading="lazy"><b>${esc(r.name)}</b>${r.tier ? badge(r.tier) : ''}</button>`).join('')}</div>`;
  const PT_PAGE = 16;
  const cards = (list, shown) => `<div class="pt-grid">${list.slice(0, shown).map((r) => `
    <button type="button" class="pt-card" data-hr="${esc(r.name)}"><b>${esc(r.name)}</b><span class="pt-bust"><img src="${body(r.name, 120)}" alt="" loading="lazy"></span></button>`).join('')}</div>
    ${list.length > shown ? '<div class="pt-more"><button type="button" class="btn btn-ghost" data-pt-more>Zobrazit více</button></div>' : ''}`;

  function renderTab() {
    const box = document.getElementById('ptTab');
    if (!box) return;
    document.querySelectorAll('#patronsMount .pt-tab').forEach((b) => b.classList.toggle('is-active', b.dataset.pt === tab));
    let html;
    if (tab === 'top') {
      html = data.top.length ? podium(data.top) + rows(data.top.slice(3, 20), 4) : '';
    } else if (tab === 'month') {
      html = data.month.length ? podium(data.month) + rows(data.month.slice(3), 4) : '';
    } else {
      const t = data.tiers.find((x) => x.id === tab);
      const order = data.tiers.map((x) => x.id);
      const list = data.top.filter((r) => r.tier && order.indexOf(r.tier) <= order.indexOf(t.id));
      html = list.length ? `<h3 class="pt-ttl">${({ patron: 'Patroni', mecenas: 'Mecenáši', legend: 'Legendy' })[t.id] || esc(t.name)} ${kc(t.min)}+</h3>${cards(list, shownCount)}` : '';
    }
    box.innerHTML = html || `<div class="cm-empty"><b>Zatím tu nikdo není.</b><span>Buď první – podpoř server v <a href="#shop" data-tab-link="shop" class="linkish">obchodě</a>.</span></div>`;
  }

  function render() {
    const box = document.getElementById('patronsMount');
    const now = new Date();
    const g = data.goal || {};
    const pct = g.target ? Math.min(100, Math.round((g.current / g.target) * 100)) : 0;
    const best = data.month[0];
    const tierTabs = data.tiers.slice().reverse().map((t) => `<button type="button" class="pt-tab" data-pt="${t.id}"><small>${esc(t.name)}</small>${kc(t.min)}+</button>`).join('');
    box.innerHTML = `
      <div class="pt-top">
        ${g.target ? `<div class="pt-goal">
          <div class="pt-goal-h"><b>Cíl serveru – ${MONTHS[now.getMonth()]}</b><span>${pct} %</span></div>
          <div class="pt-goal-n">${kc(g.current)} <small>/ ${kc(g.target)}</small></div>
          <div class="pt-bar"><i style="width:${pct}%"></i></div>
          <p>Každá podpora jde na provoz serveru, nové pluginy a eventy.</p>
        </div>` : ''}
        <div class="pt-best">${best ? `
          <img src="${body(best.name, 120)}" alt="" loading="lazy">
          <div><small>Největší dárce měsíce</small><b data-hr="${esc(best.name)}" class="pt-best-n">${esc(best.name)}</b><span>Tento měsíc daroval nejvíc. Díky!</span></div>` :
          `<div><small>Největší dárce měsíce</small><b>Zatím nikdo</b><span>Tento měsíc může být tvůj.</span></div>`}
        </div>
        <div class="pt-stats"><div><b>${data.stats.patrons}</b><small>patronů</small></div><div><b>${data.stats.purchases}</b><small>nákupů</small></div></div>
      </div>
      <div class="pt-tabs"><button type="button" class="pt-tab" data-pt="top"><small>Nejlepší</small>Patroni</button><button type="button" class="pt-tab" data-pt="month"><small>Tento</small>měsíc</button>${tierTabs}</div>
      <div class="pt-body" id="ptTab"></div>
      ${data.recent.length ? `<div class="pt-recent"><h4>Poslední podpora</h4><div class="pt-rlist">${data.recent.map((r) => `
        <button type="button" class="pt-ritem" data-hr="${esc(r.name)}"><img src="${head(r.name, 32)}" alt="" loading="lazy"><b>${esc(r.name)}</b><span>${esc(r.item)}</span><small>${when(r.at)}</small></button>`).join('')}</div></div>` : ''}
      <div class="pt-cta"><a href="#shop" data-tab-link="shop" class="btn btn-primary">Podpořit server v obchodě</a></div>`;
    box.querySelectorAll('.pt-tab').forEach((b) => b.addEventListener('click', () => { tab = b.dataset.pt; shownCount = PT_PAGE; renderTab(); }));
    box.addEventListener('click', (e) => { if (e.target.closest('[data-pt-more]')) { shownCount += PT_PAGE; renderTab(); } });
    renderTab();
  }

  async function load() {
    const box = document.getElementById('patronsMount');
    if (!box || box.dataset.loaded) return;
    box.dataset.loaded = '1';
    try {
      const r = await fetch(`${API}/patrons.php`);
      data = await r.json();
      if (!data || !data.ok) throw new Error();
      render();
    } catch (e) {
      box.dataset.loaded = '';
      box.innerHTML = '<div class="cm-empty">Patrony se teď nepodařilo načíst.</div>';
    }
  }
  function init() {
    const box = document.getElementById('patronsMount');
    if (!box) return;
    box.addEventListener('click', (e) => {
      const a = e.target.closest('a[href="#shop"]');
      if (a && typeof showPanel === 'function') { e.preventDefault(); showPanel('shop'); window.scrollTo({ top: 0, behavior: 'smooth' }); }
    });
    if ('IntersectionObserver' in window) {
      const io = new IntersectionObserver((en) => { if (en.some((e) => e.isIntersecting)) { io.disconnect(); load(); } });
      io.observe(box);
    } else load();
  }
  if (document.readyState === 'loading') document.addEventListener('DOMContentLoaded', init); else init();
})();

/* =================== HLAVNÍ STRÁNKA: 3 kroky + odpočty =================== */
(function () {
  'use strict';
  const API = (typeof CONFIG !== 'undefined' && CONFIG.apiBase) || 'api';
  const esc = (s) => String(s ?? '').replace(/[&<>"']/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));
  // KOTH: čtvrtek a sobota v 18:00 (Europe/Prague) – podle AxKoth/schedulers.yml
  const KOTH = [{ day: 4, h: 18 }, { day: 6, h: 18 }];

  /** Datum v pražském čase -> Date (bez knihoven: dopočítá posun). */
  function pragueDate(y, mo, d, h, mi) {
    const guess = new Date(Date.UTC(y, mo, d, h, mi));
    const fmt = new Intl.DateTimeFormat('en-US', { timeZone: 'Europe/Prague', hour12: false, year: 'numeric', month: '2-digit', day: '2-digit', hour: '2-digit', minute: '2-digit' });
    const p = Object.fromEntries(fmt.formatToParts(guess).map((x) => [x.type, x.value]));
    const asUtc = Date.UTC(+p.year, +p.month - 1, +p.day, +p.hour % 24, +p.minute);
    return new Date(guess.getTime() - (asUtc - guess.getTime()));
  }
  function nextKoth() {
    const now = new Date();
    const fmt = new Intl.DateTimeFormat('en-US', { timeZone: 'Europe/Prague', year: 'numeric', month: '2-digit', day: '2-digit', weekday: 'short' });
    let best = null;
    for (let add = 0; add < 8; add++) {
      const t = new Date(now.getTime() + add * 86400000);
      const p = Object.fromEntries(fmt.formatToParts(t).map((x) => [x.type, x.value]));
      const wd = ['Sun', 'Mon', 'Tue', 'Wed', 'Thu', 'Fri', 'Sat'].indexOf(p.weekday);
      for (const k of KOTH) if (k.day === wd) {
        const d = pragueDate(+p.year, +p.month - 1, +p.day, k.h, 0);
        if (d > now && (!best || d < best)) best = d;
      }
    }
    return best;
  }
  function left(ms) {
    if (ms <= 0) return 'právě probíhá';
    const s = Math.floor(ms / 1000), d = Math.floor(s / 86400), h = Math.floor((s % 86400) / 3600), m = Math.floor((s % 3600) / 60), x = s % 60;
    return (d ? `${d} d ` : '') + `${String(h).padStart(2, '0')}:${String(m).padStart(2, '0')}:${String(x).padStart(2, '0')}`;
  }
  const when = (d) => d.toLocaleString('cs-CZ', { weekday: 'long', day: 'numeric', month: 'numeric', hour: '2-digit', minute: '2-digit', timeZone: 'Europe/Prague' });

  async function build() {
    const home = document.getElementById('panel-home');
    if (!home || document.getElementById('hsStart')) return;
    const anchor = home.querySelector('#howto') || home.querySelector('.home-section');
    if (!anchor) return;
    const discord = (document.querySelector('a[href*="discord.gg"], a[href*="discord.com/invite"]') || {}).href || '#';
    const sec = document.createElement('div');
    sec.className = 'wrap home-section hs-wrap';
    sec.id = 'hsStart';
    sec.innerHTML = `
      <div class="hs-steps">
        <div class="hs-head"><div class="eyebrow">Nový na serveru?</div><h2>Začni ve 3 krocích</h2></div>
        <ol class="hs-list">
          <li><span class="hs-n">1</span><div><b>Stáhni Wylvarion Launcher</b><small>Sám nainstaluje hru, mody i resource pack. Zdarma pro Windows, Mac i Linux.</small>
            <a class="btn btn-primary btn-sm" href="#launcher" data-hs-panel="launcher">Stáhnout launcher</a></div></li>
          <li><span class="hs-n">2</span><div><b>Připoj se na play.wylvarion.cz</b><small>Z Javy i z Bedrocku (port 35902). Resource pack se stáhne předem v launcheru – bez něj hraješ taky.</small>
            <button type="button" class="btn btn-ghost btn-sm" data-hs-copy="play.wylvarion.cz">Kopírovat IP</button></div></li>
          <li><span class="hs-n">3</span><div><b>Přidej se na Discord</b><small>Novinky, eventy, podpora a soutěže. Tam se domluvíš s ostatními hráči.</small>
            <a class="btn btn-ghost btn-sm" href="${esc(discord)}" target="_blank" rel="noopener">Otevřít Discord</a></div></li>
        </ol>
      </div>
      <div class="hs-timers">
        <div class="hs-timer" id="hsEvent"><small>Další event</small><b class="hs-title">Načítám…</b><span class="hs-left"></span><em class="hs-when"></em></div>
        <div class="hs-timer koth"><small>Král kopce (KOTH)</small><b class="hs-title">Bitva o kopec</b><span class="hs-left" id="hsKoth"></span><em class="hs-when" id="hsKothWhen"></em></div>
      </div>`;
    anchor.parentNode.insertBefore(sec, anchor);
    sec.querySelector('[data-hs-panel]')?.addEventListener('click', (e) => { if (typeof showPanel === 'function') { e.preventDefault(); showPanel('launcher'); window.scrollTo({ top: 0, behavior: 'smooth' }); } });
    sec.querySelector('[data-hs-copy]')?.addEventListener('click', (e) => { navigator.clipboard?.writeText(e.target.dataset.hsCopy); e.target.textContent = 'Zkopírováno ✓'; });

    let ev = null;
    try {
      const d = await (await fetch(`${API}/events.php`)).json();
      const parse = (v) => { const m = String(v || '').match(/^(\d{4})-(\d\d)-(\d\d)[ T](\d\d):(\d\d)/); return m ? pragueDate(+m[1], +m[2] - 1, +m[3], +m[4], +m[5]) : new Date(NaN); };
      const list = (d.upcoming || []).map((x) => ({ ...x, at: parse(x.event_date), end: x.end_date ? parse(x.end_date) : null }))
        .filter((x) => !isNaN(x.at) && (x.end_date ? parse(x.end_date) : x.at) > new Date())
        .sort((a, b) => a.at - b.at);
      ev = list[0] || null;
    } catch (e) { /* bez eventu */ }
    const evBox = document.getElementById('hsEvent');
    if (ev) {
      evBox.querySelector('.hs-title').textContent = ev.title;
      evBox.querySelector('.hs-when').textContent = ev.end && ev.end.toDateString() !== ev.at.toDateString() ? `${when(ev.at)} → ${when(ev.end)}` : when(ev.at);
      evBox.style.cursor = 'pointer';
      evBox.addEventListener('click', () => { if (typeof showPanel === 'function') showPanel('eventy'); });
    } else {
      evBox.querySelector('.hs-title').textContent = 'Zatím nic naplánovaného';
      evBox.querySelector('.hs-left').textContent = 'sleduj Discord';
    }
    const k = nextKoth();
    if (k) document.getElementById('hsKothWhen').textContent = when(k);
    const tick = () => {
      if (ev) {
        const now = new Date();
        if (ev.at <= now && ev.end && ev.end > now) { evBox.querySelector('small').textContent = 'Právě probíhá'; evBox.querySelector('.hs-left').textContent = 'končí za ' + left(ev.end - now); }
        else evBox.querySelector('.hs-left').textContent = left(ev.at - now);
      }
      if (k) document.getElementById('hsKoth').textContent = left(k - new Date());
    };
    tick();
    setInterval(tick, 1000);
  }
  if (document.readyState === 'loading') document.addEventListener('DOMContentLoaded', build); else build();
})();

/* =================== WIKI: nové články =================== */
(function () {
  'use strict';
  if (typeof WIKI_HUB === 'undefined' || typeof WIKI_ARTICLES === 'undefined') return;
  const add = (id, icon, title, teaser, cats, html) => {
    if (WIKI_ARTICLES[id]) return;
    WIKI_ARTICLES[id] = { icon, title, teaser, html };
    WIKI_HUB.push({ id, icon, title, teaser });
    if (typeof WIKI_CATS !== 'undefined') WIKI_CATS[id] = cats;
  };
  const lv = (n) => `<span style="color:${n <= 3 ? '#4ADE80' : n <= 6 ? '#FACC15' : n <= 8 ? '#F87171' : '#C084FC'}">${'★'.repeat(n)}</span>`;

  add('vypravy-prastarych', 'nether_star', 'Výpravy Prastarých', 'Prémiové časované výpravy po 1000 splněných questech – 100 výprav, úrovně 1–9, nová kola.', ['Hraní', 'Návod'], `
    <p><strong>Výpravy Prastarých</strong> jsou výzvy pro zkušené hráče. Odemknou se, jakmile splníš <strong>1000 questů</strong> (QuestCore). Otevřeš je příkazem <code>/vypravy</code>.</p>
    <h3>Jak fungují</h3>
    <ul>
      <li>Každý hráč má vlastních <strong>100 náhodných výprav</strong> – lov mobů, rybaření, výroba, tavení, rozmnožování zvířat a očarování.</li>
      <li>Každá výprava má <strong>úroveň 1–9</strong> a <strong>časový limit</strong>. Čas běží jen když jsi na serveru.</li>
      <li>Nestihneš to? Výprava se <strong>vynuluje</strong> a můžeš ji zkusit znovu.</li>
      <li>Najednou můžeš mít rozjetou jen jednu výpravu. Postup a zbývající čas vidíš v <strong>bossbaru</strong> nahoře.</li>
      <li>Rozjetou výpravu zrušíš v menu <strong>Shift + pravým klikem</strong>.</li>
    </ul>
    <h3>Úrovně a odměny</h3>
    <table class="wiki-table"><thead><tr><th>Úroveň</th><th>Časový limit</th><th>Odměna</th></tr></thead><tbody>
      <tr><td>${lv(1)} 1</td><td>32 min</td><td>5 gemů + 250 $</td></tr>
      <tr><td>${lv(3)} 3</td><td>56 min</td><td>6 gemů + 750 $</td></tr>
      <tr><td>${lv(5)} 5</td><td>1 h 20 min</td><td>8 gemů + 1 250 $</td></tr>
      <tr><td>${lv(7)} 7</td><td>1 h 44 min</td><td>9 gemů + 1 750 $</td></tr>
      <tr><td>${lv(9)} 9</td><td>2 h 8 min</td><td>10 gemů + 2 250 $</td></tr>
    </tbody></table>
    <h3>Nové kolo</h3>
    <p>Když dokončíš všech 100 výprav, dostaneš <strong>+100 gemů</strong> a začne <strong>nové kolo</strong> se 100 novými výpravami. Kola se počítají a hráči s nejvíc splněnými výpravami jsou v <a href="#slava">Síni slávy</a>.</p>
    <h3>Co se nepočítá</h3>
    <ul><li>Moby ze spawnerů (farmy).</li><li>Těžba a sklizeň – ve výpravách nejsou vůbec.</li></ul>`);

  add('kaceni-stromu', 'iron_axe', 'Kácení stromů', 'Se shiftem pokácíš sekerou celý strom najednou. Domy ze dřeva zůstanou stát.', ['Hraní', 'Návod'], `
    <p>Drž <strong>Shift</strong> a sekni sekerou do kmene – pokácíš <strong>celý strom</strong> najednou. Bez shiftu sekáš normálně po jednom bloku.</p>
    <ul>
      <li>Kácí se jen <strong>přirozené stromy</strong>. Dřevo, které položí hráč, se celé nikdy nepokácí – tvůj dům je v bezpečí.</li>
      <li>Kmeny padají postupně odspodu, pařez pod místem seknutí zůstane.</li>
      <li>Po pokácení se sama <strong>zasadí sazenice</strong>.</li>
      <li>Sekera se opotřebí za každý kmen (Unbreaking i Fortune platí). Když je skoro zničená, kácení se zastaví.</li>
      <li>Na cizím pozemku kácet nejde – ochrany Residence a WorldGuard platí.</li>
      <li>Kácení celých stromů si vypneš/zapneš příkazem <code>/drevorubec</code>.</li>
    </ul>
    <p>Funguje na všechny druhy stromů včetně netherových (karmínové a zkroucené houby).</p>`);

  add('mounty-peti-nabidka', 'saddle', 'Nabídka mountů a petů', 'Co si můžeš koupit: mounti za gemy, peti za peníze a skiny mountů.', ['Ekonomika', 'Informace'], `
    <p>Mounty a pety koupíš v obchodě na serveru (gemshop a petshop). Koupený mazlíček se ti objeví v <code>/mcpets</code>.</p>
    <h3>Mounti – 2 500 gemů</h3>
    <p>Šavlozubý tygr, Vodní ještěr, Bojová panda, Sculkový drak, Jedovatá mantikora, Vlčí jestřáb, Lesní kanec, Zelená wyverna, Obří žába, Arkánní golem a Drako – ohnivý drak.</p>
    <h3>Peti – 30 000 $</h3>
    <p>Ohnivá kočka, Rychlý rex, Magnetický robot, Léčivá květina a Mrazivá koza.</p>
    <h3>Skiny mountů – 250 gemů</h3>
    <p>Jiné barvy a vzhledy pro mounty, které už vlastníš.</p>
    <h3>Levely</h3>
    <p>Noví peti a mounti mají <strong>levely 1–200</strong>. Zkušenosti sbírají ježděním a bojem – s každým levelem mají víc života, regenerace a síly. Každých 25 levelů změní barvu.</p>
`);
})();

/* =================== TVŮRCI: LIVE, klip týdne, žebříček + VÁNOCE =================== */
(function () {
  'use strict';
  const API = (typeof CONFIG !== 'undefined' && CONFIG.apiBase) || 'api';
  const esc = (s) => String(s ?? '').replace(/[&<>"']/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));
  const num = (n) => Number(n || 0).toLocaleString('cs-CZ', { maximumFractionDigits: 0 });
  const host = location.hostname || 'wylvarion.cz';
  let LIVE = { live: [], creators: {}, month: {}, best: null };

  /* ---------- LIVE ---------- */
  function liveSince(t) {
    const m = Math.max(1, Math.floor((Date.now() / 1000 - t) / 60));
    return m >= 60 ? `${Math.floor(m / 60)} h ${m % 60} min` : `${m} min`;
  }
  function decorateCards() {
    document.querySelectorAll('.in-creator[data-rate]').forEach((card) => {
      const s = LIVE.creators[card.dataset.rate];
      const on = !!(s && s.live && s.wyl);   // jen když streamuje Minecraft na Wylvarionu
      card.classList.toggle('is-live', on);
      card.querySelector('.in-live')?.remove();
      if (on) {
        const a = document.createElement('a');
        a.className = 'in-live';
        a.href = s.url; a.target = '_blank'; a.rel = 'noopener';
        a.title = `${s.title || ''}${s.game ? ' · ' + s.game : ''}`;
        a.textContent = '🔴 Právě živě';
        card.prepend(a);
      }
    });
  }
  function renderHomeLive() {
    const home = document.getElementById('panel-home');
    if (!home) return;
    const wyl = LIVE.live.filter((s) => s.wyl);
    let box = document.getElementById('hsLive');
    if (!wyl.length) { box?.remove(); return; }
    if (!box) {
      box = document.createElement('div');
      box.id = 'hsLive';
      box.className = 'wrap home-section hs-live';
      const anchor = document.getElementById('hsStart') || home.querySelector('#howto') || home.querySelector('.home-section');
      if (!anchor) return;
      anchor.parentNode.insertBefore(box, anchor);
    }
    const pick = box.dataset.pick && wyl.find((s) => s.nick === box.dataset.pick);
    const main = pick || wyl.find((s) => s.platform === 'twitch') || wyl[0];
    const sig = wyl.map((s) => s.nick).join(',');
    if (box.dataset.main === main.nick + main.platform && box.dataset.sig === sig && box.querySelector('iframe')) {
      box.querySelector('.hs-live-since').textContent = `živě ${liveSince(main.since)}`;
      return;
    }
    box.dataset.main = main.nick + main.platform; box.dataset.sig = sig;
    const embed = main.platform === 'twitch'
      ? `<iframe src="https://player.twitch.tv/?channel=${encodeURIComponent(main.channel)}&parent=${encodeURIComponent(host)}&muted=true" allowfullscreen title="Stream ${esc(main.nick)}"></iframe>`
      : `<iframe src="https://player.kick.com/${encodeURIComponent(main.channel)}?muted=true&autoplay=true" allowfullscreen title="Stream ${esc(main.nick)}"></iframe>`;
    box.innerHTML = `<div class="hs-live-card">
      <div class="hs-live-info"><span class="hs-live-dot">🔴 PRÁVĚ ŽIVĚ</span>
        <h2>${esc(main.nick)} streamuje Wylvarion!</h2>
        <p>${esc(main.title)}</p><em class="hs-live-since">živě ${liveSince(main.since)}</em>
        <div class="hs-live-btns"><a class="btn btn-primary btn-sm" href="${esc(main.url)}" target="_blank" rel="noopener">Sledovat na ${main.platform === 'twitch' ? 'Twitchi' : 'Kicku'}</a>
        <button type="button" class="btn btn-ghost btn-sm" data-hs-tvurci>Všichni tvůrci</button></div>
        ${wyl.length > 1 ? `<div class="hs-live-more"><small>Živě je teď ${wyl.length} tvůrců – přepni:</small><div class="hs-live-sw">${wyl.map((s) => `<button type="button" class="${s === main ? 'is-on' : ''}" data-live-pick="${esc(s.nick)}"><span class="pf pf-${s.platform}">${s.platform === 'kick' ? 'KICK' : 'TWITCH'}</span>${esc(s.nick)}</button>`).join('')}</div></div>` : ''}
      </div>
      <div class="hs-live-embed">${embed}</div></div>`;
    box.querySelectorAll('[data-live-pick]').forEach((b) => b.addEventListener('click', () => { box.dataset.pick = b.dataset.livePick; box.dataset.main = ''; renderHomeLive(); }));
    box.querySelector('[data-hs-tvurci]')?.addEventListener('click', () => { if (typeof showPanel === 'function') { showPanel('influencer'); window.scrollTo({ top: 0, behavior: 'smooth' }); } });
  }
  async function liveLoad() {
    try {
      LIVE = await (await fetch(`${API}/live.php`, { cache: 'no-store' })).json();
      decorateCards(); renderHomeLive(); renderBoard();
    } catch (e) { /* streamy jsou jen doplněk */ }
  }

  /* ---------- Klip týdne + žebříček tvůrců ---------- */
  function clipEmbed(u) {
    let m;
    if ((m = u.match(/(?:youtube\.com\/(?:watch\?v=|shorts\/|live\/)|youtu\.be\/)([\w-]{11})/))) return `<iframe src="https://www.youtube.com/embed/${m[1]}" allowfullscreen title="Klip týdne"></iframe>`;
    if ((m = u.match(/(?:clips\.twitch\.tv\/|twitch\.tv\/\w+\/clip\/)([\w-]+)/))) return `<iframe src="https://clips.twitch.tv/embed?clip=${m[1]}&parent=${encodeURIComponent(host)}" allowfullscreen title="Klip týdne"></iframe>`;
    if ((m = u.match(/tiktok\.com\/@[\w.]+\/video\/(\d+)/))) return `<iframe src="https://www.tiktok.com/embed/v2/${m[1]}" allowfullscreen title="Klip týdne" class="tt"></iframe>`;
    return `<a class="btn btn-primary" href="${esc(u)}" target="_blank" rel="noopener">▶ Pustit klip</a>`;
  }
  let RATINGS = null;
  let boardTab = 'hours';
  async function renderBoard() {
    const mount = document.getElementById('inMount');
    if (!mount || typeof INFLUENCERS === 'undefined' || !mount.querySelector('.in-top')) return;
    const I = INFLUENCERS;
    let box = document.getElementById('inBoard');
    if (!box) { box = document.createElement('div'); box.id = 'inBoard'; mount.querySelector('.in-top').after(box); }
    if (!RATINGS) { try { RATINGS = (await (await fetch(`${API}/ratings.php`, { credentials: 'same-origin' })).json()).summary || {}; } catch (e) { RATINGS = {}; } }
    const nicks = I.creators.map((c) => c.nick);
    const rows = nicks.map((n) => ({ nick: n, min: (LIVE.month || {})[n] || 0, avg: (RATINGS[n] || {}).avg || 0, cnt: (RATINGS[n] || {}).count || 0 }))
      .sort((a, b) => (boardTab === 'hours' ? (b.min - a.min) || (b.avg - a.avg) : (b.avg - a.avg) || (b.cnt - a.cnt)));
    const best = LIVE.best && LIVE.best.nick ? LIVE.best : null;
    const clip = I.clip && I.clip.url ? I.clip : null;
    const mName = new Date().toLocaleString('cs-CZ', { month: 'long' });
    box.innerHTML = `<div class="in-two">
      <div class="in-clip"><h3 class="sl-title">🎬 Klip týdne</h3>
        ${clip ? `<div class="in-clip-embed">${clipEmbed(clip.url)}</div><p><b>${esc(clip.title || 'Klip týdne')}</b>${clip.nick ? ` · autor <a href="#hraci/${encodeURIComponent(clip.nick)}" data-hr="${esc(clip.nick)}">${esc(clip.nick)}</a>` : ''}</p>`
          : '<div class="cm-empty small"><b>Klip týdne vyhlašujeme každý týden.</b><span>Pošli svůj nejlepší klip z Wylvarionu do tvůrčího kanálu na Discordu – autor vítězného klipu dostane odměnu!</span></div>'}
      </div>
      <div class="in-board"><h3 class="sl-title">🏆 Žebříček tvůrců</h3>
        ${best ? `<div class="in-cotm"><span>🏆</span><div><small>Tvůrce měsíce</small><b data-hr="${esc(best.nick)}">${esc(best.nick)}</b><em>${num(best.minutes / 60)} h streamování Wylvarionu</em></div></div>` : ''}
        <div class="in-btabs"><button type="button" class="wq-chip${boardTab === 'hours' ? ' is-active' : ''}" data-btab="hours">⏱ Hodiny streamů (${esc(mName)})</button><button type="button" class="wq-chip${boardTab === 'rating' ? ' is-active' : ''}" data-btab="rating">★ Hodnocení hráčů</button></div>
        <div class="in-brows">${rows.map((r, i) => `<div class="in-brow${i === 0 ? ' top' : ''}"><span class="n">${i + 1}.</span><img src="https://mc-heads.net/avatar/${encodeURIComponent(r.nick)}/32" alt="" loading="lazy"><b>${esc(r.nick)}</b>
          ${LIVE.creators && LIVE.creators[r.nick] && LIVE.creators[r.nick].live && LIVE.creators[r.nick].wyl ? '<i class="in-bl">LIVE</i>' : ''}
          <em>${boardTab === 'hours' ? `${(r.min / 60).toLocaleString('cs-CZ', { maximumFractionDigits: 1 })} h` : (r.cnt ? `★ ${r.avg.toFixed(1)} <small>(${r.cnt})</small>` : '–')}</em></div>`).join('')}</div>
        <p class="cm-note">Počítají se hodiny živého vysílání Wylvarionu (Minecraft nebo „Wylvarion“ v názvu streamu). Kdo minulý měsíc streamoval nejvíc, je Tvůrce měsíce a dostane odznak na profilu.</p>
      </div></div>`;
    box.querySelectorAll('[data-btab]').forEach((b) => b.addEventListener('click', () => { boardTab = b.dataset.btab; renderBoard(); }));
  }
  function watchInfluencer() {
    const mount = document.getElementById('inMount');
    if (!mount) return;
    new MutationObserver(() => {
      if (mount.querySelector('.in-top') && !document.getElementById('inBoard')) { decorateCards(); renderBoard(); }
    }).observe(mount, { childList: true });
  }

  /* ---------- VÁNOCE (1.–26. 12., náhled přes ?xmas=1) ---------- */
  function pragueNow() {
    const p = Object.fromEntries(new Intl.DateTimeFormat('en-US', { timeZone: 'Europe/Prague', year: 'numeric', month: '2-digit', day: '2-digit' }).formatToParts(new Date()).map((x) => [x.type, x.value]));
    return { y: +p.year, m: +p.month, d: +p.day };
  }
  function xmasOn() {
    if (/[?&]xmas=1/.test(location.search)) return true;
    const n = pragueNow();
    return n.m === 12 && n.d <= 26;
  }
  function snow() {
    if (window.matchMedia && matchMedia('(prefers-reduced-motion: reduce)').matches) return;
    const c = document.createElement('canvas');
    c.className = 'xmas-snow';
    c.setAttribute('aria-hidden', 'true');
    document.body.appendChild(c);
    const ctx = c.getContext('2d');
    const dpr = Math.min(2, window.devicePixelRatio || 1);
    let W, H;
    const resize = () => { W = innerWidth; H = innerHeight; c.width = W * dpr; c.height = H * dpr; ctx.setTransform(dpr, 0, 0, dpr, 0, 0); };
    resize(); addEventListener('resize', resize);
    // tři vrstvy hloubky: daleko (malé, pomalé), střed, blízko (velké vločky s krystalem)
    const mk = (layer) => {
      const L = [[0.8, 1.6, 0.25, 0.55, 0.45], [1.6, 2.8, 0.55, 1.0, 0.75], [3.5, 6.5, 1.0, 1.7, 0.9]][layer];
      return { layer, x: Math.random() * W, y: Math.random() * H, r: L[0] + Math.random() * (L[1] - L[0]), s: L[2] + Math.random() * (L[3] - L[2]), a: L[4] * (0.6 + Math.random() * 0.4), w: Math.random() * 6.28, ws: 0.006 + Math.random() * 0.014, rot: Math.random() * 6.28, rs: (Math.random() - 0.5) * 0.02 };
    };
    const base = Math.round(innerWidth / 11);
    const flakes = [];
    for (let i = 0; i < Math.min(90, base); i++) flakes.push(mk(0));
    for (let i = 0; i < Math.min(60, base * 0.6); i++) flakes.push(mk(1));
    for (let i = 0; i < Math.min(14, base * 0.12); i++) flakes.push(mk(2));
    const crystal = (f) => {
      ctx.save(); ctx.translate(f.x, f.y); ctx.rotate(f.rot);
      ctx.strokeStyle = `rgba(235,245,255,${f.a})`; ctx.lineWidth = Math.max(1, f.r / 4); ctx.lineCap = 'round';
      for (let k = 0; k < 6; k++) {
        ctx.rotate(Math.PI / 3);
        ctx.beginPath(); ctx.moveTo(0, 0); ctx.lineTo(0, -f.r * 2);
        ctx.moveTo(0, -f.r * 1.2); ctx.lineTo(f.r * 0.55, -f.r * 1.65);
        ctx.moveTo(0, -f.r * 1.2); ctx.lineTo(-f.r * 0.55, -f.r * 1.65);
        ctx.stroke();
      }
      ctx.restore();
    };
    let wind = 0, windT = 0, last = performance.now(), hidden = false;
    document.addEventListener('visibilitychange', () => { hidden = document.hidden; if (!hidden) { last = performance.now(); requestAnimationFrame(frame); } });
    function frame(now) {
      if (hidden) return;
      const dt = Math.min(3, (now - last) / 16.7); last = now;
      windT += 0.0025 * dt; wind = Math.sin(windT) * 0.6 + Math.sin(windT * 2.7) * 0.25;
      ctx.clearRect(0, 0, W, H);
      for (const f of flakes) {
        f.y += f.s * dt; f.w += f.ws * dt; f.rot += f.rs * dt;
        f.x += (Math.sin(f.w) * 0.5 + wind * (0.4 + f.layer * 0.5)) * dt;
        if (f.y > H + 12) { f.y = -12; f.x = Math.random() * W; }
        if (f.x > W + 12) f.x = -12; else if (f.x < -12) f.x = W + 12;
        if (f.layer === 2) { crystal(f); continue; }
        const g = ctx.createRadialGradient(f.x, f.y, 0, f.x, f.y, f.r * 1.8);
        g.addColorStop(0, `rgba(255,255,255,${f.a})`); g.addColorStop(1, 'rgba(255,255,255,0)');
        ctx.fillStyle = g; ctx.beginPath(); ctx.arc(f.x, f.y, f.r * 1.8, 0, 6.283); ctx.fill();
      }
      requestAnimationFrame(frame);
    }
    requestAnimationFrame(frame);
  }
  const HAT = (id) => `<svg class="xmas-hat-svg" viewBox="0 0 100 80" aria-hidden="true">
      <defs>
        <linearGradient id="${id}r" x1="0" y1="0" x2="1" y2="1"><stop offset="0" stop-color="#ff4d5e"/><stop offset=".55" stop-color="#d81f35"/><stop offset="1" stop-color="#8e0f1f"/></linearGradient>
        <radialGradient id="${id}w" cx=".35" cy=".3" r=".8"><stop offset="0" stop-color="#ffffff"/><stop offset=".7" stop-color="#eef3fb"/><stop offset="1" stop-color="#c9d4e6"/></radialGradient>
      </defs>
      <path d="M10 62 C16 36 34 12 60 8 C74 6 86 14 90 30 C91 36 88 42 84 44 C80 32 72 24 62 26 C48 30 40 44 38 62 Z" fill="url(#${id}r)"/>
      <path d="M60 8 C74 6 86 14 90 30 C91 36 88 42 84 44 C82 34 76 25 66 20 Z" fill="#000" opacity=".18"/>
      <path d="M22 44 C30 30 42 20 56 15" stroke="#fff" stroke-opacity=".25" stroke-width="3" fill="none" stroke-linecap="round"/>
      <path d="M4 60 C4 54 9 52 14 53 C20 50 26 54 30 52 C36 50 42 54 46 53 C51 53 54 57 53 62 C54 68 49 71 44 69 C38 72 32 68 26 70 C20 72 14 68 10 70 C5 70 3 65 4 60 Z" fill="url(#${id}w)"/>
      <circle cx="86" cy="47" r="9" fill="url(#${id}w)"/>
      <circle cx="83" cy="44" r="2.5" fill="#fff"/>
    </svg>`;
  function xmasLogo() {
    const brand = document.querySelector('.nav .brand');
    if (brand && !brand.querySelector('.xmas-hat')) {
      brand.classList.add('is-xmas');
      brand.querySelector('.xmas-hat-old')?.remove();
      const pic = brand.querySelector('picture, img');
      const w = document.createElement('span'); w.className = 'xmas-hat xmas-hat-brand'; w.innerHTML = HAT('hb');
      (pic?.parentElement === brand ? brand : brand).insertBefore(w, brand.firstChild);
    }
  }
  function xmasLights() {
    const inner = document.querySelector('.nav .nav-inner');
    if (!inner || inner.querySelector('.xmas-lights')) return;
    const n = 34, cols = ['#ff4d5e', '#ffd54a', '#36f397', '#5bc8ff', '#c084fc'];
    let path = 'M0 2', bulbs = '';
    for (let i = 0; i < n; i++) {
      const x0 = (i / n) * 1000, x1 = ((i + 1) / n) * 1000, mid = (x0 + x1) / 2;
      path += ` Q${mid.toFixed(1)} 14 ${x1.toFixed(1)} 2`;
      bulbs += `<g class="xl-b" style="--c:${cols[i % cols.length]};--d:${(i % 5) * 0.37 + (i % 3) * 0.21}s"><rect x="${(mid - 2).toFixed(1)}" y="7" width="4" height="3" rx="1" fill="#3b3f4a"/><ellipse cx="${mid.toFixed(1)}" cy="14.5" rx="3.6" ry="5.2"/></g>`;
    }
    const el = document.createElement('div'); el.className = 'xmas-lights'; el.setAttribute('aria-hidden', 'true');
    el.innerHTML = `<svg viewBox="0 0 1000 22" preserveAspectRatio="none"><path d="${path}" fill="none" stroke="#2a2e38" stroke-width="1.4"/>${bulbs}</svg>`;
    inner.appendChild(el);
    const cap = document.createElement('div'); cap.className = 'xmas-cap'; cap.setAttribute('aria-hidden', 'true');
    inner.appendChild(cap);
  }
  function xmasDrift() {
    const hero = document.querySelector('.hero');
    if (!hero || hero.querySelector('.xmas-drift')) return;
    const d = document.createElement('div'); d.className = 'xmas-drift'; d.setAttribute('aria-hidden', 'true');
    d.innerHTML = `<svg viewBox="0 0 1600 120" preserveAspectRatio="none">
      <defs><linearGradient id="xdg" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="#f4f8ff"/><stop offset="1" stop-color="#b9c6dc"/></linearGradient></defs>
      <path d="M0 70 C120 40 220 80 360 58 C500 36 600 78 760 60 C900 44 1000 30 1150 56 C1290 80 1420 44 1600 62 L1600 120 L0 120 Z" fill="url(#xdg)" opacity=".16"/>
      <path d="M0 92 C160 70 260 100 420 84 C580 68 700 102 880 86 C1040 72 1160 96 1320 82 C1440 72 1520 86 1600 80 L1600 120 L0 120 Z" fill="url(#xdg)" opacity=".28"/>
    </svg>`;
    hero.appendChild(d);
  }
  function xmasCountdown() {
    const timers = document.querySelector('#hsStart .hs-timers');
    if (!timers || document.getElementById('hsXmas')) { if (!timers) setTimeout(xmasCountdown, 800); return; }
    const el = document.createElement('div');
    el.className = 'hs-timer xmas'; el.id = 'hsXmas';
    el.innerHTML = '<small>🎄 Do Štědrého dne</small><b class="hs-title">Vánoce na Wylvarionu</b><span class="hs-left"></span><em class="hs-when">čtvrtek 24. 12.</em>';
    timers.prepend(el);
    const n = pragueNow();
    const target = Date.UTC(n.y, 11, 23, 23, 0); // 24. 12. 00:00 v Praze (UTC+1)
    const tick = () => {
      const ms = target - Date.now();
      const left = el.querySelector('.hs-left');
      if (ms <= 0) { left.textContent = 'Veselé Vánoce! 🎁'; return; }
      const s = Math.floor(ms / 1000), d = Math.floor(s / 86400), h = Math.floor((s % 86400) / 3600), m = Math.floor((s % 3600) / 60), x = s % 60;
      left.textContent = (d ? `${d} d ` : '') + `${String(h).padStart(2, '0')}:${String(m).padStart(2, '0')}:${String(x).padStart(2, '0')}`;
    };
    tick(); setInterval(tick, 1000);
  }

  /* ---------- kód tvůrce v obchodě: odkaz ?kod=MAYO si pamatujeme ---------- */
  function creatorCodePrefill() {
    try {
      const m = location.search.match(/[?&]kod=([A-Za-z0-9_]{2,20})/);
      if (m) localStorage.setItem('wylCreatorCode', m[1].toUpperCase());
      const v = localStorage.getItem('wylCreatorCode');
      const inp = document.getElementById('checkoutCreator');
      if (inp && v && !inp.value) inp.value = v;
      inp?.addEventListener('change', () => { try { localStorage.setItem('wylCreatorCode', inp.value.trim().toUpperCase()); } catch (e) { /* nic */ } });
    } catch (e) { /* localStorage nemusí jít */ }
  }

  function start() {
    creatorCodePrefill();
    watchInfluencer();
    liveLoad();
    setInterval(liveLoad, 120000);
    if (xmasOn()) { document.documentElement.classList.add('xmas'); snow(); xmasLights(); xmasDrift(); xmasCountdown(); }
  }
  if (document.readyState === 'loading') document.addEventListener('DOMContentLoaded', start); else start();
})();

/* =================== ZÁLOŽKA „AKCE“: Kolo štěstí · Živé akce · Wylvarion Pass =================== */
(() => {
  const API = (typeof CONFIG !== 'undefined' && CONFIG.apiBase) || 'api';
  const esc = (s) => String(s ?? '').replace(/[&<>"']/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));
  const mc = (n) => (typeof MC !== 'undefined' && MC[n]) || '';
  const ago = (t) => { const s = Math.max(0, Date.now() / 1000 - t); if (s < 90) return 'právě teď'; if (s < 3600) return `před ${Math.round(s / 60)} min`; if (s < 86400) return `před ${Math.round(s / 3600)} h`; return `před ${Math.round(s / 86400)} d`; };
  const mmss = (sec) => { sec = Math.max(0, Math.floor(sec)); const h = Math.floor(sec / 3600), m = Math.floor((sec % 3600) / 60), s = sec % 60; return (h ? `${h}:` : '') + `${String(m).padStart(h ? 2 : 1, '0')}:${String(s).padStart(2, '0')}`; };
  const DAYS = { MON: 'pondělí', TUE: 'úterý', WED: 'středa', THU: 'čtvrtek', FRI: 'pátek', SAT: 'sobota', SUN: 'neděle' };
  const sched = (s) => String(s || '').split(',').map((x) => x.trim()).filter(Boolean).map((x) => { const [d, t] = x.split(' '); return `${DAYS[d] || d} ${t}`; }).join(' a ');
  const ICON = { money500: 'gold_nugget', money1500: 'gold_ingot', money5000: 'diamond', xp: 'experience_bottle', vote1: 'trial_key', vote2: 'trial_key', mystic: 'ender_eye', gems5: 'emerald', gems15: 'emerald', gems50: 'heart_of_the_sea', master: 'nether_star', xmas: 'firework_rocket' };
  const go = (tab) => { if (typeof showPanel === 'function') { showPanel('akce'); setTab(tab); } };

  // ---------- panel + navigace ----------
  function setup() {
    const main = document.querySelector('main');
    if (!main || document.getElementById('panel-akce')) return !!main;
    try { if (typeof PANEL_NAMES !== 'undefined' && !PANEL_NAMES.includes('akce')) PANEL_NAMES.push('akce'); } catch (e) { /* nic */ }
    const sec = document.createElement('section');
    sec.className = 'panel'; sec.dataset.panel = 'akce'; sec.id = 'panel-akce'; sec.hidden = true;
    sec.innerHTML = `<div class="wrap section-head"><div class="eyebrow">Hra</div><h2>Akce a odměny</h2>
        <p>Každý den zdarma točíš kolem štěstí, plníš výzvy Wylvarion Passu a hlídáš, kdy vyjde Prokletý měsíc.</p></div>
      <div class="wrap ak-tabs" role="tablist">
        <button type="button" data-ak="kolo"><span class="ak-ic"><img src="${mc('gold_ingot')}" alt=""></span>Kolo štěstí</button>
        <button type="button" data-ak="pass"><span class="ak-ic"><img src="${mc('nether_star')}" alt=""></span>Wylvarion Pass</button>
        <button type="button" data-ak="akce"><span class="ak-ic"><img src="${mc('map')}" alt=""></span>Živé akce</button>
      </div>
      <div class="wrap ak-pane" data-akp="kolo"><div class="mw" id="mwWheel"></div></div>
      <div class="wrap ak-pane" data-akp="pass" hidden><div id="akPass"><p class="ak-load">Načítám…</p></div></div>
      <div class="wrap ak-pane" data-akp="akce" hidden><div class="hp-list" id="hpList"><p class="ak-load">Načítám…</p></div></div>`;
    main.appendChild(sec);
    sec.querySelectorAll('[data-ak]').forEach((b) => b.addEventListener('click', () => setTab(b.dataset.ak)));
    // položka v menu „Hra“
    const menu = document.querySelector('#navLinks .nav-group .nav-menu');
    if (menu && !menu.querySelector('[data-tab-link="akce"]')) {
      const b = document.createElement('button');
      b.className = 'nav-link nav-sub'; b.dataset.tabLink = 'akce';
      b.innerHTML = `<span class="nav-ic"><span class="mci"><img src="${mc('nether_star')}" alt="" width="16" height="16"></span></span><span><b>Akce a odměny</b><small>Kolo štěstí, Pass, poklad</small></span>`;
      b.addEventListener('click', () => go('kolo'));
      menu.insertBefore(b, menu.children[1] || null);
    }
    // malý rozcestník na domovské stránce
    const anchor = document.getElementById('hsStart');
    if (anchor && !document.getElementById('hsAkce')) {
      const s = document.createElement('div');
      s.id = 'hsAkce'; s.className = 'wrap home-section ak-strip';
      s.innerHTML = `<button type="button" data-go="kolo"><img src="${mc('gold_ingot')}" alt=""><span><b>Kolo štěstí</b><small>Jedno točení zdarma každý den</small></span><i>›</i></button>
        <button type="button" data-go="pass"><img src="${mc('nether_star')}" alt=""><span><b>Wylvarion Pass</b><small>Zimní sezóna · výzvy a odměny</small></span><i>›</i></button>
        <button type="button" data-go="akce"><img src="${mc('map')}" alt=""><span><b>Živé akce</b><small id="hsAkceLive">Prokletý měsíc a další</small></span><i>›</i></button>`;
      anchor.parentNode.insertBefore(s, anchor.nextSibling);
      s.querySelectorAll('[data-go]').forEach((b) => b.addEventListener('click', () => go(b.dataset.go)));
    }
    const navUrl = ((performance.getEntriesByType && performance.getEntriesByType('navigation')[0]) || {}).name || '';
    if ((location.hash === '#akce' || /#akce$/.test(navUrl)) && typeof showPanel === 'function') setTimeout(() => { showPanel('akce'); setTab('kolo'); }, 50);
    return true;
  }

  function setTab(t) {
    document.querySelectorAll('#panel-akce [data-ak]').forEach((b) => b.classList.toggle('is-on', b.dataset.ak === t));
    document.querySelectorAll('#panel-akce [data-akp]').forEach((p) => { p.hidden = p.dataset.akp !== t; });
    if (t === 'kolo') requestAnimationFrame(draw);
  }

  // ---------- živé akce ----------
  let EX = null;
  function renderEvents() {
    const box = document.getElementById('hpList');
    if (!box || !EX) return;
    const t = EX.treasure || {}, b = EX.boss || {}, m = EX.moon || {};
    const now = Date.now() / 1000;
    const cards = [];
    if (t.active) {
      const hints = (t.hints || []).map((h, i) => `<li><span>${i + 1}.</span>${esc(h.text)}</li>`).join('');
      cards.push(`<div class="hp-card is-live tr"><div class="hp-ic"><img src="${mc('iron_pickaxe')}" alt=""></div><div class="hp-body"><small>Lov na poklad · <b class="hp-live">PROBÍHÁ</b></small>
        <b class="hp-title">Kdo první vykope truhlu, vyhraje</b><p>Odměna: ${esc(t.reward)}. Zbývá <b data-cd="${t.endsAt}">${mmss(t.endsAt - now)}</b>.</p>
        <ol class="hp-hints">${hints || '<li>Nápověda už je na cestě…</li>'}</ol>${(t.hints || []).length < (t.total || 0) ? '<em>Další nápověda přijde za pár minut, ve hře je i <code>/poklad</code>.</em>' : ''}</div></div>`);
    } else if (false) {
      cards.push(`<div class="hp-card tr"><div class="hp-ic"><img src="${mc('iron_pickaxe')}" alt=""></div><div class="hp-body"><small>Lov na poklad</small><b class="hp-title">Zakopaná truhla plná odměn</b>
        <p>Začíná ${esc(sched(t.schedule) || 'pravidelně')}. Nápovědy chodí do chatu i sem.${t.last ? ` Naposledy ho našel <b>${esc(t.last.name)}</b> (${ago(t.last.at)}).` : ''}</p></div></div>`);
    }
    if (b.active) {
      const pct = b.max ? Math.max(0, Math.min(100, (b.hp / b.max) * 100)) : 0;
      const top = (b.top || []).map((x, i) => `<li><span>${i + 1}.</span>${esc(x.n)} <em>${x.d} dmg</em></li>`).join('');
      cards.push(`<div class="hp-card is-live bs"><div class="hp-ic"><img src="${mc('netherite_sword')}" alt=""></div><div class="hp-body"><small>Světový boss · <b class="hp-live">ŘÁDÍ VE SVĚTĚ</b></small>
        <b class="hp-title">${esc(b.name)}</b><p>Souřadnice <b>X ${b.x}, Z ${b.z}</b> · ve hře <code>/bossi</code></p>
        <div class="hp-hp"><i style="width:${pct.toFixed(1)}%"></i><span>${b.hp} / ${b.max} ❤</span></div>${top ? `<ol class="hp-top">${top}</ol>` : ''}</div></div>`);
    }
    if (m.active) {
      cards.push(`<div class="hp-card is-live mn"><div class="hp-ic"><img src="${mc('redstone')}" alt=""></div><div class="hp-body"><small>Prokletý měsíc · <b class="hp-live">PRÁVĚ TEĎ</b></small>
        <b class="hp-title">Krvavá noc nad světem</b><p>Mobové mají víc životů a síly, padá z nich dvojnásobný loot a XP. Úkoly noci najdeš ve hře přes <code>/mesic</code>.</p></div></div>`);
    } else {
      cards.push(`<div class="hp-card mn"><div class="hp-ic"><img src="${mc('redstone')}" alt=""></div><div class="hp-body"><small>Prokletý měsíc</small><b class="hp-title">Krvavá noc přichází nečekaně</b>
        <p>Silnější mobové, dvojnásobný loot a speciální úkoly za odměny.${m.last && m.last.best ? ` Minule vládl <b>${esc(m.last.best)}</b> (${m.last.kills} zabití).` : ''}</p></div></div>`);
    }
    box.innerHTML = cards.join('');
    const live = document.getElementById('hsAkceLive');
    if (live) live.innerHTML = t.active ? '<b class="ak-dot">●</b> Lov na poklad právě běží!' : m.active ? '<b class="ak-dot">●</b> Prokletý měsíc právě teď!' : b.active ? '<b class="ak-dot">●</b> Boss řádí ve světě!' : 'Prokletý měsíc a další';
  }
  async function loadEvents() {
    try { EX = await (await fetch(`${API}/extras.php`, { credentials: 'same-origin' })).json(); } catch (e) { EX = null; }
    renderEvents();
  }

  // ---------- Wylvarion Pass ----------
  async function loadPass() {
    const box = document.getElementById('akPass');
    if (!box) return;
    let d;
    try { d = await (await fetch(`${API}/pass.php`)).json(); } catch (e) { return; }
    if (!d.ok || !d.pass) { box.innerHTML = '<p class="ak-load">Pass se připravuje.</p>'; return; }
    const P = d.pass, per = P.xpPerLevel || 1500;
    const end = P.end ? new Date(P.end + 'T23:59:59') : null;
    const days = end ? Math.max(0, Math.ceil((end - new Date()) / 86400000)) : null;
    const top = (P.top || []).filter((x) => x.xp > 0).slice(0, 10).map((x, i) => `<li><span>${i + 1}.</span><img src="https://mc-heads.net/avatar/${encodeURIComponent(x.n)}/24" alt="" loading="lazy">${esc(x.n)}<em>úr. ${Math.min(P.maxLevel, Math.floor(x.xp / per))} · ${x.xp} XP</em></li>`).join('');
    const chs = (l) => (l || []).map((c) => `<li>${esc(c.name)}</li>`).join('');
    const clean = (t) => esc(String(t || '').split(', ').filter((x) => !/^[\d ]+ \$$|^3 gemy$|^Vote klíč$/.test(x)).join(' · ') || String(t || '').split(', ')[0]);
    const track = (P.levels || []).filter((l) => l.l % 5 === 0).map((l) => `<div class="ps-ms${l.l % 25 === 0 ? ' is-big' : ''}"><div class="ps-ms-n"><small>úroveň</small><b>${l.l}</b></div>
        <div class="ps-ms-r"><span class="f">FREE</span>${clean(l.free)}</div><div class="ps-ms-r p"><span class="p">★ PREMIUM</span>${clean(l.prem)}</div></div>`).join('');
    box.innerHTML = `<div class="ps-wrap"><div class="ps-head"><div class="eyebrow">Sezóna · ${esc(P.season)}</div><h2>Wylvarion Pass</h2>
        <p>${days !== null ? `Sezóna končí za <b>${days} dní</b>. ` : ''}Ve hře otevřeš příkazem <code>/pass</code>.</p></div>
      <div class="ps-steps">
        <div><span>1</span><b>Plň výzvy</b><small>3 denní a 5 týdenních úkolů – kopání, farmení, lov, rybaření…</small></div>
        <div><span>2</span><b>Sbírej XP</b><small>Za výzvy a za čas ve hře. Každých ${per} XP = nová úroveň (celkem ${P.maxLevel}).</small></div>
        <div><span>3</span><b>Vyzvedni odměny</b><small>Každá úroveň má odměnu <em class="f">FREE</em> pro všechny a <em class="p">★ PREMIUM</em> pro majitele passu.</small></div>
      </div>
      <div class="ps-grid">
        <div class="ps-box"><small>☀ Dnešní výzvy</small><ul class="ps-ch">${chs(P.daily)}</ul><small>🗓 Výzvy tohoto týdne</small><ul class="ps-ch">${chs(P.weekly)}</ul></div>
        <div class="ps-box"><small>🏆 Nejvyšší úrovně</small><ol class="ps-top">${top || '<li>Sezóna právě začala – buď první!</li>'}</ol></div>
      </div>
      <div class="ps-msh"><small>Hlavní odměny</small><span>každá úroveň mezi nimi dává peníze, premium i gemy a klíče</span></div>
      <div class="ps-mss">${track}</div></div>`;
  }

  // ---------- Kolo štěstí v Minecraft stylu ----------
  let WH = null, spinning = false, rot = 0, lamps = 0;
  const RES = 232; // kreslíme v nízkém rozlišení a zvětšujeme bez vyhlazení = pixely
  let base = null; const imgs = {};
  const shade = (hex, f) => { const n = parseInt(hex.slice(1), 16); let r = n >> 16, g = (n >> 8) & 255, b = n & 255; r = Math.max(0, Math.min(255, r * f)); g = Math.max(0, Math.min(255, g * f)); b = Math.max(0, Math.min(255, b * f)); return `rgb(${r | 0},${g | 0},${b | 0})`; };
  const WOOL = ['#3aa63a', '#3b8fd6', '#9b4fd6', '#d6a12b', '#6fbf2f', '#d64f9b', '#2fb8a6', '#4f6fd6', '#b03ad6', '#e8c23a', '#d63a3a'];

  function loadIcons() {
    return Promise.all((WH.segments || []).map((s) => new Promise((ok) => {
      const n = ICON[s.id] || 'paper';
      if (imgs[n]) return ok();
      const im = new Image(); im.onload = () => ok(); im.onerror = () => ok(); im.src = mc(n); imgs[n] = im;
    })));
  }

  // --- textury ve stylu Minecraftu (16×16, omezená paleta, dlaždice) ---
  const H = (x, y, k) => { let h = (x * 374761393 + y * 668265263 + k * 2246822519) | 0; h = (h ^ (h >>> 13)) * 1274126177 | 0; return ((h ^ (h >>> 16)) >>> 0) / 4294967295; };
  const WOOL_T = (() => { // vláknitá vlna: vyhlazený šum kvantovaný do 4 odstínů
    const t = [];
    for (let y = 0; y < 16; y++) for (let x = 0; x < 16; x++) {
      let v = 0;
      for (let dy = -1; dy <= 1; dy++) for (let dx = -1; dx <= 1; dx++) v += H((x + dx + 16) % 16, (y + dy * 2 + 16) % 16, 3) * (dx === 0 && dy === 0 ? 3 : 1);
      v = v / 11 + (H(x, y, 9) - 0.5) * 0.35;
      t.push(v < 0.36 ? 0.8 : v < 0.5 ? 0.9 : v < 0.64 ? 1 : 1.1);
    }
    return t;
  })();
  const PLANK = (x, y) => { // dubová prkna: 4 desky po 4 px, spáry posunuté
    const u = ((x % 16) + 16) % 16, v = ((y % 16) + 16) % 16, row = v >> 2;
    if ((v & 3) === 3) return '#6b5130';
    const seam = [3, 11, 7, 15][row];
    if (u === seam) return '#7e6239';
    const g = H(u >> 1, row * 7 + (u >> 3), 5);
    return g < 0.25 ? '#a6844f' : g < 0.55 ? '#b8945f' : g < 0.85 ? '#af8b56' : '#c29d65';
  };
  const RGB = (hex) => { const n = parseInt(hex.slice(1), 16); return [n >> 16, (n >> 8) & 255, n & 255]; };

  function buildBase() {
    const c = document.createElement('canvas'); c.width = c.height = RES;
    const x = c.getContext('2d'); x.imageSmoothingEnabled = false;
    const segs = WH.segments, n = segs.length, a = (Math.PI * 2) / n, cx = RES / 2, R = WR;
    const img = x.createImageData(RES, RES);
    for (let py = 0; py < RES; py++) for (let px = 0; px < RES; px++) {
      const dx = px + 0.5 - cx, dy = py + 0.5 - cx, r = Math.sqrt(dx * dx + dy * dy);
      if (r > R) continue;
      let ang = Math.atan2(dy, dx) + Math.PI / 2 + a / 2; ang = ((ang % (Math.PI * 2)) + Math.PI * 2) % (Math.PI * 2);
      const i = Math.floor(ang / a) % n;
      const distEdge = Math.abs((ang / a) - Math.round(ang / a)) * a * r;
      const [cr, cg, cb] = RGB(WOOL[i % WOOL.length]);
      let f = WOOL_T[(py % 16) * 16 + (px % 16)];
      if (distEdge < 1) f = 0.42; else if (distEdge < 2) f *= 0.82;
      if (r > R - 1.2) f = 0.4; else if (r > R - 2.6) f *= 0.8;
      if (r < HUB + 2) f *= 0.7;
      const k = (py * RES + px) * 4;
      img.data[k] = Math.min(255, cr * f); img.data[k + 1] = Math.min(255, cg * f); img.data[k + 2] = Math.min(255, cb * f); img.data[k + 3] = 255;
    }
    x.putImageData(img, 0, 0);
    segs.forEach((s, i) => {
      const im = imgs[ICON[s.id] || 'paper'];
      if (!im || !im.complete || !im.naturalWidth) return;
      const ang = -Math.PI / 2 + i * a, rr = (R + HUB) / 2 + 4;
      x.save(); x.translate(Math.round(cx + Math.cos(ang) * rr), Math.round(cx + Math.sin(ang) * rr)); x.rotate(ang + Math.PI / 2);
      x.globalAlpha = 0.35; x.drawImage(im, -15, -15, 32, 32); // stín
      x.globalAlpha = 1; x.drawImage(im, -16, -17, 32, 32); x.restore();
    });
    base = c;
    // statický rám z prken (pevná mřížka, neotáčí se)
    const f = document.createElement('canvas'); f.width = f.height = RES;
    const fx = f.getContext('2d'); const fi = fx.createImageData(RES, RES);
    for (let py = 0; py < RES; py++) for (let px = 0; px < RES; px++) {
      const dx = px + 0.5 - cx, dy = py + 0.5 - cx, r = Math.sqrt(dx * dx + dy * dy);
      if (r <= R - 0.5 || r > RIM) continue;
      let col = RGB(PLANK(px, py)), m = 1;
      if (r > RIM - 1.3 || r < R + 0.8) { col = [58, 40, 20]; }
      else if (r > RIM - 2.6) m = 0.78; else if (r < R + 2) m = 0.85;
      const k = (py * RES + px) * 4;
      fi.data[k] = col[0] * m; fi.data[k + 1] = col[1] * m; fi.data[k + 2] = col[2] * m; fi.data[k + 3] = 255;
    }
    fx.putImageData(fi, 0, 0);
    frame = f;
  }
  let frame = null;
  const WR = 98, RIM = 112, HUB = 30;

  function draw() {
    const c = document.querySelector('#mwWheel canvas.mw-c');
    if (!c || !WH || !base) return;
    const x = c.getContext('2d'); x.imageSmoothingEnabled = false;
    x.clearRect(0, 0, RES, RES);
    const cx = RES / 2;
    x.drawImage(frame, 0, 0);
    x.save(); x.translate(cx, cx); x.rotate(rot); x.drawImage(base, -cx, -cx); x.restore();
    // redstone lampy na rámu (4×4 jako bloky)
    const L = 20;
    for (let i = 0; i < L; i++) {
      const ang = (i / L) * Math.PI * 2, lx = Math.round(cx + Math.cos(ang) * (WR + RIM) / 2 - 3), ly = Math.round(cx + Math.sin(ang) * (WR + RIM) / 2 - 3);
      const on = spinning ? ((i + lamps) % 3 === 0) : (i % 2 === 0);
      x.fillStyle = '#2b1d0e'; x.fillRect(lx - 1, ly - 1, 8, 8);
      x.fillStyle = on ? '#f9c74f' : '#5a3a1c'; x.fillRect(lx, ly, 6, 6);
      x.fillStyle = on ? '#fff3b0' : '#7a5228'; x.fillRect(lx + 1, ly + 1, 2, 2); x.fillRect(lx + 3, ly + 3, 2, 2);
      if (on) { x.fillStyle = '#e09a1f'; x.fillRect(lx + 4, ly + 1, 1, 1); x.fillRect(lx + 1, ly + 4, 1, 1); }
    }
  }

  function wheelShell() {
    const box = document.getElementById('mwWheel');
    if (!box || box.dataset.ready) return box;
    box.dataset.ready = '1';
    box.innerHTML = `<div class="mw-left">
        <div class="mw-stage"><canvas class="mw-c" width="${RES}" height="${RES}" aria-label="Kolo štěstí"></canvas>
          <div class="mw-pin"></div><button type="button" class="mw-hub" aria-label="Zatočit"><span>TOČ</span></button></div>
        <div class="mw-status"></div></div>
      <div class="mw-right"><div class="mw-title">Co můžeš vyhrát</div><div class="mw-slots"></div>
        <div class="mw-title">Poslední výhry</div><ul class="mw-recent"></ul></div>`;
    box.querySelector('.mw-hub').addEventListener('click', spin);
    try { // zlatý blok 16×16
      const g = document.createElement('canvas'); g.width = g.height = 16; const gx = g.getContext('2d');
      for (let y = 0; y < 16; y++) for (let xx = 0; xx < 16; xx++) {
        let col = '#f5d33a';
        const h = H(xx, y, 11);
        if (y === 0 || xx === 0) col = '#fffbb0'; else if (y === 15 || xx === 15) col = '#b5810a';
        else if (y === 1 || xx === 1) col = '#ffe970'; else if (y === 14 || xx === 14) col = '#d9a514';
        else if ((y === 5 || y === 10) && h > 0.35) col = '#e6bb22'; else if (h > 0.9) col = '#fff19a'; else if (h < 0.08) col = '#e2b21c';
        gx.fillStyle = col; gx.fillRect(xx, y, 1, 1);
      }
      const hub = box.querySelector('.mw-hub');
      hub.style.background = `url(${g.toDataURL()}) center/100% 100% no-repeat`;
    } catch (e) { /* CSS záloha */ }
    return box;
  }

  function status(html) { const el = document.querySelector('#mwWheel .mw-status'); if (el) el.innerHTML = html; }

  function renderWheel() {
    if (!WH) return;
    const box = wheelShell();
    if (!box) return;
    const total = (WH.segments || []).reduce((a, s) => a + (s.chance || 0), 0) || 1;
    box.querySelector('.mw-slots').innerHTML = (WH.segments || []).map((s) => `<div class="mw-slot" title="${esc(s.label)}"><span class="mw-sq"><img src="${mc(ICON[s.id] || 'paper')}" alt=""></span><b>${esc(s.label)}</b><em>${Math.round((s.chance / total) * 1000) / 10} %</em></div>`).join('');
    box.querySelector('.mw-recent').innerHTML = (WH.recent || []).slice(0, 6).map((r) => `<li><img src="${mc(ICON[r.id] || 'paper')}" alt=""><b>${esc(r.n)}</b><span>${esc(r.label)}</span><em>${ago(r.at)}</em></li>`).join('') || '<li class="mw-none">Zatím nikdo netočil – buď první!</li>';
    const hub = box.querySelector('.mw-hub');
    hub.disabled = spinning;
    hub.classList.toggle('is-ready', !!(WH.nick && WH.canSpin));
    if (!WH.nick) {
      status(`Točit může každý hráč <b>jednou denně</b>.<button type="button" class="mw-btn" data-mw-login>Přihlásit Minecraft účtem</button>`);
      box.querySelector('[data-mw-login]')?.addEventListener('click', () => (window.openMcLogin ? window.openMcLogin() : null));
    } else if (WH.canSpin) status(`Ahoj <b>${esc(WH.nick)}</b>! Dnešní točení je připravené – klikni na zlatý blok.`);
    else status(`Dnes už máš otočeno. Další točení za <b data-mw-cd>${mmss(WH.nextAt - Date.now() / 1000)}</b>`);
    if (!base) loadIcons().then(() => { buildBase(); draw(); }); else draw();
  }

  async function loadWheel() {
    try { WH = await (await fetch(`${API}/wheel.php`, { credentials: 'same-origin' })).json(); } catch (e) { WH = null; }
    renderWheel();
  }

  function toast(label, id) {
    const st = document.querySelector('#mwWheel .mw-stage');
    if (!st) return;
    const t = document.createElement('div');
    t.className = 'mw-toast';
    t.innerHTML = `<img src="${mc(ICON[id] || 'paper')}" alt=""><div><b>Výhra!</b><span>${esc(label)}</span></div>`;
    st.appendChild(t);
    setTimeout(() => t.classList.add('out'), 4200);
    setTimeout(() => t.remove(), 5000);
  }

  async function spin() {
    if (spinning || !WH) return;
    if (!WH.nick) { window.openMcLogin && window.openMcLogin(); return; }
    if (!WH.canSpin) return;
    spinning = true; renderWheel(); status('Točím…');
    let r;
    try { r = await (await fetch(`${API}/wheel.php`, { method: 'POST', credentials: 'same-origin', headers: { 'Content-Type': 'application/json' }, body: '{}' })).json(); }
    catch (e) { r = { ok: false, error: 'Spojení selhalo, zkus to znovu.' }; }
    if (!r.ok) { spinning = false; await loadWheel(); status(`<span class="mw-err">${esc(r.error || 'Něco se pokazilo.')}</span>`); return; }
    const n = WH.segments.length, a = (Math.PI * 2) / n, TAU = Math.PI * 2;
    const target = -r.index * a + (Math.random() - 0.5) * a * 0.6;
    const start = rot, diff = (((start - target) % TAU) + TAU) % TAU, end = start - diff - TAU * (5 + Math.floor(Math.random() * 2));
    const t0 = performance.now(), dur = 5200, ease = (q) => 1 - Math.pow(1 - q, 4);
    let lastTick = 0;
    await new Promise((done) => {
      const step = (t) => {
        const p = Math.min(1, (t - t0) / dur);
        rot = start + (end - start) * ease(p);
        if (t - lastTick > 90) { lamps++; lastTick = t; }
        draw();
        if (p < 1) requestAnimationFrame(step); else done();
      };
      requestAnimationFrame(step);
    });
    spinning = false;
    WH.canSpin = false; WH.nextAt = r.nextAt;
    WH.recent = [{ n: WH.nick, label: r.label, id: r.id, at: Date.now() / 1000 }, ...(WH.recent || [])];
    renderWheel();
    status(`<span class="mw-win">Vyhrál jsi ${esc(r.label)}!</span> Výhra je ve hře (offline ji dostaneš po připojení).`);
    toast(r.label, r.id);
  }

  function tick() {
    const now = Date.now() / 1000;
    document.querySelectorAll('#hpList [data-cd]').forEach((el) => { el.textContent = mmss(+el.dataset.cd - now); });
    const cd = document.querySelector('[data-mw-cd]');
    if (cd && WH) { const left = WH.nextAt - now; if (left <= 0) loadWheel(); else cd.textContent = mmss(left); }
  }

  function start() {
    if (!setup()) { setTimeout(start, 600); return; }
    setTab('kolo');
    loadWheel(); loadEvents(); loadPass();
    setInterval(loadEvents, 45000);
    setInterval(tick, 1000);
  }
  if (document.readyState === 'loading') document.addEventListener('DOMContentLoaded', start); else start();
})();

/* =================== WYLVARION PASS PREMIUM v obchodě =================== */
(() => {
  const XMAS = [{ id: 'key_vanoce', name: 'VÁNOČNÍ klíč', czk: 300, eur: 12.36, color: '#e8323c', icon: 'assets/wylvarion-crest.png', desc: 'Vánoční bedna' },
    { id: 'key_vanoce_8', name: 'VÁNOČNÍ klíč ×8', czk: 2160, eur: 89.00, color: '#e8323c', icon: 'assets/wylvarion-crest.png', desc: 'Vánoční bedna' }];
  const PASS = { id: 'pass_premium', name: 'Wylvarion Pass PREMIUM', czk: 249, eur: 9.99, color: '#ffd54a', icon: 'assets/wylvarion-crest.png', desc: 'Zimní sezóna' };
  const mc = (n) => (typeof MC !== 'undefined' && MC[n]) || '';
  const price = () => { try { return typeof fmtPrice === 'function' ? fmtPrice(PASS) : `${PASS.czk} Kč`; } catch (e) { return `${PASS.czk} Kč`; } };
  function passTab() {
    const keysBtn = document.querySelector('.shop-tab[data-shop-tab="keys"]');
    const keysPanel = document.getElementById('shop-tab-keys');
    if (!keysBtn || !keysPanel) return null;
    let panel = document.getElementById('shop-tab-pass');
    if (panel) return panel;
    const btn = document.createElement('button');
    btn.className = 'shop-tab'; btn.dataset.shopTab = 'pass';
    btn.innerHTML = `<span class="tab-ic"><span class="mci"><img src="${mc('nether_star')}" alt="" width="16" height="16"></span></span>Wylvarion Pass`;
    const vipBtn = document.querySelector('.shop-tab[data-shop-tab="vip"]');
    (vipBtn || keysBtn).insertAdjacentElement('afterend', btn);
    panel = document.createElement('div');
    panel.id = 'shop-tab-pass'; panel.className = 'shop-tab-panel';
    panel.innerHTML = `<div class="pass-tab-how">
        <div><b>1</b><span><strong>Hraj a plň výzvy</strong><small>3 denní a 5 týdenních úkolů + XP za odehraný čas</small></span></div>
        <div><b>2</b><span><strong>Sbírej úrovně</strong><small>50 úrovní, každá má FREE a PREMIUM odměnu</small></span></div>
        <div><b>3</b><span><strong>Vyzvedni odměny</strong><small>ve hře přes <code>/pass</code> – Premium i zpětně</small></span></div>
      </div>`;
    keysPanel.parentNode.insertBefore(panel, keysPanel);
    btn.addEventListener('click', () => {
      document.querySelectorAll('.shop-tab').forEach((b) => b.classList.remove('is-active'));
      document.querySelectorAll('.shop-tab-panel').forEach((x) => x.classList.remove('is-active'));
      btn.classList.add('is-active'); panel.classList.add('is-active');
    });
    return panel;
  }
  function shopCard() {
    if (document.getElementById('passShopCard')) return true;
    const panel = passTab();
    if (!panel) return false;
    const head = panel.querySelector('.pass-tab-how');
    const box = document.createElement('div');
    box.id = 'passShopCard'; box.className = 'pass-shop';
    box.innerHTML = `<div class="pass-shop-l"><span class="pass-shop-ic"><img src="${mc('nether_star')}" alt=""></span>
        <div><small>Nové · Zimní sezóna</small><h3>Wylvarion Pass <b>★ PREMIUM</b></h3>
        <p>Odemkne zlatou řadu odměn ve <code>/pass</code> na celou sezónu – i zpětně za úrovně, které už máš.</p>
        <ul><li>21 Master klíčů, 21 Glacial a 18 Mystic klíčů</li><li>4 spawnery, Elytra, 2 Beacony, netherit</li><li>590 gemů a klíč u každé úrovně</li><li>Glacial VIP celkem 51 dní + aura Ledová Vánice</li><li>Odznak ❄ za nickem navždy (úroveň 50)</li></ul></div></div>
      <div class="pass-shop-r"><div class="pass-shop-price">${price()}</div><button class="btn btn-primary" data-pkg-id="pass_premium">Koupit Premium</button><small>Zapne se automaticky po zaplacení</small></div>`;
    panel.insertBefore(box, head);
    // karta je mimo mounty obchodu z app.js → nákup se musí napojit zvlášť (stejně jako u VIP)
    box.querySelector('[data-pkg-id="pass_premium"]')?.addEventListener('click', (e) => {
      if (typeof buyItem === 'function') buyItem('pass_premium', e.currentTarget);
    });
    return true;
  }
  function start() {
    try { if (typeof KEY_BUNDLES !== 'undefined') for (const k of [PASS]) if (!KEY_BUNDLES.some((x) => x.id === k.id)) KEY_BUNDLES.push(k); } catch (e) { /* nic */ }
    if (!shopCard()) setTimeout(start, 800);
    // tlačítko v záložce Pass
    const t = setInterval(() => {
      const box = document.querySelector('#akPass .ps-head');
      if (!box) return;
      clearInterval(t);
      if (box.querySelector('.ps-buy')) return;
      const b = document.createElement('button');
      b.type = 'button'; b.className = 'btn btn-primary ps-buy'; b.textContent = `★ Koupit Premium · ${PASS.czk} Kč`;
      b.addEventListener('click', () => {
        if (typeof showPanel === 'function') showPanel('shop');
        setTimeout(() => {
          document.querySelector('.shop-tab[data-shop-tab="pass"]')?.click();
          setTimeout(() => document.getElementById('passShopCard')?.scrollIntoView({ behavior: 'smooth', block: 'center' }), 250);
        }, 150);
      });
      box.appendChild(b);
    }, 700);
  }
  if (document.readyState === 'loading') document.addEventListener('DOMContentLoaded', start); else start();
})();

/* =================== TRH: Aukce (/ah) + Burza surovin (/invest) =================== */
(() => {
  const API = (typeof CONFIG !== 'undefined' && CONFIG.apiBase) || 'api';
  const esc = (s) => String(s ?? '').replace(/[&<>"']/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));
  const mc = (n) => (typeof MC !== 'undefined' && MC[n]) || '';
  const money = (n) => Number(n || 0).toLocaleString('cs-CZ', { maximumFractionDigits: 2 }) + ' $';
  const left = (t) => { const s = Math.max(0, t - Date.now() / 1000); const d = Math.floor(s / 86400), h = Math.floor((s % 86400) / 3600), m = Math.floor((s % 3600) / 60); return d ? `${d} d ${h} h` : h ? `${h} h ${m} min` : `${m} min`; };
  const ench = (e) => { const [k, l] = String(e).split(' '); const CZ = { sharpness: 'Ostrost', protection: 'Ochrana', efficiency: 'Efektivita', unbreaking: 'Nezničitelnost', mending: 'Oprava', fortune: 'Štěstí', looting: 'Kořist', silk_touch: 'Hedvábný dotek', power: 'Síla', feather_falling: 'Pírko', fire_aspect: 'Žár' }; return `${CZ[k] || k.replace(/_/g, ' ')} ${l || ''}`; };
  let D = null, q = '', sort = 'new', tab = 'aukce', vq = '', vsort = 'best';

  function setup() {
    const main = document.querySelector('main');
    if (!main) return false;
    if (document.getElementById('panel-trh')) return true;
    try { if (typeof PANEL_NAMES !== 'undefined' && !PANEL_NAMES.includes('trh')) PANEL_NAMES.push('trh'); } catch (e) { /* nic */ }
    const sec = document.createElement('section');
    sec.className = 'panel'; sec.dataset.panel = 'trh'; sec.id = 'panel-trh'; sec.hidden = true;
    sec.innerHTML = `<div class="wrap section-head"><div class="eyebrow">Ekonomika</div><h2>Trh a burza</h2>
        <p>Co se právě prodává v aukci <code>/ah</code>, co hráči vykupují ve svých shopech a jak se hýbou ceny surovin na burze <code>/invest</code>. Data se obnovují každé 2 minuty.</p></div>
      <div class="wrap ak-tabs"><button type="button" data-tr="aukce" class="is-on"><span class="ak-ic"><img src="${mc('gold_ingot')}" alt=""></span>Aukce</button>
        <button type="button" data-tr="vykup"><span class="ak-ic"><img src="${VAN}item/hopper.png" alt=""></span>Výkup</button>
        <button type="button" data-tr="burza"><span class="ak-ic"><img src="${mc('diamond')}" alt=""></span>Burza surovin</button></div>
      <div class="wrap" data-trp="aukce"><div class="tr-bar"><input type="search" id="trQ" placeholder="Hledat předmět, enchant nebo prodejce…"><select id="trSort"><option value="new">Nejnovější</option><option value="cheap">Nejlevnější</option><option value="exp">Nejdražší</option><option value="end">Brzy končí</option></select></div>
        <div class="tr-layout"><div class="tr-list" id="trList"><p class="ak-load">Načítám…</p></div><aside class="tr-side" id="trAlerts"></aside></div></div>
      <div class="wrap" data-trp="vykup" hidden><p class="tr-vk-info">Co hráči ve svých shopech <b>vykupují</b> – můžeš jim to prodat přes <code>/playshop &lt;hráč&gt;</code> (nebo u jejich truhly se cedulkou).</p>
        <div class="tr-bar"><input type="search" id="vkQ" placeholder="Hledat předmět nebo hráče…"><select id="vkSort"><option value="best">Nejlépe placené</option><option value="name">Podle názvu</option><option value="owner">Podle hráče</option></select></div>
        <div class="tr-list" id="vkList"><p class="ak-load">Načítám…</p></div></div>
      <div class="wrap" data-trp="burza" hidden><div class="bz-grid" id="bzGrid"></div></div>`;
    main.appendChild(sec);
    sec.querySelectorAll('[data-tr]').forEach((b) => b.addEventListener('click', () => setTab(b.dataset.tr)));
    sec.querySelector('#trQ').addEventListener('input', (e) => { q = e.target.value; renderList(); });
    sec.querySelector('#trSort').addEventListener('change', (e) => { sort = e.target.value; renderList(); });
    sec.querySelector('#vkQ').addEventListener('input', (e) => { vq = e.target.value; renderBuyback(); });
    sec.querySelector('#vkSort').addEventListener('change', (e) => { vsort = e.target.value; renderBuyback(); });
    const menu = document.querySelector('#navLinks .nav-group .nav-menu');
    if (menu && !menu.querySelector('[data-tab-link="trh"]')) {
      const b = document.createElement('button');
      b.className = 'nav-link nav-sub'; b.dataset.tabLink = 'trh';
      b.innerHTML = `<span class="nav-ic"><span class="mci"><img src="${mc('emerald')}" alt="" width="16" height="16"></span></span><span><b>Trh a burza</b><small>Aukce /ah a ceny surovin</small></span>`;
      b.addEventListener('click', () => { if (typeof showPanel === 'function') showPanel('trh'); });
      const ak = menu.querySelector('[data-tab-link="akce"]');
      menu.insertBefore(b, ak ? ak.nextSibling : menu.children[1] || null);
    }
    const navUrl = ((performance.getEntriesByType && performance.getEntriesByType('navigation')[0]) || {}).name || '';
    if ((location.hash === '#trh' || /#trh$/.test(navUrl)) && typeof showPanel === 'function') setTimeout(() => showPanel('trh'), 60);
    return true;
  }
  function setTab(t) {
    tab = t;
    document.querySelectorAll('#panel-trh [data-tr]').forEach((b) => b.classList.toggle('is-on', b.dataset.tr === t));
    document.querySelectorAll('#panel-trh [data-trp]').forEach((p) => { p.hidden = p.dataset.trp !== t; });
  }

  // vanilla textury, které web nemá v sobě (item → blok → písmeno)
  const VAN = 'https://assets.mcasset.cloud/1.21.4/assets/minecraft/textures/';
  window.wylIconFallback = (img) => {
    const step = +(img.dataset.step || 0);
    const mat = img.dataset.mat || '';
    const next = [mc(mat), VAN + 'item/' + mat + '.png', VAN + 'block/' + mat + '.png'].filter(Boolean)[step];
    img.dataset.step = step + 1;
    if (next && step < 3) img.src = next;
    else { const s = document.createElement('span'); s.className = 'tr-letter'; s.textContent = (img.alt || '?').charAt(0); img.replaceWith(s); }
  };
  function icon(a) {
    const mat = String(a.material || '');
    const first = a.cmd ? `${API}/itemicon.php?m=${encodeURIComponent(mat)}&c=${a.cmd}` : (mc(mat) || mc(mat.replace(/_block$/, '')) || VAN + 'item/' + mat + '.png');
    const step = a.cmd ? 0 : (mc(mat) || mc(mat.replace(/_block$/, '')) ? 1 : 2);
    return `<img src="${first}" alt="${esc(a.name || '?')}" data-mat="${esc(mat)}" data-step="${step}" onerror="wylIconFallback(this)" class="tr-ic${a.cmd ? ' is-ia' : ''}">`;
  }
  function renderList() {
    const box = document.getElementById('trList');
    if (!box || !D) return;
    const norm = (s) => String(s || '').toLowerCase().normalize('NFD').replace(/[̀-ͯ]/g, '');
    const nq = norm(q);
    let l = (D.auctions || []).filter((a) => !nq || norm(`${a.name} ${a.material.replace(/_/g, ' ')} ${(a.ench || []).join(' ')} ${(a.ench || []).map(ench).join(' ')} ${a.seller}`).includes(nq));
    l.sort(sort === 'cheap' ? (a, b) => a.price - b.price : sort === 'exp' ? (a, b) => b.price - a.price : sort === 'end' ? (a, b) => a.expires - b.expires : (a, b) => b.created - a.created);
    if (!l.length) { box.innerHTML = `<p class="ak-load">${(D.auctions || []).length ? 'Nic takového se teď neprodává.' : 'V aukci teď nic není. Prodej něco přes <code>/ah sell &lt;cena&gt;</code>!'}</p>`; return; }
    box.innerHTML = l.map((a) => `<div class="tr-card${a.custom ? ' is-custom' : ''}"><span class="mw-sq">${icon(a)}${a.amount > 1 ? `<i>${a.amount}</i>` : ''}</span>
        <div class="tr-info"><b>${esc(a.name)}</b>${(a.ench || []).length ? `<small class="tr-ench">${a.ench.slice(0, 4).map((e) => esc(ench(e))).join(' · ')}${a.ench.length > 4 ? ' …' : ''}</small>` : ''}
        <small>prodává <img src="https://mc-heads.net/avatar/${encodeURIComponent(a.seller)}/16" alt="" loading="lazy"> ${esc(a.seller)} · končí za ${left(a.expires)}</small></div>
        <div class="tr-price">${money(a.price)}${a.amount > 1 ? `<small>${money(Math.round(a.price / a.amount))}/ks</small>` : ''}</div></div>`).join('');
  }
  function renderBuyback() {
    const box = document.getElementById('vkList');
    if (!box || !D) return;
    const norm = (s) => String(s || '').toLowerCase().normalize('NFD').replace(/[\u0300-\u036f]/g, '');
    const nq = norm(vq);
    const all = D.buyback || [];
    let l = all.filter((b) => !nq || norm(`${b.name} ${b.material.replace(/_/g, ' ')} ${b.owner} ${b.section} ${(b.ench || []).map(ench).join(' ')}`).includes(nq));
    const per = (b) => b.price / (b.qty || 1);
    l.sort(vsort === 'name' ? (a, b) => a.name.localeCompare(b.name, 'cs') : vsort === 'owner' ? (a, b) => a.owner.localeCompare(b.owner, 'cs') || per(b) - per(a) : (a, b) => per(b) - per(a));
    if (!l.length) { box.innerHTML = `<p class="ak-load">${all.length ? 'Nic takového teď nikdo nevykupuje.' : 'Zatím nikdo nic nevykupuje. Výkup si nastavíš ve svém shopu přes <code>/playshop</code>.'}</p>`; return; }
    box.innerHTML = l.map((b) => `<div class="tr-card${b.custom ? ' is-custom' : ''}"><span class="mw-sq">${icon(b)}${b.qty > 1 ? `<i>${b.qty}</i>` : ''}</span>
        <div class="tr-info"><b>${esc(b.name)}</b>${(b.ench || []).length ? `<small class="tr-ench">${b.ench.slice(0, 4).map((e) => esc(ench(e))).join(' · ')}${b.ench.length > 4 ? ' …' : ''}</small>` : ''}
        <small>vykupuje <img src="https://mc-heads.net/avatar/${encodeURIComponent(b.owner)}/16" alt="" loading="lazy"> ${esc(b.owner)} · ${b.where === 'chest' ? 'truhla se cedulkou' : `<code>/playshop ${esc(b.owner)}</code>${b.section ? ` · ${esc(b.section)}` : ''}`}</small></div>
        <div class="tr-price">${money(b.price)}${b.qty > 1 ? `<small>za ${b.qty} ks · ${money(Math.round(per(b) * 100) / 100)}/ks</small>` : '<small>za kus</small>'}
        ${b.where === 'shop' && b.sk && b.slot >= 0 && (!D.nick || D.nick.toLowerCase() !== String(b.owner).toLowerCase()) ? `<button type="button" class="mw-btn tr-sell" data-sell="${l.indexOf(b)}">Prodat</button>` : ''}</div></div>`).join('');
    box.querySelectorAll('[data-sell]').forEach((btn) => btn.addEventListener('click', () => sellDialog(l[+btn.dataset.sell], btn)));
  }
  async function sellDialog(b, btn) {
    if (!D.nick) { if (window.openMcLogin) window.openMcLogin(); else alert('Přihlas se svým Minecraft účtem.'); return; }
    const card = btn.closest('.tr-card');
    card.querySelector('.tr-sellbox')?.remove();
    const f = document.createElement('form');
    f.className = 'tr-sellbox';
    f.innerHTML = `<span>Kolik kusů prodat <b>${esc(b.owner)}</b> za ${money(b.price)}/ks?</span>
      <input type="number" name="n" min="1" max="2304" value="1" required>
      <button type="submit" class="mw-btn">Prodat</button><button type="button" class="mw-btn tr-x">Zrušit</button>
      <small>Musíš být připojený na serveru – věci se vezmou z tvého inventáře a peníze dostaneš hned. Když jich máš míň, prodá se, kolik máš.</small><p class="tr-sellmsg"></p>`;
    card.appendChild(f);
    f.querySelector('.tr-x').addEventListener('click', () => f.remove());
    f.addEventListener('submit', async (e) => {
      e.preventDefault();
      const msg = f.querySelector('.tr-sellmsg');
      const sub = f.querySelector('[type=submit]');
      sub.disabled = true; msg.textContent = 'Prodávám…';
      try {
        const r = await (await fetch(`${API}/market-sell.php`, { method: 'POST', credentials: 'same-origin', headers: { 'Content-Type': 'application/json' },
          body: JSON.stringify({ owner: b.owner, sk: b.sk, slot: b.slot, amount: +f.n.value, price: b.price }) })).json();
        msg.textContent = r.ok ? `✔ Prodáno ${r.amount}× za ${money(r.total)}.` : `✘ ${r.error || 'Nepovedlo se.'}`;
        msg.className = 'tr-sellmsg ' + (r.ok ? 'ok' : 'err');
      } catch (er) { msg.textContent = '✘ Nepovedlo se spojit se serverem.'; msg.className = 'tr-sellmsg err'; }
      sub.disabled = false;
    });
  }
  function renderAlerts() {
    const box = document.getElementById('trAlerts');
    if (!box || !D) return;
    if (!D.nick) {
      box.innerHTML = `<h3>🔔 Upozornění</h3><p>Nastav si, co hledáš (třeba „elytra“ nebo „Oprava“), a jakmile to někdo dá do aukce, napíše ti to hra i web.</p><button type="button" class="mw-btn" data-tr-login>Přihlásit Minecraft účtem</button>`;
      box.querySelector('[data-tr-login]').addEventListener('click', () => window.openMcLogin && window.openMcLogin());
      return;
    }
    const al = (D.alerts || []).map((a, i) => `<li><b>${esc(a.q)}</b>${a.max ? ` <small>do ${money(a.max)}</small>` : ''}<button type="button" data-del="${i}" title="Smazat">✕</button></li>`).join('');
    const notes = (D.notes || []).slice(0, 6).map((n) => `<li>${esc(n.text)}</li>`).join('');
    box.innerHTML = `<h3>🔔 Moje upozornění</h3>
      <form class="tr-form"><input name="q" placeholder="Co hledáš? (např. elytra)" maxlength="40" required><input name="max" type="number" min="0" placeholder="Max. cena (nepovinné)"><button type="submit" class="mw-btn">Přidat</button></form>
      <ul class="tr-alerts">${al || '<li class="mw-none">Zatím žádné.</li>'}</ul>
      ${notes ? `<h4>Poslední shody</h4><ul class="tr-notes">${notes}</ul>` : ''}`;
    box.querySelector('form').addEventListener('submit', async (e) => {
      e.preventDefault();
      const f = new FormData(e.target);
      await post({ action: 'add', q: f.get('q'), max: +f.get('max') || 0 });
    });
    box.querySelectorAll('[data-del]').forEach((b) => b.addEventListener('click', () => post({ action: 'del', i: +b.dataset.del })));
  }
  async function post(body) {
    try {
      const r = await (await fetch(`${API}/market.php`, { method: 'POST', credentials: 'same-origin', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(body) })).json();
      if (!r.ok) { alertMsg(r.error); return; }
      D = r; renderAlerts();
    } catch (e) { alertMsg('Spojení selhalo.'); }
  }
  function alertMsg(t) { const b = document.getElementById('trAlerts'); if (b) { const p = document.createElement('p'); p.className = 'mw-err'; p.textContent = t; b.appendChild(p); setTimeout(() => p.remove(), 4000); } }

  function chart(points, min, max) {
    const W = 320, H = 110, P = 6;
    if (!points || points.length < 2) return `<svg viewBox="0 0 ${W} ${H}" class="bz-svg"><text x="${W / 2}" y="${H / 2}" text-anchor="middle" fill="#9aa">Graf se plní, chvilku strpení…</text></svg>`;
    const t0 = points[0][0], t1 = points[points.length - 1][0] || t0 + 1;
    const lo = Math.min(min || Infinity, ...points.map((p) => p[1])), hi = Math.max(max || 0, ...points.map((p) => p[1]));
    const x = (t) => P + ((t - t0) / Math.max(1, t1 - t0)) * (W - 2 * P), y = (v) => H - P - ((v - lo) / Math.max(0.0001, hi - lo)) * (H - 2 * P);
    const d = points.map((p, i) => `${i ? 'L' : 'M'}${x(p[0]).toFixed(1)},${y(p[1]).toFixed(1)}`).join(' ');
    const up = points[points.length - 1][1] >= points[0][1];
    const col = up ? '#36f397' : '#ff5577';
    return `<svg viewBox="0 0 ${W} ${H}" class="bz-svg" preserveAspectRatio="none"><defs><linearGradient id="g${col.slice(1)}" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="${col}" stop-opacity=".35"/><stop offset="1" stop-color="${col}" stop-opacity="0"/></linearGradient></defs>
      <path d="${d} L${x(t1).toFixed(1)},${H - P} L${x(t0).toFixed(1)},${H - P} Z" fill="url(#g${col.slice(1)})"/><path d="${d}" fill="none" stroke="${col}" stroke-width="2.2" stroke-linejoin="round"/></svg>`;
  }
  function renderBurza() {
    const box = document.getElementById('bzGrid');
    if (!box || !D) return;
    const ids = Object.keys(D.prices || {});
    if (!ids.length) { box.innerHTML = '<p class="ak-load">Burza zatím nemá data.</p>'; return; }
    const now = Date.now() / 1000;
    box.innerHTML = ids.map((id) => {
      const p = D.prices[id], r = (D.resources || {})[id] || {}, h = (D.history || {})[id] || [];
      const week = h.filter((x) => x[0] > now - 7 * 86400);
      const day = h.filter((x) => x[0] > now - 86400);
      const ref = day.length ? day[0][1] : (h.length ? h[0][1] : p.price);
      const ch = ref ? ((p.price - ref) / ref) * 100 : 0;
      return `<div class="bz-card"><div class="bz-top"><span class="mw-sq"><img src="${mc(r.material || id) || mc('gold_ingot')}" alt=""></span><div><b>${esc(r.name || id)}</b><small>za kus</small></div>
          <div class="bz-price">${money(p.price)}<small class="${ch >= 0 ? 'up' : 'down'}">${ch >= 0 ? '▲' : '▼'} ${Math.abs(ch).toFixed(1)} % za 24 h</small></div></div>
        ${chart(week.length > 1 ? week : h, r.min, r.max)}
        <div class="bz-foot"><span>min ${money(r.min)}</span><span>7 dní</span><span>max ${money(r.max)}</span></div></div>`;
    }).join('') + `<p class="bz-note">Ceny se mění každou hodinu. Nakupuješ a prodáváš ve hře přes <code>/invest</code> – kup levně, prodej draze!</p>`;
  }
  async function load() {
    try { D = await (await fetch(`${API}/market.php`, { credentials: 'same-origin' })).json(); } catch (e) { return; }
    renderList(); renderBuyback(); renderAlerts(); renderBurza();
  }
  function start() {
    if (!setup()) { setTimeout(start, 600); return; }
    load();
    setInterval(load, 120000);
  }
  if (document.readyState === 'loading') document.addEventListener('DOMContentLoaded', start); else start();
})();

/* =================== Hvězdičky vzácnosti u klíčů v obchodě =================== */
(() => {
  const STARS = { key_vanoce: 5, key_bloody: 5, key_glacial: 4, key_fallen: 4, key_inferno: 4, key_titan: 4, key_master: 4, pass_premium: 0, key_vip_plus: 3.5, key_vipplus: 3.5, key_fresh: 3.5, key_mystic: 3, key_epic: 2.5, key_quest: 2, key_vote: 1 };
  const LABEL = { 5: 'Limitka', 4: 'Sezónní', 3: 'Vzácný', 2: 'Neobvyklý', 1: 'Běžný' };
  function decorate() {
    document.querySelectorAll('.key-card').forEach((card) => {
      if (card.querySelector('.key-stars')) return;
      const id = (card.querySelector('[data-pkg-id]') || {}).dataset?.pkgId || '';
      const base = id.replace(/_\d+$/, '');
      const n = STARS[base];
      if (!n) return;
      const el = document.createElement('div');
      const full = Math.floor(n), half = n % 1 ? 1 : 0;
      el.className = 'key-stars s' + full;
      el.innerHTML = `<span>${'★'.repeat(full)}${half ? '<b class="half">★</b>' : ''}<i>${'★'.repeat(5 - full - half)}</i></span><small>${LABEL[full]}</small>`;
      const name = card.querySelector('.key-name');
      if (name) name.after(el); else card.prepend(el);
    });
  }
  function start() {
    decorate();
    const mount = document.getElementById('shop-tab-keys');
    if (mount) new MutationObserver(decorate).observe(mount, { childList: true, subtree: true });
    else setTimeout(start, 800);
  }
  if (document.readyState === 'loading') document.addEventListener('DOMContentLoaded', start); else start();
})();

/* =================== WIKI: prosinec 2026 – nové funkce =================== */
(function () {
  'use strict';
  if (typeof WIKI_HUB === 'undefined' || typeof WIKI_ARTICLES === 'undefined') return;
  const add = (id, icon, title, teaser, cats, html) => {
    if (WIKI_ARTICLES[id]) return;
    WIKI_ARTICLES[id] = { icon, title, teaser, html };
    WIKI_HUB.unshift({ id, icon, title, teaser });
    if (typeof WIKI_CATS !== 'undefined') WIKI_CATS[id] = cats;
  };
  const st = (n) => `<span style="color:${n === 5 ? '#ff5a7a' : '#FACC15'}">${'★'.repeat(n)}</span><span style="opacity:.25">${'★'.repeat(5 - n)}</span>`;

  add('wylvarion-pass', 'nether_star', 'Wylvarion Pass', 'Sezónní pass: 50 úrovní, denní a týdenní výzvy, odměny FREE i PREMIUM.', ['Hraní', 'Návod'], `
    <p><strong>Wylvarion Pass</strong> je sezónní pass. Aktuální <strong>Zimní sezóna</strong> běží do <strong>28. 2. 2027</strong>. Otevřeš ho příkazem <code>/pass</code>.</p>
    <h3>Jak získat XP</h3>
    <ul>
      <li><strong>Denní výzvy</strong> – každý den 3 nové, za každou <strong>+200 XP</strong>.</li>
      <li><strong>Týdenní výzvy</strong> – každé pondělí 5 nových, za každou <strong>+800 XP</strong>.</li>
      <li><strong>Hraní</strong> – 1 XP za minutu aktivní hry, max. 120 XP denně (AFK se nepočítá). Kolik máš, uvidíš v <code>/pass</code>.</li>
    </ul>
    <p>Každých <strong>1 500 XP</strong> = nová úroveň, celkem <strong>50 úrovní</strong>.</p>
    <h3>Odměny</h3>
    <ul>
      <li><strong>FREE</strong> (pro všechny) – peníze a u každé úrovně předmět nebo klíč: diamanty, jablka, shulker, netherit, spawnery, Master klíče…</li>
      <li><strong>★ PREMIUM</strong> – navíc gemy a klíč u každé úrovně, 21 Master klíčů, 4 spawnery, Elytra, Beacony, Glacial VIP (51 dní), aura Ledová Vánice a <strong>odznak ❄ za nickem navždy</strong> na úrovni 50.</li>
    </ul>
    <p>Premium koupíš v <a href="#shop">obchodě</a> – odměny dostaneš i zpětně za úrovně, které už máš.</p>
    <h3>Ovládání menu</h3>
    <ul><li>Jedna úroveň = jedna stránka. Vyzvednutá úroveň zmizí a <code>/pass</code> tě pustí na další.</li><li>Kniha dole = výzvy, zlatá helma = žebříček, vozík = vyzvednout vše.</li></ul>`);

  add('kolo-stesti', 'gold_ingot', 'Kolo štěstí', 'Jedno točení zdarma každý den na webu – výhry přijdou rovnou do hry.', ['Návod'], `
    <p>Na webu v záložce <a href="#akce">Akce a odměny</a> najdeš <strong>Kolo štěstí</strong>. Točit může každý hráč <strong>jednou denně</strong> (nové točení o půlnoci).</p>
    <ul>
      <li>Přihlas se na webu svým <strong>Minecraft účtem</strong> a klikni na zlatý blok <strong>TOČ</strong>.</li>
      <li>Výhra přijde <strong>rovnou do hry</strong>. Když nejsi online, dostaneš ji po připojení.</li>
      <li>Vyhrát můžeš peníze, XP, gemy (až 50), Vote, Quest, Mystic i <strong>Master klíč</strong>. Šance vidíš přímo u kola.</li>
    </ul>`);

  add('prokleta-noc', 'redstone', 'Prokletý měsíc', 'Jednou týdně v pátek večer krvavá noc – silnější mobové, dvojnásobný loot a úkoly noci.', ['Hraní'], `
    <p><strong>Prokletý měsíc</strong> vychází <strong>jednou týdně v pátek večer</strong> (první herní noc po 19:00).</p>
    <ul>
      <li>Mobové mají <strong>víc životů a síly</strong> a chodí jich víc.</li>
      <li>Padá z nich <strong>dvojnásobný loot a XP</strong>.</li>
      <li><strong>Úkoly noci</strong> – zabij 15, 40 a 80 prokletých mobů a získej peníze, gemy i klíče.</li>
      <li><strong>Přežij noc bez smrti</strong> (s aspoň 15 zabitími) a dostaneš bonus.</li>
    </ul>
    <p>Postup zjistíš příkazem <code>/mesic</code>.</p>`);

  add('lihen-vajec', 'cake', 'Líheň vajec', 'Vylíhni si mládě drakonina z Drakonin vejce – i ve vzácných barvách.', ['Mazlíčci', 'Návod'], `
    <p>Příkazem <code>/lihen</code> otevřeš líheň. Vlož do hnízda <strong>Drakonin vejce</strong> (klikni na něj ve svém inventáři).</p>
    <ul>
      <li>Vejce se líhne <strong>14 dní</strong> – i když nejsi online.</li>
      <li><strong>Pozor:</strong> vylíhne se jen <strong>5 % vajec</strong>. Ostatní prasknou a nic z nich nebude – drakonin je opravdu vzácný.</li>
      <li><strong>0,5 % šance</strong>, že z vejce vyleze rovnou <strong>dospělý létající drakonin</strong> (mount)!</li>
      <li>Drakonini se už <strong>nedají koupit</strong> v obchodě s mazlíčky – jen vylíhnout.</li>
      <li>Máš <strong>2 hnízda</strong>, VIP má 3.</li>
      <li>Vylíhne se <strong>Baby Drakonin</strong> v jedné z 8 barev: Fire, Forest, Water, Cloud, Poison a vzácné <strong>Volcanic, Night a Dark</strong>.</li>
      <li>Mazlíček se ti odemkne v <code>/pets</code>. Když už barvu máš, dostaneš 5 000 $ a 10 gemů.</li>
    </ul>
    <h3>Kde vzít vejce</h3>
    <ul><li>Z <strong>expedic</strong> (16 h a delší).</li><li>Z <strong>Master</strong> a <strong>Vánoční</strong> bedny.</li></ul>`);

  add('evoluce-drakoninu', 'blaze_powder', 'Evoluce drakoninů', 'Mládě drakonina na levelu 50 vyroste po krmení Drakonin žezlem v dospělého draka.', ['Mazlíčci'], `
    <p>Mládě drakonina sbírá XP za boj. Na <strong>levelu 50</strong> ho nakrm <strong>Drakonin žezlem</strong> a za chvilku <strong>vyroste v dospělého drakonina</strong> stejné barvy – na tom už se dá <strong>létat</strong>.</p>
    <p>Žezlo získáš z <strong>expedic</strong> (32 h a delší), z Master a z Vánoční bedny.</p>`);

  add('expedice-mazlicku', 'compass_00', 'Expedice mazlíčků', 'Pošli peta na výpravu na 8–64 hodin, vrátí se s kořistí i když jsi offline.', ['Mazlíčci', 'Návod'], `
    <p>Příkazem <code>/expedice</code> pošleš svého <strong>peta</strong> (ne mounta) na výpravu. Nově to jde i <strong>přímo z webu</strong> – v menu <em>Hra → Expedice mazlíčků</em> (přihlas se Minecraft účtem). Kořist vyzvedneš na webu i ve hře.</p>
    <table class="wiki-table"><thead><tr><th>Výprava</th><th>Délka</th><th>Kořist</th></tr></thead><tbody>
      <tr><td>Průzkum</td><td>8 h</td><td>2 věci</td></tr><tr><td>Výprava</td><td>16 h</td><td>4 věci</td></tr>
      <tr><td>Velká výprava</td><td>32 h</td><td>7 věcí</td></tr><tr><td>Legendární výprava</td><td>64 h</td><td>12 věcí</td></tr></tbody></table>
    <ul>
      <li><strong>Silnější pet</strong> (★★ Wylvarion peti) přinese víc.</li>
      <li>Najednou můžeš mít <strong>2 výpravy</strong>, VIP 3.</li>
      <li>Kořist: peníze, XP, gemy, klíče, diamanty – a vzácně <strong>Drakonin vejce</strong> (od 16 h), <strong>Master klíč a Drakonin žezlo</strong> (od 32 h).</li>
    </ul>`);

  add('bedny-vzacnost', 'trial_key', 'Bedny a vzácnost', 'Hvězdičky vzácnosti u beden, Master bedna, Vánoční limitka a Master PvP set.', ['Ekonomika', 'Návod'], `
    <p>Každá bedna má <strong>hvězdičky vzácnosti</strong> – vidíš je v hologramu nad bednou i v obchodě.</p>
    <table class="wiki-table"><thead><tr><th>Vzácnost</th><th>Bedny</th></tr></thead><tbody>
      <tr><td>${st(5)} Limitka</td><td>Vánoční, Bloody</td></tr>
      <tr><td>${st(4)} Sezónní</td><td>Glacial, Fallen, Inferno, Titan, Master, VIP+</td></tr>
      <tr><td>${st(3)}</td><td>Mystic, Fresh, VIP</td></tr>
      <tr><td>${st(2)}</td><td>Epic</td></tr>
      <tr><td>${st(1)}</td><td>Vote, Kill, Daily, PlayTime, AFK, Quest</td></tr></tbody></table>
    <p>🪶 Ve všech bednách je i <a href="#wiki/letani">létání</a> (sezónní, VIP a VIP+ 2 h, ostatní 1 h).</p>
    <h3>Master bedna</h3>
    <p>Na spawnu mezi Vote a Quest bednou. Master klíče získáš za <a href="#wiki/hlasovaci-questy">hlasovací questy</a>, z passu a z expedic. Uvnitř: peníze, gemy, klíče se skiny, ledové bloky, froglighty, 13 druhů spawnerů, Elytra, Beacon, netherit, Drakonin vejce a <strong>Master PvP set</strong> (silný proti hráčům).</p>
    <h3>🎄 Vánoční bedna (limitka)</h3>
    <p>Jen do Vánoc. Klíč koupíš v <a href="#shop">obchodě</a>. Uvnitř jsou vánoční zbraně, brnění a nástroje se skiny a staty a k tomu <strong>vzácné odměny</strong>: Drakonin vejce i žezlo, 2× Master klíč, 50 000 $, 100 gemů, Elytra, Beacon a létání.</p>`);

  add('letani', 'feather', 'Létání z beden', 'Čas létání z beden – ubývá jen ve chvíli, kdy opravdu letíš.', ['Hraní', 'Návod'], `
    <p>V <strong>každé bedně</strong> teď můžeš vyhrát <strong>létání</strong>. Ze sezónních beden (Inferno, Glacial, Fallen, Titan) a z VIP a VIP+ bedny jsou to <strong>2 hodiny</strong>, ze všech ostatních <strong>1 hodina</strong>. Nejmenší šanci mají Epic, Mystic a Fresh bedna.</p>
    <ul><li>Létání zapneš a vypneš příkazem <code>/letani</code>, zbývající čas uvidíš přes <code>/letani info</code>.</li>
    <li>Čas <strong>ubývá jen ve vzduchu</strong> – když stojíš na zemi nebo letíš s elytrou, nic se neodečítá.</li>
    <li>Časy se sčítají, takže si můžeš nasbírat víc hodin dopředu.</li>
    <li>Když dojde čas ve vzduchu, dostaneš na chvíli pomalé padání, ať nespadneš.</li>
    <li>V souboji s hráčem tě to shodí na zem, ale hned můžeš zase vzlétnout.</li></ul>`);

  add('hlasovaci-questy', 'experience_bottle', 'Hlasovací questy', '100 questů za hlasování – každý milník dává peníze a Master klíče.', ['Ekonomika'], `
    <p>Za každý hlas na serverlistech se ti <strong>automaticky</strong> počítá postup ve <strong>100 hlasovacích questech</strong> (od 10 do 100 000 hlasů). Otevřeš je příkazem <code>/votequesty</code>.</p>
    <ul><li>Každý milník dává <strong>peníze</strong> (3 $ za hlas) a každý druhý i <strong>Master klíče</strong> – čím vyšší milník, tím víc klíčů.</li><li>Hlasovat můžeš každé 2 hodiny – <a href="#vote">Hlasování</a>.</li></ul>`);

  add('trh-a-burza', 'emerald', 'Trh a burza', 'Aukce z /ah na webu s upozorněním a burza surovin s grafem cen.', ['Ekonomika'], `
    <p>Na webu v menu <strong>Hra → <a href="#trh">Trh a burza</a></strong> uvidíš:</p>
    <ul>
      <li><strong>Aukci</strong> – všechno, co se právě prodává v <code>/ah</code> (předmět, enchanty, cena, prodejce, čas do konce). Můžeš hledat a řadit.</li>
      <li><strong>Upozornění</strong> – po přihlášení si nastav, co hledáš (např. „elytra do 50 000 $“). Jakmile to někdo dá do aukce, napíše ti to hra.</li>
      <li><strong>Burzu surovin</strong> – ceny zlata, železa a diamantů z <code>/invest</code> s grafem za 7 dní. Kup levně, prodej draze!</li>
    </ul>`);

  add('patpat', 'heart', 'PatPat', 'Hlaď hráče a mazlíčky – měsíční žebříček, TOP 3 odměny a serverový cíl.', ['Komunita'], `
    <p>Každé <strong>pohlazení</strong> (PatPat) se počítá. Statistiky uvidíš příkazem <code>/patpat</code>, žebříček <code>/patpat top</code>.</p>
    <ul><li><strong>TOP 3</strong> hráči měsíce dostanou peníze, Vote klíče a gemy.</li><li>Když server dohromady splní <strong>měsíční cíl</strong>, dostanou odměnu všichni.</li></ul>`);
  add('minioni', 'iron_pickaxe', 'Minioni – kompletní přehled', 'Všech 21 minionů: ceny, dropy, levely, dosah, palivo a přesné ceny všech vylepšení.', ['Hraní', 'Informace'], `<p>Kompletní přehled všech <strong>21 minionů</strong> – kolik stojí, co dělají, co z nich padá a kolik stojí každé vylepšení. Ceny vylepšení jsou už <strong>přepočítané pro každého miniona zvlášť</strong>.</p>
<h3>Základ</h3>
<ul>
<li>Miniona koupíš příkazem <code>/minions shop</code>, položíš ho pravým klikem na blok a pravým klikem na něj otevřeš jeho menu.</li>
<li>Těžaři, Včelař a Fisher pracují i <strong>offline</strong> (až 24 h zpětně). Farmer, Florist, Lumberjack, Slayer, Breeder a Collector opravdu pracují ve světě kolem sebe.</li>
<li>Každého typu můžeš mít <strong>max. 4</strong> (VIP ranky víc), <strong>Lapis, Diamond a Emerald Miner jen 1</strong>.</li>
<li>Na <strong>spawnu</strong> miniony pokládat nejde.</li>
<li>Miniona můžeš sdílet až s <strong>8 hráči</strong> (výchozí práva: vybírat a krmit).</li>
<li>Výstup jde do skladu miniona, nebo do až <strong>2 propojených truhel</strong> (truhla, past-truhla, sud) do 16 bloků.</li>
</ul>
<h3>⬆️ Levely (stejné pro všechny kromě Sellera)</h3>
<p>Levely se kupují v menu miniona. Každý level zrychlí práci, zvětší sklad a zvedne šanci na <strong>dvojitý drop</strong>. Tabulka ukazuje <strong>základní cenu</strong> – u každého miniona se násobí jeho <strong>násobkem ceny</strong> (přesné ceny najdeš níže u každého miniona).</p>
<table class="wiki-table"><thead><tr><th>Level</th><th>Rychlost</th><th>Sklad</th><th>Bonus drop</th><th>Základní cena</th></tr></thead><tbody><tr><td>Lv 1</td><td>0 % rychlejší</td><td>128</td><td>0 %</td><td>zdarma</td></tr><tr><td>Lv 2</td><td>9 % rychlejší</td><td>256</td><td>0 %</td><td>5 000 $</td></tr><tr><td>Lv 3</td><td>18 % rychlejší</td><td>512</td><td>1 %</td><td>15 000 $</td></tr><tr><td>Lv 4</td><td>28 % rychlejší</td><td>1 024</td><td>2 %</td><td>40 000 $</td></tr><tr><td>Lv 5</td><td>41 % rychlejší</td><td>2 048</td><td>3 %</td><td>100 000 $</td></tr><tr><td>Lv 6</td><td>54 % rychlejší</td><td>3 072</td><td>4 %</td><td>250 000 $</td></tr><tr><td>Lv 7</td><td>67 % rychlejší</td><td>4 096</td><td>5 %</td><td>600 000 $</td></tr><tr><td>Lv 8</td><td>82 % rychlejší</td><td>6 144</td><td>6 %</td><td>1 500 000 $</td></tr><tr><td>Lv 9</td><td>92 % rychlejší</td><td>8 192</td><td>7 %</td><td>3 000 000 $</td></tr><tr><td>Lv 10</td><td>104 % rychlejší</td><td>10 240</td><td>8 %</td><td>6 000 000 $</td></tr><tr><td>Lv 11</td><td>113 % rychlejší</td><td>12 288</td><td>9 %</td><td>12 000 000 $</td></tr><tr><td>Lv 12</td><td>122 % rychlejší</td><td>16 384</td><td>10 %</td><td>25 000 000 $</td></tr></tbody></table><h3>📐 Dosah</h3><p>Jak velkou oblast kolem sebe minion pokrývá. Výšku nastavíš v menu zvlášť – <strong>až 10 bloků nahoru a 10 dolů</strong> (nový minion 2 nahoru, 1 dolů). U těžařů a Fishera přidá větší dosah trochu víc dropů.</p><table class="wiki-table"><thead><tr><th>Dosah</th><th>Poloměr</th><th>Základní cena</th></tr></thead><tbody><tr><td>1</td><td>1 bloků</td><td>—</td></tr><tr><td>2</td><td>2 bloků</td><td>8 000 $</td></tr><tr><td>3</td><td>3 bloků</td><td>25 000 $</td></tr><tr><td>4</td><td>4 bloků</td><td>70 000 $</td></tr><tr><td>5</td><td>5 bloků</td><td>180 000 $</td></tr><tr><td>6</td><td>7 bloků</td><td>400 000 $</td></tr></tbody></table><h3>💰 Auto prodej</h3><p>Minion umí sám prodávat svou produkci za <strong>60 % výkupní ceny</strong>. Interval nastavíš v menu (5 s až 1 h), rychlejší prodej si dokoupíš (shift-klik na hodiny):</p><table class="wiki-table"><thead><tr><th>Rychlost prodeje</th><th>Nejrychleji</th><th>Základní cena</th></tr></thead><tbody><tr><td>1</td><td>každých 60 s</td><td>—</td></tr><tr><td>2</td><td>každých 30 s</td><td>3 000 $</td></tr><tr><td>3</td><td>každých 15 s</td><td>10 000 $</td></tr><tr><td>4</td><td>každých 10 s</td><td>30 000 $</td></tr><tr><td>5</td><td>každých 5 s</td><td>80 000 $</td></tr></tbody></table><h3>⛽ Palivo</h3><p>Nový minion má 20 minut paliva zdarma, maximum je 100 hodin. Bez paliva pracuje jen na 25 %. Palivo dáš tak, že ho držíš v ruce a klikneš na slot (shift = celá hromádka).</p>
<table class="wiki-table"><thead><tr><th>Palivo</th><th>Zrychlení</th><th>Vydrží (1 ks)</th></tr></thead><tbody>
<tr><td>Uhlí</td><td>×1,0</td><td>10 min</td></tr><tr><td>Iron ingot</td><td>×1,3</td><td>16 min</td></tr><tr><td>Redstone</td><td>×1,5</td><td>14 min</td></tr><tr><td>Lapis</td><td>×1,7</td><td>12 min</td></tr><tr><td>Gold ingot</td><td>×2,0</td><td>10 min</td></tr><tr><td>Smaragd</td><td>×2,3</td><td>8 min</td></tr><tr><td>Diamant</td><td>×2,6</td><td>6 min</td></tr><tr><td>Netherite ingot</td><td>×3,0</td><td>10 min</td></tr></tbody></table>
<h3>✨ Další vylepšení</h3><ul>
<li><strong>Auto-smelt</strong> – přetaví suroviny (železo, zlato, měď…) automaticky od levelu 3 (jen u minionů, které to umí).</li>
<li><strong>Kompaktor</strong> – od levelu 4 skládá suroviny do bloků (9 uhlí → blok uhlí, 4 sněhové koule → blok sněhu…).</li>
<li><strong>Prestiž</strong> – na Lv 12 můžeš miniona vrátit na Lv 1 za <strong>trvalých +5 % bonus dropu</strong>. První prestiž stojí 50 000 $ × násobek ceny, každá další dvojnásobek.</li>
<li><strong>Booster</strong> – 2× rychlejší práce na 30 minut za 50 000 $ (po restartu serveru zmizí).</li>
<li><strong>Vzhled</strong> – barva oblečku za 5 000 $.</li></ul>
<h3>📋 Přehled minionů</h3>
<table class="wiki-table"><thead><tr><th>Minion</th><th>Cena</th><th>Násobek cen</th><th>Interval Lv 1 → Lv 12</th><th>Vše na max*</th></tr></thead><tbody><tr><td>⛏️ Miner</td><td>10 000 $</td><td>×1,0</td><td>18 s → 8,1 s</td><td>49 326 000 $</td></tr><tr><td>🪨 Cobblestone Miner</td><td>4 000 $</td><td>×0,6</td><td>8 s → 3,6 s</td><td>29 593 600 $</td></tr><tr><td>⚫ Coal Miner</td><td>80 000 $</td><td>×0,9</td><td>16 s → 7,2 s</td><td>44 464 400 $</td></tr><tr><td>🟠 Copper Miner</td><td>100 000 $</td><td>×1,0</td><td>18 s → 8,1 s</td><td>49 416 000 $</td></tr><tr><td>⚪ Iron Miner</td><td>140 000 $</td><td>×1,2</td><td>22 s → 9,9 s</td><td>59 319 200 $</td></tr><tr><td>🟡 Gold Miner</td><td>220 000 $</td><td>×1,4</td><td>26 s → 11,7 s</td><td>69 262 400 $</td></tr><tr><td>🔴 Redstone Miner</td><td>120 000 $</td><td>×1,0</td><td>16 s → 7,2 s</td><td>49 436 000 $</td></tr><tr><td>🔵 Lapis Miner (max 1)</td><td>130 000 $</td><td>×1,1</td><td>18 s → 8,1 s</td><td>54 377 600 $</td></tr><tr><td>💎 Diamond Miner (max 1)</td><td>800 000 $</td><td>×2,2</td><td>45 s → 20,2 s</td><td>109 295 200 $</td></tr><tr><td>💚 Emerald Miner (max 1)</td><td>900 000 $</td><td>×2,4</td><td>50 s → 22,5 s</td><td>119 258 400 $</td></tr><tr><td>🟫 Digger</td><td>8 500 $</td><td>×0,5</td><td>8 s → 3,6 s</td><td>24 666 500 $</td></tr><tr><td>🔥 Nether Miner</td><td>70 000 $</td><td>×2,0</td><td>26 s → 11,7 s</td><td>98 702 000 $</td></tr><tr><td>🐝 Včelař</td><td>15 000 $</td><td>×1,0</td><td>20 s → 9,0 s</td><td>49 331 000 $</td></tr><tr><td>🎣 Fisher</td><td>14 000 $</td><td>×1,2</td><td>24 s → 10,8 s</td><td>59 193 200 $</td></tr><tr><td>🌾 Farmer</td><td>12 000 $</td><td>×1,0</td><td>7 s → 3,1 s</td><td>52 228 000 $</td></tr><tr><td>🌸 Florist</td><td>9 000 $</td><td>×0,9</td><td>7 s → 3,1 s</td><td>44 393 400 $</td></tr><tr><td>🪓 Lumberjack</td><td>10 000 $</td><td>×1,0</td><td>24 s → 10,8 s</td><td>49 326 000 $</td></tr><tr><td>⚔️ Slayer</td><td>20 000 $</td><td>×1,3</td><td>7 s → 3,1 s</td><td>64 130 800 $</td></tr><tr><td>🐄 Breeder</td><td>18 000 $</td><td>×1,4</td><td>14 s → 6,3 s</td><td>69 060 400 $</td></tr><tr><td>🧲 Collector</td><td>15 000 $</td><td>×1,0</td><td>3 s → 1,4 s</td><td>49 331 000 $</td></tr><tr><td>💰 Seller</td><td>20 000 $</td><td>×1,0</td><td>—</td><td>49 213 000 $</td></tr></tbody></table><p style="opacity:.7">* Cena miniona + všechny levely + plný dosah + nejrychlejší prodej.</p><h3>🔍 Detail každého miniona</h3><p>Klikni na miniona – uvidíš dropy a přesné ceny všech vylepšení.</p><details style="margin:10px 0;padding:10px 14px;border:1px solid rgba(192,132,252,.25);border-radius:12px;background:rgba(168,85,247,.05)"><summary style="cursor:pointer;font-weight:800">⛏️ Miner – 10 000 $</summary><p>Univerzální těžař – trochu od všeho, od cobblu po vzácný diamant.</p><p>Cena: <strong>10 000 $</strong> · násobek cen vylepšení <strong>×1,0</strong> · základní interval <strong>18 s</strong> · auto-smelt od Lv 3, kompaktor od Lv 4, auto prodej od Lv 2</p><table class="wiki-table"><thead><tr><th>Drop</th><th>Množství</th><th>Šance</th></tr></thead><tbody><tr><td>Cobblestone</td><td>1–2 ks</td><td>100 %</td></tr><tr><td>Cobbled deepslate</td><td>1–2 ks</td><td>50 %</td></tr><tr><td>Uhlí</td><td>1 ks</td><td>25 %</td></tr><tr><td>Surové železo</td><td>1 ks</td><td>12 %</td></tr><tr><td>Surová měď</td><td>1–2 ks</td><td>10 %</td></tr><tr><td>Surové zlato</td><td>1 ks</td><td>4 %</td></tr><tr><td>Redstone</td><td>1–3 ks</td><td>6 %</td></tr><tr><td>Lapis</td><td>1–3 ks</td><td>5 %</td></tr><tr><td>Diamant</td><td>1 ks</td><td>0,8 %</td></tr><tr><td>Smaragd</td><td>1 ks</td><td>0,4 %</td></tr></tbody></table><h4>Levely</h4><table class="wiki-table"><thead><tr><th>Level</th><th>Interval</th><th>Sklad</th><th>Bonus drop</th><th>Cena</th></tr></thead><tbody><tr><td>Lv 1</td><td>18 0 s</td><td>128</td><td>0 %</td><td>—</td></tr><tr><td>Lv 2</td><td>16 6 s</td><td>256</td><td>0 %</td><td>5 000 $</td></tr><tr><td>Lv 3</td><td>15 3 s</td><td>512</td><td>1 %</td><td>15 000 $</td></tr><tr><td>Lv 4</td><td>14 0 s</td><td>1 024</td><td>2 %</td><td>40 000 $</td></tr><tr><td>Lv 5</td><td>12 8 s</td><td>2 048</td><td>3 %</td><td>100 000 $</td></tr><tr><td>Lv 6</td><td>11 7 s</td><td>3 072</td><td>4 %</td><td>250 000 $</td></tr><tr><td>Lv 7</td><td>10 8 s</td><td>4 096</td><td>5 %</td><td>600 000 $</td></tr><tr><td>Lv 8</td><td>9 9 s</td><td>6 144</td><td>6 %</td><td>1 500 000 $</td></tr><tr><td>Lv 9</td><td>9 4 s</td><td>8 192</td><td>7 %</td><td>3 000 000 $</td></tr><tr><td>Lv 10</td><td>8 8 s</td><td>10 240</td><td>8 %</td><td>6 000 000 $</td></tr><tr><td>Lv 11</td><td>8 5 s</td><td>12 288</td><td>9 %</td><td>12 000 000 $</td></tr><tr><td>Lv 12</td><td>8 1 s</td><td>16 384</td><td>10 %</td><td>25 000 000 $</td></tr></tbody></table><p>Celkem na <strong>Lv 12</strong>: <strong>48 510 000 $</strong>.</p><h4>Dosah</h4><table class="wiki-table"><thead><tr><th>Dosah</th><th>Poloměr</th><th>Cena</th></tr></thead><tbody><tr><td>1</td><td>1 bloků</td><td>—</td></tr><tr><td>2</td><td>2 bloků</td><td>8 000 $</td></tr><tr><td>3</td><td>3 bloků</td><td>25 000 $</td></tr><tr><td>4</td><td>4 bloků</td><td>70 000 $</td></tr><tr><td>5</td><td>5 bloků</td><td>180 000 $</td></tr><tr><td>6</td><td>7 bloků</td><td>400 000 $</td></tr></tbody></table><p>Celkem dosah: <strong>683 000 $</strong>.</p><h4>Rychlost prodeje</h4><table class="wiki-table"><thead><tr><th>Rychlost prodeje</th><th>Nejrychleji</th><th>Cena</th></tr></thead><tbody><tr><td>1</td><td>každých 60 s</td><td>—</td></tr><tr><td>2</td><td>každých 30 s</td><td>3 000 $</td></tr><tr><td>3</td><td>každých 15 s</td><td>10 000 $</td></tr><tr><td>4</td><td>každých 10 s</td><td>30 000 $</td></tr><tr><td>5</td><td>každých 5 s</td><td>80 000 $</td></tr></tbody></table><p>Prestiž: 1. za <strong>50 000 $</strong>, 2. za 100 000 $, 3. za 200 000 $…</p></details><details style="margin:10px 0;padding:10px 14px;border:1px solid rgba(192,132,252,.25);border-radius:12px;background:rgba(168,85,247,.05)"><summary style="cursor:pointer;font-weight:800">🪨 Cobblestone Miner – 4 000 $</summary><p>Nejlevnější a nejrychlejší – kámen ve velkém.</p><p>Cena: <strong>4 000 $</strong> · násobek cen vylepšení <strong>×0,6</strong> · základní interval <strong>8 s</strong> · auto-smelt od Lv 3, auto prodej od Lv 2</p><table class="wiki-table"><thead><tr><th>Drop</th><th>Množství</th><th>Šance</th></tr></thead><tbody><tr><td>Cobblestone</td><td>1–2 ks</td><td>100 %</td></tr><tr><td>Cobbled deepslate</td><td>1–2 ks</td><td>55 %</td></tr><tr><td>Kámen</td><td>1 ks</td><td>15 %</td></tr><tr><td>Deepslate</td><td>1 ks</td><td>10 %</td></tr></tbody></table><h4>Levely</h4><table class="wiki-table"><thead><tr><th>Level</th><th>Interval</th><th>Sklad</th><th>Bonus drop</th><th>Cena</th></tr></thead><tbody><tr><td>Lv 1</td><td>8 0 s</td><td>128</td><td>0 %</td><td>—</td></tr><tr><td>Lv 2</td><td>7 4 s</td><td>256</td><td>0 %</td><td>3 000 $</td></tr><tr><td>Lv 3</td><td>6 8 s</td><td>512</td><td>1 %</td><td>9 000 $</td></tr><tr><td>Lv 4</td><td>6 2 s</td><td>1 024</td><td>2 %</td><td>24 000 $</td></tr><tr><td>Lv 5</td><td>5 7 s</td><td>2 048</td><td>3 %</td><td>60 000 $</td></tr><tr><td>Lv 6</td><td>5 2 s</td><td>3 072</td><td>4 %</td><td>150 000 $</td></tr><tr><td>Lv 7</td><td>4 8 s</td><td>4 096</td><td>5 %</td><td>360 000 $</td></tr><tr><td>Lv 8</td><td>4 4 s</td><td>6 144</td><td>6 %</td><td>900 000 $</td></tr><tr><td>Lv 9</td><td>4 2 s</td><td>8 192</td><td>7 %</td><td>1 800 000 $</td></tr><tr><td>Lv 10</td><td>3 9 s</td><td>10 240</td><td>8 %</td><td>3 600 000 $</td></tr><tr><td>Lv 11</td><td>3 8 s</td><td>12 288</td><td>9 %</td><td>7 200 000 $</td></tr><tr><td>Lv 12</td><td>3 6 s</td><td>16 384</td><td>10 %</td><td>15 000 000 $</td></tr></tbody></table><p>Celkem na <strong>Lv 12</strong>: <strong>29 106 000 $</strong>.</p><h4>Dosah</h4><table class="wiki-table"><thead><tr><th>Dosah</th><th>Poloměr</th><th>Cena</th></tr></thead><tbody><tr><td>1</td><td>1 bloků</td><td>—</td></tr><tr><td>2</td><td>2 bloků</td><td>4 800 $</td></tr><tr><td>3</td><td>3 bloků</td><td>15 000 $</td></tr><tr><td>4</td><td>4 bloků</td><td>42 000 $</td></tr><tr><td>5</td><td>5 bloků</td><td>108 000 $</td></tr><tr><td>6</td><td>7 bloků</td><td>240 000 $</td></tr></tbody></table><p>Celkem dosah: <strong>409 800 $</strong>.</p><h4>Rychlost prodeje</h4><table class="wiki-table"><thead><tr><th>Rychlost prodeje</th><th>Nejrychleji</th><th>Cena</th></tr></thead><tbody><tr><td>1</td><td>každých 60 s</td><td>—</td></tr><tr><td>2</td><td>každých 30 s</td><td>1 800 $</td></tr><tr><td>3</td><td>každých 15 s</td><td>6 000 $</td></tr><tr><td>4</td><td>každých 10 s</td><td>18 000 $</td></tr><tr><td>5</td><td>každých 5 s</td><td>48 000 $</td></tr></tbody></table><p>Prestiž: 1. za <strong>30 000 $</strong>, 2. za 60 000 $, 3. za 120 000 $…</p></details><details style="margin:10px 0;padding:10px 14px;border:1px solid rgba(192,132,252,.25);border-radius:12px;background:rgba(168,85,247,.05)"><summary style="cursor:pointer;font-weight:800">⚫ Coal Miner – 80 000 $</summary><p>Těží jen uhlí.</p><p>Cena: <strong>80 000 $</strong> · násobek cen vylepšení <strong>×0,9</strong> · základní interval <strong>16 s</strong> · kompaktor od Lv 4, auto prodej od Lv 2</p><table class="wiki-table"><thead><tr><th>Drop</th><th>Množství</th><th>Šance</th></tr></thead><tbody><tr><td>Uhlí</td><td>1–2 ks</td><td>100 %</td></tr><tr><td>Blok uhlí</td><td>1 ks</td><td>0,1 %</td></tr></tbody></table><h4>Levely</h4><table class="wiki-table"><thead><tr><th>Level</th><th>Interval</th><th>Sklad</th><th>Bonus drop</th><th>Cena</th></tr></thead><tbody><tr><td>Lv 1</td><td>16 0 s</td><td>128</td><td>0 %</td><td>—</td></tr><tr><td>Lv 2</td><td>14 7 s</td><td>256</td><td>0 %</td><td>4 500 $</td></tr><tr><td>Lv 3</td><td>13 6 s</td><td>512</td><td>1 %</td><td>13 500 $</td></tr><tr><td>Lv 4</td><td>12 5 s</td><td>1 024</td><td>2 %</td><td>36 000 $</td></tr><tr><td>Lv 5</td><td>11 4 s</td><td>2 048</td><td>3 %</td><td>90 000 $</td></tr><tr><td>Lv 6</td><td>10 4 s</td><td>3 072</td><td>4 %</td><td>225 000 $</td></tr><tr><td>Lv 7</td><td>9 6 s</td><td>4 096</td><td>5 %</td><td>540 000 $</td></tr><tr><td>Lv 8</td><td>8 8 s</td><td>6 144</td><td>6 %</td><td>1 350 000 $</td></tr><tr><td>Lv 9</td><td>8 3 s</td><td>8 192</td><td>7 %</td><td>2 700 000 $</td></tr><tr><td>Lv 10</td><td>7 8 s</td><td>10 240</td><td>8 %</td><td>5 400 000 $</td></tr><tr><td>Lv 11</td><td>7 5 s</td><td>12 288</td><td>9 %</td><td>10 800 000 $</td></tr><tr><td>Lv 12</td><td>7 2 s</td><td>16 384</td><td>10 %</td><td>22 500 000 $</td></tr></tbody></table><p>Celkem na <strong>Lv 12</strong>: <strong>43 659 000 $</strong>.</p><h4>Dosah</h4><table class="wiki-table"><thead><tr><th>Dosah</th><th>Poloměr</th><th>Cena</th></tr></thead><tbody><tr><td>1</td><td>1 bloků</td><td>—</td></tr><tr><td>2</td><td>2 bloků</td><td>7 200 $</td></tr><tr><td>3</td><td>3 bloků</td><td>22 500 $</td></tr><tr><td>4</td><td>4 bloků</td><td>63 000 $</td></tr><tr><td>5</td><td>5 bloků</td><td>162 000 $</td></tr><tr><td>6</td><td>7 bloků</td><td>360 000 $</td></tr></tbody></table><p>Celkem dosah: <strong>614 700 $</strong>.</p><h4>Rychlost prodeje</h4><table class="wiki-table"><thead><tr><th>Rychlost prodeje</th><th>Nejrychleji</th><th>Cena</th></tr></thead><tbody><tr><td>1</td><td>každých 60 s</td><td>—</td></tr><tr><td>2</td><td>každých 30 s</td><td>2 700 $</td></tr><tr><td>3</td><td>každých 15 s</td><td>9 000 $</td></tr><tr><td>4</td><td>každých 10 s</td><td>27 000 $</td></tr><tr><td>5</td><td>každých 5 s</td><td>72 000 $</td></tr></tbody></table><p>Prestiž: 1. za <strong>45 000 $</strong>, 2. za 90 000 $, 3. za 180 000 $…</p></details><details style="margin:10px 0;padding:10px 14px;border:1px solid rgba(192,132,252,.25);border-radius:12px;background:rgba(168,85,247,.05)"><summary style="cursor:pointer;font-weight:800">🟠 Copper Miner – 100 000 $</summary><p>Těží surovou měď.</p><p>Cena: <strong>100 000 $</strong> · násobek cen vylepšení <strong>×1,0</strong> · základní interval <strong>18 s</strong> · auto-smelt od Lv 3, kompaktor od Lv 4, auto prodej od Lv 2</p><table class="wiki-table"><thead><tr><th>Drop</th><th>Množství</th><th>Šance</th></tr></thead><tbody><tr><td>Surová měď</td><td>2–3 ks</td><td>100 %</td></tr><tr><td>Blok mědi</td><td>1 ks</td><td>0,1 %</td></tr></tbody></table><h4>Levely</h4><table class="wiki-table"><thead><tr><th>Level</th><th>Interval</th><th>Sklad</th><th>Bonus drop</th><th>Cena</th></tr></thead><tbody><tr><td>Lv 1</td><td>18 0 s</td><td>128</td><td>0 %</td><td>—</td></tr><tr><td>Lv 2</td><td>16 6 s</td><td>256</td><td>0 %</td><td>5 000 $</td></tr><tr><td>Lv 3</td><td>15 3 s</td><td>512</td><td>1 %</td><td>15 000 $</td></tr><tr><td>Lv 4</td><td>14 0 s</td><td>1 024</td><td>2 %</td><td>40 000 $</td></tr><tr><td>Lv 5</td><td>12 8 s</td><td>2 048</td><td>3 %</td><td>100 000 $</td></tr><tr><td>Lv 6</td><td>11 7 s</td><td>3 072</td><td>4 %</td><td>250 000 $</td></tr><tr><td>Lv 7</td><td>10 8 s</td><td>4 096</td><td>5 %</td><td>600 000 $</td></tr><tr><td>Lv 8</td><td>9 9 s</td><td>6 144</td><td>6 %</td><td>1 500 000 $</td></tr><tr><td>Lv 9</td><td>9 4 s</td><td>8 192</td><td>7 %</td><td>3 000 000 $</td></tr><tr><td>Lv 10</td><td>8 8 s</td><td>10 240</td><td>8 %</td><td>6 000 000 $</td></tr><tr><td>Lv 11</td><td>8 5 s</td><td>12 288</td><td>9 %</td><td>12 000 000 $</td></tr><tr><td>Lv 12</td><td>8 1 s</td><td>16 384</td><td>10 %</td><td>25 000 000 $</td></tr></tbody></table><p>Celkem na <strong>Lv 12</strong>: <strong>48 510 000 $</strong>.</p><h4>Dosah</h4><table class="wiki-table"><thead><tr><th>Dosah</th><th>Poloměr</th><th>Cena</th></tr></thead><tbody><tr><td>1</td><td>1 bloků</td><td>—</td></tr><tr><td>2</td><td>2 bloků</td><td>8 000 $</td></tr><tr><td>3</td><td>3 bloků</td><td>25 000 $</td></tr><tr><td>4</td><td>4 bloků</td><td>70 000 $</td></tr><tr><td>5</td><td>5 bloků</td><td>180 000 $</td></tr><tr><td>6</td><td>7 bloků</td><td>400 000 $</td></tr></tbody></table><p>Celkem dosah: <strong>683 000 $</strong>.</p><h4>Rychlost prodeje</h4><table class="wiki-table"><thead><tr><th>Rychlost prodeje</th><th>Nejrychleji</th><th>Cena</th></tr></thead><tbody><tr><td>1</td><td>každých 60 s</td><td>—</td></tr><tr><td>2</td><td>každých 30 s</td><td>3 000 $</td></tr><tr><td>3</td><td>každých 15 s</td><td>10 000 $</td></tr><tr><td>4</td><td>každých 10 s</td><td>30 000 $</td></tr><tr><td>5</td><td>každých 5 s</td><td>80 000 $</td></tr></tbody></table><p>Prestiž: 1. za <strong>50 000 $</strong>, 2. za 100 000 $, 3. za 200 000 $…</p></details><details style="margin:10px 0;padding:10px 14px;border:1px solid rgba(192,132,252,.25);border-radius:12px;background:rgba(168,85,247,.05)"><summary style="cursor:pointer;font-weight:800">⚪ Iron Miner – 140 000 $</summary><p>Těží surové železo.</p><p>Cena: <strong>140 000 $</strong> · násobek cen vylepšení <strong>×1,2</strong> · základní interval <strong>22 s</strong> · auto-smelt od Lv 3, kompaktor od Lv 4, auto prodej od Lv 2</p><table class="wiki-table"><thead><tr><th>Drop</th><th>Množství</th><th>Šance</th></tr></thead><tbody><tr><td>Surové železo</td><td>1–2 ks</td><td>100 %</td></tr><tr><td>Blok železa</td><td>1 ks</td><td>0,1 %</td></tr></tbody></table><h4>Levely</h4><table class="wiki-table"><thead><tr><th>Level</th><th>Interval</th><th>Sklad</th><th>Bonus drop</th><th>Cena</th></tr></thead><tbody><tr><td>Lv 1</td><td>22 0 s</td><td>128</td><td>0 %</td><td>—</td></tr><tr><td>Lv 2</td><td>20 2 s</td><td>256</td><td>0 %</td><td>6 000 $</td></tr><tr><td>Lv 3</td><td>18 7 s</td><td>512</td><td>1 %</td><td>18 000 $</td></tr><tr><td>Lv 4</td><td>17 2 s</td><td>1 024</td><td>2 %</td><td>48 000 $</td></tr><tr><td>Lv 5</td><td>15 6 s</td><td>2 048</td><td>3 %</td><td>120 000 $</td></tr><tr><td>Lv 6</td><td>14 3 s</td><td>3 072</td><td>4 %</td><td>300 000 $</td></tr><tr><td>Lv 7</td><td>13 2 s</td><td>4 096</td><td>5 %</td><td>720 000 $</td></tr><tr><td>Lv 8</td><td>12 1 s</td><td>6 144</td><td>6 %</td><td>1 800 000 $</td></tr><tr><td>Lv 9</td><td>11 4 s</td><td>8 192</td><td>7 %</td><td>3 600 000 $</td></tr><tr><td>Lv 10</td><td>10 8 s</td><td>10 240</td><td>8 %</td><td>7 200 000 $</td></tr><tr><td>Lv 11</td><td>10 3 s</td><td>12 288</td><td>9 %</td><td>14 400 000 $</td></tr><tr><td>Lv 12</td><td>9 9 s</td><td>16 384</td><td>10 %</td><td>30 000 000 $</td></tr></tbody></table><p>Celkem na <strong>Lv 12</strong>: <strong>58 212 000 $</strong>.</p><h4>Dosah</h4><table class="wiki-table"><thead><tr><th>Dosah</th><th>Poloměr</th><th>Cena</th></tr></thead><tbody><tr><td>1</td><td>1 bloků</td><td>—</td></tr><tr><td>2</td><td>2 bloků</td><td>9 600 $</td></tr><tr><td>3</td><td>3 bloků</td><td>30 000 $</td></tr><tr><td>4</td><td>4 bloků</td><td>84 000 $</td></tr><tr><td>5</td><td>5 bloků</td><td>216 000 $</td></tr><tr><td>6</td><td>7 bloků</td><td>480 000 $</td></tr></tbody></table><p>Celkem dosah: <strong>819 600 $</strong>.</p><h4>Rychlost prodeje</h4><table class="wiki-table"><thead><tr><th>Rychlost prodeje</th><th>Nejrychleji</th><th>Cena</th></tr></thead><tbody><tr><td>1</td><td>každých 60 s</td><td>—</td></tr><tr><td>2</td><td>každých 30 s</td><td>3 600 $</td></tr><tr><td>3</td><td>každých 15 s</td><td>12 000 $</td></tr><tr><td>4</td><td>každých 10 s</td><td>36 000 $</td></tr><tr><td>5</td><td>každých 5 s</td><td>96 000 $</td></tr></tbody></table><p>Prestiž: 1. za <strong>60 000 $</strong>, 2. za 120 000 $, 3. za 240 000 $…</p></details><details style="margin:10px 0;padding:10px 14px;border:1px solid rgba(192,132,252,.25);border-radius:12px;background:rgba(168,85,247,.05)"><summary style="cursor:pointer;font-weight:800">🟡 Gold Miner – 220 000 $</summary><p>Těží surové zlato.</p><p>Cena: <strong>220 000 $</strong> · násobek cen vylepšení <strong>×1,4</strong> · základní interval <strong>26 s</strong> · auto-smelt od Lv 3, kompaktor od Lv 4, auto prodej od Lv 2</p><table class="wiki-table"><thead><tr><th>Drop</th><th>Množství</th><th>Šance</th></tr></thead><tbody><tr><td>Surové zlato</td><td>1 ks</td><td>80 %</td></tr><tr><td>Zlatý nuget</td><td>2–4 ks</td><td>15 %</td></tr><tr><td>Blok zlata</td><td>1 ks</td><td>0,1 %</td></tr></tbody></table><h4>Levely</h4><table class="wiki-table"><thead><tr><th>Level</th><th>Interval</th><th>Sklad</th><th>Bonus drop</th><th>Cena</th></tr></thead><tbody><tr><td>Lv 1</td><td>26 0 s</td><td>128</td><td>0 %</td><td>—</td></tr><tr><td>Lv 2</td><td>23 9 s</td><td>256</td><td>0 %</td><td>7 000 $</td></tr><tr><td>Lv 3</td><td>22 1 s</td><td>512</td><td>1 %</td><td>21 000 $</td></tr><tr><td>Lv 4</td><td>20 3 s</td><td>1 024</td><td>2 %</td><td>56 000 $</td></tr><tr><td>Lv 5</td><td>18 5 s</td><td>2 048</td><td>3 %</td><td>140 000 $</td></tr><tr><td>Lv 6</td><td>16 9 s</td><td>3 072</td><td>4 %</td><td>350 000 $</td></tr><tr><td>Lv 7</td><td>15 6 s</td><td>4 096</td><td>5 %</td><td>840 000 $</td></tr><tr><td>Lv 8</td><td>14 3 s</td><td>6 144</td><td>6 %</td><td>2 100 000 $</td></tr><tr><td>Lv 9</td><td>13 5 s</td><td>8 192</td><td>7 %</td><td>4 200 000 $</td></tr><tr><td>Lv 10</td><td>12 7 s</td><td>10 240</td><td>8 %</td><td>8 400 000 $</td></tr><tr><td>Lv 11</td><td>12 2 s</td><td>12 288</td><td>9 %</td><td>16 800 000 $</td></tr><tr><td>Lv 12</td><td>11 7 s</td><td>16 384</td><td>10 %</td><td>35 000 000 $</td></tr></tbody></table><p>Celkem na <strong>Lv 12</strong>: <strong>67 914 000 $</strong>.</p><h4>Dosah</h4><table class="wiki-table"><thead><tr><th>Dosah</th><th>Poloměr</th><th>Cena</th></tr></thead><tbody><tr><td>1</td><td>1 bloků</td><td>—</td></tr><tr><td>2</td><td>2 bloků</td><td>11 200 $</td></tr><tr><td>3</td><td>3 bloků</td><td>35 000 $</td></tr><tr><td>4</td><td>4 bloků</td><td>98 000 $</td></tr><tr><td>5</td><td>5 bloků</td><td>252 000 $</td></tr><tr><td>6</td><td>7 bloků</td><td>560 000 $</td></tr></tbody></table><p>Celkem dosah: <strong>956 200 $</strong>.</p><h4>Rychlost prodeje</h4><table class="wiki-table"><thead><tr><th>Rychlost prodeje</th><th>Nejrychleji</th><th>Cena</th></tr></thead><tbody><tr><td>1</td><td>každých 60 s</td><td>—</td></tr><tr><td>2</td><td>každých 30 s</td><td>4 200 $</td></tr><tr><td>3</td><td>každých 15 s</td><td>14 000 $</td></tr><tr><td>4</td><td>každých 10 s</td><td>42 000 $</td></tr><tr><td>5</td><td>každých 5 s</td><td>112 000 $</td></tr></tbody></table><p>Prestiž: 1. za <strong>70 000 $</strong>, 2. za 140 000 $, 3. za 280 000 $…</p></details><details style="margin:10px 0;padding:10px 14px;border:1px solid rgba(192,132,252,.25);border-radius:12px;background:rgba(168,85,247,.05)"><summary style="cursor:pointer;font-weight:800">🔴 Redstone Miner – 120 000 $</summary><p>Těží redstone.</p><p>Cena: <strong>120 000 $</strong> · násobek cen vylepšení <strong>×1,0</strong> · základní interval <strong>16 s</strong> · kompaktor od Lv 4, auto prodej od Lv 2</p><table class="wiki-table"><thead><tr><th>Drop</th><th>Množství</th><th>Šance</th></tr></thead><tbody><tr><td>Redstone</td><td>2–4 ks</td><td>100 %</td></tr><tr><td>Blok redstonu</td><td>1 ks</td><td>0,1 %</td></tr></tbody></table><h4>Levely</h4><table class="wiki-table"><thead><tr><th>Level</th><th>Interval</th><th>Sklad</th><th>Bonus drop</th><th>Cena</th></tr></thead><tbody><tr><td>Lv 1</td><td>16 0 s</td><td>128</td><td>0 %</td><td>—</td></tr><tr><td>Lv 2</td><td>14 7 s</td><td>256</td><td>0 %</td><td>5 000 $</td></tr><tr><td>Lv 3</td><td>13 6 s</td><td>512</td><td>1 %</td><td>15 000 $</td></tr><tr><td>Lv 4</td><td>12 5 s</td><td>1 024</td><td>2 %</td><td>40 000 $</td></tr><tr><td>Lv 5</td><td>11 4 s</td><td>2 048</td><td>3 %</td><td>100 000 $</td></tr><tr><td>Lv 6</td><td>10 4 s</td><td>3 072</td><td>4 %</td><td>250 000 $</td></tr><tr><td>Lv 7</td><td>9 6 s</td><td>4 096</td><td>5 %</td><td>600 000 $</td></tr><tr><td>Lv 8</td><td>8 8 s</td><td>6 144</td><td>6 %</td><td>1 500 000 $</td></tr><tr><td>Lv 9</td><td>8 3 s</td><td>8 192</td><td>7 %</td><td>3 000 000 $</td></tr><tr><td>Lv 10</td><td>7 8 s</td><td>10 240</td><td>8 %</td><td>6 000 000 $</td></tr><tr><td>Lv 11</td><td>7 5 s</td><td>12 288</td><td>9 %</td><td>12 000 000 $</td></tr><tr><td>Lv 12</td><td>7 2 s</td><td>16 384</td><td>10 %</td><td>25 000 000 $</td></tr></tbody></table><p>Celkem na <strong>Lv 12</strong>: <strong>48 510 000 $</strong>.</p><h4>Dosah</h4><table class="wiki-table"><thead><tr><th>Dosah</th><th>Poloměr</th><th>Cena</th></tr></thead><tbody><tr><td>1</td><td>1 bloků</td><td>—</td></tr><tr><td>2</td><td>2 bloků</td><td>8 000 $</td></tr><tr><td>3</td><td>3 bloků</td><td>25 000 $</td></tr><tr><td>4</td><td>4 bloků</td><td>70 000 $</td></tr><tr><td>5</td><td>5 bloků</td><td>180 000 $</td></tr><tr><td>6</td><td>7 bloků</td><td>400 000 $</td></tr></tbody></table><p>Celkem dosah: <strong>683 000 $</strong>.</p><h4>Rychlost prodeje</h4><table class="wiki-table"><thead><tr><th>Rychlost prodeje</th><th>Nejrychleji</th><th>Cena</th></tr></thead><tbody><tr><td>1</td><td>každých 60 s</td><td>—</td></tr><tr><td>2</td><td>každých 30 s</td><td>3 000 $</td></tr><tr><td>3</td><td>každých 15 s</td><td>10 000 $</td></tr><tr><td>4</td><td>každých 10 s</td><td>30 000 $</td></tr><tr><td>5</td><td>každých 5 s</td><td>80 000 $</td></tr></tbody></table><p>Prestiž: 1. za <strong>50 000 $</strong>, 2. za 100 000 $, 3. za 200 000 $…</p></details><details style="margin:10px 0;padding:10px 14px;border:1px solid rgba(192,132,252,.25);border-radius:12px;background:rgba(168,85,247,.05)"><summary style="cursor:pointer;font-weight:800">🔵 Lapis Miner – 130 000 $</summary><p>Těží lapis.</p><p>Cena: <strong>130 000 $</strong> · násobek cen vylepšení <strong>×1,1</strong> · základní interval <strong>18 s</strong> · <strong>max. 1 na hráče</strong> · kompaktor od Lv 4, auto prodej od Lv 2</p><table class="wiki-table"><thead><tr><th>Drop</th><th>Množství</th><th>Šance</th></tr></thead><tbody><tr><td>Lapis</td><td>2–4 ks</td><td>100 %</td></tr><tr><td>Blok lapisu</td><td>1 ks</td><td>0,1 %</td></tr></tbody></table><h4>Levely</h4><table class="wiki-table"><thead><tr><th>Level</th><th>Interval</th><th>Sklad</th><th>Bonus drop</th><th>Cena</th></tr></thead><tbody><tr><td>Lv 1</td><td>18 0 s</td><td>128</td><td>0 %</td><td>—</td></tr><tr><td>Lv 2</td><td>16 6 s</td><td>256</td><td>0 %</td><td>5 500 $</td></tr><tr><td>Lv 3</td><td>15 3 s</td><td>512</td><td>1 %</td><td>16 500 $</td></tr><tr><td>Lv 4</td><td>14 0 s</td><td>1 024</td><td>2 %</td><td>44 000 $</td></tr><tr><td>Lv 5</td><td>12 8 s</td><td>2 048</td><td>3 %</td><td>110 000 $</td></tr><tr><td>Lv 6</td><td>11 7 s</td><td>3 072</td><td>4 %</td><td>275 000 $</td></tr><tr><td>Lv 7</td><td>10 8 s</td><td>4 096</td><td>5 %</td><td>660 000 $</td></tr><tr><td>Lv 8</td><td>9 9 s</td><td>6 144</td><td>6 %</td><td>1 650 000 $</td></tr><tr><td>Lv 9</td><td>9 4 s</td><td>8 192</td><td>7 %</td><td>3 300 000 $</td></tr><tr><td>Lv 10</td><td>8 8 s</td><td>10 240</td><td>8 %</td><td>6 600 000 $</td></tr><tr><td>Lv 11</td><td>8 5 s</td><td>12 288</td><td>9 %</td><td>13 200 000 $</td></tr><tr><td>Lv 12</td><td>8 1 s</td><td>16 384</td><td>10 %</td><td>27 500 000 $</td></tr></tbody></table><p>Celkem na <strong>Lv 12</strong>: <strong>53 361 000 $</strong>.</p><h4>Dosah</h4><table class="wiki-table"><thead><tr><th>Dosah</th><th>Poloměr</th><th>Cena</th></tr></thead><tbody><tr><td>1</td><td>1 bloků</td><td>—</td></tr><tr><td>2</td><td>2 bloků</td><td>8 800 $</td></tr><tr><td>3</td><td>3 bloků</td><td>27 500 $</td></tr><tr><td>4</td><td>4 bloků</td><td>77 000 $</td></tr><tr><td>5</td><td>5 bloků</td><td>198 000 $</td></tr><tr><td>6</td><td>7 bloků</td><td>440 000 $</td></tr></tbody></table><p>Celkem dosah: <strong>751 300 $</strong>.</p><h4>Rychlost prodeje</h4><table class="wiki-table"><thead><tr><th>Rychlost prodeje</th><th>Nejrychleji</th><th>Cena</th></tr></thead><tbody><tr><td>1</td><td>každých 60 s</td><td>—</td></tr><tr><td>2</td><td>každých 30 s</td><td>3 300 $</td></tr><tr><td>3</td><td>každých 15 s</td><td>11 000 $</td></tr><tr><td>4</td><td>každých 10 s</td><td>33 000 $</td></tr><tr><td>5</td><td>každých 5 s</td><td>88 000 $</td></tr></tbody></table><p>Prestiž: 1. za <strong>55 000 $</strong>, 2. za 110 000 $, 3. za 220 000 $…</p></details><details style="margin:10px 0;padding:10px 14px;border:1px solid rgba(192,132,252,.25);border-radius:12px;background:rgba(168,85,247,.05)"><summary style="cursor:pointer;font-weight:800">💎 Diamond Miner – 800 000 $</summary><p>Těží diamanty – pomalý, ale cenný.</p><p>Cena: <strong>800 000 $</strong> · násobek cen vylepšení <strong>×2,2</strong> · základní interval <strong>45 s</strong> · <strong>max. 1 na hráče</strong> · kompaktor od Lv 4, auto prodej od Lv 2</p><table class="wiki-table"><thead><tr><th>Drop</th><th>Množství</th><th>Šance</th></tr></thead><tbody><tr><td>Diamant</td><td>1 ks</td><td>35 %</td></tr><tr><td>Blok diamantu</td><td>1 ks</td><td>0,02 %</td></tr></tbody></table><h4>Levely</h4><table class="wiki-table"><thead><tr><th>Level</th><th>Interval</th><th>Sklad</th><th>Bonus drop</th><th>Cena</th></tr></thead><tbody><tr><td>Lv 1</td><td>45 0 s</td><td>128</td><td>0 %</td><td>—</td></tr><tr><td>Lv 2</td><td>41 4 s</td><td>256</td><td>0 %</td><td>11 000 $</td></tr><tr><td>Lv 3</td><td>38 2 s</td><td>512</td><td>1 %</td><td>33 000 $</td></tr><tr><td>Lv 4</td><td>35 1 s</td><td>1 024</td><td>2 %</td><td>88 000 $</td></tr><tr><td>Lv 5</td><td>31 9 s</td><td>2 048</td><td>3 %</td><td>220 000 $</td></tr><tr><td>Lv 6</td><td>29 2 s</td><td>3 072</td><td>4 %</td><td>550 000 $</td></tr><tr><td>Lv 7</td><td>27 0 s</td><td>4 096</td><td>5 %</td><td>1 320 000 $</td></tr><tr><td>Lv 8</td><td>24 8 s</td><td>6 144</td><td>6 %</td><td>3 300 000 $</td></tr><tr><td>Lv 9</td><td>23 4 s</td><td>8 192</td><td>7 %</td><td>6 600 000 $</td></tr><tr><td>Lv 10</td><td>22 1 s</td><td>10 240</td><td>8 %</td><td>13 200 000 $</td></tr><tr><td>Lv 11</td><td>21 1 s</td><td>12 288</td><td>9 %</td><td>26 400 000 $</td></tr><tr><td>Lv 12</td><td>20 2 s</td><td>16 384</td><td>10 %</td><td>55 000 000 $</td></tr></tbody></table><p>Celkem na <strong>Lv 12</strong>: <strong>106 722 000 $</strong>.</p><h4>Dosah</h4><table class="wiki-table"><thead><tr><th>Dosah</th><th>Poloměr</th><th>Cena</th></tr></thead><tbody><tr><td>1</td><td>1 bloků</td><td>—</td></tr><tr><td>2</td><td>2 bloků</td><td>17 600 $</td></tr><tr><td>3</td><td>3 bloků</td><td>55 000 $</td></tr><tr><td>4</td><td>4 bloků</td><td>154 000 $</td></tr><tr><td>5</td><td>5 bloků</td><td>396 000 $</td></tr><tr><td>6</td><td>7 bloků</td><td>880 000 $</td></tr></tbody></table><p>Celkem dosah: <strong>1 502 600 $</strong>.</p><h4>Rychlost prodeje</h4><table class="wiki-table"><thead><tr><th>Rychlost prodeje</th><th>Nejrychleji</th><th>Cena</th></tr></thead><tbody><tr><td>1</td><td>každých 60 s</td><td>—</td></tr><tr><td>2</td><td>každých 30 s</td><td>6 600 $</td></tr><tr><td>3</td><td>každých 15 s</td><td>22 000 $</td></tr><tr><td>4</td><td>každých 10 s</td><td>66 000 $</td></tr><tr><td>5</td><td>každých 5 s</td><td>176 000 $</td></tr></tbody></table><p>Prestiž: 1. za <strong>110 000 $</strong>, 2. za 220 000 $, 3. za 440 000 $…</p></details><details style="margin:10px 0;padding:10px 14px;border:1px solid rgba(192,132,252,.25);border-radius:12px;background:rgba(168,85,247,.05)"><summary style="cursor:pointer;font-weight:800">💚 Emerald Miner – 900 000 $</summary><p>Těží smaragdy – nejdražší minion.</p><p>Cena: <strong>900 000 $</strong> · násobek cen vylepšení <strong>×2,4</strong> · základní interval <strong>50 s</strong> · <strong>max. 1 na hráče</strong> · kompaktor od Lv 4, auto prodej od Lv 2</p><table class="wiki-table"><thead><tr><th>Drop</th><th>Množství</th><th>Šance</th></tr></thead><tbody><tr><td>Smaragd</td><td>1 ks</td><td>30 %</td></tr><tr><td>Blok smaragdu</td><td>1 ks</td><td>0,02 %</td></tr></tbody></table><h4>Levely</h4><table class="wiki-table"><thead><tr><th>Level</th><th>Interval</th><th>Sklad</th><th>Bonus drop</th><th>Cena</th></tr></thead><tbody><tr><td>Lv 1</td><td>50 0 s</td><td>128</td><td>0 %</td><td>—</td></tr><tr><td>Lv 2</td><td>46 0 s</td><td>256</td><td>0 %</td><td>12 000 $</td></tr><tr><td>Lv 3</td><td>42 5 s</td><td>512</td><td>1 %</td><td>36 000 $</td></tr><tr><td>Lv 4</td><td>39 0 s</td><td>1 024</td><td>2 %</td><td>96 000 $</td></tr><tr><td>Lv 5</td><td>35 5 s</td><td>2 048</td><td>3 %</td><td>240 000 $</td></tr><tr><td>Lv 6</td><td>32 5 s</td><td>3 072</td><td>4 %</td><td>600 000 $</td></tr><tr><td>Lv 7</td><td>30 0 s</td><td>4 096</td><td>5 %</td><td>1 440 000 $</td></tr><tr><td>Lv 8</td><td>27 5 s</td><td>6 144</td><td>6 %</td><td>3 600 000 $</td></tr><tr><td>Lv 9</td><td>26 0 s</td><td>8 192</td><td>7 %</td><td>7 200 000 $</td></tr><tr><td>Lv 10</td><td>24 5 s</td><td>10 240</td><td>8 %</td><td>14 400 000 $</td></tr><tr><td>Lv 11</td><td>23 5 s</td><td>12 288</td><td>9 %</td><td>28 800 000 $</td></tr><tr><td>Lv 12</td><td>22 5 s</td><td>16 384</td><td>10 %</td><td>60 000 000 $</td></tr></tbody></table><p>Celkem na <strong>Lv 12</strong>: <strong>116 424 000 $</strong>.</p><h4>Dosah</h4><table class="wiki-table"><thead><tr><th>Dosah</th><th>Poloměr</th><th>Cena</th></tr></thead><tbody><tr><td>1</td><td>1 bloků</td><td>—</td></tr><tr><td>2</td><td>2 bloků</td><td>19 200 $</td></tr><tr><td>3</td><td>3 bloků</td><td>60 000 $</td></tr><tr><td>4</td><td>4 bloků</td><td>168 000 $</td></tr><tr><td>5</td><td>5 bloků</td><td>432 000 $</td></tr><tr><td>6</td><td>7 bloků</td><td>960 000 $</td></tr></tbody></table><p>Celkem dosah: <strong>1 639 200 $</strong>.</p><h4>Rychlost prodeje</h4><table class="wiki-table"><thead><tr><th>Rychlost prodeje</th><th>Nejrychleji</th><th>Cena</th></tr></thead><tbody><tr><td>1</td><td>každých 60 s</td><td>—</td></tr><tr><td>2</td><td>každých 30 s</td><td>7 200 $</td></tr><tr><td>3</td><td>každých 15 s</td><td>24 000 $</td></tr><tr><td>4</td><td>každých 10 s</td><td>72 000 $</td></tr><tr><td>5</td><td>každých 5 s</td><td>192 000 $</td></tr></tbody></table><p>Prestiž: 1. za <strong>120 000 $</strong>, 2. za 240 000 $, 3. za 480 000 $…</p></details><details style="margin:10px 0;padding:10px 14px;border:1px solid rgba(192,132,252,.25);border-radius:12px;background:rgba(168,85,247,.05)"><summary style="cursor:pointer;font-weight:800">🟫 Digger – 8 500 $</summary><p>Kope hlínu, písek, štěrk, jíl a další.</p><p>Cena: <strong>8 500 $</strong> · násobek cen vylepšení <strong>×0,5</strong> · základní interval <strong>8 s</strong> · auto-smelt od Lv 3, kompaktor od Lv 4, auto prodej od Lv 2</p><table class="wiki-table"><thead><tr><th>Drop</th><th>Množství</th><th>Šance</th></tr></thead><tbody><tr><td>Hlína</td><td>2–4 ks</td><td>100 %</td></tr><tr><td>Písek</td><td>1–3 ks</td><td>50 %</td></tr><tr><td>Štěrk</td><td>1–3 ks</td><td>50 %</td></tr><tr><td>Jíl</td><td>1–2 ks</td><td>25 %</td></tr><tr><td>Pazourek</td><td>1 ks</td><td>15 %</td></tr><tr><td>Sníh</td><td>1–2 ks</td><td>20 %</td></tr><tr><td>Bahno</td><td>1–2 ks</td><td>25 %</td></tr></tbody></table><h4>Levely</h4><table class="wiki-table"><thead><tr><th>Level</th><th>Interval</th><th>Sklad</th><th>Bonus drop</th><th>Cena</th></tr></thead><tbody><tr><td>Lv 1</td><td>8 0 s</td><td>128</td><td>0 %</td><td>—</td></tr><tr><td>Lv 2</td><td>7 4 s</td><td>256</td><td>0 %</td><td>2 500 $</td></tr><tr><td>Lv 3</td><td>6 8 s</td><td>512</td><td>1 %</td><td>7 500 $</td></tr><tr><td>Lv 4</td><td>6 2 s</td><td>1 024</td><td>2 %</td><td>20 000 $</td></tr><tr><td>Lv 5</td><td>5 7 s</td><td>2 048</td><td>3 %</td><td>50 000 $</td></tr><tr><td>Lv 6</td><td>5 2 s</td><td>3 072</td><td>4 %</td><td>125 000 $</td></tr><tr><td>Lv 7</td><td>4 8 s</td><td>4 096</td><td>5 %</td><td>300 000 $</td></tr><tr><td>Lv 8</td><td>4 4 s</td><td>6 144</td><td>6 %</td><td>750 000 $</td></tr><tr><td>Lv 9</td><td>4 2 s</td><td>8 192</td><td>7 %</td><td>1 500 000 $</td></tr><tr><td>Lv 10</td><td>3 9 s</td><td>10 240</td><td>8 %</td><td>3 000 000 $</td></tr><tr><td>Lv 11</td><td>3 8 s</td><td>12 288</td><td>9 %</td><td>6 000 000 $</td></tr><tr><td>Lv 12</td><td>3 6 s</td><td>16 384</td><td>10 %</td><td>12 500 000 $</td></tr></tbody></table><p>Celkem na <strong>Lv 12</strong>: <strong>24 255 000 $</strong>.</p><h4>Dosah</h4><table class="wiki-table"><thead><tr><th>Dosah</th><th>Poloměr</th><th>Cena</th></tr></thead><tbody><tr><td>1</td><td>1 bloků</td><td>—</td></tr><tr><td>2</td><td>2 bloků</td><td>4 000 $</td></tr><tr><td>3</td><td>3 bloků</td><td>12 500 $</td></tr><tr><td>4</td><td>4 bloků</td><td>35 000 $</td></tr><tr><td>5</td><td>5 bloků</td><td>90 000 $</td></tr><tr><td>6</td><td>7 bloků</td><td>200 000 $</td></tr></tbody></table><p>Celkem dosah: <strong>341 500 $</strong>.</p><h4>Rychlost prodeje</h4><table class="wiki-table"><thead><tr><th>Rychlost prodeje</th><th>Nejrychleji</th><th>Cena</th></tr></thead><tbody><tr><td>1</td><td>každých 60 s</td><td>—</td></tr><tr><td>2</td><td>každých 30 s</td><td>1 500 $</td></tr><tr><td>3</td><td>každých 15 s</td><td>5 000 $</td></tr><tr><td>4</td><td>každých 10 s</td><td>15 000 $</td></tr><tr><td>5</td><td>každých 5 s</td><td>40 000 $</td></tr></tbody></table><p>Prestiž: 1. za <strong>25 000 $</strong>, 2. za 50 000 $, 3. za 100 000 $…</p></details><details style="margin:10px 0;padding:10px 14px;border:1px solid rgba(192,132,252,.25);border-radius:12px;background:rgba(168,85,247,.05)"><summary style="cursor:pointer;font-weight:800">🔥 Nether Miner – 70 000 $</summary><p>Těží suroviny z Netheru, vzácně i ancient debris.</p><p>Cena: <strong>70 000 $</strong> · násobek cen vylepšení <strong>×2,0</strong> · základní interval <strong>26 s</strong> · auto-smelt od Lv 3, kompaktor od Lv 4, auto prodej od Lv 2</p><table class="wiki-table"><thead><tr><th>Drop</th><th>Množství</th><th>Šance</th></tr></thead><tbody><tr><td>Netherrack</td><td>2–4 ks</td><td>100 %</td></tr><tr><td>Blackstone</td><td>2–4 ks</td><td>60 %</td></tr><tr><td>Bazalt</td><td>1–3 ks</td><td>35 %</td></tr><tr><td>Quartz</td><td>1–2 ks</td><td>40 %</td></tr><tr><td>Glowstone prach</td><td>1–3 ks</td><td>20 %</td></tr><tr><td>Soul sand</td><td>1–2 ks</td><td>20 %</td></tr><tr><td>Soul soil</td><td>1–2 ks</td><td>15 %</td></tr><tr><td>Kostní blok</td><td>1–3 ks</td><td>35 %</td></tr><tr><td>Magma</td><td>1–2 ks</td><td>15 %</td></tr><tr><td>Nether wart</td><td>1–2 ks</td><td>15 %</td></tr><tr><td>Zlatý nuget</td><td>2–5 ks</td><td>25 %</td></tr><tr><td>Ancient debris</td><td>1 ks</td><td>0,1 %</td></tr></tbody></table><h4>Levely</h4><table class="wiki-table"><thead><tr><th>Level</th><th>Interval</th><th>Sklad</th><th>Bonus drop</th><th>Cena</th></tr></thead><tbody><tr><td>Lv 1</td><td>26 0 s</td><td>128</td><td>0 %</td><td>—</td></tr><tr><td>Lv 2</td><td>23 9 s</td><td>256</td><td>0 %</td><td>10 000 $</td></tr><tr><td>Lv 3</td><td>22 1 s</td><td>512</td><td>1 %</td><td>30 000 $</td></tr><tr><td>Lv 4</td><td>20 3 s</td><td>1 024</td><td>2 %</td><td>80 000 $</td></tr><tr><td>Lv 5</td><td>18 5 s</td><td>2 048</td><td>3 %</td><td>200 000 $</td></tr><tr><td>Lv 6</td><td>16 9 s</td><td>3 072</td><td>4 %</td><td>500 000 $</td></tr><tr><td>Lv 7</td><td>15 6 s</td><td>4 096</td><td>5 %</td><td>1 200 000 $</td></tr><tr><td>Lv 8</td><td>14 3 s</td><td>6 144</td><td>6 %</td><td>3 000 000 $</td></tr><tr><td>Lv 9</td><td>13 5 s</td><td>8 192</td><td>7 %</td><td>6 000 000 $</td></tr><tr><td>Lv 10</td><td>12 7 s</td><td>10 240</td><td>8 %</td><td>12 000 000 $</td></tr><tr><td>Lv 11</td><td>12 2 s</td><td>12 288</td><td>9 %</td><td>24 000 000 $</td></tr><tr><td>Lv 12</td><td>11 7 s</td><td>16 384</td><td>10 %</td><td>50 000 000 $</td></tr></tbody></table><p>Celkem na <strong>Lv 12</strong>: <strong>97 020 000 $</strong>.</p><h4>Dosah</h4><table class="wiki-table"><thead><tr><th>Dosah</th><th>Poloměr</th><th>Cena</th></tr></thead><tbody><tr><td>1</td><td>1 bloků</td><td>—</td></tr><tr><td>2</td><td>2 bloků</td><td>16 000 $</td></tr><tr><td>3</td><td>3 bloků</td><td>50 000 $</td></tr><tr><td>4</td><td>4 bloků</td><td>140 000 $</td></tr><tr><td>5</td><td>5 bloků</td><td>360 000 $</td></tr><tr><td>6</td><td>7 bloků</td><td>800 000 $</td></tr></tbody></table><p>Celkem dosah: <strong>1 366 000 $</strong>.</p><h4>Rychlost prodeje</h4><table class="wiki-table"><thead><tr><th>Rychlost prodeje</th><th>Nejrychleji</th><th>Cena</th></tr></thead><tbody><tr><td>1</td><td>každých 60 s</td><td>—</td></tr><tr><td>2</td><td>každých 30 s</td><td>6 000 $</td></tr><tr><td>3</td><td>každých 15 s</td><td>20 000 $</td></tr><tr><td>4</td><td>každých 10 s</td><td>60 000 $</td></tr><tr><td>5</td><td>každých 5 s</td><td>160 000 $</td></tr></tbody></table><p>Prestiž: 1. za <strong>100 000 $</strong>, 2. za 200 000 $, 3. za 400 000 $…</p></details><details style="margin:10px 0;padding:10px 14px;border:1px solid rgba(192,132,252,.25);border-radius:12px;background:rgba(168,85,247,.05)"><summary style="cursor:pointer;font-weight:800">🐝 Včelař – 15 000 $</summary><p>Sbírá med a plástve – úly nepotřebuje, pracuje jako generátor.</p><p>Cena: <strong>15 000 $</strong> · násobek cen vylepšení <strong>×1,0</strong> · základní interval <strong>20 s</strong> · kompaktor od Lv 4, auto prodej od Lv 2</p><table class="wiki-table"><thead><tr><th>Drop</th><th>Množství</th><th>Šance</th></tr></thead><tbody><tr><td>Lahev medu</td><td>1 ks</td><td>100 %</td></tr><tr><td>Plástev</td><td>1–2 ks</td><td>60 %</td></tr><tr><td>Blok medu</td><td>1 ks</td><td>5 %</td></tr><tr><td>Včelí hnízdo</td><td>1 ks</td><td>0,05 %</td></tr></tbody></table><h4>Levely</h4><table class="wiki-table"><thead><tr><th>Level</th><th>Interval</th><th>Sklad</th><th>Bonus drop</th><th>Cena</th></tr></thead><tbody><tr><td>Lv 1</td><td>20 0 s</td><td>128</td><td>0 %</td><td>—</td></tr><tr><td>Lv 2</td><td>18 4 s</td><td>256</td><td>0 %</td><td>5 000 $</td></tr><tr><td>Lv 3</td><td>17 0 s</td><td>512</td><td>1 %</td><td>15 000 $</td></tr><tr><td>Lv 4</td><td>15 6 s</td><td>1 024</td><td>2 %</td><td>40 000 $</td></tr><tr><td>Lv 5</td><td>14 2 s</td><td>2 048</td><td>3 %</td><td>100 000 $</td></tr><tr><td>Lv 6</td><td>13 0 s</td><td>3 072</td><td>4 %</td><td>250 000 $</td></tr><tr><td>Lv 7</td><td>12 0 s</td><td>4 096</td><td>5 %</td><td>600 000 $</td></tr><tr><td>Lv 8</td><td>11 0 s</td><td>6 144</td><td>6 %</td><td>1 500 000 $</td></tr><tr><td>Lv 9</td><td>10 4 s</td><td>8 192</td><td>7 %</td><td>3 000 000 $</td></tr><tr><td>Lv 10</td><td>9 8 s</td><td>10 240</td><td>8 %</td><td>6 000 000 $</td></tr><tr><td>Lv 11</td><td>9 4 s</td><td>12 288</td><td>9 %</td><td>12 000 000 $</td></tr><tr><td>Lv 12</td><td>9 0 s</td><td>16 384</td><td>10 %</td><td>25 000 000 $</td></tr></tbody></table><p>Celkem na <strong>Lv 12</strong>: <strong>48 510 000 $</strong>.</p><h4>Dosah</h4><table class="wiki-table"><thead><tr><th>Dosah</th><th>Poloměr</th><th>Cena</th></tr></thead><tbody><tr><td>1</td><td>1 bloků</td><td>—</td></tr><tr><td>2</td><td>2 bloků</td><td>8 000 $</td></tr><tr><td>3</td><td>3 bloků</td><td>25 000 $</td></tr><tr><td>4</td><td>4 bloků</td><td>70 000 $</td></tr><tr><td>5</td><td>5 bloků</td><td>180 000 $</td></tr><tr><td>6</td><td>7 bloků</td><td>400 000 $</td></tr></tbody></table><p>Celkem dosah: <strong>683 000 $</strong>.</p><h4>Rychlost prodeje</h4><table class="wiki-table"><thead><tr><th>Rychlost prodeje</th><th>Nejrychleji</th><th>Cena</th></tr></thead><tbody><tr><td>1</td><td>každých 60 s</td><td>—</td></tr><tr><td>2</td><td>každých 30 s</td><td>3 000 $</td></tr><tr><td>3</td><td>každých 15 s</td><td>10 000 $</td></tr><tr><td>4</td><td>každých 10 s</td><td>30 000 $</td></tr><tr><td>5</td><td>každých 5 s</td><td>80 000 $</td></tr></tbody></table><p>Prestiž: 1. za <strong>50 000 $</strong>, 2. za 100 000 $, 3. za 200 000 $…</p></details><details style="margin:10px 0;padding:10px 14px;border:1px solid rgba(192,132,252,.25);border-radius:12px;background:rgba(168,85,247,.05)"><summary style="cursor:pointer;font-weight:800">🎣 Fisher – 14 000 $</summary><p>Rybaří. V dosahu musí mít aspoň <strong>4 bloky vody</strong>.</p><p>Cena: <strong>14 000 $</strong> · násobek cen vylepšení <strong>×1,2</strong> · základní interval <strong>24 s</strong> · auto-smelt od Lv 3, auto prodej od Lv 2</p><table class="wiki-table"><thead><tr><th>Drop</th><th>Množství</th><th>Šance</th></tr></thead><tbody><tr><td>Treska</td><td>1 ks</td><td>100 %</td></tr><tr><td>Losos</td><td>1 ks</td><td>50 %</td></tr><tr><td>Ježík</td><td>1 ks</td><td>10 %</td></tr><tr><td>Tropická ryba</td><td>1 ks</td><td>6 %</td></tr><tr><td>Inkoust</td><td>1–2 ks</td><td>20 %</td></tr><tr><td>Leknín</td><td>1 ks</td><td>15 %</td></tr><tr><td>Nautilus</td><td>1 ks</td><td>2 %</td></tr><tr><td>Jmenovka</td><td>1 ks</td><td>0,5 %</td></tr></tbody></table><h4>Levely</h4><table class="wiki-table"><thead><tr><th>Level</th><th>Interval</th><th>Sklad</th><th>Bonus drop</th><th>Cena</th></tr></thead><tbody><tr><td>Lv 1</td><td>24 0 s</td><td>128</td><td>0 %</td><td>—</td></tr><tr><td>Lv 2</td><td>22 1 s</td><td>256</td><td>0 %</td><td>6 000 $</td></tr><tr><td>Lv 3</td><td>20 4 s</td><td>512</td><td>1 %</td><td>18 000 $</td></tr><tr><td>Lv 4</td><td>18 7 s</td><td>1 024</td><td>2 %</td><td>48 000 $</td></tr><tr><td>Lv 5</td><td>17 0 s</td><td>2 048</td><td>3 %</td><td>120 000 $</td></tr><tr><td>Lv 6</td><td>15 6 s</td><td>3 072</td><td>4 %</td><td>300 000 $</td></tr><tr><td>Lv 7</td><td>14 4 s</td><td>4 096</td><td>5 %</td><td>720 000 $</td></tr><tr><td>Lv 8</td><td>13 2 s</td><td>6 144</td><td>6 %</td><td>1 800 000 $</td></tr><tr><td>Lv 9</td><td>12 5 s</td><td>8 192</td><td>7 %</td><td>3 600 000 $</td></tr><tr><td>Lv 10</td><td>11 8 s</td><td>10 240</td><td>8 %</td><td>7 200 000 $</td></tr><tr><td>Lv 11</td><td>11 3 s</td><td>12 288</td><td>9 %</td><td>14 400 000 $</td></tr><tr><td>Lv 12</td><td>10 8 s</td><td>16 384</td><td>10 %</td><td>30 000 000 $</td></tr></tbody></table><p>Celkem na <strong>Lv 12</strong>: <strong>58 212 000 $</strong>.</p><h4>Dosah</h4><table class="wiki-table"><thead><tr><th>Dosah</th><th>Poloměr</th><th>Cena</th></tr></thead><tbody><tr><td>1</td><td>1 bloků</td><td>—</td></tr><tr><td>2</td><td>2 bloků</td><td>9 600 $</td></tr><tr><td>3</td><td>3 bloků</td><td>30 000 $</td></tr><tr><td>4</td><td>4 bloků</td><td>84 000 $</td></tr><tr><td>5</td><td>5 bloků</td><td>216 000 $</td></tr><tr><td>6</td><td>7 bloků</td><td>480 000 $</td></tr></tbody></table><p>Celkem dosah: <strong>819 600 $</strong>.</p><h4>Rychlost prodeje</h4><table class="wiki-table"><thead><tr><th>Rychlost prodeje</th><th>Nejrychleji</th><th>Cena</th></tr></thead><tbody><tr><td>1</td><td>každých 60 s</td><td>—</td></tr><tr><td>2</td><td>každých 30 s</td><td>3 600 $</td></tr><tr><td>3</td><td>každých 15 s</td><td>12 000 $</td></tr><tr><td>4</td><td>každých 10 s</td><td>36 000 $</td></tr><tr><td>5</td><td>každých 5 s</td><td>96 000 $</td></tr></tbody></table><p>Prestiž: 1. za <strong>60 000 $</strong>, 2. za 120 000 $, 3. za 240 000 $…</p></details><details style="margin:10px 0;padding:10px 14px;border:1px solid rgba(192,132,252,.25);border-radius:12px;background:rgba(168,85,247,.05)"><summary style="cursor:pointer;font-weight:800">🌾 Farmer – 12 000 $</summary><p>Opravdu sklízí pole kolem sebe a <strong>sám znovu zasadí</strong>: pšenice, mrkev, brambory, řepa, nether wart, meloun, dýně, cukrová třtina, kaktus, sladké bobule. Umí i včelí hnízda a úly (3 medu najednou).</p><p>Cena: <strong>12 000 $</strong> · násobek cen vylepšení <strong>×1,0</strong> · základní interval <strong>7 s</strong> · auto-smelt od Lv 3, kompaktor od Lv 4, auto prodej od Lv 2</p><h4>Levely</h4><table class="wiki-table"><thead><tr><th>Level</th><th>Interval</th><th>Sklad</th><th>Bonus drop</th><th>Cena</th></tr></thead><tbody><tr><td>Lv 1</td><td>7 0 s</td><td>128</td><td>0 %</td><td>—</td></tr><tr><td>Lv 2</td><td>6 4 s</td><td>256</td><td>0 %</td><td>5 000 $</td></tr><tr><td>Lv 3</td><td>6 0 s</td><td>512</td><td>1 %</td><td>15 000 $</td></tr><tr><td>Lv 4</td><td>5 5 s</td><td>1 024</td><td>2 %</td><td>40 000 $</td></tr><tr><td>Lv 5</td><td>5 0 s</td><td>2 048</td><td>3 %</td><td>100 000 $</td></tr><tr><td>Lv 6</td><td>4 5 s</td><td>3 072</td><td>4 %</td><td>250 000 $</td></tr><tr><td>Lv 7</td><td>4 2 s</td><td>4 096</td><td>5 %</td><td>600 000 $</td></tr><tr><td>Lv 8</td><td>3 9 s</td><td>6 144</td><td>6 %</td><td>1 500 000 $</td></tr><tr><td>Lv 9</td><td>3 6 s</td><td>8 192</td><td>7 %</td><td>3 000 000 $</td></tr><tr><td>Lv 10</td><td>3 4 s</td><td>10 240</td><td>8 %</td><td>6 000 000 $</td></tr><tr><td>Lv 11</td><td>3 3 s</td><td>12 288</td><td>9 %</td><td>12 000 000 $</td></tr><tr><td>Lv 12</td><td>3 1 s</td><td>16 384</td><td>10 %</td><td>25 000 000 $</td></tr></tbody></table><p>Celkem na <strong>Lv 12</strong>: <strong>48 510 000 $</strong>.</p><h4>Dosah</h4><table class="wiki-table"><thead><tr><th>Dosah</th><th>Poloměr</th><th>Cena</th></tr></thead><tbody><tr><td>1</td><td>5 bloků</td><td>—</td></tr><tr><td>2</td><td>10 bloků</td><td>8 000 $</td></tr><tr><td>3</td><td>15 bloků</td><td>25 000 $</td></tr><tr><td>4</td><td>20 bloků</td><td>70 000 $</td></tr><tr><td>5</td><td>25 bloků</td><td>180 000 $</td></tr><tr><td>6</td><td>30 bloků</td><td>400 000 $</td></tr><tr><td>7</td><td>45 bloků</td><td>900 000 $</td></tr><tr><td>8</td><td>60 bloků</td><td>2 000 000 $</td></tr></tbody></table><p>Celkem dosah: <strong>3 583 000 $</strong>. Farmer má vlastní, mnohem větší dosah: hned od začátku <strong>5 bloků</strong> a až <strong>60 bloků</strong> (pole 121×121).</p><h4>Rychlost prodeje</h4><table class="wiki-table"><thead><tr><th>Rychlost prodeje</th><th>Nejrychleji</th><th>Cena</th></tr></thead><tbody><tr><td>1</td><td>každých 60 s</td><td>—</td></tr><tr><td>2</td><td>každých 30 s</td><td>3 000 $</td></tr><tr><td>3</td><td>každých 15 s</td><td>10 000 $</td></tr><tr><td>4</td><td>každých 10 s</td><td>30 000 $</td></tr><tr><td>5</td><td>každých 5 s</td><td>80 000 $</td></tr></tbody></table><p>Prestiž: 1. za <strong>50 000 $</strong>, 2. za 100 000 $, 3. za 200 000 $…</p></details><details style="margin:10px 0;padding:10px 14px;border:1px solid rgba(192,132,252,.25);border-radius:12px;background:rgba(168,85,247,.05)"><summary style="cursor:pointer;font-weight:800">🌸 Florist – 9 000 $</summary><p>Sbírá květiny a houby kolem sebe – <strong>květina zůstane stát</strong>, bere jen drop.</p><p>Cena: <strong>9 000 $</strong> · násobek cen vylepšení <strong>×0,9</strong> · základní interval <strong>7 s</strong> · auto prodej od Lv 2</p><h4>Levely</h4><table class="wiki-table"><thead><tr><th>Level</th><th>Interval</th><th>Sklad</th><th>Bonus drop</th><th>Cena</th></tr></thead><tbody><tr><td>Lv 1</td><td>7 0 s</td><td>128</td><td>0 %</td><td>—</td></tr><tr><td>Lv 2</td><td>6 4 s</td><td>256</td><td>0 %</td><td>4 500 $</td></tr><tr><td>Lv 3</td><td>6 0 s</td><td>512</td><td>1 %</td><td>13 500 $</td></tr><tr><td>Lv 4</td><td>5 5 s</td><td>1 024</td><td>2 %</td><td>36 000 $</td></tr><tr><td>Lv 5</td><td>5 0 s</td><td>2 048</td><td>3 %</td><td>90 000 $</td></tr><tr><td>Lv 6</td><td>4 5 s</td><td>3 072</td><td>4 %</td><td>225 000 $</td></tr><tr><td>Lv 7</td><td>4 2 s</td><td>4 096</td><td>5 %</td><td>540 000 $</td></tr><tr><td>Lv 8</td><td>3 9 s</td><td>6 144</td><td>6 %</td><td>1 350 000 $</td></tr><tr><td>Lv 9</td><td>3 6 s</td><td>8 192</td><td>7 %</td><td>2 700 000 $</td></tr><tr><td>Lv 10</td><td>3 4 s</td><td>10 240</td><td>8 %</td><td>5 400 000 $</td></tr><tr><td>Lv 11</td><td>3 3 s</td><td>12 288</td><td>9 %</td><td>10 800 000 $</td></tr><tr><td>Lv 12</td><td>3 1 s</td><td>16 384</td><td>10 %</td><td>22 500 000 $</td></tr></tbody></table><p>Celkem na <strong>Lv 12</strong>: <strong>43 659 000 $</strong>.</p><h4>Dosah</h4><table class="wiki-table"><thead><tr><th>Dosah</th><th>Poloměr</th><th>Cena</th></tr></thead><tbody><tr><td>1</td><td>1 bloků</td><td>—</td></tr><tr><td>2</td><td>2 bloků</td><td>7 200 $</td></tr><tr><td>3</td><td>3 bloků</td><td>22 500 $</td></tr><tr><td>4</td><td>4 bloků</td><td>63 000 $</td></tr><tr><td>5</td><td>5 bloků</td><td>162 000 $</td></tr><tr><td>6</td><td>7 bloků</td><td>360 000 $</td></tr></tbody></table><p>Celkem dosah: <strong>614 700 $</strong>.</p><h4>Rychlost prodeje</h4><table class="wiki-table"><thead><tr><th>Rychlost prodeje</th><th>Nejrychleji</th><th>Cena</th></tr></thead><tbody><tr><td>1</td><td>každých 60 s</td><td>—</td></tr><tr><td>2</td><td>každých 30 s</td><td>2 700 $</td></tr><tr><td>3</td><td>každých 15 s</td><td>9 000 $</td></tr><tr><td>4</td><td>každých 10 s</td><td>27 000 $</td></tr><tr><td>5</td><td>každých 5 s</td><td>72 000 $</td></tr></tbody></table><p>Prestiž: 1. za <strong>45 000 $</strong>, 2. za 90 000 $, 3. za 180 000 $…</p></details><details style="margin:10px 0;padding:10px 14px;border:1px solid rgba(192,132,252,.25);border-radius:12px;background:rgba(168,85,247,.05)"><summary style="cursor:pointer;font-weight:800">🪓 Lumberjack – 10 000 $</summary><p>Opravdu kácí stromy kolem sebe (všechny druhy dřeva včetně crimson a warped) a sbírá sazenice, jablka a klacky.</p><p>Cena: <strong>10 000 $</strong> · násobek cen vylepšení <strong>×1,0</strong> · základní interval <strong>24 s</strong> · auto-smelt od Lv 3, auto prodej od Lv 2</p><h4>Levely</h4><table class="wiki-table"><thead><tr><th>Level</th><th>Interval</th><th>Sklad</th><th>Bonus drop</th><th>Cena</th></tr></thead><tbody><tr><td>Lv 1</td><td>24 0 s</td><td>128</td><td>0 %</td><td>—</td></tr><tr><td>Lv 2</td><td>22 1 s</td><td>256</td><td>0 %</td><td>5 000 $</td></tr><tr><td>Lv 3</td><td>20 4 s</td><td>512</td><td>1 %</td><td>15 000 $</td></tr><tr><td>Lv 4</td><td>18 7 s</td><td>1 024</td><td>2 %</td><td>40 000 $</td></tr><tr><td>Lv 5</td><td>17 0 s</td><td>2 048</td><td>3 %</td><td>100 000 $</td></tr><tr><td>Lv 6</td><td>15 6 s</td><td>3 072</td><td>4 %</td><td>250 000 $</td></tr><tr><td>Lv 7</td><td>14 4 s</td><td>4 096</td><td>5 %</td><td>600 000 $</td></tr><tr><td>Lv 8</td><td>13 2 s</td><td>6 144</td><td>6 %</td><td>1 500 000 $</td></tr><tr><td>Lv 9</td><td>12 5 s</td><td>8 192</td><td>7 %</td><td>3 000 000 $</td></tr><tr><td>Lv 10</td><td>11 8 s</td><td>10 240</td><td>8 %</td><td>6 000 000 $</td></tr><tr><td>Lv 11</td><td>11 3 s</td><td>12 288</td><td>9 %</td><td>12 000 000 $</td></tr><tr><td>Lv 12</td><td>10 8 s</td><td>16 384</td><td>10 %</td><td>25 000 000 $</td></tr></tbody></table><p>Celkem na <strong>Lv 12</strong>: <strong>48 510 000 $</strong>.</p><h4>Dosah</h4><table class="wiki-table"><thead><tr><th>Dosah</th><th>Poloměr</th><th>Cena</th></tr></thead><tbody><tr><td>1</td><td>1 bloků</td><td>—</td></tr><tr><td>2</td><td>2 bloků</td><td>8 000 $</td></tr><tr><td>3</td><td>3 bloků</td><td>25 000 $</td></tr><tr><td>4</td><td>4 bloků</td><td>70 000 $</td></tr><tr><td>5</td><td>5 bloků</td><td>180 000 $</td></tr><tr><td>6</td><td>7 bloků</td><td>400 000 $</td></tr></tbody></table><p>Celkem dosah: <strong>683 000 $</strong>.</p><h4>Rychlost prodeje</h4><table class="wiki-table"><thead><tr><th>Rychlost prodeje</th><th>Nejrychleji</th><th>Cena</th></tr></thead><tbody><tr><td>1</td><td>každých 60 s</td><td>—</td></tr><tr><td>2</td><td>každých 30 s</td><td>3 000 $</td></tr><tr><td>3</td><td>každých 15 s</td><td>10 000 $</td></tr><tr><td>4</td><td>každých 10 s</td><td>30 000 $</td></tr><tr><td>5</td><td>každých 5 s</td><td>80 000 $</td></tr></tbody></table><p>Prestiž: 1. za <strong>50 000 $</strong>, 2. za 100 000 $, 3. za 200 000 $…</p></details><details style="margin:10px 0;padding:10px 14px;border:1px solid rgba(192,132,252,.25);border-radius:12px;background:rgba(168,85,247,.05)"><summary style="cursor:pointer;font-weight:800">⚔️ Slayer – 20 000 $</summary><p>Zabíjí moby <strong>před sebou</strong> (12 dmg za ránu) – padá skutečný loot z mobů. Když tam žádný mob není, spawne si vlastního (neškodného). Bossy (Wither, drak, Warden) nebere.</p><p>Cena: <strong>20 000 $</strong> · násobek cen vylepšení <strong>×1,3</strong> · základní interval <strong>7 s</strong> · auto prodej od Lv 2</p><h4>Levely</h4><table class="wiki-table"><thead><tr><th>Level</th><th>Interval</th><th>Sklad</th><th>Bonus drop</th><th>Cena</th></tr></thead><tbody><tr><td>Lv 1</td><td>7 0 s</td><td>128</td><td>0 %</td><td>—</td></tr><tr><td>Lv 2</td><td>6 4 s</td><td>256</td><td>0 %</td><td>6 500 $</td></tr><tr><td>Lv 3</td><td>6 0 s</td><td>512</td><td>1 %</td><td>19 500 $</td></tr><tr><td>Lv 4</td><td>5 5 s</td><td>1 024</td><td>2 %</td><td>52 000 $</td></tr><tr><td>Lv 5</td><td>5 0 s</td><td>2 048</td><td>3 %</td><td>130 000 $</td></tr><tr><td>Lv 6</td><td>4 5 s</td><td>3 072</td><td>4 %</td><td>325 000 $</td></tr><tr><td>Lv 7</td><td>4 2 s</td><td>4 096</td><td>5 %</td><td>780 000 $</td></tr><tr><td>Lv 8</td><td>3 9 s</td><td>6 144</td><td>6 %</td><td>1 950 000 $</td></tr><tr><td>Lv 9</td><td>3 6 s</td><td>8 192</td><td>7 %</td><td>3 900 000 $</td></tr><tr><td>Lv 10</td><td>3 4 s</td><td>10 240</td><td>8 %</td><td>7 800 000 $</td></tr><tr><td>Lv 11</td><td>3 3 s</td><td>12 288</td><td>9 %</td><td>15 600 000 $</td></tr><tr><td>Lv 12</td><td>3 1 s</td><td>16 384</td><td>10 %</td><td>32 500 000 $</td></tr></tbody></table><p>Celkem na <strong>Lv 12</strong>: <strong>63 063 000 $</strong>.</p><h4>Dosah</h4><table class="wiki-table"><thead><tr><th>Dosah</th><th>Poloměr</th><th>Cena</th></tr></thead><tbody><tr><td>1</td><td>1 bloků</td><td>—</td></tr><tr><td>2</td><td>2 bloků</td><td>10 400 $</td></tr><tr><td>3</td><td>3 bloků</td><td>32 500 $</td></tr><tr><td>4</td><td>4 bloků</td><td>91 000 $</td></tr><tr><td>5</td><td>5 bloků</td><td>234 000 $</td></tr><tr><td>6</td><td>7 bloků</td><td>520 000 $</td></tr></tbody></table><p>Celkem dosah: <strong>887 900 $</strong>.</p><h4>Rychlost prodeje</h4><table class="wiki-table"><thead><tr><th>Rychlost prodeje</th><th>Nejrychleji</th><th>Cena</th></tr></thead><tbody><tr><td>1</td><td>každých 60 s</td><td>—</td></tr><tr><td>2</td><td>každých 30 s</td><td>3 900 $</td></tr><tr><td>3</td><td>každých 15 s</td><td>13 000 $</td></tr><tr><td>4</td><td>každých 10 s</td><td>39 000 $</td></tr><tr><td>5</td><td>každých 5 s</td><td>104 000 $</td></tr></tbody></table><p>Prestiž: 1. za <strong>65 000 $</strong>, 2. za 130 000 $, 3. za 260 000 $…</p></details><details style="margin:10px 0;padding:10px 14px;border:1px solid rgba(192,132,252,.25);border-radius:12px;background:rgba(168,85,247,.05)"><summary style="cursor:pointer;font-weight:800">🐄 Breeder – 18 000 $</summary><p>Množí zvířata kolem sebe, <strong>nikdy nezabíjí</strong>. Krmivo si bere z propojené truhly: krávy/ovce – pšenice, prasata – mrkev/brambory/řepa, slepice – semínka, králíci – mrkev/pampelišky, včely – květiny. Max 8 zvířat.</p><p>Cena: <strong>18 000 $</strong> · násobek cen vylepšení <strong>×1,4</strong> · základní interval <strong>14 s</strong></p><h4>Levely</h4><table class="wiki-table"><thead><tr><th>Level</th><th>Interval</th><th>Sklad</th><th>Bonus drop</th><th>Cena</th></tr></thead><tbody><tr><td>Lv 1</td><td>14 0 s</td><td>128</td><td>0 %</td><td>—</td></tr><tr><td>Lv 2</td><td>12 9 s</td><td>256</td><td>0 %</td><td>7 000 $</td></tr><tr><td>Lv 3</td><td>11 9 s</td><td>512</td><td>1 %</td><td>21 000 $</td></tr><tr><td>Lv 4</td><td>10 9 s</td><td>1 024</td><td>2 %</td><td>56 000 $</td></tr><tr><td>Lv 5</td><td>9 9 s</td><td>2 048</td><td>3 %</td><td>140 000 $</td></tr><tr><td>Lv 6</td><td>9 1 s</td><td>3 072</td><td>4 %</td><td>350 000 $</td></tr><tr><td>Lv 7</td><td>8 4 s</td><td>4 096</td><td>5 %</td><td>840 000 $</td></tr><tr><td>Lv 8</td><td>7 7 s</td><td>6 144</td><td>6 %</td><td>2 100 000 $</td></tr><tr><td>Lv 9</td><td>7 3 s</td><td>8 192</td><td>7 %</td><td>4 200 000 $</td></tr><tr><td>Lv 10</td><td>6 9 s</td><td>10 240</td><td>8 %</td><td>8 400 000 $</td></tr><tr><td>Lv 11</td><td>6 6 s</td><td>12 288</td><td>9 %</td><td>16 800 000 $</td></tr><tr><td>Lv 12</td><td>6 3 s</td><td>16 384</td><td>10 %</td><td>35 000 000 $</td></tr></tbody></table><p>Celkem na <strong>Lv 12</strong>: <strong>67 914 000 $</strong>.</p><h4>Dosah</h4><table class="wiki-table"><thead><tr><th>Dosah</th><th>Poloměr</th><th>Cena</th></tr></thead><tbody><tr><td>1</td><td>1 bloků</td><td>—</td></tr><tr><td>2</td><td>2 bloků</td><td>11 200 $</td></tr><tr><td>3</td><td>3 bloků</td><td>35 000 $</td></tr><tr><td>4</td><td>4 bloků</td><td>98 000 $</td></tr><tr><td>5</td><td>5 bloků</td><td>252 000 $</td></tr><tr><td>6</td><td>7 bloků</td><td>560 000 $</td></tr></tbody></table><p>Celkem dosah: <strong>956 200 $</strong>.</p><p>Prestiž: 1. za <strong>70 000 $</strong>, 2. za 140 000 $, 3. za 280 000 $…</p></details><details style="margin:10px 0;padding:10px 14px;border:1px solid rgba(192,132,252,.25);border-radius:12px;background:rgba(168,85,247,.05)"><summary style="cursor:pointer;font-weight:800">🧲 Collector – 15 000 $</summary><p>Sbírá věci ležící na zemi kolem sebe (48 ks za akci na Lv 1, víc s levelem). Má <strong>vlastní velký dosah</strong> (viz níže).</p><p>Cena: <strong>15 000 $</strong> · násobek cen vylepšení <strong>×1,0</strong> · základní interval <strong>3 s</strong> · auto-smelt od Lv 3, kompaktor od Lv 4, auto prodej od Lv 2</p><h4>Levely</h4><table class="wiki-table"><thead><tr><th>Level</th><th>Interval</th><th>Sklad</th><th>Bonus drop</th><th>Cena</th></tr></thead><tbody><tr><td>Lv 1</td><td>3 0 s</td><td>128</td><td>0 %</td><td>—</td></tr><tr><td>Lv 2</td><td>2 8 s</td><td>256</td><td>0 %</td><td>5 000 $</td></tr><tr><td>Lv 3</td><td>2 5 s</td><td>512</td><td>1 %</td><td>15 000 $</td></tr><tr><td>Lv 4</td><td>2 3 s</td><td>1 024</td><td>2 %</td><td>40 000 $</td></tr><tr><td>Lv 5</td><td>2 1 s</td><td>2 048</td><td>3 %</td><td>100 000 $</td></tr><tr><td>Lv 6</td><td>2 0 s</td><td>3 072</td><td>4 %</td><td>250 000 $</td></tr><tr><td>Lv 7</td><td>1 8 s</td><td>4 096</td><td>5 %</td><td>600 000 $</td></tr><tr><td>Lv 8</td><td>1 7 s</td><td>6 144</td><td>6 %</td><td>1 500 000 $</td></tr><tr><td>Lv 9</td><td>1 6 s</td><td>8 192</td><td>7 %</td><td>3 000 000 $</td></tr><tr><td>Lv 10</td><td>1 5 s</td><td>10 240</td><td>8 %</td><td>6 000 000 $</td></tr><tr><td>Lv 11</td><td>1 4 s</td><td>12 288</td><td>9 %</td><td>12 000 000 $</td></tr><tr><td>Lv 12</td><td>1 4 s</td><td>16 384</td><td>10 %</td><td>25 000 000 $</td></tr></tbody></table><p>Celkem na <strong>Lv 12</strong>: <strong>48 510 000 $</strong>.</p><h4>Dosah</h4><table class="wiki-table"><thead><tr><th>Dosah</th><th>Poloměr</th><th>Cena</th></tr></thead><tbody><tr><td>1</td><td>8 bloků</td><td>—</td></tr><tr><td>2</td><td>16 bloků</td><td>8 000 $</td></tr><tr><td>3</td><td>24 bloků</td><td>25 000 $</td></tr><tr><td>4</td><td>36 bloků</td><td>70 000 $</td></tr><tr><td>5</td><td>48 bloků</td><td>180 000 $</td></tr><tr><td>6</td><td>60 bloků</td><td>400 000 $</td></tr></tbody></table><p>Celkem dosah: <strong>683 000 $</strong>.</p><h4>Rychlost prodeje</h4><table class="wiki-table"><thead><tr><th>Rychlost prodeje</th><th>Nejrychleji</th><th>Cena</th></tr></thead><tbody><tr><td>1</td><td>každých 60 s</td><td>—</td></tr><tr><td>2</td><td>každých 30 s</td><td>3 000 $</td></tr><tr><td>3</td><td>každých 15 s</td><td>10 000 $</td></tr><tr><td>4</td><td>každých 10 s</td><td>30 000 $</td></tr><tr><td>5</td><td>každých 5 s</td><td>80 000 $</td></tr></tbody></table><p>Prestiž: 1. za <strong>50 000 $</strong>, 2. za 100 000 $, 3. za 200 000 $…</p></details><details style="margin:10px 0;padding:10px 14px;border:1px solid rgba(192,132,252,.25);border-radius:12px;background:rgba(168,85,247,.05)"><summary style="cursor:pointer;font-weight:800">💰 Seller – 20 000 $</summary><p>Nic nevyrábí – <strong>prodává obsah propojených truhel</strong> podle časovače. Nepotřebuje palivo a má mnohem větší sklad.</p><p>Cena: <strong>20 000 $</strong> · násobek cen vylepšení <strong>×1,0</strong></p><h4>Levely</h4><table class="wiki-table"><thead><tr><th>Level</th><th>Sklad</th><th>Cena</th></tr></thead><tbody><tr><td>Lv 1</td><td>512</td><td>—</td></tr><tr><td>Lv 2</td><td>1 024</td><td>5 000 $</td></tr><tr><td>Lv 3</td><td>2 048</td><td>15 000 $</td></tr><tr><td>Lv 4</td><td>4 096</td><td>40 000 $</td></tr><tr><td>Lv 5</td><td>8 192</td><td>100 000 $</td></tr><tr><td>Lv 6</td><td>16 384</td><td>250 000 $</td></tr><tr><td>Lv 7</td><td>32 768</td><td>600 000 $</td></tr><tr><td>Lv 8</td><td>65 536</td><td>1 500 000 $</td></tr><tr><td>Lv 9</td><td>98 304</td><td>3 000 000 $</td></tr><tr><td>Lv 10</td><td>131 072</td><td>6 000 000 $</td></tr><tr><td>Lv 11</td><td>196 608</td><td>12 000 000 $</td></tr><tr><td>Lv 12</td><td>262 144</td><td>25 000 000 $</td></tr></tbody></table><p>Celkem na <strong>Lv 12</strong>: <strong>48 510 000 $</strong>.</p><p>Prestiž: 1. za <strong>50 000 $</strong>, 2. za 100 000 $, 3. za 200 000 $…</p></details>`);
  if (typeof WIKI_MC !== 'undefined' && !WIKI_MC.minioni) WIKI_MC.minioni = 'iron_pickaxe';
  if (WIKI_ARTICLES['minioni-peti'] && WIKI_ARTICLES['minioni-peti'].html.indexOf('#wiki/minioni"') < 0) WIKI_ARTICLES['minioni-peti'].html = '<p>📊 <strong>Ceny, dropy a všechna vylepšení každého miniona</strong> najdeš v článku <a href="#wiki/minioni">Minioni – kompletní přehled</a>.</p>' + WIKI_ARTICLES['minioni-peti'].html;
  // mřížka wiki se vykreslí dřív než tyto doplňky – překreslit
  const redraw = () => { try { if (typeof renderWikiGrid === 'function') renderWikiGrid(); } catch (e) { /* nic */ } };
  if (document.readyState === 'loading') document.addEventListener('DOMContentLoaded', () => setTimeout(redraw, 50)); else setTimeout(redraw, 50);
})();

/* =================== EXPEDICE MAZLÍČKŮ přes web =================== */
(() => {
  const API = (typeof CONFIG !== 'undefined' && CONFIG.apiBase) || 'api';
  const esc = (s) => String(s ?? '').replace(/[&<>"']/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));
  const mc = (n) => (typeof MC !== 'undefined' && MC[n]) || '';
  let D = null, off = 0, pick = null, busy = false, flash = null;

  const icon = (id, m, c) => {
    const fb = mc(m) || mc('bone');
    return `<img src="assets/pets/${encodeURIComponent(id)}.png" alt="" onerror="this.onerror=null;this.src='${fb}';this.classList.add('px')">`;
  };
  const stars = (t) => `<span class="ex-st">${'★'.repeat(t)}<i>${'★'.repeat(Math.max(0, 3 - t))}</i></span>`;
  const left = (s) => { s = Math.max(0, s); const d = Math.floor(s / 86400), h = Math.floor((s % 86400) / 3600), m = Math.floor((s % 3600) / 60), x = Math.floor(s % 60); return d ? `${d} d ${h} h` : h ? `${h} h ${m} min` : `${m} min ${x} s`; };
  const now = () => Math.floor(Date.now() / 1000) + off;

  function setup() {
    const main = document.querySelector('main');
    if (!main) return false;
    if (document.getElementById('panel-expedice')) return true;
    try { if (typeof PANEL_NAMES !== 'undefined' && !PANEL_NAMES.includes('expedice')) PANEL_NAMES.push('expedice'); } catch (e) { /* nic */ }
    const sec = document.createElement('section');
    sec.className = 'panel'; sec.dataset.panel = 'expedice'; sec.id = 'panel-expedice'; sec.hidden = true;
    sec.innerHTML = `<div class="wrap section-head"><div class="eyebrow">Mazlíčci</div><h2>Expedice mazlíčků</h2>
        <p>Pošli mazlíčka na výpravu přímo z webu – vrátí se s kořistí, i když nejsi ve hře. Stejné jako <code>/expedice</code> ve hře.</p></div>
      <div class="wrap" id="exBox"><p class="ak-load">Načítám…</p></div>`;
    main.appendChild(sec);
    const menu = document.querySelector('#navLinks .nav-group .nav-menu');
    if (menu && !menu.querySelector('[data-tab-link="expedice"]')) {
      const b = document.createElement('button');
      b.className = 'nav-link nav-sub'; b.dataset.tabLink = 'expedice';
      b.innerHTML = `<span class="nav-ic"><span class="mci"><img src="${mc('lead')}" alt="" width="16" height="16"></span></span><span><b>Expedice mazlíčků</b><small>Pošli peta na výpravu z webu</small></span>`;
      b.addEventListener('click', () => { if (typeof showPanel === 'function') showPanel('expedice'); load(); });
      const tr = menu.querySelector('[data-tab-link="trh"]') || menu.querySelector('[data-tab-link="akce"]');
      menu.insertBefore(b, tr ? tr.nextSibling : menu.children[1] || null);
    }
    sec.addEventListener('click', onClick);
    const navUrl = ((performance.getEntriesByType && performance.getEntriesByType('navigation')[0]) || {}).name || '';
    if ((location.hash === '#expedice' || /#expedice$/.test(navUrl)) && typeof showPanel === 'function') setTimeout(() => { showPanel('expedice'); load(); }, 60);
    return true;
  }

  function render() {
    const box = document.getElementById('exBox');
    if (!box || !D) return;
    if (!D.nick) {
      box.innerHTML = `<div class="ex-empty"><span class="ex-emo">🐾</span><h3>Přihlas se Minecraft účtem</h3><p>Uvidíš své mazlíčky a můžeš je posílat na výpravy.</p><button type="button" class="mw-btn" data-ex-login>Přihlásit Minecraft účtem</button></div>`;
      return;
    }
    if (!D.known) {
      box.innerHTML = `<div class="ex-empty"><span class="ex-emo">🐾</span><h3>Zatím tu nemáš žádného mazlíčka</h3><p>Mazlíčka si koupíš ve hře v <code>/pets</code> nebo vylíhneš drakonina v <code>/lihen</code>. Pokud už nějakého máš, připoj se na server – do pár minut se tu objeví.</p></div>`;
      return;
    }
    const runs = D.runs || [], pets = D.pets || [], durs = D.durs || [];
    const onRun = new Set(runs.map((r) => r.id));
    const free = Math.max(0, D.max - runs.length);
    let h = flash ? `<div class="ex-flash ${flash.ok ? 'ok' : 'bad'}">${flash.html}</div>` : '';
    h += `<div class="ex-head"><h3>🧭 Na výpravě</h3><span class="ex-slots">${runs.length} / ${D.max} výprav${free ? '' : ' · <b>plno</b>'}</span></div><div class="ex-runs">`;
    if (!runs.length) h += `<div class="ex-run ex-run-empty">Žádný mazlíček zrovna není na výpravě. Vyber si ho níž 👇</div>`;
    for (const r of runs) {
      const rest = r.u - now(), done = rest <= 0, pct = Math.min(100, Math.max(0, 100 - (rest / (r.h * 3600)) * 100));
      h += `<div class="ex-run${done ? ' done' : ''}"><div class="ex-ic">${icon(r.id, r.icon, 1)}</div><div class="ex-rb"><b>${esc(r.n)}</b>
        <small>${r.h} h výprava · ${r.r}× kořist</small><div class="ex-bar"><i style="width:${pct.toFixed(1)}%"></i></div>
        <small class="ex-left" data-u="${r.u}">${done ? 'Je zpět!' : 'Vrátí se za ' + left(rest)}</small></div>
        ${done ? (r.q ? `<span class="ex-q">Kořist dostaneš po připojení do hry</span>` : `<button type="button" class="mw-btn" data-ex-claim="${esc(r.id)}">🎁 Vyzvednout</button>`) : ''}</div>`;
    }
    h += `</div><div class="ex-head"><h3>🐾 Tvoji mazlíčci</h3><span class="ex-slots">${pets.length} mazlíčků</span></div>`;
    if (!pets.length) h += `<div class="ex-empty small"><p>Zatím nemáš žádného mazlíčka. Kup si ho v <code>/pets</code> nebo vylíhni drakonina v <code>/lihen</code>.</p></div>`;
    h += `<div class="ex-grid">`;
    for (const p of pets) {
      const away = onRun.has(p.id), sel = pick === p.id;
      h += `<div class="ex-pet${away ? ' away' : ''}${sel ? ' sel' : ''}"><button type="button" class="ex-pb" data-ex-pick="${esc(p.id)}" ${away || (!free && !sel) ? 'disabled' : ''}>
        <span class="ex-ic">${icon(p.id, p.m, p.c)}</span><b>${esc(p.n)}</b>${stars(p.t)}<small>${away ? 'Na výpravě' : free ? 'Klikni a pošli' : 'Žádná volná výprava'}</small></button>`;
      if (sel) {
        h += `<div class="ex-durs">${durs.map((d) => `<button type="button" data-ex-send="${esc(d.k)}" ${busy ? 'disabled' : ''}><b>${d.h} h</b><small>${d.r + p.t - 1}× kořist</small></button>`).join('')}</div>`;
      }
      h += `</div>`;
    }
    h += `</div><div class="ex-info"><b>Co můžou přinést:</b> peníze, gemy, klíče · od 16 h i <b>Drakonin vejce</b> · od 32 h <b>Master klíč</b> a <b>Drakonin žezlo</b>. Silnější mazlíček (★) přinese víc. Najednou máš ${D.max} výpravy (VIP o 1 víc).</div>`;
    box.innerHTML = h;
  }

  async function post(body) {
    busy = true; render();
    try {
      const r = await (await fetch(`${API}/pets.php`, { method: 'POST', credentials: 'same-origin', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(body) })).json();
      if (r.ok) {
        D = r; off = (r.now || 0) - Math.floor(Date.now() / 1000);
        if (body.act === 'send') flash = { ok: 1, html: '✅ Mazlíček vyrazil na výpravu!' };
        else if (r.loot && r.loot.length) flash = { ok: 1, html: `🎁 Kořist máš ve hře: <b>${r.loot.map(esc).join(', ')}</b>` };
        else flash = { ok: 1, html: '🎁 Kořist ti připíšeme, jakmile se připojíš do hry.' };
        pick = null;
      } else flash = { ok: 0, html: esc(r.error || 'Nepovedlo se.') };
    } catch (e) { flash = { ok: 0, html: 'Server teď nejde zastihnout.' }; }
    busy = false; render();
    setTimeout(() => { flash = null; render(); }, 9000);
  }

  function onClick(e) {
    const t = e.target.closest('[data-ex-login],[data-ex-pick],[data-ex-send],[data-ex-claim]');
    if (!t || busy) return;
    if (t.hasAttribute('data-ex-login')) { window.openMcLogin && window.openMcLogin(); return; }
    if (t.dataset.exPick) { pick = pick === t.dataset.exPick ? null : t.dataset.exPick; render(); return; }
    if (t.dataset.exSend && pick) { post({ act: 'send', pet: pick, dur: t.dataset.exSend }); return; }
    if (t.dataset.exClaim) post({ act: 'claim', pet: t.dataset.exClaim });
  }

  async function load() {
    try { D = await (await fetch(`${API}/pets.php`, { credentials: 'same-origin', cache: 'no-store' })).json(); off = (D.now || Math.floor(Date.now() / 1000)) - Math.floor(Date.now() / 1000); } catch (e) { return; }
    if (!busy) render();
  }
  function tick() {
    document.querySelectorAll('#panel-expedice .ex-left[data-u]').forEach((el) => {
      const rest = +el.dataset.u - now();
      if (rest <= 0 && !el.dataset.done) { el.dataset.done = 1; render(); return; }
      if (rest > 0) el.textContent = 'Vrátí se za ' + left(rest);
    });
  }
  function start() {
    if (!setup()) { setTimeout(start, 600); return; }
    load();
    setInterval(() => { const p = document.getElementById('panel-expedice'); if (p && !p.hidden) load(); }, 60000);
    setInterval(tick, 1000);
    window.addEventListener('wyl:mclogin', load);
  }
  if (document.readyState === 'loading') document.addEventListener('DOMContentLoaded', start); else start();
})();


/* =================== EVENTY: vícedenní eventy (od – do) =================== */
(() => {
  const pad = (n) => String(n).padStart(2, '0');
  const dt = (v) => new Date(String(v || '').replace(' ', 'T'));
  const fmt = (d) => `${d.getDate()}. ${d.getMonth() + 1}. ${pad(d.getHours())}:${pad(d.getMinutes())}`;
  const dur = (a, b) => { const h = Math.round((b - a) / 3600000); if (h < 24) return `${h} h`; const d = Math.round(h / 24); return d === 7 ? 'týden' : d === 14 ? '2 týdny' : d === 1 ? '1 den' : d < 5 ? `${d} dny` : `${d} dní`; };

  // karta eventu: u vícedenních ukázat rozsah dnů a datum konce
  if (typeof window.eventCardHTML === 'function' && !window.eventCardHTML.__multi) {
    const orig = window.eventCardHTML;
    const wrapped = function (e) {
      let h = orig.apply(this, arguments);
      try {
        if (!e || !e.end_date) return h;
        const a = dt(e.event_date), b = dt(e.end_date);
        if (isNaN(a) || isNaN(b) || a.toDateString() === b.toDateString()) return h;
        const days = a.getMonth() === b.getMonth() ? `${a.getDate()}.–${b.getDate()}.` : `${a.getDate()}. ${a.getMonth() + 1}.–${b.getDate()}. ${b.getMonth() + 1}.`;
        h = h.replace(/<div class="event-day">[^<]*<\/div>/, `<div class="event-day" style="font-size:26px;line-height:1.15;white-space:nowrap">${days}</div>`)
             .replace(/<div class="event-time">[^<]*<\/div>/, `<div class="event-time">${pad(a.getHours())}:${pad(a.getMinutes())} → ${fmt(b)}</div>`)
             .replace(/(<span class="event-status[^>]*>[^<]*<\/span>)/, `$1 <span class="event-status" style="opacity:.85">⏳ ${dur(a, b)}</span>`);
      } catch (err) { /* nech původní */ }
      return h;
    };
    wrapped.__multi = true;
    window.eventCardHTML = wrapped;
    try { if (typeof renderEvents === 'function' && typeof eventsData !== 'undefined' && eventsData) renderEvents(); } catch (e) { /* nic */ }
  }

  // formulář správy eventů: rychlé délky + kontrola, že konec je po začátku
  const local = (d) => `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}T${pad(d.getHours())}:${pad(d.getMinutes())}`;
  function enhance() {
    const end = document.getElementById('eaEnd'), start = document.getElementById('eaStart');
    if (!end || !start || end.dataset.multi) return;
    end.dataset.multi = '1';
    const lab = end.closest('label');
    if (lab && lab.firstChild && lab.firstChild.nodeType === 3) lab.firstChild.textContent = 'Konec – může být i jiný den (nepovinné)';
    const row = document.createElement('div');
    row.className = 'ea-dur';
    row.style.cssText = 'display:flex;flex-wrap:wrap;gap:6px;align-items:center;margin:2px 0 8px;font-size:13px';
    row.innerHTML = '<span style="opacity:.75">Délka eventu:</span>' + [['1 h', 1], ['3 h', 3], ['1 den', 24], ['3 dny', 72], ['týden', 168], ['2 týdny', 336]]
      .map(([t, h]) => `<button type="button" data-h="${h}" style="padding:4px 10px;border-radius:8px;border:1px solid rgba(192,132,252,.4);background:rgba(168,85,247,.12);color:#fff;cursor:pointer;font:inherit">${t}</button>`).join('')
      + '<em class="ea-dur-info" style="opacity:.75;font-style:normal"></em>';
    (end.closest('.event-admin-row') || lab || end).insertAdjacentElement('afterend', row);
    const info = row.querySelector('.ea-dur-info');
    const show = () => {
      const a = new Date(start.value), b = new Date(end.value);
      if (!end.value || isNaN(a) || isNaN(b)) { info.textContent = ''; return; }
      info.textContent = b > a ? `→ trvá ${dur(a, b)}, končí ${fmt(b)}` : '⚠ konec musí být po začátku';
      info.style.color = b > a ? '' : '#ff6b81';
    };
    row.addEventListener('click', (ev) => {
      const btn = ev.target.closest('button[data-h]');
      if (!btn) return;
      const a = new Date(start.value);
      if (!start.value || isNaN(a)) { info.textContent = 'Nejdřív vyplň začátek.'; info.style.color = '#ff6b81'; start.focus(); return; }
      end.value = local(new Date(a.getTime() + (+btn.dataset.h) * 3600000));
      show();
    });
    start.addEventListener('change', show); end.addEventListener('change', show); end.addEventListener('input', show);
    show();
  }
  document.addEventListener('submit', (ev) => {
    if (!ev.target || ev.target.id !== 'eventAdminForm') return;
    const s = document.getElementById('eaStart'), e = document.getElementById('eaEnd');
    if (s && e && e.value && new Date(e.value) <= new Date(s.value)) {
      ev.preventDefault(); ev.stopImmediatePropagation();
      const info = document.querySelector('.ea-dur-info');
      if (info) { info.textContent = '⚠ konec musí být po začátku'; info.style.color = '#ff6b81'; }
      e.focus();
    }
  }, true);
  const start = () => {
    enhance();
    const box = document.getElementById('eventAdminBox');
    if (box) new MutationObserver(enhance).observe(box, { childList: true, subtree: true });
  };
  if (document.readyState === 'loading') document.addEventListener('DOMContentLoaded', start); else start();
})();

/* ===== Eventy: koncepty (rozpracovaný event vidí jen eventeři a správci) ===== */
(function () {
  const DRAFT_ID = 'eaDraft';
  function draftBox() { return document.getElementById(DRAFT_ID); }
  function injectDraftCheckbox() {
    const desc = document.getElementById('eaDesc');
    if (!desc || draftBox()) return;
    const form = desc.closest('form') || desc.parentElement.parentElement;
    const submit = form && form.querySelector('button[type="submit"]');
    if (!submit) return;
    const lab = document.createElement('label');
    lab.className = 'ea-draft-toggle';
    lab.innerHTML = '<input type="checkbox" id="' + DRAFT_ID + '" checked> 📝 <strong>Koncept</strong> – uvidí ho jen eventeři a správci. Až bude hotový, odškrtni a ulož = zveřejní se (i na Discord).';
    const row = submit.closest('.event-admin-row') || submit;
    row.parentNode.insertBefore(lab, row);
  }
  if (typeof window.renderEventAdminPanel === 'function' && !window.renderEventAdminPanel.__draft) {
    const orig = window.renderEventAdminPanel;
    const w = function () { const r = orig.apply(this, arguments); try { injectDraftCheckbox(); } catch (e) {} return r; };
    w.__draft = true; window.renderEventAdminPanel = w;
  }
  if (typeof window.fillEventForm === 'function' && !window.fillEventForm.__draft) {
    const orig = window.fillEventForm;
    const w = function (e) { const r = orig.apply(this, arguments); try { injectDraftCheckbox(); const b = draftBox(); if (b) b.checked = !!(e && e.draft); } catch (x) {} return r; };
    w.__draft = true; window.fillEventForm = w;
  }
  if (typeof window.resetEventForm === 'function' && !window.resetEventForm.__draft) {
    const orig = window.resetEventForm;
    const w = function () { const r = orig.apply(this, arguments); try { const b = draftBox(); if (b) b.checked = true; } catch (x) {} return r; };
    w.__draft = true; window.resetEventForm = w;
  }
  // přidat příznak konceptu k ukládání eventu
  if (!window.fetch.__draft) {
    const of = window.fetch;
    const nf = function (url, opts) {
      try {
        if (typeof url === 'string' && url.indexOf('events-manage.php') >= 0 && url.indexOf('t=events-admin') >= 0 && opts && typeof opts.body === 'string') {
          const p = JSON.parse(opts.body);
          if (p && (p.action === 'add' || p.action === 'edit')) {
            const b = draftBox();
            p.draft = b ? !!b.checked : false;
            opts = Object.assign({}, opts, { body: JSON.stringify(p) });
          }
        }
      } catch (e) { /* nech původní */ }
      return of.call(this, url, opts);
    };
    nf.__draft = true; window.fetch = nf;
  }
  // karta: označit koncept
  if (typeof window.eventCardHTML === 'function' && !window.eventCardHTML.__draft) {
    const orig = window.eventCardHTML;
    const w = function (e) {
      let h = orig.apply(this, arguments);
      try {
        if (e && e.draft) {
          h = h.replace('class="event-card', 'class="event-card event-draft')
               .replace(/(<div class="event-body">)/, '$1<span class="event-status event-draft-badge">📝 Koncept – vidí jen eventeři</span> ');
        }
      } catch (x) {}
      return h;
    };
    w.__draft = true; w.__multi = orig.__multi; window.eventCardHTML = w;
  }
  // seznam ve správě: označit koncept
  if (typeof window.renderEventAdminList === 'function' && !window.renderEventAdminList.__draft) {
    const orig = window.renderEventAdminList;
    const w = function () {
      const r = orig.apply(this, arguments);
      try {
        const all = [...((window.eventsData || eventsData).upcoming || []), ...((window.eventsData || eventsData).done || [])];
        const items = document.querySelectorAll('#eventAdminList .event-admin-item');
        items.forEach((it, i) => { const e = all[i]; if (e && e.draft && !it.querySelector('.ea-draft-mark')) { const s = it.querySelector('span'); if (s) s.insertAdjacentHTML('afterbegin', '<span class="ea-draft-mark">📝 KONCEPT</span> '); } });
      } catch (x) {}
      return r;
    };
    w.__draft = true; window.renderEventAdminList = w;
  }
  try { if (typeof updateEventAdminVisibility === 'function') updateEventAdminVisibility(); } catch (e) {}
  try { if (typeof renderEvents === 'function' && typeof eventsData !== 'undefined' && eventsData) renderEvents(); } catch (e) {}
})();
