-- PARENT 연결에 부모 쪽 회원을 기록한다 (ADR 0011).
ALTER TABLE connection
    ADD COLUMN parent_member_id BIGINT REFERENCES member (id) ON DELETE CASCADE;

-- 기존 PARENT 연결은 그 쌍을 처음 맺은 수락된 PARENT 초대의 수락자를 부모로 본다.
UPDATE connection c
SET parent_member_id = (
    SELECT i.responded_by_member_id
    FROM connection_invite i
    WHERE i.status = 'ACCEPTED'
      AND i.relation_type = 'PARENT'
      AND LEAST(i.inviter_id, i.responded_by_member_id) = c.member_low_id
      AND GREATEST(i.inviter_id, i.responded_by_member_id) = c.member_high_id
    ORDER BY i.responded_at, i.id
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
