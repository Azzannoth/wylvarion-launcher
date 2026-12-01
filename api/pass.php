<?php
/* Wylvarion — Wylvarion Pass pro web (data z pluginu WylPass). */
require __DIR__ . '/_store.php';
$d = store_load('pass');
wyl_json(200, ['ok' => !empty($d['season']), 'pass' => $d ?: null]);
