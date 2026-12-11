<?php
/* Wylvarion — příjem dat z pluginu WylWeb (statistiky hráčů, kódy pro přihlášení, ověření hesla). */
require __DIR__ . '/mc-sync-config.php';
require __DIR__ . '/_store.php';
header('Content-Type: text/plain; charset=utf-8');
header('Cache-Control: no-store');

if (!hash_equals(WYL_SYNC_SECRET, (string)($_SERVER['HTTP_X_WYL_SECRET'] ?? ''))) { http_response_code(403); exit('forbidden'); }
$action = (string)($_GET['action'] ?? '');
$in = json_decode((string)file_get_contents('php://input'), true) ?: [];

store_update('mcstate', function (&$d) { $d['seen'] = time(); });

// kdo dnes už točil kolo štěstí na webu (pro připomínku ve hře)
if ($action === 'wheelspun') {
    $today = (new DateTime('now', new DateTimeZone('Europe/Prague')))->format('Y-m-d');
    $w = store_load('wheel');
    $list = [];
    foreach (($w['spins'] ?? []) as $k => $day) if ($day === $today) $list[] = (string)$k;
    header('Content-Type: application/json; charset=utf-8');
    exit(json_encode(['day' => $today, 'spun' => $list]));
}

if ($action === 'pubkey') {
    $key = (string)($in['key'] ?? '');
    if (strpos($key, 'BEGIN PUBLIC KEY') === false) { http_response_code(400); exit('bad key'); }
    store_update('mcstate', function (&$d) use ($key) { $d['pubkey'] = $key; });
    exit('ok');
}

if ($action === 'stats') {
    $players = is_array($in['players'] ?? null) ? $in['players'] : [];
    $online = $in['online'] ?? null;
    store_update('players', function (&$d) use ($players) {
        foreach ($players as $p) {
            $uuid = strtolower(preg_replace('/[^0-9a-fA-F-]/', '', (string)($p['uuid'] ?? '')));
            $name = preg_replace('/[^A-Za-z0-9_.]/', '', (string)($p['name'] ?? ''));
            if ($uuid === '' || $name === '') continue;
            $row = ['uuid' => $uuid, 'name' => $name];
            foreach (['first', 'last', 'play', 'kills', 'deaths', 'mobs', 'fish', 'walk', 'quests', 'vyp'] as $k) {
                if (isset($p[$k]) && is_numeric($p[$k]) && $p[$k] >= 0) $row[$k] = (int)$p[$k];
            }
            if (isset($p['money']) && is_numeric($p['money'])) $row['money'] = round((float)$p['money'], 2);
            if (isset($p['qrank']) && is_string($p['qrank']) && preg_match('/^[a-z_]{2,20}$/', $p['qrank'])) $row['qrank'] = $p['qrank'];
            $d[$uuid] = $row + ($d[$uuid] ?? []);
        }
    });
    if (is_array($online)) {
        $names = array_values(array_filter(array_map(fn($n) => preg_replace('/[^A-Za-z0-9_.]/', '', (string)$n), $online)));
        store_update('mcstate', function (&$d) use ($names, $in) { $d['online'] = !empty($in['shutdown']) ? [] : $names; $d['online_at'] = time(); });
    }
    echo 'ok';
    // kontrola streamů tvůrců běží i bez návštěv webu (počítání hodin pro žebříček tvůrců)
    if (function_exists('fastcgi_finish_request')) fastcgi_finish_request();
    try { require_once __DIR__ . '/_live_core.php'; lv_refresh(); } catch (Throwable $e) { }
    exit;
}

