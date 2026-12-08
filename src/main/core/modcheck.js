'use strict';
// Pojistka proti nekompatibilním modům: po stažení přečte fabric.mod.json všech modů
// ve složce mods/, porovná "depends" a "breaks" se skutečně přítomnými verzemi a mody,
// kterým nesedí závislost, ze hry vyřadí (smaže je – launcher je příště stáhne znovu
// a zkontroluje znovu). Hra se tak vždycky spustí, místo okna „Incompatible mods found!“.

const fs = require('fs');
const path = require('path');
const AdmZip = require('adm-zip');

// Tyhle závislosti neřešíme (hlídá je launcher sám nebo nejsou mody).
const SKIP = new Set(['minecraft', 'java', 'fabricloader', 'fabric-loader']);

/** Rozloží verzi ve stylu Fabricu (SemVer, build za + se ignoruje). null = nejde porovnat. */
function parse(v) {
  if (typeof v !== 'string') return null;
  const s = v.trim().split('+')[0];
  const m = s.match(/^(\d+(?:\.\d+)*)(?:-(.*))?$/);
  if (!m) return null;
  return { nums: m[1].split('.').map(Number), pre: m[2] === undefined ? null : m[2] };
}

function cmpPre(a, b) {
  // bez prerelease > s prerelease; prázdný prerelease („0.9.3-“) je nejnižší
  if (a === null && b === null) return 0;
  if (a === null) return 1;
  if (b === null) return -1;
  const pa = a === '' ? [] : a.split('.');
  const pb = b === '' ? [] : b.split('.');
  for (let i = 0; i < Math.max(pa.length, pb.length); i++) {
    if (pa[i] === undefined) return -1;
    if (pb[i] === undefined) return 1;
    const na = /^\d+$/.test(pa[i]), nb = /^\d+$/.test(pb[i]);
    if (na && nb) { const d = Number(pa[i]) - Number(pb[i]); if (d) return Math.sign(d); }
    else if (na !== nb) return na ? -1 : 1;
    else if (pa[i] !== pb[i]) return pa[i] < pb[i] ? -1 : 1;
  }
  return 0;
}

function cmp(a, b) {
  for (let i = 0; i < Math.max(a.nums.length, b.nums.length); i++) {
    const d = (a.nums[i] || 0) - (b.nums[i] || 0);
    if (d) return Math.sign(d);
  }
  return cmpPre(a.pre, b.pre);
}

/** Jedno omezení („>=0.9.3-“, „=0.9.2+mc26.3“, „~26.3“, „1.2.x“, „*“). undefined = neumíme posoudit. */
function one(ver, c) {
  c = c.trim();
  if (!c || c === '*') return true;
  const m = c.match(/^(>=|<=|>|<|=|~|\^)?\s*(.+)$/);
  const op = m[1] || '=';
  let raw = m[2];
  // x-rozsahy: 1.2.x → >=1.2.0- <1.3.0-
  const xr = raw.match(/^(\d+(?:\.\d+)*)\.[xX*]$/);
  if (xr && op === '=') {
    const lo = parse(xr[1] + '.0-'); const hiNums = xr[1].split('.').map(Number); hiNums[hiNums.length - 1]++;
    const hi = parse(hiNums.join('.') + '.0-');
    return cmp(ver, lo) >= 0 && cmp(ver, hi) < 0;
  }
  const t = parse(raw);
  if (!t) return undefined;
  const d = cmp(ver, t);
  switch (op) {
    case '>=': return d >= 0;
    case '<=': return d <= 0;
    case '>': return d > 0;
    case '<': return d < 0;
    case '=': return d === 0;
    case '~': { const hi = { nums: [t.nums[0], (t.nums[1] || 0) + 1], pre: '' }; return d >= 0 && cmp(ver, hi) < 0; }
    case '^': {
      const i = t.nums.findIndex((n) => n !== 0);
      const k = i < 0 ? t.nums.length - 1 : i;
      const nums = t.nums.slice(0, k + 1); nums[k]++;
      return d >= 0 && cmp(ver, { nums, pre: '' }) < 0;
    }
  }
  return undefined;
}

/** Splňuje verze predikát z fabric.mod.json? (řetězec = AND mezer, pole = OR). */
function satisfies(version, predicate) {
  const ver = parse(version);
  if (!ver) return true; // neznámý formát verze – raději nic nevyřazujeme
  const preds = Array.isArray(predicate) ? predicate : [predicate];
  if (!preds.length) return true;
  return preds.some((p) => String(p).split(/\s+/).filter(Boolean).every((c) => one(ver, c) !== false));
}

