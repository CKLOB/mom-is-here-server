-- AI가 대신 거는 전화 (#291, ADR 0035). 있던 행은 바꾸지 않는다.
ALTER TABLE ai_action
    DROP CONSTRAINT ck_ai_action_state,
    ADD CONSTRAINT ck_ai_action_state CHECK (state IN ('PENDING', 'WAITING', 'CALLING', 'DONE', 'UNDONE', 'CANCELED'));

COMMENT ON COLUMN ai_action.state IS 'PENDING 확인을 기다림(10분), WAITING 폰의 결과를 기다림(2분), CALLING AI가 전화하고 있음(15분), DONE 했음, UNDONE 되돌렸음, CANCELED 하지 않음';
