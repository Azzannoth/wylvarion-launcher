'use strict';
// Uložení nastavení a účtů. Tokeny účtu jsou šifrované systémovým úložištěm (safeStorage).

const fs = require('fs');
const path = require('path');
const { app, safeStorage } = require('electron');

const DEFAULTS = {
  root: null,
  memoryMb: null,
  shaderPreset: 'auto',
  optionalMods: {},
  afterLaunch: 'hide',
  autoJoin: false,
  width: null,
  height: null,
  firstRunDone: false
};

function file(name) {
  return path.join(app.getPath('userData'), name);
}

function loadSettings() {
  try {
    return { ...DEFAULTS, ...JSON.parse(fs.readFileSync(file('settings.json'), 'utf8')) };
  } catch {
    return { ...DEFAULTS };
  }
}

function saveSettings(s) {
  fs.mkdirSync(app.getPath('userData'), { recursive: true });
  fs.writeFileSync(file('settings.json'), JSON.stringify(s, null, 2));
}

// Víc účtů (páry/sourozenci na jednom PC): accounts.bin = { active: uuid, list: [účty] }.
// Starý soubor account.bin (jeden účet) se automaticky převede.
function readEncrypted(name) {
  const raw = fs.readFileSync(file(name));
  const json = safeStorage.isEncryptionAvailable() ? safeStorage.decryptString(raw) : raw.toString('utf8');
  return JSON.parse(json);
}

function loadAll() {
  try {
    const d = readEncrypted('accounts.bin');
    if (d && Array.isArray(d.list)) return d;
  } catch {
    /* zatím neexistuje */
  }
  try {
    const one = readEncrypted('account.bin');
    if (one && one.uuid) return { active: one.uuid, list: [one] };
  } catch {
    /* nic uloženého */
  }
  return { active: null, list: [] };
}

function saveAll(d) {
  fs.mkdirSync(app.getPath('userData'), { recursive: true });
  const json = JSON.stringify(d);
  const data = safeStorage.isEncryptionAvailable() ? safeStorage.encryptString(json) : Buffer.from(json, 'utf8');
  fs.writeFileSync(file('accounts.bin'), data, { mode: 0o600 });
  fs.rmSync(file('account.bin'), { force: true });
}

function loadAccount() {
  const d = loadAll();
  return d.list.find((a) => a.uuid === d.active) || d.list[0] || null;
}

/** Uloží účet (nový nebo obnovený token) a nastaví ho jako aktivní. */
function saveAccount(acc) {
  const d = loadAll();
  const i = d.list.findIndex((a) => a.uuid === acc.uuid);
  if (i >= 0) d.list[i] = acc;
  else d.list.push(acc);
  d.active = acc.uuid;
  saveAll(d);
}

function listAccounts() {
  const d = loadAll();
  const active = (d.list.find((a) => a.uuid === d.active) || d.list[0] || {}).uuid;
  return d.list.map((a) => ({ ...a, active: a.uuid === active }));
}

function switchAccount(uuid) {
  const d = loadAll();
  const acc = d.list.find((a) => a.uuid === uuid);
  if (!acc) return null;
  d.active = uuid;
  saveAll(d);
  return acc;
}

/** Odebere účet; když šlo o aktivní, aktivním se stane první zbývající. */
function removeAccount(uuid) {
  const d = loadAll();
  d.list = d.list.filter((a) => a.uuid !== uuid);
  if (d.active === uuid) d.active = d.list[0] ? d.list[0].uuid : null;
  saveAll(d);
  return loadAccount();
}

/** Odhlásí aktivní účet (ostatní uložené účty zůstanou). */
function clearAccount() {
  const acc = loadAccount();
  return acc ? removeAccount(acc.uuid) : null;
}

module.exports = { loadSettings, saveSettings, loadAccount, saveAccount, clearAccount, listAccounts, switchAccount, removeAccount };
