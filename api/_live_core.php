<?php
/* Wylvarion — jádro kontroly živých streamů tvůrců (sdílí live.php a mc-sync.php). */
require_once __DIR__ . '/_store.php';

const LIVE_TTL = 90;

function lv_creators(): array {
    $inf = @include __DIR__ . '/../includes/data/influencers.php';
    $out = [];
    foreach ((is_array($inf) ? ($inf['creators'] ?? []) : []) as $c) {
        $nick = (string)($c['nick'] ?? '');
        if ($nick === '') continue;
        $ch = [];
        $links = $c['links'] ?? [];
        if (!$links && !empty($c['url'])) $links = [['name' => 'Kanál', 'url' => $c['url']]];
        foreach ($links as $l) {
            $u = (string)($l['url'] ?? '');
            if (preg_match('~twitch\.tv/([A-Za-z0-9_]{3,25})~i', $u, $m)) $ch[] = ['p' => 'twitch', 'u' => strtolower($m[1])];
            elseif (preg_match('~kick\.com/([A-Za-z0-9_-]{3,30})~i', $u, $m)) $ch[] = ['p' => 'kick', 'u' => strtolower($m[1])];
        }
        $out[$nick] = $ch;
    }
    return $out;
}
function lv_get(string $url, int $timeout = 8): ?string {
    $ctx = stream_context_create(['http' => ['timeout' => $timeout, 'ignore_errors' => true,
        'header' => "User-Agent: Mozilla/5.0 (Wylvarion web; +https://wylvarion.cz)\r\nAccept: application/json, text/plain\r\n"]]);
    $r = @file_get_contents($url, false, $ctx);
    return $r === false ? null : trim($r);
}
function lv_check(array $ch): ?array {
    if ($ch['p'] === 'twitch') {
        $up = lv_get('https://decapi.me/twitch/uptime/' . rawurlencode($ch['u']));
        if ($up === null || $up === '') return ['err' => true];   // nepodařilo se zjistit – nechá se předchozí stav
        if (stripos($up, 'offline') !== false || stripos($up, 'not found') !== false) return null;
        if (stripos($up, 'error') !== false || !preg_match('/\d/', $up)) return ['err' => true];
        $secs = 0;
        foreach (['day' => 86400, 'hour' => 3600, 'minute' => 60, 'second' => 1] as $w => $mul) if (preg_match('/(\d+)\s*' . $w . '/i', $up, $mm)) $secs += (int)$mm[1] * $mul;
        $title = (string)lv_get('https://decapi.me/twitch/title/' . rawurlencode($ch['u']));
        $game = (string)lv_get('https://decapi.me/twitch/game/' . rawurlencode($ch['u']));
        return ['platform' => 'twitch', 'channel' => $ch['u'], 'url' => 'https://www.twitch.tv/' . $ch['u'], 'title' => mb_substr($title, 0, 140), 'game' => mb_substr($game, 0, 60), 'uptime' => $secs];
    }
    if ($ch['p'] === 'kick') {
        $j = json_decode((string)lv_get('https://kick.com/api/v2/channels/' . rawurlencode($ch['u'])), true);
        if (!is_array($j)) return ['err' => true];
        $ls = $j['livestream'] ?? null;
        if (!$ls || empty($ls['is_live'])) return null;
        return ['platform' => 'kick', 'channel' => $ch['u'], 'url' => 'https://kick.com/' . $ch['u'],
            'title' => mb_substr((string)($ls['session_title'] ?? ''), 0, 140), 'game' => mb_substr((string)($ls['categories'][0]['name'] ?? ''), 0, 60),
            'uptime' => !empty($ls['created_at']) ? max(0, time() - (int)strtotime((string)$ls['created_at'] . ' UTC')) : 0];
    }
    return null;
}
/** Hráči právě online na serveru (posílá je server přes mc-sync). */
function lv_online(): array {
    $s = store_load('mcstate');
    if (empty($s['online_at']) || $s['online_at'] < time() - 900) return [];
    return array_map('strtolower', $s['online'] ?? []);
}
/** Streamuje Wylvarion? Musí hrát Minecraft a buď mít Wylvarion v názvu streamu, nebo být tvůrce zrovna na serveru. */
function lv_is_wyl(array $s, string $nick, array $online): bool {
    // hra se občas nepodaří zjistit (prázdná / chybová odpověď) – pak rozhoduje název a online stav
    $g = trim($s['game']);
    $known = $g !== '' && stripos($g, 'error') === false && stripos($g, 'not found') === false;
    if ($known && stripos($g, 'minecraft') === false) return false;
    return stripos($s['title'], 'wylvarion') !== false || in_array(strtolower($nick), $online, true);
}


function lv_refresh(): array {
    $state = store_load('live');
    if (($state['at'] ?? 0) < time() - LIVE_TTL) {
        // jen jeden požadavek najednou kontroluje streamy, ostatní dostanou poslední stav
        $fp = fopen(store_path('live') . '.check', 'c');
        if ($fp && flock($fp, LOCK_EX | LOCK_NB)) {
            $state = store_load('live');
            if (($state['at'] ?? 0) < time() - LIVE_TTL) {
                $now = time();
                $prev = $state['creators'] ?? [];
                $cur = [];
                $online = lv_online();
                foreach (lv_creators() as $nick => $chs) {
                    $found = null; $err = false;
                    foreach ($chs as $ch) {
                        $r = lv_check($ch);
                        if ($r && !empty($r['err'])) { $err = true; continue; }
                        if ($r) { $found = $r; break; }
                    }
                    if (!$found && $err && !empty($prev[$nick]['live'])) {   // výpadek kontroly ≠ konec streamu
                        $cur[$nick] = $prev[$nick];
                        continue;
                    }
                    if ($found) {
                        $found['wyl'] = lv_is_wyl($found, $nick, $online);
                        $start = !empty($found['uptime']) ? $now - (int)$found['uptime'] : null;
                        $found['since'] = $start ?? (!empty($prev[$nick]['live']) ? ($prev[$nick]['since'] ?? $now) : $now);
                        $cur[$nick] = ['live' => true] + $found;
                    } else {
                        $cur[$nick] = ['live' => false];
                    }
                }
                // minuty streamování Wylvarionu (pro žebříček tvůrců)
                // Počítá se podle skutečné délky streamu (uptime z Twitche/Kicku), takže se nic neztratí,
                // ani když mezi dvěma kontrolami nikdo neotevřel web. Kontrolu teď spouští i server (mc-sync).
                $lastAt = (int)($state['at'] ?? $now);
                $credit = [];
                foreach ($cur as $nick => $s) {
                    if (empty($s['live']) || empty($s['wyl'])) continue;
                    $p = $prev[$nick] ?? [];
                    $start = (int)($s['since'] ?? $now);
                    if (!empty($p['live']) && empty($p['wyl'])) $from = $now - min(300, max(0, $now - $lastAt));   // přepnul na Wylvarion někdy mezi kontrolami
                    else $from = max($lastAt, $start);                                                            // stejný stream nebo nově začal
                    $sec = max(0, min(6 * 3600, $now - $from));
                    if ($sec > 0) $credit[$nick] = $sec;
                }
                if ($credit) {
                    store_update('livestats', function (&$d) use ($credit) {
                        $m = date('Y-m');
                        foreach ($credit as $nick => $sec) $d[$m][$nick] = round(($d[$m][$nick] ?? 0) + $sec / 60, 1);
                    });
                }
                $state = ['at' => $now, 'creators' => $cur];
                store_save('live', $state);
            }
            flock($fp, LOCK_UN);
        }
        if ($fp) fclose($fp);
    }
    return $state;
}
