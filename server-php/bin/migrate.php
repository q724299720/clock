<?php

declare(strict_types=1);

use SmartClock\Server\Service\AuthService;
use SmartClock\Server\Support\Config;
use SmartClock\Server\Support\Database;
use SmartClock\Server\Support\JwtService;

require dirname(__DIR__) . '/bootstrap.php';

$root = dirname(__DIR__);

$config = Config::fromEnv();
$pdo = Database::connect($config);
$schema = file_get_contents($root . '/database/schema.sql');

if ($schema === false) {
    fwrite(STDERR, "Unable to read schema.sql\n");
    exit(1);
}

$pdo->exec($schema);
$authService = new AuthService($pdo, $config, new JwtService($config));
$authService->ensureAdminBootstrap();
fwrite(STDOUT, "Schema migrated and admin bootstrap checked successfully.\n");
