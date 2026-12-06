<?php
/* Wylvarion — denní kolo štěstí. Jedno točení denně (podle českého času) pro hráče přihlášeného Minecraft účtem.
   Výhra se do hry pošle přes RCON příkazem pluginu WylExtras (offline hráč ji dostane po připojení). */
require __DIR__ . '/auth-lib.php';
require __DIR__ . '/_store.php';
auth_start();

const WHEEL = [
    ['id' => 'money500',  'label' => '500 $',          'w' => 25, 'c' => '#36f397'],
    ['id' => 'vote1',     'label' => 'Vote klíč',      'w' => 15, 'c' => '#5bc8ff'],
    ['id' => 'gems5',     'label' => '5 gemů',         'w' => 12, 'c' => '#c084fc'],
    ['id' => 'money1500', 'label' => '1 500 $',        'w' => 15, 'c' => '#2fd17f'],
    ['id' => 'xp',        'label' => '16× XP lahvička','w' => 10, 'c' => '#a3e635'],
    ['id' => 'mystic',    'label' => 'Mystic klíč',    'w' => 4,  'c' => '#f472b6'],
    ['id' => 'money5000', 'label' => '5 000 $',        'w' => 5,  'c' => '#10b981'],
    ['id' => 'vote2',     'label' => '2× Vote klíč',   'w' => 6,  'c' => '#38bdf8'],
    ['id' => 'gems15',    'label' => '15 gemů',        'w' => 5,  'c' => '#a855f7'],
    ['id' => 'master',    'label' => 'Master klíč',    'w' => 2,  'c' => '#ffd54a'],
    ['id' => 'gems50',    'label' => '50 gemů',        'w' => 1,  'c' => '#ff4d5e'],
    ['id' => 'quest',     'label' => 'Quest klíč',     'w' => 5,  'c' => '#8bc34a'],
];

function wheel_today(): string { return (new DateTime('now', new DateTimeZone('Europe/Prague')))->format('Y-m-d'); }
function wheel_next(): int { $d = new DateTime('tomorrow', new DateTimeZone('Europe/Prague')); return $d->getTimestamp(); }
function wheel_public(): array { return array_map(fn($s) => ['id' => $s['id'], 'label' => $s['label'], 'color' => $s['c'], 'chance' => $s['w']], WHEEL); }

$nick = (!empty($_SESSION['nick']) && !empty($_SESSION['mc_verified'])) ? (string)$_SESSION['nick'] : '';
$key = strtolower($nick);

if ($_SERVER['REQUEST_METHOD'] === 'GET') {
    $d = store_load('wheel');
    $can = $nick !== '' && (($d['spins'][$key] ?? '') !== wheel_today());
    wyl_json(200, ['ok' => true, 'segments' => wheel_public(), 'nick' => $nick ?: null, 'canSpin' => $can,
        'nextAt' => wheel_next(), 'recent' => array_slice($d['recent'] ?? [], 0, 8)]);
}

if ($_SERVER['REQUEST_METHOD'] !== 'POST') wyl_json(405, ['ok' => false]);
if ($nick === '' || !preg_match('/^[A-Za-z0-9_.]{3,17}$/', $nick)) wyl_json(401, ['ok' => false, 'error' => 'Pro točení se přihlas svým Minecraft účtem.']);
if (!wyl_rate_limit('wheel:' . $key, 6, 600)) wyl_json(429, ['ok' => false, 'error' => 'Zkus to prosím za chvíli.']);

// rezervace dnešního točení (zámek, aby nešlo točit dvakrát najednou)
$today = wheel_today();
$reserved = store_update('wheel', function (&$d) use ($key, $today) {
    if (($d['spins'][$key] ?? '') === $today) return false;
    $d['spins'][$key] = $today;
    return true;
});
if (!$reserved) wyl_json(409, ['ok' => false, 'error' => 'Dnes už jsi točil. Další točení bude o půlnoci.']);

$total = array_sum(array_column(WHEEL, 'w'));
$r = random_int(1, $total * 100) / 100;
$idx = 0;
foreach (WHEEL as $i => $s) { $r -= $s['w']; if ($r <= 0) { $idx = $i; break; } }
$win = WHEEL[$idx];

$sent = false; $err = '';
try {
    require_once __DIR__ . '/../payment/config.php';
    require_once __DIR__ . '/../payment/rcon.php';
    $rcon = new MinecraftRcon();
    $rcon->connect(RCON_HOST, RCON_PORT, RCON_PASSWORD);
    $resp = (string)$rcon->sendCommand('wx deliver ' . $nick . ' ' . $win['id']);
    $rcon->disconnect();
    $sent = strpos($resp, 'OK deliver') !== false;
    if (!$sent) $err = substr($resp, 0, 120);
} catch (Throwable $e) { $err = $e->getMessage(); }

if (!$sent) {
    // vrátit točení, ať to hráč může zkusit znovu
    store_update('wheel', function (&$d) use ($key) { unset($d['spins'][$key]); });
    @file_put_contents(__DIR__ . '/../payment/wheel.log', date('c') . " FAIL $nick {$win['id']} " . str_replace("\n", ' ', $err) . "\n", FILE_APPEND);
    wyl_json(503, ['ok' => false, 'error' => 'Server teď nejde zastihnout, zkus točit za chvíli.']);
}

store_update('wheel', function (&$d) use ($nick, $win) {
    $d['recent'] = array_slice(array_merge([['n' => $nick, 'label' => $win['label'], 'id' => $win['id'], 'at' => time()]], $d['recent'] ?? []), 0, 30);
    // úklid starých záznamů
    if (count($d['spins'] ?? []) > 5000) $d['spins'] = array_slice($d['spins'], -3000, null, true);
});
@file_put_contents(__DIR__ . '/../payment/wheel.log', date('c') . " OK $nick {$win['id']}\n", FILE_APPEND);
wyl_json(200, ['ok' => true, 'index' => $idx, 'id' => $win['id'], 'label' => $win['label'], 'nextAt' => wheel_next()]);
