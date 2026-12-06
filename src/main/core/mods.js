'use strict';
// Mody a shadery z Modrinthu.
// Launcher si pamatuje, které soubory v mods/ nainstaloval sám (managed.json),
// takže vlastní .jar soubory hráče nikdy nemaže.

const fs = require('fs');
const path = require('path');
const { getJson, download, pool } = require('./http');

const API = 'https://api.modrinth.com/v2';

function q(obj) {
  return encodeURIComponent(JSON.stringify(obj));
}

/** Najde nejnovější verzi projektu pro danou verzi hry a loader. */
async function latestVersion(projectId, gameVersion, loaders) {
  const list = await getJson(`${API}/project/${encodeURIComponent(projectId)}/version?loaders=${q(loaders)}&game_versions=${q([gameVersion])}`);
  if (!list.length) return null;
  return list.find((v) => v.version_type === 'release') || list[0];
}

function primaryFile(version) {
  return version.files.find((f) => f.primary) || version.files[0];
}

async function versionById(id) {
  return getJson(`${API}/version/${encodeURIComponent(id)}`);
}

/** Konkrétní verze projektu podle ID verze nebo čísla verze (připnutí v konfiguraci). */
async function pinnedVersion(projectId, version) {
  try {
    return await versionById(version);
  } catch {
    return getJson(`${API}/project/${encodeURIComponent(projectId)}/version/${encodeURIComponent(version)}`);
  }
}

function fileEntry(v, m) {
  const f = primaryFile(v);
  return {
    projectId: v.project_id,
    versionId: v.id,
    slug: m.id,
    name: m.name,
    version: v.version_number,
    filename: f.filename,
    url: f.url,
    sha1: f.hashes && f.hashes.sha1,
    size: f.size
  };
}

/** Všechny verze projektu pro danou verzi hry a loader (nejnovější první). */
async function allVersions(projectId, gameVersion, loaders) {
  return getJson(`${API}/project/${encodeURIComponent(projectId)}/version?loaders=${q(loaders)}&game_versions=${q([gameVersion])}`);
}

/**
 * Sestaví seznam souborů k instalaci včetně povinných závislostí.
 * wanted: [{id, name, required, version?}] – vybrané mody; version připne konkrétní verzi.
 * Pravidla (aby se nikdy nesešly nekompatibilní verze):
 *  1. Verze připnutá v konfiguraci platí vždy.
 *  2. Když nepřipnutý mod chce přesnou verzi připnutého modu (např. nový Iris → jiný Sodium),
 *     vezme se starší verze toho nepřipnutého modu, která s připnutou verzí sedí.
 *  3. Když chce přesnou verzi nepřipnutého modu, použije se ta (Iris → Sodium).
 * Vrací { files, missing: [{id, name}], conflicts: [text] }.
 */
async function resolve(wanted, gameVersion, loader = 'fabric') {
  const chosen = new Map(); // projectId -> {v, m}
  const missing = [];
  const fixed = new Set(); // projectId připnuté v konfiguraci
  const queue = wanted.map((m) => ({ id: m.id, name: m.name || m.id, version: m.version }));
  const seen = new Set();

  const enqueueDeps = (v) => {
    for (const dep of v.dependencies || []) {
      if (dep.dependency_type !== 'required' || !dep.project_id) continue;
      if (!seen.has(dep.project_id) && !chosen.has(dep.project_id)) queue.push({ id: dep.project_id, name: dep.project_id, dependency: true });
    }
  };

  while (queue.length) {
    const batch = queue.splice(0, 8).filter((m) => !seen.has(m.id));
    batch.forEach((m) => seen.add(m.id));
    await Promise.all(
      batch.map(async (m) => {
        let v;
        try {
          v = m.version ? await pinnedVersion(m.id, m.version) : await latestVersion(m.id, gameVersion, [loader]);
        } catch {
          v = null;
        }
        if (!v) {
          // Hlásíme jen mody ze seznamu. Chybějící závislost bývá chyba v metadatech
          // (např. Zoomify uvádí KotlinLangForge pro Forge i u Fabric verze) a hra jede i bez ní.
          if (!m.dependency) missing.push(m);
          return;
        }
        if (m.version && !m.dependency) fixed.add(v.project_id);
        if (!chosen.has(v.project_id)) chosen.set(v.project_id, { v, m });
        seen.add(v.project_id);
        enqueueDeps(v);
      })
    );
  }

  const exactDeps = (v) => (v.dependencies || []).filter((d) => d.dependency_type === 'required' && d.version_id && d.project_id);
  const okFor = (v) => exactDeps(v).every((d) => !chosen.has(d.project_id) || !fixed.has(d.project_id) || chosen.get(d.project_id).v.id === d.version_id);
  const conflicts = [];

  // Opakujeme, dokud se něco mění (výměna verze může přinést nové požadavky).
  for (let round = 0; round < 6; round++) {
    let changed = false;
    for (const [pid, cur] of [...chosen]) {
      for (const d of exactDeps(cur.v)) {
        const target = chosen.get(d.project_id);
        if (!target || target.v.id === d.version_id) continue;
        if (fixed.has(d.project_id)) {
          // pravidlo 2: připnutá verze vyhrává, tenhle mod přejde na kompatibilní verzi
          if (fixed.has(pid)) { conflicts.push(`${cur.m.name}: připnutá verze nesedí s připnutou verzí ${target.m.name}`); continue; }
          let alt = null;
          try { alt = (await allVersions(pid, gameVersion, [loader])).find((x) => x.id !== cur.v.id && okFor(x)); } catch { /* nic */ }
          if (alt) { chosen.set(pid, { v: alt, m: cur.m }); changed = true; }
          else conflicts.push(`${cur.m.name}: žádná verze nesedí s ${target.m.name} ${target.v.version_number}`);
          break;
        }
        // pravidlo 3: předepsaná verze nepřipnutého modu
        try {
          const v = await versionById(d.version_id);
          if ((v.loaders || []).includes(loader) && (v.game_versions || []).includes(gameVersion)) {
            chosen.set(d.project_id, { v, m: target.m });
            changed = true;
          }
        } catch { /* předepsanou verzi se nepodařilo načíst, necháme nejnovější */ }
      }
    }
    if (!changed) break;
  }
  const files = [...chosen.values()].map(({ v, m }) => fileEntry(v, m));
  return { files, missing, conflicts };
}

