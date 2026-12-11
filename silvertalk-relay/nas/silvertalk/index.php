<?php
declare(strict_types=1);

const VERSION = '1.21.9-dev';
const BODY_LIMIT = 16384;
const PAIR_SECONDS = 900;
const COMMAND_SECONDS = 86400;
const SERVICES = ['google', 'tavily', 'news', 'weather', 'fx', 'calendarRead', 'calendarWrite', 'calendarVoice'];

function validSearchOrder($value): bool {
    if (!is_string($value)) {
        return false;
    }
    $order = explode(',', $value);
    sort($order);
    return $order === ['google', 'news', 'tavily'];
}

final class RelayError extends RuntimeException {}

function reject(int $status, string $message): void {
    throw new RelayError($message, $status);
}

function token(): string {
    return rtrim(strtr(base64_encode(random_bytes(32)), '+/', '-_'), '=');
}

function validToken($value): bool {
    return is_string($value) && preg_match('/\A[A-Za-z0-9_-]{32,100}\z/', $value) === 1;
}

function reply(int $status, array $body): void {
    http_response_code($status);
    echo json_encode($body, JSON_UNESCAPED_UNICODE | JSON_INVALID_UTF8_SUBSTITUTE | JSON_THROW_ON_ERROR);
}

function snapshot(array $source): array {
    $clean = [];
    foreach (['version', 'board', 'recentError', 'region', 'ip'] as $field) {
        if (is_string($source[$field] ?? null)) {
            $clean[$field] = substr($source[$field], 0, 480);
        }
    }
    $flags = ['connected', 'usb', 'foreground', 'accessibility', 'batteryUnrestricted', 'quotaPaused', 'awake',
        'history', 'resume', 'useMemory', 'calendarReminder', 'canReadCalendar', 'canWriteCalendar',
        'geminiKey', 'weatherKey', 'exchangeKey', 'tavilyKey'];
    foreach (SERVICES as $name) {
        $flags[] = 'service.' . $name;
    }
    foreach ($flags as $field) {
        if (is_bool($source[$field] ?? null)) {
            $clean[$field] = $source[$field];
        }
    }
    foreach (['a', 'b', 'model', 'orientation', 'weatherX', 'weatherY', 'calendarId', 'tokens'] as $field) {
        if (is_int($source[$field] ?? null)) {
            $clean[$field] = $source[$field];
        }
    }
    if (validSearchOrder($source['searchOrder'] ?? null)) {
        $clean['searchOrder'] = $source['searchOrder'];
    }
    if (is_array($source['calendarIds'] ?? null)) {
        $clean['calendarIds'] = array_values(array_filter(array_slice($source['calendarIds'], 0, 16),
            static function ($id): bool { return is_int($id) && $id >= 0; }));
    }
    if (is_array($source['calendarChoices'] ?? null)) {
        $clean['calendarChoices'] = [];
        $seen = [];
        foreach (array_slice($source['calendarChoices'], 0, 40) as $entry) {
            if (!$entry instanceof stdClass || !is_int($entry->id ?? null) || $entry->id <= 0
                || isset($seen[$entry->id]) || !is_string($entry->name ?? null)) {
                continue;
            }
            $name = trim($entry->name);
            if ($name === '' || strlen($name) > 240) {
                continue;
            }
            $seen[$entry->id] = true;
            $clean['calendarChoices'][] = ['id' => $entry->id, 'name' => $name];
        }
    }
    return $clean;
}

function commandValues(string $kind, array $values): array {
    switch ($kind) {
        case 'assign':
            if (in_array($values['a'] ?? null, [1, 2, 3, 5], true)
                && in_array($values['b'] ?? null, [1, 2, 3, 5], true)) {
                return ['a' => $values['a'], 'b' => $values['b']];
            }
            break;
        case 'model':
            if (in_array($values['model'] ?? null, [0, 1], true)) {
                return ['model' => $values['model']];
            }
            break;
        case 'screen':
            if (in_array($values['orientation'] ?? null, [0, 1, 2], true)
                && is_bool($values['awake'] ?? null)) {
                return ['orientation' => $values['orientation'], 'awake' => $values['awake']];
            }
            break;
        case 'reconnect':
        case 'clearHistory':
            return [];
        case 'services':
            if (validSearchOrder($values['searchOrder'] ?? null)) {
                $clean = ['searchOrder' => $values['searchOrder']];
                foreach (SERVICES as $name) {
                    if (!is_bool($values[$name] ?? null)) {
                        reject(400, '서비스 사용 설정을 다시 확인해 주세요.');
                    }
                    $clean[$name] = $values[$name];
                }
                return $clean;
            }
            break;
        case 'memory':
            $clean = [];
            foreach (['history', 'resume', 'useMemory'] as $name) {
                if (!is_bool($values[$name] ?? null)) {
                    reject(400, '기억 설정을 다시 확인해 주세요.');
                }
                $clean[$name] = $values[$name];
            }
            return $clean;
        case 'calendar':
            if (is_int($values['calendarId'] ?? null) && $values['calendarId'] >= 0
                && is_bool($values['calendarVoice'] ?? null)) {
                return ['calendarId' => $values['calendarId'], 'calendarVoice' => $values['calendarVoice']];
            }
            break;
        case 'region':
            if (is_string($values['region'] ?? null) && strlen($values['region']) <= 240
                && is_int($values['weatherX'] ?? null) && $values['weatherX'] >= 0 && $values['weatherX'] <= 149
                && is_int($values['weatherY'] ?? null) && $values['weatherY'] >= 0 && $values['weatherY'] <= 253) {
                return ['region' => $values['region'], 'weatherX' => $values['weatherX'], 'weatherY' => $values['weatherY']];
            }
            break;
        case 'ip':
            if (is_string($values['ip'] ?? null)
                && ($values['ip'] === '' || filter_var($values['ip'], FILTER_VALIDATE_IP, FILTER_FLAG_IPV4) !== false)) {
                return ['ip' => $values['ip']];
            }
            break;
    }
    reject(400, '지원하지 않는 원격 설정이거나 값이 잘못됐어요.');
}

