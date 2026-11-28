<?php

declare(strict_types=1);

namespace SmartClock\Server\Service;

use PDO;
use SmartClock\Server\Support\ApiException;
use SmartClock\Server\Support\Time;

final class AdminService
{
    public function __construct(
        private readonly PDO $pdo,
        private readonly SyncService $syncService
    ) {
    }

    public function listUsers(?string $query, int $page = 1, int $pageSize = 20): array
    {
        $page = max(1, $page);
        $pageSize = max(1, min($pageSize, 100));
        $offset = ($page - 1) * $pageSize;

        if ($query === null || trim($query) === '') {
            $countStmt = $this->pdo->prepare('SELECT COUNT(*) FROM users');
            $countStmt->execute();
            $total = (int) $countStmt->fetchColumn();

            $stmt = $this->pdo->prepare(
                "SELECT id, phone, email, nickname, role, status FROM users ORDER BY id DESC LIMIT $pageSize OFFSET $offset"
            );
            $stmt->execute();
        } else {
            $keyword = '%' . trim($query) . '%';
            $countStmt = $this->pdo->prepare(
                'SELECT COUNT(*) FROM users WHERE phone LIKE :kw OR email LIKE :kw OR nickname LIKE :kw'
            );
            $countStmt->execute([':kw' => $keyword]);
            $total = (int) $countStmt->fetchColumn();

            $stmt = $this->pdo->prepare(
                "SELECT id, phone, email, nickname, role, status
                 FROM users
                 WHERE phone LIKE :kw OR email LIKE :kw OR nickname LIKE :kw
                 ORDER BY id DESC
                 LIMIT $pageSize OFFSET $offset"
            );
            $stmt->execute([':kw' => $keyword]);
        }

        return [
            'items' => array_map([$this, 'mapUserDto'], $stmt->fetchAll()),
            'total' => $total,
            'page' => $page,
            'pageSize' => $pageSize,
        ];
    }

    public function getUser(int $userId): array
    {
        $stmt = $this->pdo->prepare(
            'SELECT id, phone, email, nickname, role, status FROM users WHERE id = :id LIMIT 1'
        );
        $stmt->execute([':id' => $userId]);
        $record = $stmt->fetch();
        if (!$record) {
            throw new ApiException(404, 'user not found', 'not_found');
        }

        return $this->mapUserDto($record);
    }

    public function updateUserStatus(int $adminUserId, int $userId, array $payload, string $ipAddress): array
    {
        if (!array_key_exists('status', $payload)) {
            throw new ApiException(400, 'status is required', 'bad_request');
        }
        $status = (int) $payload['status'];
        $nowDb = Time::toDb(Time::now());

        $this->pdo->beginTransaction();
        try {
            $stmt = $this->pdo->prepare(
                'UPDATE users SET status = :status, updated_at = :updated_at WHERE id = :id'
            );
            $stmt->execute([
                ':status' => $status,
                ':updated_at' => $nowDb,
                ':id' => $userId,
            ]);

            if ($status !== 0) {
                $revokeStmt = $this->pdo->prepare(
                    'UPDATE refresh_tokens SET revoked_at = :revoked_at WHERE user_id = :user_id AND revoked_at IS NULL'
                );
                $revokeStmt->execute([
                    ':revoked_at' => $nowDb,
                    ':user_id' => $userId,
                ]);
            }

            $this->logAudit($adminUserId, 'USER_STATUS_UPDATE', 'USER', (string) $userId, ['status' => $status], $ipAddress);
            $this->pdo->commit();
        } catch (\Throwable $e) {
            if ($this->pdo->inTransaction()) {
                $this->pdo->rollBack();
            }
            throw $e;
        }
        return $this->getUser($userId);
    }

