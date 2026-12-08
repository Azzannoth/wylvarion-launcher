'use strict';
const test = require('node:test');
const assert = require('node:assert');
const path = require('path');

const rules = require('../src/main/core/rules');
const { mavenPath, layout } = require('../src/main/core/paths');
const { collectLibraries, libKey } = require('../src/main/core/minecraft');
const { buildCommand, redact } = require('../src/main/core/launch');
const { varint, readVarint } = require('../src/main/core/status');
const { gpuTier } = require('../src/main/core/mods');
const { pkce, authorizeUrl } = require('../src/main/core/auth');

const win = { name: 'windows', arch: 'x64' };
const linux = { name: 'linux', arch: 'x64' };

test('rules: os allow/disallow', () => {
  const r = [{ action: 'allow' }, { action: 'disallow', os: { name: 'osx' } }];
  assert.equal(rules.allowed(r, win), true);
  assert.equal(rules.allowed(r, { name: 'osx', arch: 'arm64' }), false);
  assert.equal(rules.allowed([{ action: 'allow', os: { name: 'windows' } }], linux), false);
});

test('rules: features + substitute', () => {
  const args = ['--a', { rules: [{ action: 'allow', features: { is_quick_play_multiplayer: true } }], value: ['--quickPlayMultiplayer', '${quickPlayMultiplayer}'] }];
  assert.deepEqual(rules.expandArgs(args, win, {}), ['--a']);
  const out = rules.expandArgs(args, win, { is_quick_play_multiplayer: true }).map((a) => rules.substitute(a, { quickPlayMultiplayer: 'play.wylvarion.cz' }));
  assert.deepEqual(out, ['--a', '--quickPlayMultiplayer', 'play.wylvarion.cz']);
  assert.equal(rules.substitute('${unknown}', {}), '${unknown}');
});

test('mavenPath', () => {
  assert.equal(mavenPath('net.fabricmc:fabric-loader:0.20.1').replace(/\\/g, '/'), 'net/fabricmc/fabric-loader/0.20.1/fabric-loader-0.20.1.jar');
  assert.equal(mavenPath('org.lwjgl:lwjgl:3.3.3:natives-windows').replace(/\\/g, '/'), 'org/lwjgl/lwjgl/3.3.3/lwjgl-3.3.3-natives-windows.jar');
});

test('collectLibraries: fabric overrides vanilla ASM, natives picked', () => {
  const dirs = layout('/tmp/wyl');
  const vanilla = {
    libraries: [
      { name: 'org.ow2.asm:asm:9.6', downloads: { artifact: { path: 'org/ow2/asm/asm/9.6/asm-9.6.jar', url: 'https://x/asm96', sha1: 'a' } } },
      { name: 'org.lwjgl:lwjgl:3.3.3:natives-windows', downloads: { artifact: { path: 'n.jar', url: 'https://x/n', sha1: 'b' } }, rules: [{ action: 'allow', os: { name: 'windows' } }] },
      { name: 'org.lwjgl:lwjgl:3.3.3:natives-linux', downloads: { artifact: { path: 'l.jar', url: 'https://x/l', sha1: 'c' } }, rules: [{ action: 'allow', os: { name: 'linux' } }] }
    ]
  };
  const fabric = { libraries: [{ name: 'org.ow2.asm:asm:9.8', url: 'https://maven.fabricmc.net/' }] };
  const libs = collectLibraries(dirs, vanilla, fabric, win);
  const asm = libs.classpath.filter((l) => l.name.startsWith('org.ow2.asm:asm:'));
  assert.equal(asm.length, 1);
  assert.equal(asm[0].name, 'org.ow2.asm:asm:9.8');
  assert.equal(libs.natives.length, 1);
  assert.match(libs.natives[0].name, /natives-windows/);
  assert.notEqual(libKey('a:b:1'), libKey('a:b:1:natives-windows'));
});

