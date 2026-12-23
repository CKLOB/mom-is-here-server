-- 개발 DB 전용: OAuth 계정이 없는 기존 이메일 가입 회원과 연관 데이터를 정리한다.
-- 주의:
--   1. 운영 DB에는 절대 실행하지 않는다.
--   2. 먼저 01-inspect-email-members.sql 로 대상 회원 목록을 확인하고 팀에 공유한다.
--   3. 기본값은 안전을 위해 ROLLBACK 으로 끝난다. 드라이런 결과를 확인한 뒤 실제 반영할 때만
--      맨 아래 ROLLBACK; 을 COMMIT; 으로 바꿔 실행한다.

BEGIN;

-- 삭제 대상 회원 ID 스냅샷 (특정 회원을 제외하려면 아래에 AND m.id NOT IN (...) 을 추가한다)
CREATE TEMP TABLE target_email_members ON COMMIT DROP AS
SELECT m.id
FROM member m
WHERE NOT EXISTS (
    SELECT 1
    FROM oauth_account oa
    WHERE oa.member_id = m.id
);

-- 드라이런 확인용: 삭제 대상 수
SELECT COUNT(*) AS target_member_count FROM target_email_members;

-- 1. ai_message: fk_ai_message_conversation 에 ON DELETE CASCADE 가 없으므로 선행 삭제한다 (V24).
DELETE FROM ai_message
WHERE conversation_id IN (
    SELECT c.id
    FROM ai_conversation c
    WHERE c.member_id IN (SELECT id FROM target_email_members)
);

-- 2. family_knowledge_index_task: member/family_recipe FK 가 없으므로 고아 작업을 함께 정리한다 (V38).
DELETE FROM family_knowledge_index_task
WHERE family_id IN (SELECT id FROM target_email_members)
   OR recipe_id IN (
       SELECT r.id
       FROM family_recipe r
       WHERE r.author_member_id IN (SELECT id FROM target_email_members)
   );

-- 3. member 삭제: 나머지 회원 연관 테이블은 마이그레이션 FK ON DELETE CASCADE / SET NULL 로 정리된다.
--    - CASCADE: consent_log, connection_invite, connection, activity_pattern, activity_completion,
--      notification_setting, device_token, sent_notification, routine_task, calendar_sync_setting,
--      calendar_event, briefing_item, shopping_item, owned_item, fridge_scan(+ingredient),
--      shared_post(+target), shared_post_report, ai_style_setting, tip(+save, report), ai_conversation,
--      family_recipe(+ingredient, step), life_guide(+item, source), parent_clone(+interview_answer),
--      parent_question, ai_call, voice_clone, voice_clone_synthesis
--    - SET NULL: family_recipe.reviewed_by_member_id, ai_message.clone_id (다른 OAuth 회원의 행에 남은 참조)
DELETE FROM member
WHERE id IN (SELECT id FROM target_email_members);

-- 정리 후 잔여 회원 요약 확인
SELECT
    COUNT(*)                                                                            AS remaining_members,
    COUNT(*) FILTER (WHERE EXISTS (SELECT 1 FROM oauth_account oa WHERE oa.member_id = m.id))     AS remaining_oauth_members,
    COUNT(*) FILTER (WHERE NOT EXISTS (SELECT 1 FROM oauth_account oa WHERE oa.member_id = m.id)) AS remaining_email_only_members
FROM member m;

-- 드라이런 기본값은 ROLLBACK. 실제 삭제 시에만 COMMIT; 으로 변경한다.
ROLLBACK;
