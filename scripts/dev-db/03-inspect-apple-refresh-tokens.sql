-- Apple OAuth 회원의 refresh token 저장 상태와 V36(암호화 전환) 영향 범위를 조회한다. (읽기 전용)
-- 배경: V36__encrypt_apple_refresh_token.sql 은 평문으로 저장돼 있던 apple_refresh_token 을 NULL 로 초기화한다.
--       영향 받은 회원은 로그인·앱 이용은 정상이며, 회원 탈퇴 시 Apple 연결 철회(/auth/revoke)만 건너뛰어진다.
--       APPLE_REFRESH_TOKEN_KEY 가 설정된 상태에서 Apple 로 한 번 다시 로그인하면 암호화 값이 다시 저장된다.

-- 1. V35/V36 마이그레이션 적용 여부 확인
SELECT
    version,
    description,
    installed_on,
    success
FROM flyway_schema_history
WHERE version IN ('35', '36')
ORDER BY installed_rank;

-- 2. Apple OAuth 계정 refresh token 상태별 집계
SELECT
    COUNT(*)                                                                                  AS total_apple_accounts,
    COUNT(*) FILTER (WHERE apple_refresh_token IS NULL)                                       AS token_missing_count,
    COUNT(*) FILTER (WHERE apple_refresh_token LIKE 'v1:%')                                   AS token_encrypted_count,
    COUNT(*) FILTER (WHERE apple_refresh_token IS NOT NULL AND apple_refresh_token NOT LIKE 'v1:%') AS token_plaintext_count
FROM oauth_account
WHERE provider = 'APPLE';

-- 3. Apple OAuth 회원별 상세 상태 (영향 대상 식별용)
SELECT
    m.id         AS member_id,
    m.nickname,
    m.email,
    oa.created_at AS linked_at,
    CASE
        WHEN oa.apple_refresh_token IS NULL THEN 'NULL (V36 초기화 또는 키 미설정 — 재로그인 시 복구)'
        WHEN oa.apple_refresh_token LIKE 'v1:%' THEN 'ENCRYPTED (정상)'
        ELSE 'PLAINTEXT (V36 미적용 — 마이그레이션 시 초기화 예정)'
    END          AS refresh_token_status
FROM oauth_account oa
JOIN member m ON m.id = oa.member_id
WHERE oa.provider = 'APPLE'
ORDER BY oa.created_at DESC, m.id;
