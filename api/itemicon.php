<?php
/* Wylvarion — ikonka itemu se skinem z ItemsAdderu (pro aukce, výkup…).
   GET m=<materiál> c=<custom model data>  → PNG
   Textura se dohledá v resource packu serveru (stejný, jaký stahuje hra) a uloží do mezipaměti. */
const PACK_URL = 'https://raw.githubusercontent.com/Azzannoth/wylvarion-launcher/resourcepack/generated.zip';
const PACK_TTL = 6 * 3600;

$mat = preg_replace('/[^a-z0-9_]/', '', strtolower((string)($_GET['m'] ?? '')));
$cmd = (int)($_GET['c'] ?? 0);
if ($mat === '' || $cmd <= 0) { http_response_code(400); exit; }

$dir = __DIR__ . '/_iconcache';
if (!is_dir($dir)) @mkdir($dir, 0775, true);
$out = "$dir/{$mat}_{$cmd}.png";
$miss = "$dir/{$mat}_{$cmd}.miss";
$pack = "$dir/pack.zip";

function send_png(string $f): void {
    header('Content-Type: image/png');
    header('Cache-Control: public, max-age=86400');
    readfile($f);
    exit;
}
if (is_file($out) && filemtime($out) > time() - PACK_TTL) send_png($out);
if (is_file($miss) && filemtime($miss) > time() - 3600) { http_response_code(404); exit; }

if (!class_exists('ZipArchive')) { http_response_code(501); exit; }

// resource pack (jen jedna kopie, obnova po PACK_TTL)
if (!is_file($pack) || filemtime($pack) < time() - PACK_TTL) {
    $fp = fopen("$pack.lock", 'c');
    if ($fp && flock($fp, LOCK_EX)) {
        if (!is_file($pack) || filemtime($pack) < time() - PACK_TTL) {
            $ctx = stream_context_create(['http' => ['timeout' => 60, 'header' => "User-Agent: Wylvarion web\r\n"]]);
            $data = @file_get_contents(PACK_URL, false, $ctx);
            if ($data !== false && strlen($data) > 1000) { file_put_contents("$pack.tmp", $data); rename("$pack.tmp", $pack); }
            elseif (is_file($pack)) touch($pack);
        }
        flock($fp, LOCK_UN);
    }
    if ($fp) fclose($fp);
}
$zip = new ZipArchive();
if (!is_file($pack) || $zip->open($pack) !== true) { http_response_code(503); exit; }

$json = function (string $p) use ($zip) {
    $s = $zip->getFromName($p);
    return $s === false ? null : json_decode($s, true);
};
$split = function (string $ref): array {   // "ns:path" → [ns, path]
    $ref = ltrim($ref, '_');
    if (strpos($ref, ':') === false) return ['minecraft', $ref];
    [$ns, $p] = explode(':', $ref, 2);
    return [ltrim($ns, '_'), $p];
};

// 1) model podle custom model data
$model = null;
foreach (['ia_overlay_1_21_6_plus/', 'ia_overlay_1_21_4_to_5/', ''] as $pre) {
    $it = $json($pre . "assets/minecraft/items/$mat.json");
    if (!$it || ($it['model']['type'] ?? '') !== 'range_dispatch') continue;
    $best = null;
    foreach ($it['model']['entries'] ?? [] as $e) {
        $t = (float)($e['threshold'] ?? 0);
        if ($t <= $cmd && ($best === null || $t > $best[0])) $best = [$t, $e['model']['model'] ?? null];
    }
    if ($best && $best[1]) { $model = $best[1]; break; }
}
// starší packy: overrides v models/item/<mat>.json
if (!$model) {
    $mj = $json("assets/minecraft/models/item/$mat.json");
    foreach ($mj['overrides'] ?? [] as $o) {
        if ((int)($o['predicate']['custom_model_data'] ?? -1) === $cmd) { $model = $o['model'] ?? null; break; }
    }
}
$tex = null;
for ($i = 0; $model && $i < 5 && !$tex; $i++) {
    [$ns, $p] = $split($model);
    $m = $json("assets/$ns/models/$p.json");
    if (!$m) break;
    $ts = $m['textures'] ?? [];
    $cand = $ts['layer0'] ?? null;
    if (!$cand) foreach ($ts as $k => $v) if (is_string($v) && $v[0] !== '#' && $k !== 'particle') { $cand = $v; break; }
    if (!$cand && isset($ts['particle']) && $ts['particle'][0] !== '#') $cand = $ts['particle'];
    if ($cand) { $tex = $cand; break; }
    $model = $m['parent'] ?? null;
}
$png = null;
if ($tex) {
    [$ns, $p] = $split($tex);
    $png = $zip->getFromName("assets/$ns/textures/$p.png");
}
$zip->close();
if ($png === false || $png === null) { touch($miss); http_response_code(404); exit; }

// animovaná textura (pás snímků pod sebou) → jen první snímek
if (function_exists('imagecreatefromstring')) {
    $im = @imagecreatefromstring($png);
    if ($im) {
        $w = imagesx($im); $h = imagesy($im);
        if ($h > $w && $h % $w === 0) {
            $c = imagecreatetruecolor($w, $w);
            imagealphablending($c, false); imagesavealpha($c, true);
            imagecopy($c, $im, 0, 0, 0, 0, $w, $w);
            ob_start(); imagepng($c); $png = ob_get_clean();
        }
    }
}
file_put_contents($out, $png);
send_png($out);
