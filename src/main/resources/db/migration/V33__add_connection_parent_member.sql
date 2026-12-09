-- PARENT 연결에 부모 쪽 회원을 기록한다 (ADR 0011).
ALTER TABLE connection
    ADD COLUMN parent_member_id BIGINT REFERENCES member (id) ON DELETE CASCADE;

-- 기존 PARENT 연결은 그 연결을 만든 초대의 수락자를 부모로 본다.
-- 연결을 끊고 다시 맺으면 새 행이 생기므로, 연결 생성 시각 이전에 수락된 PARENT 초대 중 가장 최근 것을 쓴다.
UPDATE connection c
SET parent_member_id = (
    SELECT i.responded_by_member_id
    FROM connection_invite i
    WHERE i.status = 'ACCEPTED'
      AND i.relation_type = 'PARENT'
      AND LEAST(i.inviter_id, i.responded_by_member_id) = c.member_low_id
      AND GREATEST(i.inviter_id, i.responded_by_member_id) = c.member_high_id
      AND i.responded_at <= c.created_at
    ORDER BY i.responded_at DESC, i.id DESC
    LIMIT 1
)
WHERE c.relation_type = 'PARENT';

-- 방향을 알 수 없는 PARENT 연결은 연결은 남기고 관계를 OTHER로 낮춘다.
UPDATE connection
SET relation_type = 'OTHER'
WHERE relation_type = 'PARENT'
  AND parent_member_id IS NULL;

ALTER TABLE connection
    ADD CONSTRAINT ck_connection_parent_member CHECK (
        (relation_type = 'PARENT' AND parent_member_id IS NOT NULL AND parent_member_id IN (member_low_id, member_high_id))
        OR (relation_type <> 'PARENT' AND parent_member_id IS NULL)
    );
