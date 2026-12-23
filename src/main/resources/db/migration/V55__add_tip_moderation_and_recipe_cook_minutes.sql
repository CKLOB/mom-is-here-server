-- 공유 팁을 AI가 판정해 자동으로 게시하거나 숨긴다 (#208). 신고가 쌓이거나 글을 고치면 다시 판정한다 (#222).
ALTER TABLE tip
    ADD COLUMN next_moderation_at  TIMESTAMP,
    ADD COLUMN moderation_attempts INT     NOT NULL DEFAULT 0,
    ADD COLUMN operator_published  BOOLEAN NOT NULL DEFAULT FALSE;

-- 자동 판정이 생기기 전에 게시된 팁은 모두 운영자가 게시했다. 이미 대기 중인 팁은 판정을 예약하지 않고 운영자에게 남긴다.
UPDATE tip SET operator_published = TRUE WHERE review_status = 'PUBLISHED';

CREATE INDEX idx_tip_next_moderation_at ON tip (next_moderation_at) WHERE next_moderation_at IS NOT NULL;

COMMENT ON COLUMN tip.next_moderation_at IS 'AI 판정을 요청할 시각. 판정을 기다리지 않으면 NULL';
COMMENT ON COLUMN tip.moderation_attempts IS 'AI 판정 요청이 실패한 횟수';
COMMENT ON COLUMN tip.operator_published IS '운영자가 직접 게시했으면 TRUE. 신고가 쌓여도 자동으로 내리지 않는다';
COMMENT ON COLUMN tip.hidden_reason IS '숨김 사유. 운영자나 AI가 적는다. 숨김 상태가 아니거나 사유가 없으면 NULL';

-- 가족 레시피의 조리 시간 (#222).
ALTER TABLE family_recipe
    ADD COLUMN cook_minutes INT,
    ADD CONSTRAINT ck_family_recipe_cook_minutes CHECK (cook_minutes > 0);

COMMENT ON COLUMN family_recipe.cook_minutes IS '조리 시간(분). 적지 않았으면 NULL';
