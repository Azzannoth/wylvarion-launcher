'use strict';
// Hlídač modů: stáhne aktuální seznam modů z webu (jako launcher), vyřeší verze stejně
// jako launcher, stáhne všechny mody (i volitelné) a zkontroluje jejich fabric.mod.json.
// Když spolu některé verze nejdou, skončí chybou – GitHub pak pošle e-mail.
// Spouští se každý den (.github/workflows/check-mods.yml) a jde pustit i ručně: node scripts/check-mods.js

const fs = require('fs');
const os = require('os');
const path = require('path');
const { getJson } = require('../src/main/core/http');
const mods = require('../src/main/core/mods');
const modcheck = require('../src/main/core/modcheck');

(async () => {
  const local = JSON.parse(fs.readFileSync(path.join(__dirname, '..', 'config', 'launcher.json'), 'utf8'));
  let cfg = local;
  try { cfg = { ...local, ...(await getJson(local.remoteConfigUrl, { timeout: 15000 })) }; }
  catch (e) { console.log('Web config nejde načíst, kontroluji záložní config:', e.message); }
  const list = (cfg.mods || []).map((m) => ({ ...m, required: true }));
  const { files, missing, conflicts } = await mods.resolve(list, cfg.minecraft);
  console.log(`Minecraft ${cfg.minecraft}: ${files.length} souborů`);
  for (const f of files) console.log(`  ${f.slug.padEnd(24)} ${f.version}`);
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), 'wyl-mods-'));
  await mods.sync(dir, files);
  const { remove } = modcheck.check(files.map((f) => path.join(dir, f.filename)));
  const problems = [
    ...conflicts.map((c) => `konflikt: ${c}`),
    ...remove.map((r) => `${r.id}: ${r.reason}`),
    ...missing.map((m) => `chybí pro ${cfg.minecraft}: ${m.name}`)
  ];
  const summary = problems.length ? '## ❌ Mody launcheru nejdou dohromady\n\n' + problems.map((p) => `- ${p}`).join('\n') + '\n\nOprav připnuté verze ve `wylvarion.cz/api/launcher.php` (a v `config/launcher.json`).\n'
    : `## ✅ Mody launcheru jsou kompatibilní\n\n${files.length} souborů pro Minecraft ${cfg.minecraft}.\n`;
  if (process.env.GITHUB_STEP_SUMMARY) fs.appendFileSync(process.env.GITHUB_STEP_SUMMARY, summary);
  console.log(summary);
  // chybějící mod hru nerozbije (launcher ho jen nestáhne), konflikty ano
  process.exit(conflicts.length || remove.length ? 1 : 0);
})().catch((e) => { console.error(e); process.exit(2); });
