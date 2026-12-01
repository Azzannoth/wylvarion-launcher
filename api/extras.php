<?php
/* Wylvarion — živé herní akce pro web: lov na poklad, světový boss, Prokletý měsíc (data z pluginu WylExtras). */
require __DIR__ . '/_store.php';
$d = store_load('extras');
$fresh = !empty($d['at']) && $d['at'] > time() - 300;
if (!$fresh) {
    // server neposílá data – nic neukazujeme jako „právě probíhá“
    foreach (['treasure', 'boss', 'moon'] as $k) if (isset($d[$k]['active'])) $d[$k]['active'] = false;
}
header('Cache-Control: public, max-age=20');
wyl_json(200, ['ok' => true, 'fresh' => $fresh, 'treasure' => $d['treasure'] ?? null, 'boss' => $d['boss'] ?? null, 'moon' => $d['moon'] ?? null, 'at' => $d['at'] ?? 0]);
