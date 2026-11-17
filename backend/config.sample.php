<?php
// Copy this file to config.php and fill in your own values. config.php is never committed (see .gitignore).
return [
    // XAMPP's MySQL: user "root" with no password by default
    'db_host' => '127.0.0.1',
    'db_port' => 3306,
    'db_name' => 'kinnect',
    'db_user' => 'root',
    'db_pass' => '',

    // Firebase service-account key, used by the server to send push notifications (kept out of git)
    'fcm_service_account' => __DIR__ . '/keys/fcm_service_account.json',

    // Agora project for voice / video calls (the certificate never leaves the server)
    'agora_app_id' => '',
    'agora_app_certificate' => '',

    // Largest upload accepted, in bytes (php.ini upload_max_filesize / post_max_size must allow it too)
    'max_upload_bytes' => 25 * 1024 * 1024,
];