test('buildCommand: quick play, memory, token redaction', () => {
  const dirs = layout('/tmp/wyl');
  const install = {
    vanilla: {
      id: '26.3',
      mainClass: 'net.minecraft.client.main.Main',
      assetIndex: { id: '30' },
      arguments: {
        jvm: ['-Djava.library.path=${natives_directory}', '-cp', '${classpath}'],
        game: ['--username', '${auth_player_name}', '--accessToken', '${auth_access_token}', { rules: [{ action: 'allow', features: { is_quick_play_multiplayer: true } }], value: ['--quickPlayMultiplayer', '${quickPlayMultiplayer}'] }]
      }
    },
    fabric: { id: 'fabric-loader-0.20.1-26.3', mainClass: 'net.fabricmc.loader.impl.launch.knot.KnotClient', arguments: { jvm: ['-DFabricMcEmu= net.minecraft.client.main.Main '], game: [] } },
    clientJar: '/tmp/wyl/client.jar',
    libs: { classpath: [{ path: '/tmp/a.jar' }, { path: '/tmp/b.jar' }] },
    nativesDir: '/tmp/wyl/natives',
    logging: null
  };
  const cmd = buildCommand({ install, dirs, account: { name: 'Steve', uuid: 'u', accessToken: 'SECRET' }, server: { host: 'play.wylvarion.cz', port: 25565 }, memoryMb: 6144, env: linux });
  assert.equal(cmd.mainClass, 'net.fabricmc.loader.impl.launch.knot.KnotClient');
  assert.ok(cmd.args.includes('-Xmx6144M'));
  assert.ok(cmd.args.includes('/tmp/a.jar:/tmp/b.jar:/tmp/wyl/client.jar'));
  const i = cmd.args.indexOf('--quickPlayMultiplayer');
  assert.equal(cmd.args[i + 1], 'play.wylvarion.cz');
  assert.ok(!cmd.args.some((a) => a.includes('${')));
  assert.ok(!redact(cmd.args, 'SECRET').includes('SECRET'));
  const winCmd = buildCommand({ install, dirs, account: { name: 'S', uuid: 'u', accessToken: 't' }, server: { host: 'h', port: 25570 }, memoryMb: 4096, env: win });
  assert.ok(winCmd.args.includes('/tmp/a.jar;/tmp/b.jar;/tmp/wyl/client.jar'));
  assert.equal(winCmd.args[winCmd.args.indexOf('--quickPlayMultiplayer') + 1], 'h:25570');
});

test('varint roundtrip', () => {
  for (const n of [0, 1, 127, 128, 300, 25565, 2147483647]) {
    const buf = varint(n);
    assert.equal(readVarint(buf, 0).value, n);
  }
});

test('gpuTier', () => {
  const g = (s) => gpuTier({ gpuDevice: [{ vendorString: '', deviceString: s }] });
  assert.equal(g('NVIDIA GeForce RTX 3060'), 'high');
  assert.equal(g('Intel(R) UHD Graphics 620'), 'low');
  assert.equal(g('NVIDIA GeForce MX150'), 'medium');
  assert.equal(gpuTier(null), 'low');
});

test('pkce + authorizeUrl', () => {
  const p = pkce();
  assert.ok(p.verifier.length >= 43);
  const u = new URL(authorizeUrl('abc', 'https://login.microsoftonline.com/common/oauth2/nativeclient', p.challenge, 'st'));
  assert.equal(u.searchParams.get('client_id'), 'abc');
  assert.equal(u.searchParams.get('code_challenge_method'), 'S256');
  assert.match(u.searchParams.get('scope'), /XboxLive\.signin/);
});

test('servers.dat: přidá Wylvarion s povoleným resource packem a zachová ostatní servery', () => {
  const fs = require('fs');
  const os = require('os');
  const path = require('path');
  const { ensureServer, _nbt } = require('../src/main/core/servers');
  const { reader, writer, T } = _nbt;
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), 'wylsrv-'));
  const server = { name: 'Wylvarion', host: 'play.wylvarion.cz', port: 25565 };
  const read = () => reader(fs.readFileSync(path.join(dir, 'servers.dat'))).root().value.find((e) => e.name === 'servers').value.items;
  const field = (s, n) => (s.find((e) => e.name === n) || {}).value;

  // nový soubor
  assert.equal(ensureServer(dir, server), true);
  let items = read();
  assert.equal(items.length, 1);
  assert.equal(field(items[0], 'ip'), 'play.wylvarion.cz');
  assert.equal(field(items[0], 'acceptTextures'), 1);
  assert.equal(ensureServer(dir, server), false);

  // existující seznam s jiným serverem a skrytým záznamem z Quick Play
  const other = [{ type: T.STRING, name: 'name', value: 'Jiný' }, { type: T.STRING, name: 'ip', value: 'mc.example.com' }, { type: T.STRING, name: 'icon', value: 'abc' }];
  const hidden = [{ type: T.STRING, name: 'name', value: 'Minecraft Server' }, { type: T.STRING, name: 'ip', value: 'play.wylvarion.cz' }, { type: T.BYTE, name: 'hidden', value: 1 }];
  const buf = writer().root('', [{ type: T.LIST, name: 'servers', value: { type: T.COMPOUND, items: [other, hidden] } }]);
  fs.writeFileSync(path.join(dir, 'servers.dat'), buf);
  assert.equal(ensureServer(dir, server), true);
  items = read();
  assert.equal(items.length, 2);
  // skrytý záznam z Quick Play se zviditelní a přesune nahoru, ostatní servery zůstanou
  assert.equal(field(items[0], 'ip'), 'play.wylvarion.cz');
  assert.equal(field(items[0], 'acceptTextures'), 1);
  assert.equal(field(items[0], 'hidden'), undefined);
  assert.equal(field(items[1], 'icon'), 'abc');
  // zápis a čtení dají stejná data
  const again = fs.readFileSync(path.join(dir, 'servers.dat'));
  const r = reader(again).root();
  assert.deepEqual(writer().root(r.name, r.value), again);
});

