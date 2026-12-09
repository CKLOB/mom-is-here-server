-- AI 답변이 어느 부모 클론을 근거로 했는지 남긴다. 해제·동의 철회된 클론의 가족 출처를 조회 때 가리는 데 쓴다.
ALTER TABLE ai_message
    ADD COLUMN clone_id BIGINT REFERENCES parent_clone (id) ON DELETE SET NULL;

COMMENT ON COLUMN ai_message.clone_id IS '답변 근거로 쓴 부모 클론 ID. 가족 지식을 쓰지 않았거나 클론이 삭제됐으면 NULL';
