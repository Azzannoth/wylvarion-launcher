<?php
/* Wylvarion — kdo z tvůrců (Influencer) právě streamuje.
   GET            → {live:[…], creators:{nick:{…}}, month:{nick:minuty}, best:{…}}
   Stav se zjišťuje nejvýš jednou za 90 s (Twitch přes decapi.me, Kick přes jeho veřejné API)
   a zároveň se počítají minuty, které tvůrce streamoval Wylvarion (žebříček tvůrců). */
header('Cache-Control: public, max-age=30');

require_once __DIR__ . '/_live_core.php';

if (isset($_GET['probe'])) {   // diagnostika: syrová odpověď decapi pro jeden kanál
    $u = preg_replace('/[^A-Za-z0-9_]/', '', (string)$_GET['probe']);
    if (!wyl_rate_limit('liveprobe', 20, 600)) wyl_json(429, ['ok' => false]);
    wyl_json(200, ['ok' => true, 'uptime' => lv_get('https://decapi.me/twitch/uptime/' . $u), 'game' => lv_get('https://decapi.me/twitch/game/' . $u)]);
}

$state = lv_refresh();

$stats = store_load('livestats');
$m = date('Y-m');
$pm = date('Y-m', strtotime('first day of last month'));
$month = $stats[$m] ?? [];
arsort($month);
$prev = $stats[$pm] ?? [];
arsort($prev);
$live = [];
foreach ($state['creators'] ?? [] as $nick => $s) if (!empty($s['live'])) $live[] = ['nick' => $nick] + $s;
usort($live, fn($a, $b) => ($b['wyl'] <=> $a['wyl']) ?: ($a['since'] <=> $b['since']));

wyl_json(200, ['ok' => true, 'at' => $state['at'] ?? null, 'live' => $live, 'creators' => $state['creators'] ?? (object)[],
    'month' => (object)$month, 'best' => $prev ? ['month' => $pm, 'nick' => array_key_first($prev), 'minutes' => reset($prev)] : null]);