test('skins: kontrola PNG, knihovna a odeslání na Mojang API', async () => {
  const fs = require('fs');
  const os = require('os');
  const zlib = require('zlib');
  const skins = require('../src/main/core/skins');
  const png = (w, h) => {
    const crcTable = Array.from({ length: 256 }, (_, n) => { let c = n; for (let k = 0; k < 8; k++) c = c & 1 ? 0xedb88320 ^ (c >>> 1) : c >>> 1; return c >>> 0; });
    const crc = (b) => { let c = 0xffffffff; for (const x of b) c = crcTable[(c ^ x) & 0xff] ^ (c >>> 8); return (c ^ 0xffffffff) >>> 0; };
    const chunk = (t, d) => { const len = Buffer.alloc(4); len.writeUInt32BE(d.length); const td = Buffer.concat([Buffer.from(t), d]); const c = Buffer.alloc(4); c.writeUInt32BE(crc(td)); return Buffer.concat([len, td, c]); };
    const ihdr = Buffer.alloc(13); ihdr.writeUInt32BE(w, 0); ihdr.writeUInt32BE(h, 4); ihdr[8] = 8; ihdr[9] = 6;
    const raw = Buffer.alloc((w * 4 + 1) * h);
    return Buffer.concat([Buffer.from([0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a]), chunk('IHDR', ihdr), chunk('IDAT', zlib.deflateSync(raw)), chunk('IEND', Buffer.alloc(0))]);
  };
  const ok = png(64, 64);
  assert.deepEqual(skins.pngSize(ok), { width: 64, height: 64 });
  skins.checkSkin(ok);
  skins.checkSkin(png(64, 32));
  assert.throws(() => skins.checkSkin(png(128, 128)), /64×64/);
  assert.throws(() => skins.checkSkin(Buffer.from('nope')), /PNG/);

  const dir = fs.mkdtempSync(path.join(os.tmpdir(), 'wylskin-'));
  const lib = skins.library(dir);
  const id = lib.add(ok, 'Rytíř', 'slim');
  assert.equal(lib.add(ok, 'Rytíř 2', 'slim'), id); // stejný obrázek se neuloží dvakrát
  assert.equal(lib.list().length, 1);
  assert.equal(lib.list()[0].name, 'Rytíř 2');
  assert.ok(lib.get(id).png.equals(ok));
  lib.remove(id);
  assert.equal(lib.list().length, 0);

  const realFetch = global.fetch;
  const calls = [];
  global.fetch = async (url, opts) => {
    calls.push({ url, opts });
    if (url.endsWith('/capes/active') && opts.method === 'PUT') return new Response('{"errorMessage":"cape not owned"}', { status: 400 });
    return new Response(JSON.stringify({ id: 'u', name: 'Hrac', skins: [{ state: 'ACTIVE', url: 'http://textures.minecraft.net/texture/x', variant: 'SLIM' }], capes: [] }), { status: 200 });
  };
  try {
    const prof = await skins.upload('TOKEN', ok, 'slim');
    assert.equal(calls[0].url, 'https://api.minecraftservices.com/minecraft/profile/skins');
    assert.equal(calls[0].opts.method, 'POST');
    assert.equal(calls[0].opts.headers.Authorization, 'Bearer TOKEN');
    assert.equal(calls[0].opts.body.get('variant'), 'slim');
    assert.equal((await calls[0].opts.body.get('file').arrayBuffer()).byteLength, ok.length);
    assert.deepEqual(skins.activeSkin(prof), { url: 'http://textures.minecraft.net/texture/x', variant: 'SLIM' });
    await assert.rejects(skins.setCape('TOKEN', 'abc'), /cape not owned/);
    await skins.setCape('TOKEN', null);
    assert.equal(calls.at(-1).opts.method, 'DELETE');
    assert.equal(calls.length, 3); // změny se při chybě neopakují
  } finally {
    global.fetch = realFetch;
  }
});

