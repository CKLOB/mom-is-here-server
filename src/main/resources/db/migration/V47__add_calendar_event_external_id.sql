-- 기기 캘린더 일정 식별자(external_id)를 저장해 재전달 시 중복 생성 대신 갱신(upsert)을 지원한다.
ALTER TABLE calendar_event
    ADD COLUMN external_id VARCHAR(255);

CREATE UNIQUE INDEX uq_calendar_event_member_external_id
    ON calendar_event (member_id, external_id)
    WHERE external_id IS NOT NULL;

COMMENT ON COLUMN calendar_event.external_id IS '기기 캘린더 일정 식별자. 앱이 전달하면 같은 회원의 동일 식별자 일정을 갱신한다';
