-- 대화의 상대인 사용자 지정 AI 페르소나를 남긴다. 다른 기기에서 지난 대화를 열어도 상대를 되살리는 데 쓴다 (#255).
-- 전에 나눈 대화는 채우지 않는다.
ALTER TABLE ai_conversation
    ADD COLUMN persona_id BIGINT REFERENCES ai_persona (id) ON DELETE SET NULL;

COMMENT ON COLUMN ai_conversation.persona_id IS '마지막 AI 답변에 쓴 사용자 지정 페르소나 ID. 쓰지 않았거나, 페르소나가 삭제됐거나, 이 열이 생긴 뒤 답변이 없으면 NULL';
