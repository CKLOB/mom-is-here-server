-- 일정에 종일 여부, 장소, 출처를 더하고 일정 전 알림 설정을 만든다 (#225).
-- 기존 행은 직접 적은 것인지 휴대폰에서 온 것인지 서버가 증명할 수 없다. 연동을 끄면 지우는 DEVICE로 둔다.
-- 배포 중에 이전 버전 서버가 넣는 행도 같은 기본값을 받는다.
ALTER TABLE calendar_event
    ADD COLUMN all_day  BOOLEAN     NOT NULL DEFAULT false,
    ADD COLUMN location VARCHAR(100),
    ADD COLUMN source   VARCHAR(10) NOT NULL DEFAULT 'DEVICE',
    ADD CONSTRAINT ck_calendar_event_source CHECK (source IN ('DEVICE', 'MANUAL')),
    ADD CONSTRAINT ck_calendar_event_device_location CHECK (source = 'MANUAL' OR location IS NULL);

COMMENT ON COLUMN calendar_event.all_day IS '종일 일정이면 true. start_at은 첫날 0시, end_at은 마지막 날 다음 날 0시다';
COMMENT ON COLUMN calendar_event.location IS '회원이 직접 적은 장소. 휴대폰에서 온 일정의 장소는 받지 않는다';
COMMENT ON COLUMN calendar_event.source IS '출처: DEVICE 휴대폰 캘린더 또는 V67 이전의 알 수 없는 일정(연동을 끄면 지운다), MANUAL 직접 적은 일정';

-- 일정 전 알림이 곧 시작하는 일정을 회원 구분 없이 찾는다.
CREATE INDEX idx_calendar_event_start ON calendar_event (start_at);

ALTER TABLE notification_setting
    ADD COLUMN event_reminder_enabled BOOLEAN NOT NULL DEFAULT true;

COMMENT ON COLUMN notification_setting.event_reminder_enabled IS '일정 전 알림 수신 여부';
