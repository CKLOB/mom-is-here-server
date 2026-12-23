-- AI 답변이 어느 가족 팁·레시피를 근거로 했는지 남긴다. 가족이 동의를 철회하면 AI에 보내는 이력에서 그 답변을 빼는 데 쓴다 (#250).
-- 원본이 삭제돼도 근거였다는 표시가 남도록 외래 키를 두지 않는다. 전에 저장한 답변은 채우지 않는다.
ALTER TABLE ai_message
    ADD COLUMN family_item_ids JSONB;

COMMENT ON COLUMN ai_message.family_item_ids IS '답변의 근거인 가족 팁·레시피 ID(family_recipe.id) 목록. 이어받은 이전 답변의 근거도 넣는다. 쓰지 않았으면 [], 사용자 질문과 이 열이 생기기 전의 답변은 NULL';
