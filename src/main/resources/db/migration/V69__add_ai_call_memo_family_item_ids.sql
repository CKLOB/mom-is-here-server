-- 통화 요약이 어느 가족 팁·레시피를 근거로 했는지 남긴다. 가족이 동의를 철회하거나 글을 지우면 그 요약을 다음 채팅과 통화에 쓰지 않는다 (#227).
-- 원본이 삭제돼도 근거였다는 표시가 남도록 외래 키를 두지 않는다. 전에 저장한 요약은 채우지 않는다.
ALTER TABLE ai_call_memo
    ADD COLUMN family_item_ids JSONB;

COMMENT ON COLUMN ai_call_memo.family_item_ids IS '요약의 근거일 수 있는 가족 팁·레시피 ID(family_recipe.id) 목록. 요약을 가져오기 전에는 통화를 시작할 때 이어받은 근거만 있다. 없으면 [], 근거를 모르면 NULL이고 NULL인 요약은 AI에 쓰지 않는다';