test('mody: přesná verze předepsaná závislostí má přednost (Iris → Sodium 0.9.2)', async () => {
  const { resolve } = require('../src/main/core/mods');
  const ver = (id, project, number, deps = []) => ({
    id, project_id: project, version_number: number, version_type: 'release', loaders: ['fabric'], game_versions: ['26.3'],
    dependencies: deps, files: [{ primary: true, filename: `${project}-${number}.jar`, url: `https://cdn/${id}`, hashes: { sha1: id }, size: 1 }]
  });
  const versions = {
    sodiumNew: ver('tFcTKXDx', 'AANobbMI', '0.9.3'),
    sodiumOld: ver('bAZQdGpg', 'AANobbMI', '0.9.2'),
    iris: ver('irisV', 'YL57xq9U', '1.11.7', [{ project_id: 'AANobbMI', version_id: 'bAZQdGpg', dependency_type: 'required' }]),
    fapi: ver('fapiV', 'P7dR8mSH', '1.0', [{ project_id: '1vrSzlao', dependency_type: 'required' }]),
    zoom: ver('zoomOld', 'w7ThoJFB', '2.0')
  };
  const realFetch = global.fetch;
  global.fetch = async (url) => {
    const u = decodeURIComponent(url);
    let body;
    if (u.includes('/version/bAZQdGpg')) body = versions.sodiumOld;
    else if (u.includes('/project/sodium/version') || u.includes('/project/AANobbMI/version')) body = [versions.sodiumNew, versions.sodiumOld];
    else if (u.includes('/project/iris/version')) body = [versions.iris];
    else if (u.includes('/project/fabric-api/version')) body = [versions.fapi];
    else if (u.includes('/version/zoomOld')) body = versions.zoom;
    else return new Response('not found', { status: 404 });
    return new Response(JSON.stringify(body), { status: 200 });
  };
  try {
    const { files, missing } = await resolve(
      [{ id: 'fabric-api' }, { id: 'sodium' }, { id: 'iris' }, { id: 'zoomify', version: 'zoomOld' }],
      '26.3'
    );
    const by = Object.fromEntries(files.map((f) => [f.projectId, f.version]));
    assert.equal(by.AANobbMI, '0.9.2');
    assert.equal(by.YL57xq9U, '1.11.7');
    assert.equal(by.w7ThoJFB, '2.0');
    assert.equal(files.length, 4);
    assert.equal(missing.length, 0); // chybějící závislost (1vrSzlao) se nehlásí
  } finally {
    global.fetch = realFetch;
  }
});

test('buildCommand: bez přímého připojení se hra otevře v menu', () => {
  const { buildCommand } = require('../src/main/core/launch');
  const install = {
    vanilla: { id: '26.3', mainClass: 'M', assetIndex: { id: '1' }, arguments: { jvm: [], game: [{ rules: [{ action: 'allow', features: { is_quick_play_multiplayer: true } }], value: ['--quickPlayMultiplayer', '${quickPlayMultiplayer}'] }] } },
    fabric: null, clientJar: 'c.jar', libs: { classpath: [] }, nativesDir: 'n', logging: null
  };
  const dirs = { game: 'g', assets: 'a', libraries: 'l' };
  const base = { install, dirs, account: { name: 'S', uuid: 'u', accessToken: 't' }, server: { host: 'play.wylvarion.cz', port: 25565 }, env: { name: 'linux', arch: 'x64' } };
  assert.ok(!buildCommand({ ...base, quickPlay: false }).args.includes('--quickPlayMultiplayer'));
  assert.ok(buildCommand({ ...base, quickPlay: true }).args.includes('--quickPlayMultiplayer'));
});