async function readManaged(modsDir) {
  try {
    return JSON.parse(await fs.promises.readFile(path.join(modsDir, '.wylvarion-managed.json'), 'utf8'));
  } catch {
    return { files: [] };
  }
}

/**
 * Synchronizuje složku mods/: stáhne chybějící, smaže staré verze, které launcher dřív nainstaloval.
 */
async function sync(modsDir, files, progress = () => {}) {
  await fs.promises.mkdir(modsDir, { recursive: true });
  const managed = await readManaged(modsDir);
  const keep = new Set(files.map((f) => f.filename));
  for (const old of managed.files || []) {
    if (!keep.has(old)) await fs.promises.rm(path.join(modsDir, old), { force: true });
  }
  let done = 0;
  await pool(files, 6, async (f) => {
    await download(f.url, path.join(modsDir, f.filename), { sha1: f.sha1, size: f.size });
    done++;
    progress({ stage: 'mods', text: 'Stahuji mody…', done, total: files.length });
  });
  await fs.promises.writeFile(
    path.join(modsDir, '.wylvarion-managed.json'),
    JSON.stringify({ updated: new Date().toISOString(), files: files.map((f) => f.filename) }, null, 2)
  );
}

/** Seznam vlastních .jar souborů hráče (ty, které neinstaloval launcher). */
async function customMods(modsDir) {
  const managed = new Set((await readManaged(modsDir)).files || []);
  try {
    return (await fs.promises.readdir(modsDir)).filter((f) => /\.jar(\.disabled)?$/i.test(f) && !managed.has(f));
  } catch {
    return [];
  }
}

async function search(query, gameVersion) {
  const facets = q([['categories:fabric'], [`versions:${gameVersion}`], ['project_type:mod']]);
  const res = await getJson(`${API}/search?query=${encodeURIComponent(query)}&limit=20&facets=${facets}`);
  return res.hits.map((h) => ({ id: h.slug, name: h.title, desc: h.description, icon: h.icon_url, downloads: h.downloads }));
}

/**
 * Stáhne shader pack a nastaví ho v Iris. id=null shadery vypne.
 */
async function applyShader(dirs, shaderId, gameVersion) {
  const irisCfg = path.join(dirs.config, 'iris.properties');
  await fs.promises.mkdir(dirs.config, { recursive: true });
  let props = {};
  try {
    for (const line of (await fs.promises.readFile(irisCfg, 'utf8')).split(/\r?\n/)) {
      const m = line.match(/^([^#=]+)=(.*)$/);
      if (m) props[m[1].trim()] = m[2].trim();
    }
  } catch {
    /* soubor ještě neexistuje */
  }
  if (!shaderId) {
    props.enableShaders = 'false';
  } else {
    let v = null;
    for (const gv of [gameVersion, null]) {
      const url = `${API}/project/${encodeURIComponent(shaderId)}/version?loaders=${q(['iris'])}${gv ? `&game_versions=${q([gv])}` : ''}`;
      const list = await getJson(url).catch(() => []);
      if (list.length) {
        v = list[0];
        break;
      }
    }
    if (!v) throw new Error(`Shader „${shaderId}“ se nepodařilo najít.`);
    const f = primaryFile(v);
    await download(f.url, path.join(dirs.shaderpacks, f.filename), { sha1: f.hashes && f.hashes.sha1, size: f.size });
    props.shaderPack = f.filename;
    props.enableShaders = 'true';
  }
  const out = Object.entries(props).map(([k, val]) => `${k}=${val}`).join('\n') + '\n';
  await fs.promises.writeFile(irisCfg, out);
  return props.shaderPack || null;
}

/** Odhad výkonu grafiky z informací o GPU (Electron app.getGPUInfo). */
function gpuTier(gpuInfo) {
  const devices = (gpuInfo && gpuInfo.gpuDevice) || [];
  const names = devices
    .map((d) => `${d.vendorString || ''} ${d.deviceString || ''} ${d.driverVendor || ''}`)
    .join(' ')
    .toLowerCase();
  const ids = devices.map((d) => d.vendorId);
  const hasNvidia = ids.includes(0x10de) || /nvidia|geforce|rtx|gtx/.test(names);
  const hasAmdDiscrete = /radeon (rx|pro)|rx \d{3,4}/.test(names);
  const appleHigh = /apple m\d (pro|max|ultra)/.test(names);
  if (/rtx|rx 6[7-9]|rx 7|rx 9|gtx 1[06-8]|gtx 16/.test(names) || appleHigh) return 'high';
  if (hasNvidia || hasAmdDiscrete || /apple m\d/.test(names) || /arc a\d/.test(names)) return 'medium';
  return 'low';
}

module.exports = { resolve, sync, customMods, search, applyShader, gpuTier, latestVersion };
