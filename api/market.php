<?php
/* Wylvarion — Trh: aukce z /ah a burza surovin (/invest). Data posílá plugin WylMarket.
   GET                         → nabídky, ceny, historie, moje upozornění
   POST {action:"add", q, max} → nové upozornění (jen přihlášený Minecraft účet)
   POST {action:"del", i}      → smazat upozornění */
require __DIR__ . '/auth-lib.php';
require __DIR__ . '/_store.php';
auth_start();
$nick = (!empty($_SESSION['nick']) && !empty($_SESSION['mc_verified'])) ? (string)$_SESSION['nick'] : '';

if ($_SERVER['REQUEST_METHOD'] === 'POST') {
    if ($nick === '') wyl_json(401, ['ok' => false, 'error' => 'Upozornění si nastavíš po přihlášení Minecraft účtem.']);
    if (!wyl_rate_limit('mkt:' . strtolower($nick), 30, 600)) wyl_json(429, ['ok' => false, 'error' => 'Zkus to za chvíli.']);
    $in = json_decode((string)file_get_contents('php://input'), true) ?: [];
    $act = (string)($in['action'] ?? '');
    $res = store_update('marketalerts', function (&$d) use ($nick, $in, $act) {
        $l = $d[$nick] ?? [];
        if ($act === 'add') {
            $q = trim(mb_substr(strip_tags((string)($in['q'] ?? '')), 0, 40));
            if (mb_strlen($q) < 2) return 'Napiš, co hledáš (aspoň 2 znaky).';
            if (count($l) >= 10) return 'Můžeš mít nejvýš 10 upozornění.';
            $l[] = ['q' => $q, 'max' => max(0, (int)($in['max'] ?? 0)), 't' => time()];
        } elseif ($act === 'del') {
            array_splice($l, (int)($in['i'] ?? -1), 1);
        }
        $d[$nick] = array_values($l);
        if (!$d[$nick]) unset($d[$nick]);
        return true;
    });
    if ($res !== true) wyl_json(400, ['ok' => false, 'error' => $res]);
}

$m = store_load('market');
$hist = store_load('markethist');
$out = ['ok' => true, 'at' => $m['at'] ?? 0, 'auctions' => $m['auctions'] ?? [], 'buyback' => $m['buyback'] ?? [], 'prices' => $m['prices'] ?? [], 'resources' => $m['resources'] ?? [],
    'history' => array_map(fn($l) => array_slice($l, -400), $hist), 'nick' => $nick ?: null];
if ($nick !== '') {
    $out['alerts'] = store_load('marketalerts')[$nick] ?? [];
    $out['notes'] = store_load('marketnotes')[$nick] ?? [];
}
wyl_json(200, $out);