test('serverpack: uloží pack do mezipaměti hry, beze změny nestahuje, pamatuje si UUID od serveru', async () => {
  const fs = require('fs');
  const os = require('os');
  const crypto = require('crypto');
  const { prefetch, nameUuid } = require('../src/main/core/serverpack');
  assert.equal(nameUuid('test'), '098f6bcd-4621-3373-8ade-4e832627b4f6'); // stejné jako Java UUID.nameUUIDFromBytes

  const root = fs.mkdtempSync(path.join(os.tmpdir(), 'wylpack-'));
  const dirs = { root, game: path.join(root, 'game') };
  const url = 'https://github.com/x/y/releases/download/1.1/generated.zip';
  let body = Buffer.from('PACK-v1');
  let etag = '"v1"';
  let gets = 0;
  const realFetch = global.fetch;
  global.fetch = async (u, opts = {}) => {
    if (opts.method === 'HEAD') return new Response(null, { status: 200, headers: { etag, 'content-length': String(body.length) } });
    gets++;
    return new Response(body, { status: 200 });
  };
  const sha = (b) => crypto.createHash('sha1').update(b).digest('hex');
  try {
    const r1 = await prefetch(dirs, { url });
    assert.equal(r1.downloaded, true);
    const uid = nameUuid(url);
    assert.ok(fs.readFileSync(path.join(dirs.game, 'downloads', uid, sha(body))).equals(body));

    const r2 = await prefetch(dirs, { url });
    assert.equal(r2.downloaded, false);
    assert.equal(gets, 1);

    // hra pack uložila pod jiným UUID (plugin ho určil sám) – launcher se to naučí
    const other = '11111111-2222-3333-8444-555555555555';
    fs.mkdirSync(path.join(dirs.game, 'downloads', other), { recursive: true });
    fs.copyFileSync(path.join(dirs.game, 'downloads', uid, sha(body)), path.join(dirs.game, 'downloads', other, sha(body)));

    body = Buffer.from('PACK-v2-new');
    etag = '"v2"';
    const r3 = await prefetch(dirs, { url });
    assert.equal(r3.downloaded, true);
    assert.ok(fs.existsSync(path.join(dirs.game, 'downloads', other, sha(body))));
    assert.ok(fs.existsSync(path.join(dirs.game, 'downloads', uid, sha(body))));
  } finally {
    global.fetch = realFetch;
  }
});

test('serverpack: pack se zapne jako lokální resource pack a vlastní packy hráče zůstanou', () => {
  const fs = require('fs');
  const os = require('os');
  const { installLocal, LOCAL_ID } = require('../src/main/core/serverpack');
  const root = fs.mkdtempSync(path.join(os.tmpdir(), 'wylloc-'));
  const dirs = { root, game: path.join(root, 'game') };
  const master = path.join(root, 'm.zip');
  fs.writeFileSync(master, 'ZIPDATA');
  fs.mkdirSync(dirs.game, { recursive: true });

  // první spuštění bez options.txt
  installLocal(dirs, master);
  let opts = fs.readFileSync(path.join(dirs.game, 'options.txt'), 'utf8');
  assert.match(opts, /^resourcePacks:\["vanilla","file\/wylvarion-server\.zip"\]$/m);
  assert.equal(fs.readFileSync(path.join(dirs.game, 'resourcepacks', 'wylvarion-server.zip'), 'utf8'), 'ZIPDATA');

  // hráč má vlastní pack a další volby
  fs.writeFileSync(path.join(dirs.game, 'options.txt'), 'version:4000\nresourcePacks:["vanilla","file/wylvarion-server.zip","file/Faithful.zip"]\nfov:0.5\n');
  installLocal(dirs, master);
  opts = fs.readFileSync(path.join(dirs.game, 'options.txt'), 'utf8');
  assert.match(opts, /^resourcePacks:\["vanilla","file\/Faithful\.zip","file\/wylvarion-server\.zip"\]$/m);
  assert.match(opts, /^fov:0\.5$/m);
  assert.match(opts, /^version:4000$/m);
  assert.ok(!opts.includes('incompatibleResourcePacks'));
  // starší verze launcheru ho dala mezi nekompatibilní – to se musí odstranit, jinak ho hra nezapne
  fs.writeFileSync(path.join(dirs.game, 'options.txt'), `resourcePacks:["vanilla","${LOCAL_ID}"]\nincompatibleResourcePacks:["${LOCAL_ID}","file/Old.zip"]\n`);
  installLocal(dirs, master);
  opts = fs.readFileSync(path.join(dirs.game, 'options.txt'), 'utf8');
  assert.match(opts, /^incompatibleResourcePacks:\["file\/Old\.zip"\]$/m);
});