if ($action === 'qsync') {
    $rows = is_array($in['players'] ?? null) ? $in['players'] : [];
    store_update('players', function (&$d) use ($rows) {
        foreach ($rows as $r) {
            $uuid = strtolower(preg_replace('/[^0-9a-fA-F-]/', '', (string)($r['uuid'] ?? '')));
            if ($uuid === '' || !isset($d[$uuid])) continue;   // jen hráči, které už web zná (kvůli jménu)
            if (isset($r['quests']) && is_numeric($r['quests']) && $r['quests'] >= 0) $d[$uuid]['quests'] = (int)$r['quests'];
            if (isset($r['vyp']) && is_numeric($r['vyp']) && $r['vyp'] >= 0) $d[$uuid]['vyp'] = (int)$r['vyp'];
            if (isset($r['qrank']) && is_string($r['qrank']) && preg_match('/^[a-z_]{2,20}$/', $r['qrank'])) $d[$uuid]['qrank'] = $r['qrank'];
        }
    });
    exit('ok');
}

if ($action === 'cquests') {
    $saved = (int)($in['saved'] ?? time());
    $clean = fn($v, $n = 120) => mb_substr(trim(preg_replace(['/[&§]#?[0-9a-fk-orx]/iu', '/\s+/u'], ['', ' '], strip_tags((string)$v))), 0, $n);
    $quests = [];
    foreach (array_slice(is_array($in['quests'] ?? null) ? $in['quests'] : [], 0, 10) as $q) {
        $id = preg_replace('/[^A-Za-z0-9_-]/', '', (string)($q['id'] ?? ''));
        if ($id === '') continue;
        $obj = [];
        foreach (array_slice((array)($q['objectives'] ?? []), 0, 10) as $o) $obj[] = ['desc' => $clean($o['desc'] ?? '', 60), 'goal' => (float)($o['goal'] ?? 0), 'done' => (float)($o['done'] ?? 0)];
        $pl = [];
        foreach (array_slice((array)($q['players'] ?? []), 0, 500) as $p) {
            $uuid = strtolower(preg_replace('/[^0-9a-fA-F-]/', '', (string)($p['uuid'] ?? '')));
            $name = preg_replace('/[^A-Za-z0-9_.]/', '', (string)($p['name'] ?? ''));
            if ($uuid === '' || $name === '') continue;
            $pl[$uuid] = ['name' => $name, 'amount' => round((float)($p['amount'] ?? 0), 1)];
        }
        $left = max(0, (int)($q['timeLeft'] ?? 0));
        $quests[] = ['id' => $id, 'name' => $clean($q['name'] ?? $id, 60), 'desc' => $clean($q['desc'] ?? '', 200), 'type' => $clean($q['type'] ?? '', 20),
            'end' => $saved + $left, 'objectives' => $obj, 'players' => $pl];
    }
    store_save('cquests', ['saved' => $saved, 'at' => time(), 'quests' => $quests]);
    // historie – každá instance questu zvlášť (stejné id + konec ±6 h = stejná instance)
    store_update('cqhist', function (&$d) use ($quests) {
        foreach ($quests as $q) {
            $key = null;
            foreach ($d as $k => $h) if ($h['id'] === $q['id'] && abs($h['end'] - $q['end']) < 21600) { $key = $k; break; }
            if ($key === null) $key = $q['id'] . '@' . $q['end'];
            $goal = array_sum(array_column($q['objectives'], 'goal')); $done = array_sum(array_column($q['objectives'], 'done'));
            $d[$key] = ['id' => $q['id'], 'name' => $q['name'], 'end' => $q['end'], 'goal' => $goal, 'done' => $done, 'players' => $q['players']];
        }
        if (count($d) > 300) { uasort($d, fn($a, $b) => $b['end'] <=> $a['end']); $d = array_slice($d, 0, 300, true); }
    });
    exit('ok');
}

if ($action === 'code') {
    $code = strtoupper(preg_replace('/[^A-Za-z0-9]/', '', (string)($in['code'] ?? '')));
    $name = preg_replace('/[^A-Za-z0-9_.]/', '', (string)($in['name'] ?? ''));
    if (strlen($code) !== 6 || $name === '') { http_response_code(400); exit('bad'); }
    store_update('mclogin', function (&$d) use ($code, $name, $in) {
        foreach ($d['codes'] ?? [] as $c => $v) if ($v['exp'] < time() || strtolower($v['name']) === strtolower($name)) unset($d['codes'][$c]);
        $d['codes'][$code] = ['name' => $name, 'uuid' => (string)($in['uuid'] ?? ''), 'exp' => time() + 600, 'tries' => 0];
    });
    exit('ok');
}

