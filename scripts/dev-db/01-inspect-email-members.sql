-- 개발 DB에서 OAuth 계정이 없는 기존 이메일 가입 회원과 연관 데이터를 조회한다. (읽기 전용)
-- 실행 전 팀에 대상 회원 목록을 공유해 유지해야 할 계정이 섞여 있지 않은지 확인한다.

-- 1. 전체 회원 수 vs 이메일 전용(OAuth 미연결) 회원 수 요약
SELECT
    COUNT(*)                                                                            AS total_members,
    COUNT(*) FILTER (WHERE EXISTS (SELECT 1 FROM oauth_account oa WHERE oa.member_id = m.id))     AS oauth_members,
    COUNT(*) FILTER (WHERE NOT EXISTS (SELECT 1 FROM oauth_account oa WHERE oa.member_id = m.id)) AS email_only_members
FROM member m;

-- 2. 삭제 대상 후보: 이메일 전용 회원 목록 (팀 공유용)
SELECT
    m.id,
    m.email,
    m.nickname,
    m.created_at
FROM member m
WHERE NOT EXISTS (
    SELECT 1
    FROM oauth_account oa
    WHERE oa.member_id = m.id
)
ORDER BY m.id;

-- 3. 대상 회원과 연결된 테이블별 행 수 확인
WITH target AS (
    SELECT m.id
    FROM member m
    WHERE NOT EXISTS (
        SELECT 1
        FROM oauth_account oa
        WHERE oa.member_id = m.id
    )
)
SELECT table_name, row_count, note
FROM (
    SELECT 'consent_log' AS table_name, COUNT(*) AS row_count, 'ON DELETE CASCADE' AS note
    FROM consent_log WHERE member_id IN (SELECT id FROM target)
    UNION ALL
    SELECT 'connection_invite', COUNT(*), 'ON DELETE CASCADE'
    FROM connection_invite WHERE inviter_id IN (SELECT id FROM target) OR responded_by_member_id IN (SELECT id FROM target)
    UNION ALL
    SELECT 'connection', COUNT(*), 'ON DELETE CASCADE (상대방이 OAuth 회원이면 연결도 함께 삭제)'
    FROM connection WHERE member_low_id IN (SELECT id FROM target) OR member_high_id IN (SELECT id FROM target) OR parent_member_id IN (SELECT id FROM target)
    UNION ALL
    SELECT 'activity_pattern', COUNT(*), 'ON DELETE CASCADE'
    FROM activity_pattern WHERE member_id IN (SELECT id FROM target)
    UNION ALL
    SELECT 'activity_completion', COUNT(*), 'ON DELETE CASCADE'
    FROM activity_completion WHERE member_id IN (SELECT id FROM target)
    UNION ALL
    SELECT 'notification_setting', COUNT(*), 'ON DELETE CASCADE'
    FROM notification_setting WHERE member_id IN (SELECT id FROM target)
    UNION ALL
    SELECT 'device_token', COUNT(*), 'ON DELETE CASCADE'
    FROM device_token WHERE member_id IN (SELECT id FROM target)
    UNION ALL
    SELECT 'sent_notification', COUNT(*), 'ON DELETE CASCADE'
    FROM sent_notification WHERE member_id IN (SELECT id FROM target)
    UNION ALL
    SELECT 'routine_task', COUNT(*), 'ON DELETE CASCADE'
    FROM routine_task WHERE member_id IN (SELECT id FROM target)
    UNION ALL
    SELECT 'calendar_sync_setting', COUNT(*), 'ON DELETE CASCADE'
    FROM calendar_sync_setting WHERE member_id IN (SELECT id FROM target)
    UNION ALL
    SELECT 'calendar_event', COUNT(*), 'ON DELETE CASCADE'
    FROM calendar_event WHERE member_id IN (SELECT id FROM target)
    UNION ALL
    SELECT 'briefing_item', COUNT(*), 'ON DELETE CASCADE'
    FROM briefing_item WHERE member_id IN (SELECT id FROM target)
    UNION ALL
    SELECT 'shopping_item', COUNT(*), 'ON DELETE CASCADE'
    FROM shopping_item WHERE member_id IN (SELECT id FROM target)
    UNION ALL
    SELECT 'owned_item', COUNT(*), 'ON DELETE CASCADE'
    FROM owned_item WHERE member_id IN (SELECT id FROM target)
    UNION ALL
    SELECT 'fridge_scan', COUNT(*), 'ON DELETE CASCADE (fridge_scan_ingredient 포함)'
    FROM fridge_scan WHERE member_id IN (SELECT id FROM target)
    UNION ALL
    SELECT 'shared_post', COUNT(*), 'ON DELETE CASCADE (shared_post_target 포함)'
    FROM shared_post WHERE author_member_id IN (SELECT id FROM target)
    UNION ALL
    SELECT 'shared_post_target (대상 수신)', COUNT(*), 'ON DELETE CASCADE'
    FROM shared_post_target WHERE target_member_id IN (SELECT id FROM target)
    UNION ALL
    SELECT 'shared_post_report (대상 신고·대상 소식)', COUNT(*), 'ON DELETE CASCADE'
    FROM shared_post_report WHERE member_id IN (SELECT id FROM target) OR author_member_id IN (SELECT id FROM target)
    UNION ALL
    SELECT 'ai_style_setting', COUNT(*), 'ON DELETE CASCADE'
    FROM ai_style_setting WHERE member_id IN (SELECT id FROM target)
    UNION ALL
    SELECT 'tip', COUNT(*), 'ON DELETE CASCADE (tip_save·tip_report 포함)'
    FROM tip WHERE member_id IN (SELECT id FROM target)
    UNION ALL
    SELECT 'tip_save (대상 저장)', COUNT(*), 'ON DELETE CASCADE'
    FROM tip_save WHERE member_id IN (SELECT id FROM target)
    UNION ALL
    SELECT 'tip_report (대상 신고)', COUNT(*), 'ON DELETE CASCADE'
    FROM tip_report WHERE member_id IN (SELECT id FROM target)
    UNION ALL
    SELECT 'ai_conversation', COUNT(*), 'ON DELETE CASCADE (단, ai_message 선행 삭제 필요)'
    FROM ai_conversation WHERE member_id IN (SELECT id FROM target)
    UNION ALL
    SELECT 'ai_message', COUNT(*), 'NO CASCADE — member 삭제 전 명시 삭제 필요'
    FROM ai_message WHERE conversation_id IN (
        SELECT id FROM ai_conversation WHERE member_id IN (SELECT id FROM target)
    )
    UNION ALL
    SELECT 'family_recipe (작성)', COUNT(*), 'ON DELETE CASCADE (ingredient·step 포함)'
    FROM family_recipe WHERE author_member_id IN (SELECT id FROM target)
    UNION ALL
    SELECT 'family_recipe (검토자 참조)', COUNT(*), 'ON DELETE SET NULL'
    FROM family_recipe WHERE reviewed_by_member_id IN (SELECT id FROM target)
    UNION ALL
    SELECT 'family_knowledge_index_task', COUNT(*), 'FK 없음 — 명시 삭제 필요'
    FROM family_knowledge_index_task
    WHERE family_id IN (SELECT id FROM target)
       OR recipe_id IN (SELECT id FROM family_recipe WHERE author_member_id IN (SELECT id FROM target))
    UNION ALL
    SELECT 'life_guide', COUNT(*), 'ON DELETE CASCADE (item·source 포함)'
    FROM life_guide WHERE member_id IN (SELECT id FROM target)
    UNION ALL
    SELECT 'parent_clone', COUNT(*), 'ON DELETE CASCADE (clone_interview_answer 포함)'
    FROM parent_clone WHERE child_id IN (SELECT id FROM target) OR parent_id IN (SELECT id FROM target)
    UNION ALL
    SELECT 'parent_question', COUNT(*), 'ON DELETE CASCADE'
    FROM parent_question WHERE asker_member_id IN (SELECT id FROM target) OR parent_member_id IN (SELECT id FROM target)
    UNION ALL
    SELECT 'ai_call', COUNT(*), 'ON DELETE CASCADE'
    FROM ai_call WHERE member_id IN (SELECT id FROM target)
    UNION ALL
    SELECT 'voice_clone', COUNT(*), 'ON DELETE CASCADE (외부 음성이 등록돼 있으면 별도 정리 확인)'
    FROM voice_clone WHERE member_id IN (SELECT id FROM target)
    UNION ALL
    SELECT 'voice_clone_synthesis', COUNT(*), 'ON DELETE CASCADE'
    FROM voice_clone_synthesis WHERE requester_id IN (SELECT id FROM target) OR owner_id IN (SELECT id FROM target)
) counts
WHERE row_count > 0
ORDER BY row_count DESC, table_name;

-- 4. OAuth 회원과의 교차 연결 확인 (삭제 시 OAuth 회원의 연결/클론도 함께 정리되는지 사전 확인)
WITH target AS (
    SELECT m.id
    FROM member m
    WHERE NOT EXISTS (
        SELECT 1
        FROM oauth_account oa
        WHERE oa.member_id = m.id
    )
)
SELECT
    c.id              AS connection_id,
    c.member_low_id,
    c.member_high_id,
    c.parent_member_id,
    c.relation_type,
    c.created_at
FROM connection c
WHERE (c.member_low_id IN (SELECT id FROM target) AND c.member_high_id NOT IN (SELECT id FROM target))
   OR (c.member_high_id IN (SELECT id FROM target) AND c.member_low_id NOT IN (SELECT id FROM target))
ORDER BY c.id;