test('servers.dat: s lokálním packem se pack od serveru odmítne', () => {
  const fs = require('fs');
  const os = require('os');
  const { ensureServer, _nbt } = require('../src/main/core/servers');
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), 'wylsrv2-'));
  const server = { name: 'Wylvarion', host: 'play.wylvarion.cz', port: 25565 };
  const at = () => _nbt.reader(fs.readFileSync(path.join(dir, 'servers.dat'))).root().value.find((e) => e.name === 'servers').value.items[0].find((e) => e.name === 'acceptTextures').value;
  ensureServer(dir, server);
  assert.equal(at(), 1);
  ensureServer(dir, server, { acceptTextures: 0 });
  assert.equal(at(), 0);
});

test('intro: spojí části, ověří SHA-1, vybere balíček a nechá ostatní volby modu', async () => {
  const fs = require('fs');
  const os = require('os');
  const crypto = require('crypto');
  const intro = require('../src/main/core/intro');
  const root = fs.mkdtempSync(path.join(os.tmpdir(), 'wylintro-'));
  const dirs = { root, game: path.join(root, 'game') };
  const whole = Buffer.from('INTRO-ZIP-' + 'x'.repeat(1000));
  const parts = { part_00: whole.subarray(0, 600), part_01: whole.subarray(600) };
  const manifest = { id: 'wylvarion_test', version: '1', file: 'wylvarion-intro.zip', size: whole.length, sha1: crypto.createHash('sha1').update(whole).digest('hex'), parts: ['part_00', 'part_01'] };
  let gets = 0;
  const realFetch = global.fetch;
  global.fetch = async (url) => {
    const name = url.split('/').pop();
    if (name === 'manifest.json') return new Response(JSON.stringify(manifest), { status: 200 });
    gets++;
    return new Response(parts[name], { status: 200 });
  };
  try {
    fs.mkdirSync(path.join(dirs.game, 'config'), { recursive: true });
    fs.writeFileSync(path.join(dirs.game, 'config', 'reimagined-intro.json'), JSON.stringify({ introVolume: 0.4, selectedPack: 'mojang_reimagined' }));
    const cfg = { manifest: 'https://raw.example/intro-pack/manifest.json' };
    const r = await intro.prepare(dirs, cfg, 'wylvarion');
    assert.equal(r.downloaded, true);
    assert.ok(fs.readFileSync(path.join(dirs.game, 'intros', 'wylvarion-intro.zip')).equals(whole));
    const modCfg = JSON.parse(fs.readFileSync(path.join(dirs.game, 'config', 'reimagined-intro.json'), 'utf8'));
    assert.equal(modCfg.selectedPack, 'wylvarion_test');
    assert.equal(modCfg.introVolume, 0.4);
    assert.equal(modCfg.enableIntro, true);
    // beze změny se znovu nestahuje
    const r2 = await intro.prepare(dirs, cfg, 'wylvarion');
    assert.equal(r2.downloaded, false);
    assert.equal(gets, 2);
    // hráč chce původní intro
    await intro.prepare(dirs, cfg, 'mojang');
    assert.equal(JSON.parse(fs.readFileSync(path.join(dirs.game, 'config', 'reimagined-intro.json'), 'utf8')).selectedPack, 'mojang_reimagined');
    // poškozené stažení se neuloží
    fs.rmSync(path.join(dirs.root, 'intro-state.json'));
    parts.part_01 = Buffer.from('rozbite');
    await assert.rejects(intro.prepare(dirs, cfg, 'wylvarion'), /nestáhlo celé/);
  } finally {
    global.fetch = realFetch;
  }
});

test('options.txt: změní jen zadané volby', () => {
  const fs = require('fs');
  const os = require('os');
  const { setOptions } = require('../src/main/core/options');
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), 'wylopt-'));
  fs.writeFileSync(path.join(dir, 'options.txt'), 'version:4000\r\nlang:en_us\r\nfov:0.5\r\n');
  assert.equal(setOptions(dir, { lang: 'cs_cz', fullscreen: 'true' }), true);
  assert.equal(fs.readFileSync(path.join(dir, 'options.txt'), 'utf8'), 'version:4000\nlang:cs_cz\nfov:0.5\nfullscreen:true\n');
  assert.equal(setOptions(dir, { lang: 'cs_cz' }), false);
});

