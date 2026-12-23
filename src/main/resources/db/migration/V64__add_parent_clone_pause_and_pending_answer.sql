-- 부모가 클론 사용을 잠시 끄고, 활성 클론에 답변을 더한다 (#221).
-- 기존 클론은 켜진 상태(NULL)이고, 기존 답변은 모두 승인까지 마쳤거나 첫 검토 전이라 FALSE다.
ALTER TABLE parent_clone
    ADD COLUMN paused_at TIMESTAMP WITH TIME ZONE;
ALTER TABLE clone_interview_answer
    ADD COLUMN pending BOOLEAN NOT NULL DEFAULT FALSE;

CREATE INDEX idx_parent_clone_paused_child ON parent_clone (child_id) WHERE paused_at IS NOT NULL;

COMMENT ON COLUMN parent_clone.paused_at IS '부모가 사용을 끈 시각. 켜져 있으면 NULL. 해제해도 남겨 자녀가 해제와 재요청으로 끄기를 되돌리지 못하게 한다';
COMMENT ON COLUMN clone_interview_answer.pending IS '활성 클론에 더했거나 고친 뒤 부모가 아직 승인하지 않은 답변이면 TRUE';
