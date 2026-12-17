-- AI 대화 목록 조회(최근 활동 순 커서, 제목·미리보기·클론 출처)와 대화 삭제(메시지 연쇄 삭제)를 지원한다.
ALTER TABLE ai_conversation
    ADD COLUMN title                VARCHAR(100)             NOT NULL DEFAULT '',
    ADD COLUMN last_message_preview VARCHAR(150)             NOT NULL DEFAULT '',
    ADD COLUMN last_message_at      TIMESTAMP WITH TIME ZONE,
    ADD COLUMN clone_id             BIGINT REFERENCES parent_clone (id) ON DELETE SET NULL;

UPDATE ai_conversation c
SET title = COALESCE(
        (
            SELECT LEFT(REGEXP_REPLACE(BTRIM(m.content), '\s+', ' ', 'g'), 50)
            FROM ai_message m
            WHERE m.conversation_id = c.id
              AND m.role = 'USER'
            ORDER BY m.id ASC
            LIMIT 1
        ),
        ''
    ),
    last_message_preview = COALESCE(
        (
            SELECT LEFT(REGEXP_REPLACE(BTRIM(m.content), '\s+', ' ', 'g'), 100)
            FROM ai_message m
            WHERE m.conversation_id = c.id
            ORDER BY m.id DESC
            LIMIT 1
        ),
        ''
    ),
    last_message_at = COALESCE(
        (
            SELECT m.created_at
            FROM ai_message m
            WHERE m.conversation_id = c.id
            ORDER BY m.id DESC
            LIMIT 1
        ),
        c.created_at
    ),
    clone_id = (
        SELECT m.clone_id
        FROM ai_message m
        WHERE m.conversation_id = c.id
          AND m.role = 'ASSISTANT'
        ORDER BY m.id DESC
        LIMIT 1
    );

ALTER TABLE ai_conversation
    ALTER COLUMN last_message_at SET NOT NULL;

CREATE INDEX idx_ai_conversation_member_activity
    ON ai_conversation (member_id, last_message_at DESC, id DESC);

COMMENT ON COLUMN ai_conversation.title IS '대화 제목. 첫 사용자 질문을 한 줄로 정리해 잘라 저장한다';
COMMENT ON COLUMN ai_conversation.last_message_preview IS '마지막 메시지 미리보기. 한 줄로 정리해 잘라 저장한다';
COMMENT ON COLUMN ai_conversation.last_message_at IS '마지막 활동 시각. 최근 활동 순 정렬과 보관 기간(90일) 기준이다';
COMMENT ON COLUMN ai_conversation.clone_id IS '마지막 AI 답변에 쓴 부모 클론 ID. 기본 대화이거나 클론이 삭제됐으면 NULL';

ALTER TABLE ai_message
    DROP CONSTRAINT fk_ai_message_conversation,
    ADD CONSTRAINT fk_ai_message_conversation
        FOREIGN KEY (conversation_id) REFERENCES ai_conversation (id) ON DELETE CASCADE;