test('překlady: všechny jazyky mají stejné klíče a HTML používá jen existující', () => {
  const fs = require('fs');
  const { I18N } = require('../src/renderer/i18n.js');
  const cs = Object.keys(I18N.cs).sort();
  for (const l of ['sk', 'en']) assert.deepEqual(Object.keys(I18N[l]).sort(), cs, l);
  const html = fs.readFileSync(path.join(__dirname, '../src/renderer/index.html'), 'utf8');
  const js = fs.readFileSync(path.join(__dirname, '../src/renderer/app.js'), 'utf8');
  const used = [...html.matchAll(/data-i18n(?:-html|-ph|-title)?="([^"]+)"/g), ...js.matchAll(/\bt\('([a-z][\w.]+)'/g)].map((m) => m[1]);
  const missing = [...new Set(used)].filter((k) => !k.endsWith('.') && !(k in I18N.cs));
  assert.deepEqual(missing, []);
});

test('pozadí menu: pack se zapne pod packem serveru, Dynamic FPS nenechá okno na 1 FPS', () => {
  const fs = require('fs');
  const os = require('os');
  const { enablePack, tuneDynamicFps } = require('../src/main/core/options');
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), 'wylmenu-'));
  fs.writeFileSync(path.join(dir, 'options.txt'), 'resourcePacks:["vanilla","file/Moje.zip","file/wylvarion-server.zip"]\n');
  assert.equal(enablePack(dir, 'file/wylvarion-menu.zip', 'file/wylvarion-server.zip'), true);
  assert.equal(fs.readFileSync(path.join(dir, 'options.txt'), 'utf8'), 'resourcePacks:["vanilla","file/Moje.zip","file/wylvarion-menu.zip","file/wylvarion-server.zip"]\n');
  assert.equal(enablePack(dir, 'file/wylvarion-menu.zip', 'file/wylvarion-server.zip'), false);

  assert.equal(tuneDynamicFps(dir), false); // config ještě neexistuje
  fs.mkdirSync(path.join(dir, 'config'));
  fs.writeFileSync(path.join(dir, 'config', 'dynamic_fps.json'), JSON.stringify({ enabled: true, states: { unfocused: { frame_rate_target: 1, show_toasts: true }, invisible: { frame_rate_target: 0 } } }));
  assert.equal(tuneDynamicFps(dir), true);
  const cfg = JSON.parse(fs.readFileSync(path.join(dir, 'config', 'dynamic_fps.json'), 'utf8'));
  assert.equal(cfg.states.unfocused.frame_rate_target, 60);
  assert.equal(cfg.states.unfocused.show_toasts, true);
  assert.equal(cfg.states.invisible.frame_rate_target, 0);
  assert.equal(tuneDynamicFps(dir), false);
});

test('mody: verze připnutá v konfiguraci vyhrává, nový Iris se vrátí na kompatibilní verzi', async () => {
  const { resolve } = require('../src/main/core/mods');
  const ver = (id, project, number, deps = []) => ({
    id, project_id: project, version_number: number, version_type: 'release', loaders: ['fabric'], game_versions: ['26.3'],
    dependencies: deps, files: [{ primary: true, filename: `${project}-${number}.jar`, url: `https://cdn/${id}`, hashes: { sha1: id }, size: 1 }]
  });
  const S = 'AANobbMI';
  const v = {
    sodium092: ver('bAZQdGpg', S, '0.9.2'),
    sodium093: ver('tFcTKXDx', S, '0.9.3'),
    irisNew: ver('irisNew', 'YL57xq9U', '1.12.3', [{ project_id: S, version_id: 'tFcTKXDx', dependency_type: 'required' }]),
    irisOld: ver('irisOld', 'YL57xq9U', '1.11.7', [{ project_id: S, version_id: 'bAZQdGpg', dependency_type: 'required' }]),
    extra: ver('extraV', 'PtjYWJkn', '0.9.5', [{ project_id: S, dependency_type: 'required' }])
  };
  const realFetch = global.fetch;
  global.fetch = async (url) => {
    const u = decodeURIComponent(url);
    let body;
    if (u.includes('/version/bAZQdGpg')) body = v.sodium092;
    else if (u.includes('/version/tFcTKXDx')) body = v.sodium093;
    else if (u.includes('/version/extraV')) body = v.extra;
    else if (u.includes('/project/iris/version') || u.includes('/project/YL57xq9U/version')) body = [v.irisNew, v.irisOld];
    else return new Response('not found', { status: 404 });
    return new Response(JSON.stringify(body), { status: 200 });
  };
  try {
    const { files, conflicts } = await resolve(
      [{ id: 'sodium', version: 'bAZQdGpg' }, { id: 'iris' }, { id: 'sodium-extra', version: 'extraV' }],
      '26.3'
    );
    const by = Object.fromEntries(files.map((f) => [f.projectId, f.version]));
    assert.equal(by[S], '0.9.2');
    assert.equal(by.YL57xq9U, '1.11.7');
    assert.equal(conflicts.length, 0);
  } finally {
    global.fetch = realFetch;
  }
});

