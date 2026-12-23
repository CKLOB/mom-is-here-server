-- 요일 반복, 루틴별 알림, 주기 제안에 답한 시각을 추가한다 (#226, #214).
ALTER TABLE activity_pattern
    ADD COLUMN weekdays             VARCHAR(60),
    ADD COLUMN notification_enabled BOOLEAN   NOT NULL DEFAULT true,
    ADD COLUMN cycle_decided_at     TIMESTAMP,
    ADD CONSTRAINT ck_activity_pattern_repeat CHECK (weekdays IS NULL OR cycle_days IS NULL);

COMMENT ON COLUMN activity_pattern.weekdays IS '반복 요일(MONDAY,FRIDAY처럼 쉼표로 구분). 값이 있으면 cycle_days는 비운다';
COMMENT ON COLUMN activity_pattern.notification_enabled IS '이 활동의 잔소리를 받을지 여부';
COMMENT ON COLUMN activity_pattern.cycle_decided_at IS '회원이 주기를 정하거나 주기 제안에 답한 시각. 그 뒤 완료 기록이 쌓여야 다시 제안한다';