    public function listAlarms(?int $userId, ?string $query, int $page = 1, int $pageSize = 20): array
    {
        $page = max(1, $page);
        $pageSize = max(1, min($pageSize, 100));
        $offset = ($page - 1) * $pageSize;

        if ($userId !== null && ($query === null || trim($query) === '')) {
            $countStmt = $this->pdo->prepare('SELECT COUNT(*) FROM alarms WHERE user_id = :user_id');
            $countStmt->execute([':user_id' => $userId]);
            $total = (int) $countStmt->fetchColumn();

            $stmt = $this->pdo->prepare(
                "SELECT * FROM alarms WHERE user_id = :user_id ORDER BY updated_at DESC LIMIT $pageSize OFFSET $offset"
            );
            $stmt->execute([':user_id' => $userId]);
        } elseif ($userId !== null) {
            $keyword = '%' . trim((string) $query) . '%';
            $countStmt = $this->pdo->prepare(
                'SELECT COUNT(*) FROM alarms WHERE user_id = :user_id AND (title LIKE :kw OR client_uuid LIKE :kw)'
            );
            $countStmt->execute([':user_id' => $userId, ':kw' => $keyword]);
            $total = (int) $countStmt->fetchColumn();

            $stmt = $this->pdo->prepare(
                "SELECT * FROM alarms
                 WHERE user_id = :user_id AND (title LIKE :kw OR client_uuid LIKE :kw)
                 ORDER BY updated_at DESC
                 LIMIT $pageSize OFFSET $offset"
            );
            $stmt->execute([':user_id' => $userId, ':kw' => $keyword]);
        } elseif ($query === null || trim($query) === '') {
            $countStmt = $this->pdo->prepare('SELECT COUNT(*) FROM alarms');
            $countStmt->execute();
            $total = (int) $countStmt->fetchColumn();

            $stmt = $this->pdo->prepare(
                "SELECT * FROM alarms ORDER BY updated_at DESC LIMIT $pageSize OFFSET $offset"
            );
            $stmt->execute();
        } else {
            $keyword = '%' . trim($query) . '%';
            $countStmt = $this->pdo->prepare(
                'SELECT COUNT(*) FROM alarms WHERE title LIKE :kw OR client_uuid LIKE :kw'
            );
            $countStmt->execute([':kw' => $keyword]);
            $total = (int) $countStmt->fetchColumn();

            $stmt = $this->pdo->prepare(
                "SELECT * FROM alarms
                 WHERE title LIKE :kw OR client_uuid LIKE :kw
                 ORDER BY updated_at DESC
                 LIMIT $pageSize OFFSET $offset"
            );
            $stmt->execute([':kw' => $keyword]);
        }

        return [
            'items' => array_map(fn (array $row) => $this->mapAdminAlarm($row), $stmt->fetchAll()),
            'total' => $total,
            'page' => $page,
            'pageSize' => $pageSize,
        ];
    }

    public function getAlarm(int $alarmId): array
    {
        return $this->mapAdminAlarm($this->syncService->getAlarmById($alarmId));
    }

