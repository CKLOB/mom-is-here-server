-- AI 서비스가 답변과 함께 준 '부모에게 질문 전달' 제안을 남긴다 (ADR 0015).
ALTER TABLE ai_message
    ADD COLUMN ask_parent JSONB;

COMMENT ON COLUMN ai_message.ask_parent IS '부모에게 질문을 전달하자는 AI 제안({question, reason}). 제안이 없으면 NULL';
