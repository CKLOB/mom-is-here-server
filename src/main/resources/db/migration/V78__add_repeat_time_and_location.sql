-- 반복 일정에 시각과 장소를 넣는다 (#312). 있던 반복은 둘 다 없는 것으로 남고 값을 바꾸지 않는다.
ALTER TABLE activity_pattern
    ADD COLUMN repeat_time TIME;

COMMENT ON COLUMN activity_pattern.repeat_time IS '회원이 정한 예정 시각(한국 시각). NULL이면 요일 반복은 18:00, 며칠마다는 마지막 완료 시각을 따른다';

ALTER TABLE routine_task
    ADD COLUMN location VARCHAR(100);

COMMENT ON COLUMN routine_task.location IS '회원이 적은 장소. 없으면 NULL';