    public function createAlarm(int $adminUserId, array $payload, string $ipAddress): array
    {
        $title = $this->limitText(isset($payload['title']) ? (string) $payload['title'] : '', 128, true);
        if ($title === null || $title === '') {
            throw new ApiException(400, 'title is required', 'bad_request');
        }

        $type = (int) ($payload['type'] ?? 1);
        if ($type < 1 || $type > 5) {
            throw new ApiException(400, 'invalid alarm type', 'bad_request');
        }

        $targetUserId = isset($payload['userId']) && (int) $payload['userId'] > 0
            ? (int) $payload['userId']
            : $adminUserId;
        $this->getUser($targetUserId);

        $clientUuid = isset($payload['clientUuid']) && trim((string) $payload['clientUuid']) !== ''
            ? $this->limitText((string) $payload['clientUuid'], 64, true)
            : $this->generateUuidV4();

        $now = Time::toDb(Time::now());
        $triggerTime = array_key_exists('triggerTime', $payload) && $payload['triggerTime'] !== null && trim((string) $payload['triggerTime']) !== ''
            ? Time::toDb(Time::parseIso((string) $payload['triggerTime']))
            : null;
        $startDate = array_key_exists('startDate', $payload) && $payload['startDate'] !== null && trim((string) $payload['startDate']) !== ''
            ? Time::toDb(Time::parseIso((string) $payload['startDate']))
            : null;
        $endDate = array_key_exists('endDate', $payload) && $payload['endDate'] !== null && trim((string) $payload['endDate']) !== ''
            ? Time::toDb(Time::parseIso((string) $payload['endDate']))
            : null;
        $durationSec = array_key_exists('durationSec', $payload) && $payload['durationSec'] !== null
            ? max(0, (int) $payload['durationSec'])
            : null;
        $note = array_key_exists('note', $payload) && $payload['note'] !== null && trim((string) $payload['note']) !== ''
            ? (string) $payload['note']
            : null;
        $advanceNotifyDays = array_key_exists('advanceNotifyDays', $payload) && $payload['advanceNotifyDays'] !== null && trim((string) $payload['advanceNotifyDays']) !== ''
            ? $this->limitText((string) $payload['advanceNotifyDays'], 128, true)
            : null;

        $stmt = $this->pdo->prepare(
            'INSERT INTO alarms
             (user_id, client_uuid, type, title, note, trigger_time, duration_sec, repeat_weekdays,
              repeat_month_days, anniversary_calendar, advance_notify_days, ringtone, vibrate,
              volume_fade, snooze_minutes, label, color, enabled, start_date, end_date,
              schedule_mode, alert_policy, time_anchor_mode, interval_months, interval_years,
              next_override_mode, next_override_anchor_date, next_override_anchor_trigger_at, next_override_trigger_at,
              template_id, status, created_at, updated_at)
             VALUES
             (:user_id, :client_uuid, :type, :title, :note, :trigger_time, :duration_sec, :repeat_weekdays,
              :repeat_month_days, :anniversary_calendar, :advance_notify_days, :ringtone, :vibrate,
              :volume_fade, :snooze_minutes, :label, :color, :enabled, :start_date, :end_date,
              :schedule_mode, :alert_policy, :time_anchor_mode, :interval_months, :interval_years,
              0, NULL, NULL, NULL,
              :template_id, 0, :created_at, :updated_at)'
        );
        $stmt->execute([
            ':user_id' => $targetUserId,
            ':client_uuid' => $clientUuid,
            ':type' => $type,
            ':title' => $title,
            ':note' => $note,
            ':trigger_time' => $triggerTime,
            ':duration_sec' => $durationSec,
            ':repeat_weekdays' => (int) ($payload['repeatWeekdays'] ?? 0),
            ':repeat_month_days' => (int) ($payload['repeatMonthDays'] ?? 0),
            ':anniversary_calendar' => (int) ($payload['anniversaryCalendar'] ?? 0),
            ':advance_notify_days' => $advanceNotifyDays,
            ':ringtone' => array_key_exists('ringtone', $payload) && $payload['ringtone'] !== null && trim((string) $payload['ringtone']) !== ''
                ? $this->limitText((string) $payload['ringtone'], 255, true)
                : null,
            ':vibrate' => array_key_exists('vibrate', $payload) ? (!empty($payload['vibrate']) ? 1 : 0) : 1,
            ':volume_fade' => !empty($payload['volumeFade']) ? 1 : 0,
            ':snooze_minutes' => max(0, (int) ($payload['snoozeMinutes'] ?? 5)),
            ':label' => array_key_exists('label', $payload) && $payload['label'] !== null && trim((string) $payload['label']) !== ''
                ? $this->limitText((string) $payload['label'], 128, true)
                : null,
            ':color' => array_key_exists('color', $payload) && $payload['color'] !== null && trim((string) $payload['color']) !== ''
                ? $this->limitText((string) $payload['color'], 32, true)
                : null,
            ':enabled' => array_key_exists('enabled', $payload) ? (!empty($payload['enabled']) ? 1 : 0) : 1,
            ':start_date' => $startDate,
            ':end_date' => $endDate,
            ':schedule_mode' => (int) ($payload['scheduleMode'] ?? 0),
            ':alert_policy' => (int) ($payload['alertPolicy'] ?? ($type === 5 ? 1 : 0)),
            ':time_anchor_mode' => (int) ($payload['timeAnchorMode'] ?? ($type === 2 ? 1 : 0)),
            ':interval_months' => max(1, (int) ($payload['intervalMonths'] ?? 1)),
            ':interval_years' => max(1, (int) ($payload['intervalYears'] ?? 1)),
            ':template_id' => array_key_exists('templateId', $payload) && $payload['templateId'] !== null && trim((string) $payload['templateId']) !== ''
                ? $this->limitText((string) $payload['templateId'], 64, true)
                : null,
            ':created_at' => $now,
            ':updated_at' => $now,
        ]);

        $alarmId = (int) $this->pdo->lastInsertId();
        $this->logAudit($adminUserId, 'ALARM_CREATE', 'ALARM', (string) $alarmId, [
            'userId' => $targetUserId,
            'type' => $type,
            'title' => $title,
        ], $ipAddress);
        return $this->getAlarm($alarmId);
    }

