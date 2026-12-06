<?php
/* Wylvarion — prodej do výkupu hráčského shopu přes web.
   POST {owner, sk, slot, amount, price} → hráč přihlášený Minecraft účtem prodá věci
   z webového trezoru (/webtrezor, funguje i offline) nebo z inventáře (když je online) do výkupu shopu.
   Když je offline a v trezoru nic nemá, prodej se provede sám po připojení. (RCON: playshop websell) */
require __DIR__ . '/auth-lib.php';
require __DIR__ . '/_store.php';
auth_start();

if ($_SERVER['REQUEST_METHOD'] !== 'POST') wyl_json(405, ['ok' => false]);
$nick = (!empty($_SESSION['nick']) && !empty($_SESSION['mc_verified'])) ? (string)$_SESSION['nick'] : '';
if ($nick === '' || !preg_match('/^[A-Za-z0-9_.]{3,17}$/', $nick)) wyl_json(401, ['ok' => false, 'error' => 'Přihlas se svým Minecraft účtem.']);
if (!wyl_rate_limit('msell:' . strtolower($nick), 20, 300)) wyl_json(429, ['ok' => false, 'error' => 'Moc rychle – zkus to za chvíli.']);

$in = json_decode((string)file_get_contents('php://input'), true) ?: [];
$owner = (string)($in['owner'] ?? '');
$sk = (string)($in['sk'] ?? '');
$slot = (int)($in['slot'] ?? -1);
$amount = (int)($in['amount'] ?? 0);
$price = (float)($in['price'] ?? 0);
if (!preg_match('/^[A-Za-z0-9_.]{3,17}$/', $owner) || !preg_match('/^[A-Za-z0-9_-]{1,120}$/', $sk) || $slot < 0 || $slot > 200
    || $amount < 1 || $amount > 2304 || $price <= 0) wyl_json(400, ['ok' => false, 'error' => 'Neplatný požadavek.']);
if (strcasecmp($owner, $nick) === 0) wyl_json(400, ['ok' => false, 'error' => 'Sám sobě prodávat nemůžeš.']);

// výkup musí na webu opravdu existovat (podle posledních dat ze serveru)
$found = false;
foreach (store_load('market')['buyback'] ?? [] as $b) {
    if (strcasecmp($b['owner'] ?? '', $owner) === 0 && ($b['sk'] ?? '') === $sk && (int)($b['slot'] ?? -1) === $slot) { $found = true; break; }
}
if (!$found) wyl_json(404, ['ok' => false, 'error' => 'Tenhle výkup už neplatí – obnov stránku.']);

$cmd = sprintf('playshop websell %s %s %s %d %d %s', $nick, $owner, $sk, $slot, $amount, rtrim(rtrim(number_format($price, 4, '.', ''), '0'), '.'));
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
if (preg_match('/OK (\d+) ([\d.]+)/', $resp, $m)) wyl_json(200, ['ok' => true, 'amount' => (int)$m[1], 'total' => (float)$m[2]]);
if (preg_match('/QUEUED (\d+)/', $resp, $m)) wyl_json(200, ['ok' => true, 'queued' => true, 'amount' => (int)$m[1]]);
$err = preg_replace('/^.*?ERR\s*/s', '', $resp);
wyl_json(409, ['ok' => false, 'error' => $err !== '' && $err !== $resp ? mb_substr($err, 0, 160) : 'Nepovedlo se (je na serveru nová verze PlayerShops?).']);