if ($action === 'poll') {
    $jobs = store_update('mclogin', function (&$d) {
        $out = [];
        foreach ($d['jobs'] ?? [] as $id => $j) {
            if ($j['created'] < time() - 60) { unset($d['jobs'][$id]); continue; }
            if (!empty($j['enc']) && empty($j['sent'])) {
                $out[] = $id . "\t" . $j['name'] . "\t" . $j['enc'];
                $d['jobs'][$id]['sent'] = time();
                $d['jobs'][$id]['enc'] = '';   // zašifrované heslo hned zahodit
            }
        }
        return $out;
    });
    exit(implode("\n", $jobs));
}

if ($action === 'result') {
    $id = preg_replace('/[^a-f0-9]/', '', (string)($in['id'] ?? ''));
    store_update('mclogin', function (&$d) use ($id, $in) {
        if (!isset($d['jobs'][$id])) return;
        $d['jobs'][$id]['done'] = true;
        $d['jobs'][$id]['ok'] = !empty($in['ok']);
        $d['jobs'][$id]['reason'] = substr((string)($in['reason'] ?? ''), 0, 30);
    });
    exit('ok');
}
if ($action === 'extras') {
    // WylExtras: lov na poklad, světový boss, Prokletý měsíc
    $clean = function ($v) use (&$clean) {
        if (is_array($v)) { $o = []; $i = 0; foreach ($v as $k => $x) { if ($i++ > 60) break; $o[is_int($k) ? $k : substr((string)$k, 0, 24)] = $clean($x); } return $o; }
        if (is_string($v)) return mb_substr(strip_tags($v), 0, 300);
        return is_bool($v) || is_int($v) || is_float($v) ? $v : null;
    };
    $data = [
        'treasure' => $clean($in['treasure'] ?? []),
        'boss' => $clean($in['boss'] ?? []),
        'moon' => $clean($in['moon'] ?? []),
        'at' => time(),
    ];
    store_save('extras', $data);
    exit('ok');
}
if ($action === 'pass') {
    // WylPass: sezóna, výzvy dne/týdne, žebříček, odměny úrovní
    $top = [];
    foreach (array_slice((array)($in['top'] ?? []), 0, 50) as $r) $top[] = ['n' => substr((string)($r['n'] ?? ''), 0, 20), 'xp' => (int)($r['xp'] ?? 0)];
    $ch = function ($l) { $o = []; foreach (array_slice((array)$l, 0, 10) as $c) $o[] = ['name' => mb_substr(strip_tags((string)($c['name'] ?? '')), 0, 80), 'icon' => preg_replace('/[^a-z_]/', '', (string)($c['icon'] ?? ''))]; return $o; };
    $lv = [];
    foreach (array_slice((array)($in['levels'] ?? []), 0, 100) as $l) $lv[] = ['l' => (int)($l['l'] ?? 0), 'free' => mb_substr(strip_tags((string)($l['free'] ?? '')), 0, 160), 'prem' => mb_substr(strip_tags((string)($l['prem'] ?? '')), 0, 160)];
    store_save('pass', [
        'season' => mb_substr((string)($in['season'] ?? ''), 0, 60), 'id' => substr((string)($in['id'] ?? ''), 0, 40),
        'end' => substr((string)($in['end'] ?? ''), 0, 10), 'maxLevel' => (int)($in['maxLevel'] ?? 50), 'xpPerLevel' => max(1, (int)($in['xpPerLevel'] ?? 1500)),
        'top' => $top, 'daily' => $ch($in['daily'] ?? []), 'weekly' => $ch($in['weekly'] ?? []), 'levels' => $lv, 'at' => time(),
    ]);
    exit('ok');
}
if ($action === 'pets') {
    // WylPets: expedice mazlíčků (kdo má jaké pety, běžící výpravy, délky)
    $txt = fn($v, $n) => mb_substr(strip_tags((string)$v), 0, $n);
    $id = fn($v) => substr(preg_replace('/[^A-Za-z0-9_.\-]/', '', (string)$v), 0, 64);
    $durs = [];
    foreach (array_slice((array)($in['durs'] ?? []), 0, 10) as $d) $durs[] = ['k' => $id($d['k'] ?? ''), 'h' => (int)($d['h'] ?? 0), 'n' => $txt($d['n'] ?? '', 40), 'r' => (int)($d['r'] ?? 1)];
    $defs = [];
    foreach (array_slice((array)($in['defs'] ?? []), 0, 300, true) as $k => $d) $defs[$id($k)] = ['n' => $txt($d['n'] ?? $k, 60), 't' => max(1, min(3, (int)($d['t'] ?? 1))), 'm' => preg_replace('/[^a-z0-9_]/', '', (string)($d['m'] ?? '')), 'c' => (int)($d['c'] ?? 0)];
    $players = [];
    foreach (array_slice((array)($in['players'] ?? []), 0, 3000, true) as $k => $p) {
        $nick = preg_replace('/[^A-Za-z0-9_.]/', '', (string)($p['nick'] ?? ''));
        if ($nick === '') continue;
        $pets = []; foreach (array_slice((array)($p['pets'] ?? []), 0, 200) as $x) $pets[] = $id($x);
        $runs = []; foreach (array_slice((array)($p['runs'] ?? []), 0, 5) as $r) $runs[] = ['id' => $id($r['id'] ?? ''), 'n' => $txt($r['n'] ?? '', 60), 'h' => (int)($r['h'] ?? 0), 'u' => (int)($r['u'] ?? 0), 'r' => (int)($r['r'] ?? 0), 'q' => !empty($r['q'])];
        $players[strtolower($nick)] = ['nick' => $nick, 'max' => max(1, min(5, (int)($p['max'] ?? 2))), 'pets' => $pets, 'runs' => $runs];
    }
    store_save('pets', ['durs' => $durs, 'defs' => $defs, 'players' => $players, 'at' => time()]);
    exit('ok');
}
if ($action === 'market') {
    // WylMarket: aukce z /ah a ceny burzy (/invest) z RealmCore
    $txt = fn($v, $n) => mb_substr(strip_tags((string)$v), 0, $n);
    $auctions = [];
    foreach (array_slice((array)($in['auctions'] ?? []), 0, 500) as $a) {
        $ench = [];
        foreach (array_slice((array)($a['ench'] ?? []), 0, 12) as $e) $ench[] = $txt($e, 40);
        $auctions[] = ['id' => (int)($a['id'] ?? 0), 'seller' => $txt($a['seller'] ?? '', 20), 'price' => (int)($a['price'] ?? 0),
            'created' => (int)($a['created'] ?? 0), 'expires' => (int)($a['expires'] ?? 0), 'material' => preg_replace('/[^a-z0-9_]/', '', (string)($a['material'] ?? '')),
            'amount' => (int)($a['amount'] ?? 1), 'name' => $txt($a['name'] ?? '', 60), 'custom' => !empty($a['custom']), 'cmd' => max(0, (int)($a['cmd'] ?? 0)), 'ench' => $ench];
    }
    // výkupy z hráčských shopů (PlayerShops)
    $buyback = [];
    $hideOwners = ['.simon5665'];   // shopy, které se ve výkupu na webu neukazují (malými písmeny)
    foreach (array_slice((array)($in['buyback'] ?? []), 0, 500) as $b) {
        if (in_array(strtolower((string)($b['owner'] ?? '')), $hideOwners, true)) continue;
        $ench = [];
        foreach (array_slice((array)($b['ench'] ?? []), 0, 12) as $e) $ench[] = $txt($e, 40);
        $buyback[] = ['owner' => $txt($b['owner'] ?? '', 20), 'price' => round((float)($b['price'] ?? 0), 2), 'qty' => max(1, (int)($b['qty'] ?? 1)),
            'where' => ($b['where'] ?? '') === 'chest' ? 'chest' : 'shop', 'section' => $txt($b['section'] ?? '', 30),
            'sk' => preg_replace('/[^A-Za-z0-9_-]/', '', (string)($b['sk'] ?? '')), 'slot' => isset($b['slot']) ? (int)$b['slot'] : -1,
            'material' => preg_replace('/[^a-z0-9_]/', '', (string)($b['material'] ?? '')), 'name' => $txt($b['name'] ?? '', 60), 'custom' => !empty($b['custom']), 'cmd' => max(0, (int)($b['cmd'] ?? 0)), 'ench' => $ench];
    }
    $prices = [];
    foreach (array_slice((array)($in['prices'] ?? []), 0, 50) as $p) $prices[preg_replace('/[^a-z0-9_]/', '', (string)($p['id'] ?? ''))] = ['price' => (float)($p['price'] ?? 0), 'updated' => (int)($p['updated'] ?? 0)];
    $res = [];
    foreach ((array)($in['resources'] ?? []) as $k => $r) $res[preg_replace('/[^a-z0-9_]/', '', (string)$k)] = ['name' => $txt($r['name'] ?? $k, 40), 'material' => preg_replace('/[^a-z0-9_]/', '', (string)($r['material'] ?? '')), 'min' => (float)($r['min'] ?? 0), 'max' => (float)($r['max'] ?? 0)];
    $prev = store_load('market');
    $prevIds = array_flip(array_map(fn($a) => $a['id'], $prev['auctions'] ?? []));
    store_save('market', ['auctions' => $auctions, 'buyback' => $buyback, 'prices' => $prices, 'resources' => $res, 'at' => time()]);
    // historie cen burzy (bod při změně nebo nejméně jednou za hodinu)
    store_update('markethist', function (&$h) use ($prices) {
        foreach ($prices as $id => $p) {
            $l = $h[$id] ?? [];
            $last = end($l);
            if (!$last || $last[1] != $p['price'] || $last[0] < time() - 3500) $l[] = [time(), $p['price']];
            $h[$id] = array_slice($l, -1500);
        }
    });
    // upozornění na nové nabídky
    $notify = [];
    if ($prevIds) {
        $alerts = store_load('marketalerts');
        $norm = function ($s) { $s = mb_strtolower((string)$s); $t = @iconv('UTF-8', 'ASCII//TRANSLIT//IGNORE', $s); return $t !== false ? $t : $s; };
        $notes = [];
        foreach ($auctions as $a) {
            if (isset($prevIds[$a['id']])) continue;
            $hay = $norm($a['name'] . ' ' . str_replace('_', ' ', $a['material']) . ' ' . implode(' ', $a['ench']));
            foreach ($alerts as $nick => $list) {
                if (strtolower($nick) === strtolower($a['seller'])) continue;
                foreach ((array)$list as $al) {
                    if (($al['q'] ?? '') === '' || strpos($hay, $norm($al['q'])) === false) continue;
                    if (!empty($al['max']) && $a['price'] > $al['max']) continue;
                    $text = sprintf('Nová nabídka „%s“%s za %s $ od %s', $a['name'], $a['amount'] > 1 ? ' ×' . $a['amount'] : '', number_format($a['price'], 0, ',', ' '), $a['seller']);
                    $notify[] = ['nick' => $nick, 'text' => $text];
                    $notes[$nick][] = ['t' => time(), 'text' => $text, 'id' => $a['id']];
                    break;
                }
            }
        }
        if ($notes) store_update('marketnotes', function (&$n) use ($notes) { foreach ($notes as $nick => $l) $n[$nick] = array_slice(array_merge(array_reverse($l), $n[$nick] ?? []), 0, 20); });
    }
    header('Content-Type: application/json; charset=utf-8');
    exit(json_encode(['ok' => true, 'notify' => array_slice($notify, 0, 50)], JSON_UNESCAPED_UNICODE));
}
http_response_code(400);
exit('unknown');