function readMeta(file) {
  try {
    const zip = new AdmZip(file);
    const e = zip.getEntry('fabric.mod.json');
    if (!e) return null;
    const j = JSON.parse(zip.readAsText(e).replace(/^﻿/, ''));
    const provides = new Set([j.id, ...(Array.isArray(j.provides) ? j.provides : [])]);
    const versionOf = {}; // id -> verze (vnořené moduly mají VLASTNÍ verzi, ne verzi hlavního modu)
    for (const id of provides) versionOf[id] = String(j.version || '');
    // vnořené jary (např. moduly Fabric API) taky něco poskytují
    for (const n of j.jars || []) {
      try {
        const inner = zip.getEntry(n.file);
        if (!inner) continue;
        const iz = new AdmZip(inner.getData());
        const ie = iz.getEntry('fabric.mod.json');
        if (!ie) continue;
        const ij = JSON.parse(iz.readAsText(ie).replace(/^﻿/, ''));
        provides.add(ij.id);
        versionOf[ij.id] = String(ij.version || '');
        for (const pid of Array.isArray(ij.provides) ? ij.provides : []) { provides.add(pid); if (!(pid in versionOf)) versionOf[pid] = String(ij.version || ''); }
      } catch { /* vnořený jar bez metadat */ }
    }
    return { id: j.id, version: String(j.version || ''), depends: j.depends || {}, breaks: j.breaks || {}, provides: [...provides], versionOf };
  } catch {
    return null;
  }
}

/**
 * Zkontroluje mody (pole cest k .jar) a vrátí, které je potřeba vyřadit.
 * Vrací { remove: [{file, id, reason}], mods: [...] }.
 */
function check(jarPaths) {
  const mods = jarPaths.map((f) => ({ file: f, meta: readMeta(f) })).filter((m) => m.meta);
  const removed = new Map(); // file -> důvod
  let changed = true;
  while (changed) {
    changed = false;
    const live = mods.filter((m) => !removed.has(m.file));
    const versions = new Map(); // id -> verze
    for (const m of live) for (const id of m.meta.provides) if (!versions.has(id)) versions.set(id, (m.meta.versionOf && m.meta.versionOf[id]) || m.meta.version);
    const goneIds = new Set();
    for (const m of mods) if (removed.has(m.file)) for (const id of m.meta.provides) if (!versions.has(id)) goneIds.add(id);
    for (const m of live) {
      let reason = null;
      for (const [dep, pred] of Object.entries(m.meta.depends)) {
        if (SKIP.has(dep)) continue;
        if (goneIds.has(dep)) { reason = `chybí ${dep}`; break; }
        if (versions.has(dep) && !satisfies(versions.get(dep), pred)) { reason = `potřebuje ${dep} ${JSON.stringify(pred)}, je ${versions.get(dep)}`; break; }
      }
      if (!reason) {
        for (const [dep, pred] of Object.entries(m.meta.breaks)) {
          if (SKIP.has(dep) || !versions.has(dep)) continue;
          if (satisfies(versions.get(dep), pred) && parse(versions.get(dep))) { reason = `nefunguje s ${dep} ${versions.get(dep)}`; break; }
        }
      }
      if (reason) { removed.set(m.file, reason); changed = true; }
    }
  }
  return {
    remove: mods.filter((m) => removed.has(m.file)).map((m) => ({ file: m.file, id: m.meta.id, reason: removed.get(m.file) })),
    mods
  };
}

/**
 * Zkontroluje složku mods/ a nekompatibilní mody vyřadí. Mody od launcheru (managed) smaže,
 * vlastní mody hráče jen přejmenuje na .jar.disabled (nikdy je nemaže). Vrací seznam vyřazených.
 */
async function enforce(modsDir, managed = new Set()) {
  let names = [];
  try { names = (await fs.promises.readdir(modsDir)).filter((f) => /\.jar$/i.test(f)); } catch { return []; }
  const { remove } = check(names.map((n) => path.join(modsDir, n)));
  for (const r of remove) {
    const name = path.basename(r.file);
    r.custom = !managed.has(name);
    if (r.custom) await fs.promises.rename(r.file, r.file + '.disabled').catch(() => {});
    else await fs.promises.rm(r.file, { force: true });
  }
  return remove;
}

module.exports = { satisfies, check, enforce, parse };
