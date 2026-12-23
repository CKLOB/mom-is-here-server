-- 채팅에서 말로 시킨 일의 결과를 답변과 함께 남겨, 대화를 다시 열어도 보이게 한다 (#276). 전에 저장한 메시지는 빈 목록이다.
ALTER TABLE ai_message
    ADD COLUMN actions JSONB NOT NULL DEFAULT '[]';

COMMENT ON COLUMN ai_message.actions IS '이 답변을 만들 때 실행한 결과(ActionResult) 목록. 실행한 때의 값이다. 지금 되돌릴 수 있는지는 ai_action에서 본다';
