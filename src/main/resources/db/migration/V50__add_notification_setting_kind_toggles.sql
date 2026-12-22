-- 알림 종류별 받기 설정(잔소리 · 가족) 컬럼을 추가한다.
ALTER TABLE notification_setting
    ADD COLUMN care_enabled   BOOLEAN NOT NULL DEFAULT true,
    ADD COLUMN family_enabled BOOLEAN NOT NULL DEFAULT true;

COMMENT ON COLUMN notification_setting.care_enabled IS '할 일 잔소리(CARE) 푸시 수신 여부';
COMMENT ON COLUMN notification_setting.family_enabled IS '가족 질문·답장(FAMILY) 푸시 수신 여부';
