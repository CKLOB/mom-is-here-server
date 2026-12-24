-- 일정도 완료할 수 있게 한다 (#309, ADR 0032). 있던 일정은 완료하지 않은 것으로 남고 값을 바꾸지 않는다.
ALTER TABLE calendar_event
    ADD COLUMN completed_at TIMESTAMP WITH TIME ZONE;

COMMENT ON COLUMN calendar_event.completed_at IS '회원이 완료한 시각. NULL이면 완료하지 않았다. 완료한 날보다 뒤로 옮기면 NULL로 되돌린다';
