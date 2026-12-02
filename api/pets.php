<?php
/* Wylvarion — expedice mazlíčků přes web.
   GET  → tvoji mazlíčci, běžící výpravy a délky (hráč přihlášený Minecraft účtem)
   POST {act:'send', pet, dur} → pošle mazlíčka na výpravu (RCON: wylpets websend)
   POST {act:'claim', pet}     → vyzvedne kořist (online hned, offline po připojení) */
require __DIR__ . '/auth-lib.php';
require __DIR__ . '/_store.php';
auth_start();

$nick = (!empty($_SESSION['nick']) && !empty($_SESSION['mc_verified'])) ? (string)$_SESSION['nick'] : '';
$key = strtolower($nick);

function pets_view(string $key, string $nick): array {
    $d = store_load('pets');
    $p = $d['players'][$key] ?? null;
    $defs = $d['defs'] ?? [];
    $mine = [];
    if ($p) foreach ($p['pets'] as $id) if (isset($defs[$id])) $mine[] = ['id' => $id] + $defs[$id];
    usort($mine, fn($a, $b) => [$b['t'], $a['n']] <=> [$a['t'], $b['n']]);
    $runs = [];
    if ($p) foreach ($p['runs'] as $r) $runs[] = $r + ['icon' => $defs[$r['id']]['m'] ?? '', 't' => $defs[$r['id']]['t'] ?? 1];
    return ['ok' => true, 'nick' => $nick ?: null, 'known' => (bool)$p, 'max' => $p['max'] ?? 2,
        'pets' => $mine, 'runs' => $runs, 'durs' => $d['durs'] ?? [], 'now' => time(), 'at' => $d['at'] ?? 0];
}

if ($_SERVER['REQUEST_METHOD'] === 'GET') {
    if ($nick === '') wyl_json(200, ['ok' => true, 'nick' => null]);
    wyl_json(200, pets_view($key, $nick));
}

if ($_SERVER['REQUEST_METHOD'] !== 'POST') wyl_json(405, ['ok' => false]);
if ($nick === '' || !preg_match('/^[A-Za-z0-9_.]{3,17}$/', $nick)) wyl_json(401, ['ok' => false, 'error' => 'Přihlas se svým Minecraft účtem.']);
if (!wyl_rate_limit('pets:' . $key, 12, 300)) wyl_json(429, ['ok' => false, 'error' => 'Moc rychle – zkus to za chvíli.']);

$in = json_decode((string)file_get_contents('php://input'), true) ?: [];
$act = (string)($in['act'] ?? '');
$pet = preg_replace('/[^A-Za-z0-9_.\-]/', '', (string)($in['pet'] ?? ''));
$dur = preg_replace('/[^A-Za-z0-9_\-]/', '', (string)($in['dur'] ?? ''));
if ($pet === '' || !in_array($act, ['send', 'claim'], true) || ($act === 'send' && $dur === '')) wyl_json(400, ['ok' => false, 'error' => 'Neplatný požadavek.']);

$cmd = $act === 'send' ? "wylpets websend $nick $pet $dur" : "wylpets webclaim $nick $pet";
$resp = '';
try {
    require_once __DIR__ . '/../payment/config.php';
    require_once __DIR__ . '/../payment/rcon.php';
    $rcon = new MinecraftRcon();
    $rcon->connect(RCON_HOST, RCON_PORT, RCON_PASSWORD);
    $resp = trim(preg_replace('/§./u', '', (string)$rcon->sendCommand($cmd)));
    $rcon->disconnect();
} catch (Throwable $e) {
    wyl_json(503, ['ok' => false, 'error' => 'Server teď nejde zastihnout, zkus to za chvíli.']);
}

if (strpos($resp, 'OK ') !== 0) {
    $err = preg_replace('/^ERR\s*/', '', $resp);
    wyl_json(409, ['ok' => false, 'error' => $err !== '' ? mb_substr($err, 0, 160) : 'Nepovedlo se.']);
}

// okamžitě promítnout změnu (server pošle plná data do půl minuty)
$loot = null; $queued = false;
store_update('pets', function (&$d) use ($key, $act, $pet, $dur, $resp, &$loot, &$queued) {
    if (!isset($d['players'][$key])) return;
    $runs = &$d['players'][$key]['runs'];
    if ($act === 'send') {
        $h = 8; $r = 1; $t = $d['defs'][$pet]['t'] ?? 1;
        foreach ($d['durs'] ?? [] as $x) if ($x['k'] === $dur) { $h = $x['h']; $r = $x['r'] + $t - 1; }
        $runs[] = ['id' => $pet, 'n' => $d['defs'][$pet]['n'] ?? $pet, 'h' => $h, 'u' => time() + $h * 3600, 'r' => $r, 'q' => false];
    } else {
        foreach ($runs as $i => $x) if ($x['id'] === $pet) {
            if (strpos($resp, 'OK claim queued') === 0) { $runs[$i]['q'] = true; $queued = true; } else unset($runs[$i]);
        }
        $runs = array_values($runs);
        if (strpos($resp, 'OK claim online ') === 0) $loot = array_values(array_filter(array_map('trim', explode('|', substr($resp, 16)))));
    }
});

wyl_json(200, ['ok' => true, 'loot' => $loot, 'queued' => $queued] + pets_view($key, $nick));