function handle(array &$devices, string $route, string $secret, stdClass $data, string $setup, int $now): array {
    $digest = hash('sha256', $secret);
    if ($route === '/v1/enroll') {
        if (!hash_equals($setup, $secret)) {
            reject(401, '서버 설정 키를 확인해 주세요.');
        }
        foreach ($devices as $id => $entry) {
            if ((isset($entry['revokedAt']) && $entry['revokedAt'] <= $now - COMMAND_SECONDS)
                || (!isset($entry['revokedAt']) && !$entry['lastSeen'] && !$entry['guardian'] && $entry['pairExpires'] <= $now)) {
                unset($devices[$id]);
            }
        }
        if (count($devices) >= 64) {
            reject(409, '등록 기기 수 한도에 도달했어요. 기존 연결을 먼저 해제해 주세요.');
        }
        $deviceToken = token();
        $pair = token();
        $devices[bin2hex(random_bytes(16))] = [
            'device' => hash('sha256', $deviceToken), 'guardian' => '', 'pair' => hash('sha256', $pair),
            'pairExpires' => $now + PAIR_SECONDS, 'lastSeen' => 0, 'snapshot' => [],
            'command' => null, 'state' => '', 'result' => '',
        ];
        return ['deviceToken' => $deviceToken, 'pair' => $pair];
    }

    $roles = [
        '/v1/link' => 'pair', '/v1/pair' => 'device', '/v1/revoke' => 'device', '/v1/checkin' => 'device',
        '/v1/status' => 'guardian', '/v1/command' => 'guardian',
    ];
    if (!isset($roles[$route])) {
        reject(404, '지원하지 않는 요청입니다.');
    }
    $role = $roles[$route];
    foreach ($devices as &$device) {
        if (!hash_equals($device[$role], $digest)) {
            continue;
        }
        if ($role === 'pair' && $device['pairExpires'] <= $now) {
            break;
        }
        if (isset($device['revokedAt'])) {
            if ($route === '/v1/revoke') {
                return ['ok' => true];
            }
            break;
        }
        if ($device['state'] === 'pending' && $device['command']['expires'] <= $now) {
            $device['state'] = 'expired';
        }
        switch ($route) {
            case '/v1/link':
                $guardian = token();
                $device['guardian'] = hash('sha256', $guardian);
                $device['pair'] = '';
                $device['pairExpires'] = 0;
                $device['command'] = null;
                $device['state'] = '';
                $device['result'] = '';
                return ['guardianToken' => $guardian];
            case '/v1/pair':
                $pair = token();
                $device['pair'] = hash('sha256', $pair);
                $device['pairExpires'] = $now + PAIR_SECONDS;
                return ['pair' => $pair];
            case '/v1/revoke':
                $device = ['device' => $digest, 'guardian' => '', 'pair' => '', 'revokedAt' => $now];
                return ['ok' => true];
            case '/v1/checkin':
                if (!(($data->snapshot ?? null) instanceof stdClass)) {
                    reject(400, '기기 상태 형식을 확인해 주세요.');
                }
                $device['snapshot'] = snapshot((array) $data->snapshot);
                $device['lastSeen'] = $now;
                $ack = $data->ack ?? null;
                if ($device['state'] === 'pending' && $ack instanceof stdClass
                    && ($ack->id ?? null) === $device['command']['id']
                    && in_array($ack->status ?? null, ['applied', 'failed'], true)) {
                    $device['state'] = $ack->status;
                    $device['result'] = is_string($ack->message ?? null) ? substr($ack->message, 0, 360) : '';
                }
                return ['linked' => $device['guardian'] !== '',
                    'command' => $device['state'] === 'pending' ? $device['command'] : null];
            case '/v1/status':
                return ['lastSeen' => $device['lastSeen'], 'online' => $device['lastSeen'] > $now - 120,
                    'snapshot' => (object) $device['snapshot'], 'commandId' => $device['command']['id'] ?? '',
                    'commandState' => $device['state'], 'commandResult' => $device['result']];
            case '/v1/command':
                $requestId = $data->id ?? '';
                if (!is_string($requestId) || !preg_match('/\A[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}\z/', $requestId)) {
                    reject(400, '변경 요청 번호를 확인해 주세요.');
                }
                if (($device['command']['id'] ?? '') === $requestId) {
                    return ['id' => $requestId, 'state' => $device['state']];
                }
                if ($device['state'] === 'pending') {
                    reject(409, '먼저 보낸 설정 변경이 아직 처리 중이에요.');
                }
                if (!is_string($data->kind ?? null) || !(($data->values ?? null) instanceof stdClass)) {
                    reject(400, '설정 값을 확인해 주세요.');
                }
                $device['command'] = ['id' => $requestId, 'kind' => $data->kind,
                    'values' => (object) commandValues($data->kind, (array) $data->values), 'expires' => $now + COMMAND_SECONDS];
                $device['state'] = 'pending';
                $device['result'] = '';
                return ['id' => $requestId, 'state' => 'pending'];
        }
    }
    reject(401, '연결 인증을 확인해 주세요. 연결 코드가 만료됐거나 등록이 해제됐을 수 있어요.');
}