    public function updateAlarm(int $adminUserId, int $alarmId, array $payload, string $ipAddress): array
    {
        $existing = $this->syncService->getAlarmById($alarmId);
        $now = Time::toDb(Time::now());

        $type = array_key_exists('type', $payload) && $payload['type'] !== null
            ? (int) $payload['type']
            : (int) $existing['type'];
        if ($type < 1 || $type > 5) {
            throw new ApiException(400, 'invalid alarm type', 'bad_request');
        }

        $note = array_key_exists('note', $payload)
            ? ($payload['note'] !== null && trim((string) $payload['note']) !== '' ? (string) $payload['note'] : null)
            : $existing['note'];
        $advanceNotifyDays = array_key_exists('advanceNotifyDays', $payload)
            ? ($payload['advanceNotifyDays'] !== null && trim((string) $payload['advanceNotifyDays']) !== ''
                ? $this->limitText((string) $payload['advanceNotifyDays'], 128, true)
                : null)
            : $existing['advance_notify_days'];

        $stmt = $this->pdo->prepare(
            'UPDATE alarms SET
              type = :type, title = :title, note = :note, enabled = :enabled, status = :status,
              trigger_time = :trigger_time, duration_sec = :duration_sec,
              repeat_weekdays = :repeat_weekdays, repeat_month_days = :repeat_month_days,
              anniversary_calendar = :anniversary_calendar, advance_notify_days = :advance_notify_days,
              vibrate = :vibrate, volume_fade = :volume_fade, snooze_minutes = :snooze_minutes,
              start_date = :start_date, end_date = :end_date, schedule_mode = :schedule_mode, alert_policy = :alert_policy,
              time_anchor_mode = :time_anchor_mode, interval_months = :interval_months, interval_years = :interval_years,
              template_id = :template_id, updated_at = :updated_at
             WHERE id = :id'
        );

        $stmt->execute([
            ':type' => $type,
            ':title' => array_key_exists('title', $payload) && $payload['title'] !== null
                ? $this->limitText((string) $payload['title'], 128, true)
                : $existing['title'],
            ':note' => $note,
            ':enabled' => array_key_exists('enabled', $payload) && $payload['enabled'] !== null ? ((bool) $payload['enabled'] ? 1 : 0) : (int) $existing['enabled'],
            ':status' => array_key_exists('status', $payload) && $payload['status'] !== null ? (int) $payload['status'] : (int) $existing['status'],
            ':trigger_time' => array_key_exists('triggerTime', $payload)
                ? ($payload['triggerTime'] !== null && trim((string) $payload['triggerTime']) !== '' ? Time::toDb(Time::parseIso((string) $payload['triggerTime'])) : null)
                : $existing['trigger_time'],
            ':duration_sec' => array_key_exists('durationSec', $payload)
                ? ($payload['durationSec'] !== null ? max(0, (int) $payload['durationSec']) : null)
                : $existing['duration_sec'],
            ':repeat_weekdays' => array_key_exists('repeatWeekdays', $payload) && $payload['repeatWeekdays'] !== null
                ? (int) $payload['repeatWeekdays']
                : (int) $existing['repeat_weekdays'],
            ':repeat_month_days' => array_key_exists('repeatMonthDays', $payload) && $payload['repeatMonthDays'] !== null
                ? (int) $payload['repeatMonthDays']
                : (int) $existing['repeat_month_days'],
            ':anniversary_calendar' => array_key_exists('anniversaryCalendar', $payload) && $payload['anniversaryCalendar'] !== null
                ? (int) $payload['anniversaryCalendar']
                : (int) $existing['anniversary_calendar'],
            ':advance_notify_days' => $advanceNotifyDays,
            ':vibrate' => array_key_exists('vibrate', $payload) && $payload['vibrate'] !== null
                ? ((bool) $payload['vibrate'] ? 1 : 0)
                : (int) $existing['vibrate'],
            ':volume_fade' => array_key_exists('volumeFade', $payload) && $payload['volumeFade'] !== null
                ? ((bool) $payload['volumeFade'] ? 1 : 0)
                : (int) $existing['volume_fade'],
            ':snooze_minutes' => array_key_exists('snoozeMinutes', $payload) && $payload['snoozeMinutes'] !== null
                ? max(0, (int) $payload['snoozeMinutes'])
                : (int) $existing['snooze_minutes'],
            ':start_date' => array_key_exists('startDate', $payload) && $payload['startDate'] !== null ? Time::toDb(Time::parseIso((string) $payload['startDate'])) : $existing['start_date'],
            ':end_date' => array_key_exists('endDate', $payload) && $payload['endDate'] !== null ? Time::toDb(Time::parseIso((string) $payload['endDate'])) : $existing['end_date'],
            ':schedule_mode' => array_key_exists('scheduleMode', $payload) && $payload['scheduleMode'] !== null ? (int) $payload['scheduleMode'] : (int) $existing['schedule_mode'],
            ':alert_policy' => array_key_exists('alertPolicy', $payload) && $payload['alertPolicy'] !== null ? (int) $payload['alertPolicy'] : (int) $existing['alert_policy'],
            ':time_anchor_mode' => array_key_exists('timeAnchorMode', $payload) && $payload['timeAnchorMode'] !== null ? (int) $payload['timeAnchorMode'] : (int) $existing['time_anchor_mode'],
            ':interval_months' => array_key_exists('intervalMonths', $payload) && $payload['intervalMonths'] !== null ? max(1, (int) $payload['intervalMonths']) : (int) $existing['interval_months'],
            ':interval_years' => array_key_exists('intervalYears', $payload) && $payload['intervalYears'] !== null ? max(1, (int) $payload['intervalYears']) : (int) $existing['interval_years'],
            ':template_id' => array_key_exists('templateId', $payload) && $payload['templateId'] !== null
                ? $this->limitText((string) $payload['templateId'], 64, true)
                : $existing['template_id'],
            ':updated_at' => $now,
            ':id' => $alarmId,
        ]);

        $this->logAudit($adminUserId, 'ALARM_UPDATE', 'ALARM', (string) $alarmId, $payload, $ipAddress);
        return $this->getAlarm($alarmId);
    }

