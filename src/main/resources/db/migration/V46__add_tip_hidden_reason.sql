-- 내가 쓴 팁 목록 조회와 숨김 사유 저장을 지원한다.
ALTER TABLE tip
    ADD COLUMN hidden_reason VARCHAR(500);

CREATE INDEX idx_tip_member_id ON tip (member_id, id DESC);

COMMENT ON COLUMN tip.hidden_reason IS '운영자 숨김 사유. 숨김 상태가 아니거나 사유가 없으면 NULL';