test('modcheck: verze podle pravidel Fabricu', () => {
  const { satisfies } = require('../src/main/core/modcheck');
  assert.equal(satisfies('0.9.3+mc26.3', '0.9.2+mc26.3'), false);
  assert.equal(satisfies('0.9.2+mc26.3', '0.9.2+mc26.3'), true);
  assert.equal(satisfies('0.9.3+mc26.3', '=0.9.3+mc26.3'), true);
  assert.equal(satisfies('0.9.3+mc26.3', ['>=0.9.3-']), true);
  assert.equal(satisfies('0.9.2+mc26.3', ['>=0.9.3-']), false);
  assert.equal(satisfies('0.9.4-beta.3', '>=0.9.3-'), true);
  assert.equal(satisfies('2.2.5', '<1.8.4'), false);
  assert.equal(satisfies('1.2.7', '1.2.x'), true);
  assert.equal(satisfies('1.3.0', '1.2.x'), false);
  assert.equal(satisfies('1.5.0', '^1.2.0'), true);
  assert.equal(satisfies('2.0.0', '^1.2.0'), false);
  assert.equal(satisfies('neznama', '>=1'), true);
  assert.equal(satisfies('1.0', '*'), true);
});

test('modcheck: vyřadí mod se špatnou verzí závislosti (i řetězově), vlastní mody jen vypne', async () => {
  const fs = require('fs');
  const os = require('os');
  const AdmZip = require('adm-zip');
  const { enforce } = require('../src/main/core/modcheck');
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), 'modcheck-'));
  const jar = (name, meta) => { const z = new AdmZip(); z.addFile('fabric.mod.json', Buffer.from(JSON.stringify(meta))); z.writeZip(path.join(dir, name)); };
  jar('sodium.jar', { id: 'sodium', version: '0.9.3+mc26.3', depends: { minecraft: '26.3.x' } });
  jar('extra.jar', { id: 'sodium-extra', version: '0.9.5+mc26.3', depends: { sodium: '0.9.2+mc26.3' } });
  jar('addon.jar', { id: 'extra-addon', version: '1.0.0', depends: { 'sodium-extra': '*' } });
  jar('iris.jar', { id: 'iris', version: '1.12.3', depends: { sodium: ['>=0.9.3-'] } });
  jar('mine.jar', { id: 'mine', version: '1.0.0', depends: { sodium: '0.9.1' } });
  try {
    const out = await enforce(dir, new Set(['sodium.jar', 'extra.jar', 'addon.jar', 'iris.jar']));
    assert.deepEqual(out.map((r) => r.id).sort(), ['extra-addon', 'mine', 'sodium-extra']);
    const left = fs.readdirSync(dir).sort();
    assert.deepEqual(left, ['iris.jar', 'mine.jar.disabled', 'sodium.jar']);
  } finally {
    fs.rmSync(dir, { recursive: true, force: true });
  }
});

test('modcheck: vnořené moduly (Fabric API) mají vlastní verzi, ne verzi celého Fabric API', () => {
  const fs = require('fs');
  const os = require('os');
  const AdmZip = require('adm-zip');
  const { check } = require('../src/main/core/modcheck');
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), 'modcheck-nested-'));
  try {
    const inner = new AdmZip();
    inner.addFile('fabric.mod.json', Buffer.from(JSON.stringify({ id: 'fabric-rendering-fluids-v1', version: '3.1.4+abc' })));
    const api = new AdmZip();
    api.addFile('fabric.mod.json', Buffer.from(JSON.stringify({ id: 'fabric-api', version: '0.169.0+26.3', jars: [{ file: 'META-INF/jars/fluids.jar' }] })));
    api.addFile('META-INF/jars/fluids.jar', inner.toBuffer());
    api.writeZip(path.join(dir, 'fabric-api.jar'));
    const s = new AdmZip();
    s.addFile('fabric.mod.json', Buffer.from(JSON.stringify({ id: 'sodium', version: '0.9.3', depends: { 'fabric-rendering-fluids-v1': '>=2.0.0' } })));
    s.writeZip(path.join(dir, 'sodium.jar'));
    const { remove } = check([path.join(dir, 'fabric-api.jar'), path.join(dir, 'sodium.jar')]);
    assert.deepEqual(remove, []);
  } finally {
    fs.rmSync(dir, { recursive: true, force: true });
  }
});