    public function softDeleteAlarm(int $adminUserId, int $alarmId, string $ipAddress): array
    {
        $stmt = $this->pdo->prepare(
            'UPDATE alarms SET status = 1, updated_at = :updated_at WHERE id = :id'
        );
        $stmt->execute([
            ':updated_at' => Time::toDb(Time::now()),
            ':id' => $alarmId,
        ]);

        $this->logAudit($adminUserId, 'ALARM_SOFT_DELETE', 'ALARM', (string) $alarmId, ['status' => 1], $ipAddress);
        return ['message' => 'ok'];
    }

    public function listAlarmLogs(?int $userId, int $page = 1, int $pageSize = 20): array
    {
        $page = max(1, $page);
        $pageSize = max(1, min($pageSize, 100));
        $offset = ($page - 1) * $pageSize;

        if ($userId === null) {
            $countStmt = $this->pdo->prepare('SELECT COUNT(*) FROM alarm_logs');
            $countStmt->execute();
            $total = (int) $countStmt->fetchColumn();

            $stmt = $this->pdo->prepare(
                "SELECT * FROM alarm_logs ORDER BY fired_at DESC LIMIT $pageSize OFFSET $offset"
            );
            $stmt->execute();
        } else {
            $countStmt = $this->pdo->prepare('SELECT COUNT(*) FROM alarm_logs WHERE user_id = :user_id');
            $countStmt->execute([':user_id' => $userId]);
            $total = (int) $countStmt->fetchColumn();

            $stmt = $this->pdo->prepare(
                "SELECT * FROM alarm_logs WHERE user_id = :user_id ORDER BY fired_at DESC LIMIT $pageSize OFFSET $offset"
            );
            $stmt->execute([':user_id' => $userId]);
        }

        $items = array_map(function (array $row): array {
            return [
                'id' => (int) $row['id'],
                'alarmId' => (int) $row['alarm_id'],
                'userId' => (int) $row['user_id'],
                'firedAt' => Time::toIso(Time::parseDb($row['fired_at'] ?? null)),
                'action' => (int) $row['action'],
                'deviceId' => (string) $row['device_id'],
                'logHash' => (string) $row['log_hash'],
            ];
        }, $stmt->fetchAll());

        return [
            'items' => $items,
            'total' => $total,
            'page' => $page,
            'pageSize' => $pageSize,
        ];
    }

