<?php
/*
  Saves uploaded files (multipart/form-data) under uploads/<folder>/<random name> and returns the path
  the phone uses to load them, e.g. "uploads/posts/2b1c….jpg". The real file type is checked, not the name.
 */

const IMAGE_TYPES = [
    'image/jpeg' => 'jpg', 'image/png' => 'png', 'image/webp' => 'webp', 'image/gif' => 'gif',
];
const VIDEO_TYPES = [
    'video/mp4' => 'mp4', 'video/3gpp' => '3gp', 'video/webm' => 'webm', 'video/quicktime' => 'mov',
];
// Chat files keep their own extension if it's one of these
const FILE_EXTENSIONS = [
    'pdf', 'doc', 'docx', 'xls', 'xlsx', 'ppt', 'pptx', 'txt', 'csv', 'zip', 'rar', '7z',
    'mp3', 'm4a', 'aac', 'wav', 'ogg', 'apk', 'jpg', 'jpeg', 'png', 'webp', 'gif', 'mp4', '3gp', 'webm', 'mov',
];

// $_FILES['images'] (one or many) → a simple list of files
function uploaded_files(string $field): array
{
    if (empty($_FILES[$field])) return [];
    $f = $_FILES[$field];
    if (!is_array($f['name'])) return $f['error'] === UPLOAD_ERR_NO_FILE ? [] : [$f];
    $files = [];
    foreach ($f['name'] as $i => $name) {
        if ($f['error'][$i] === UPLOAD_ERR_NO_FILE) continue;
        $files[] = [
            'name' => $name, 'type' => $f['type'][$i], 'tmp_name' => $f['tmp_name'][$i],
            'error' => $f['error'][$i], 'size' => $f['size'][$i],
        ];
    }
    return $files;
}

function uploaded_file(string $field): ?array
{
    $files = uploaded_files($field);
    return $files[0] ?? null;
}

function detect_mime(string $path, string $fallback): string
{
    if (class_exists('finfo')) {
        $mime = (new finfo(FILEINFO_MIME_TYPE))->file($path);
        if (is_string($mime) && $mime !== '') return $mime;
    }
    return $fallback;
}

/*
  $kind: "image", "video", "media" (image or video) or "file" (any allowed extension).
  Returns ['path' => 'uploads/…', 'mime' => …, 'size' => …, 'name' => original name].
 */
function save_upload(array $file, string $folder, string $kind = 'image'): array
{
    if ($file['error'] === UPLOAD_ERR_INI_SIZE || $file['error'] === UPLOAD_ERR_FORM_SIZE) fail('file_too_big', 413);
    if ($file['error'] !== UPLOAD_ERR_OK) fail('upload_failed', 400, 'PHP upload error ' . $file['error']);
    if ($file['size'] > (int) config('max_upload_bytes')) fail('file_too_big', 413);

    $mime = detect_mime($file['tmp_name'], (string) $file['type']);
    $extension = null;
    if ($kind === 'image' || $kind === 'media' || $kind === 'file') $extension = IMAGE_TYPES[$mime] ?? null;
    if ($extension === null && ($kind === 'video' || $kind === 'media' || $kind === 'file')) $extension = VIDEO_TYPES[$mime] ?? null;
    if ($extension === null && $kind === 'file') {
        $own = strtolower(pathinfo((string) $file['name'], PATHINFO_EXTENSION));
        $extension = in_array($own, FILE_EXTENSIONS, true) ? $own : 'bin';
    }
    if ($extension === null) fail('unsupported_file_type', 415, $mime);

    $folder = preg_replace('/[^a-z0-9_]/', '', $folder);
    $dir = __DIR__ . '/../uploads/' . $folder;
    if (!is_dir($dir)) mkdir($dir, 0775, true);
    $name = uuid4() . '.' . $extension;
    if (!move_uploaded_file($file['tmp_name'], $dir . '/' . $name)) fail('upload_failed', 500);

    return ['path' => 'uploads/' . $folder . '/' . $name, 'mime' => $mime, 'size' => (int) $file['size'],
        'name' => basename((string) $file['name'])];
}

// Deletes a file saved by save_upload (ignores anything outside uploads/)
function delete_upload(?string $path): void
{
    if (!$path || strpos($path, 'uploads/') !== 0 || strpos($path, '..') !== false) return;
    $full = __DIR__ . '/../' . $path;
    if (is_file($full)) @unlink($full);
}