function transaction(string $dir, callable $action): array {
    $lock = fopen($dir . '/relay.lock', 'c');
    if ($lock === false) {
        throw new RuntimeException('Cannot open state lock');
    }
    try {
        if (!flock($lock, LOCK_EX)) {
            throw new RuntimeException('Cannot lock state');
        }
        $path = $dir . '/state.json';
        $old = is_file($path) ? file_get_contents($path) : '{}';
        if ($old === false) {
            throw new RuntimeException('Cannot read state');
        }
        $data = json_decode($old, true, 32, JSON_THROW_ON_ERROR);
        if (!is_array($data)) {
            throw new RuntimeException('Invalid state');
        }
        $result = $action($data);
        $updated = json_encode((object) $data, JSON_INVALID_UTF8_SUBSTITUTE | JSON_THROW_ON_ERROR);
        if ($updated !== $old) {
            $temp = tempnam($dir, 'relay-');
            if ($temp === false) {
                throw new RuntimeException('Cannot open temporary state');
            }
            try {
                if (file_put_contents($temp, $updated) !== strlen($updated) || !rename($temp, $path)) {
                    throw new RuntimeException('Cannot persist state');
                }
            } finally {
                if (is_file($temp)) {
                    unlink($temp);
                }
            }
        }
        return $result;
    } finally {
        fclose($lock);
    }
}

function main(): void {
    ini_set('display_errors', '0');
    header('Content-Type: application/json; charset=utf-8');
    header('Cache-Control: no-store');
    header('X-Content-Type-Options: nosniff');
    try {
        if (($_SERVER['HTTPS'] ?? '') !== 'on') {
            reject(403, 'HTTPS로 연결해 주세요.');
        }
        $root = realpath($_SERVER['DOCUMENT_ROOT'] ?? '');
        $dir = $root === false ? false : realpath(dirname($root) . '/silvertalk-private');
        if ($dir === false || $dir === $root || strpos($dir, $root . DIRECTORY_SEPARATOR) === 0
            || !is_writable($dir) || !is_readable($dir . '/setup.key')) {
            reject(503, 'NAS의 실버톡 비공개 폴더와 쓰기 권한을 확인해 주세요.');
        }
        $setup = trim((string) file_get_contents($dir . '/setup.key'));
        if (!validToken($setup)) {
            reject(503, 'NAS의 실버톡 등록 키를 확인해 주세요.');
        }
        $method = $_SERVER['REQUEST_METHOD'] ?? '';
        $route = $_GET['route'] ?? '';
        if ($method === 'GET' && $route === '/health') {
            transaction($dir, static function (array &$data): array { return []; });
            reply(200, ['ok' => true, 'name' => 'SilverTalk Relay', 'version' => VERSION, 'author' => 'SunjooAn']);
            return;
        }
        if ($method !== 'POST' || !is_string($route)) {
            reject(404, '지원하지 않는 요청입니다.');
        }
        $secret = $_SERVER['HTTP_X_SILVERTALK_TOKEN'] ?? '';
        if (!validToken($secret)) {
            reject(401, '연결 인증을 확인해 주세요.');
        }
        $raw = file_get_contents('php://input', false, null, 0, BODY_LIMIT + 1);
        if ($raw === false || strlen($raw) > BODY_LIMIT) {
            reject(400, '요청 크기를 확인해 주세요.');
        }
        $data = json_decode($raw);
        if (!$data instanceof stdClass) {
            reject(400, '요청 내용을 확인해 주세요.');
        }
        reply(200, transaction($dir, static function (array &$devices) use ($route, $secret, $data, $setup): array {
            return handle($devices, $route, $secret, $data, $setup, time());
        }));
    } catch (RelayError $failure) {
        reply($failure->getCode(), ['error' => $failure->getMessage()]);
    } catch (Throwable $failure) {
        reply(503, ['error' => '중계 서버의 저장 상태를 확인해 주세요.']);
    }
}

if (PHP_SAPI !== 'cli') {
    main();
}