    public function listAuditLogs(int $page = 1, int $pageSize = 20): array
    {
        $page = max(1, $page);
        $pageSize = max(1, min($pageSize, 100));
        $offset = ($page - 1) * $pageSize;

        $countStmt = $this->pdo->prepare('SELECT COUNT(*) FROM admin_audit_logs');
        $countStmt->execute();
        $total = (int) $countStmt->fetchColumn();

        $stmt = $this->pdo->prepare(
            "SELECT * FROM admin_audit_logs ORDER BY created_at DESC LIMIT $pageSize OFFSET $offset"
        );
        $stmt->execute();

        $items = array_map(function (array $row): array {
            return [
                'id' => (int) $row['id'],
                'adminUserId' => (int) $row['admin_user_id'],
                'action' => (string) $row['action'],
                'targetType' => (string) $row['target_type'],
                'targetId' => $row['target_id'] !== null ? (string) $row['target_id'] : null,
                'detailJson' => $row['detail_json'] !== null ? (string) $row['detail_json'] : null,
                'ipAddress' => $row['ip_address'] !== null ? (string) $row['ip_address'] : null,
                'createdAt' => Time::toIso(Time::parseDb($row['created_at'] ?? null)),
            ];
        }, $stmt->fetchAll());

        return [
            'items' => $items,
            'total' => $total,
            'page' => $page,
            'pageSize' => $pageSize,
        ];
    }

    private function logAudit(int $adminUserId, string $action, string $targetType, ?string $targetId, mixed $detail, string $ipAddress): void
    {
        $stmt = $this->pdo->prepare(
            'INSERT INTO admin_audit_logs
             (admin_user_id, action, target_type, target_id, detail_json, ip_address, created_at)
             VALUES (:admin_user_id, :action, :target_type, :target_id, :detail_json, :ip_address, :created_at)'
        );
        $stmt->execute([
            ':admin_user_id' => $adminUserId,
            ':action' => $action,
            ':target_type' => $targetType,
            ':target_id' => $targetId,
            ':detail_json' => json_encode($detail, JSON_UNESCAPED_UNICODE | JSON_UNESCAPED_SLASHES),
            ':ip_address' => $ipAddress,
            ':created_at' => Time::toDb(Time::now()),
        ]);
    }

    private function mapAdminAlarm(array $row): array
    {
        return $this->syncService->mapAlarm($row) + [
            'userId' => isset($row['user_id']) ? (int) $row['user_id'] : null,
        ];
    }

    private function generateUuidV4(): string
    {
        $bytes = random_bytes(16);
        $bytes[6] = chr((ord($bytes[6]) & 0x0f) | 0x40);
        $bytes[8] = chr((ord($bytes[8]) & 0x3f) | 0x80);
        $hex = bin2hex($bytes);
        return sprintf(
            '%s-%s-%s-%s-%s',
            substr($hex, 0, 8),
            substr($hex, 8, 4),
            substr($hex, 12, 4),
            substr($hex, 16, 4),
            substr($hex, 20, 12)
        );
    }

    private function mapUserDto(array $record): array
    {
        return [
            'id' => (int) $record['id'],
            'phone' => $record['phone'] !== null ? (string) $record['phone'] : null,
            'email' => $record['email'] !== null ? (string) $record['email'] : null,
            'nickname' => $record['nickname'] !== null ? (string) $record['nickname'] : null,
            'role' => (string) $record['role'],
            'status' => (int) $record['status'],
        ];
    }

    private function limitText(?string $value, int $maxLength, bool $trim = false): ?string
    {
        if ($value === null) {
            return null;
        }

        $normalized = $trim ? trim($value) : $value;
        if ($normalized === '') {
            return $normalized;
        }

        if (function_exists('mb_substr')) {
            return mb_substr($normalized, 0, $maxLength, 'UTF-8');
        }

        if (preg_match_all('/./us', $normalized, $matches) !== false) {
            return implode('', array_slice($matches[0], 0, $maxLength));
        }

        return substr($normalized, 0, $maxLength);
    }
}
