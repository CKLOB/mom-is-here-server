-- AI 통화의 요약과 정한 일 (ADR 0023). 음성과 대화 내용은 저장하지 않는다.
-- 통화를 시작할 때 요약 없이 만들고, 통화가 끝나면 AI 서비스에서 가져와 채운다. 회원이 탈퇴하거나 부모 클론이 삭제되면 함께 지운다.
CREATE TABLE ai_call_memo (
    call_id    BIGINT PRIMARY KEY REFERENCES ai_call (id) ON DELETE CASCADE,
    member_id  BIGINT                   NOT NULL REFERENCES member (id) ON DELETE CASCADE,
    clone_id   BIGINT REFERENCES parent_clone (id) ON DELETE CASCADE,
    summary    TEXT,
    decisions  JSONB                    NOT NULL DEFAULT '[]',
    created_at TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE INDEX idx_ai_call_memo_member ON ai_call_memo (member_id, created_at DESC);
CREATE INDEX idx_ai_call_memo_created ON ai_call_memo (created_at);

COMMENT ON COLUMN ai_call_memo.clone_id IS '통화에 쓴 부모 클론 ID. 쓰지 않았으면 NULL. 지금 쓸 수 있는 같은 클론과의 대화에만 이어 쓴다';
COMMENT ON COLUMN ai_call_memo.summary IS '통화 요약. 아직 AI 서비스에서 가져오지 못했으면 NULL';
COMMENT ON COLUMN ai_call_memo.decisions IS '통화에서 정한 일';
COMMENT ON COLUMN ai_call_memo.created_at IS '통화 시작 시각. 90일 뒤 지운다';

-- 답변한 상대와, 답변을 만들 때 개인 생활 정보를 썼는지 남긴다. 전에 저장한 답변은 둘 다 모른다.
ALTER TABLE ai_message
    ADD COLUMN counterpart VARCHAR(60),
    ADD COLUMN personal BOOLEAN NOT NULL DEFAULT FALSE;

COMMENT ON COLUMN ai_message.counterpart IS '답변한 AI 상대: DEFAULT, CLONE:{클론 ID}, PERSONA:{페르소나 ID}, PERSONA:{페르소나 ID}/CLONE:{클론 ID}. 다른 상대의 말이 섞였을 수 있으면 앞에 MIXED/를 붙인다. 통화가 같은 상대의 답변만 이어받고, 채팅이 쓸 수 없는 클론의 답변을 빼는 데 쓴다. 이 값이 없던 때의 답변과 사용자 질문은 NULL';
COMMENT ON COLUMN ai_message.personal IS '회원의 생활 정보나 지난 통화 요약을 넣고 만든 답변인지. true면 부모에게 보내는 질문에 붙이지 않는다';
