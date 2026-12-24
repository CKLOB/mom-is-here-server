-- 폰이 실행하는 명령 (#290, ADR 0029). 있던 행은 바꾸지 않는다.
-- 폰에 맡기고 결과를 기다리는 상태를 더한다.
ALTER TABLE ai_action
    DROP CONSTRAINT ck_ai_action_state,
    ADD CONSTRAINT ck_ai_action_state CHECK (state IN ('PENDING', 'WAITING', 'DONE', 'UNDONE', 'CANCELED'));

COMMENT ON COLUMN ai_action.state IS 'PENDING 확인을 기다림(10분), WAITING 폰의 결과를 기다림(2분), DONE 했음, UNDONE 되돌렸음, CANCELED 하지 않음';

ALTER TABLE ai_call
    ADD COLUMN device_capabilities JSONB;

COMMENT ON COLUMN ai_call.device_capabilities IS '통화를 시작한 앱이 할 수 있다고 알린 일의 이름 목록. 알리지 않은 앱이면 NULL';
