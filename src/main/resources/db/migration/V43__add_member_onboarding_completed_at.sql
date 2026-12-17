ALTER TABLE member
    ADD COLUMN onboarding_completed_at TIMESTAMP;

UPDATE member
SET onboarding_completed_at = now()
WHERE onboarding_completed_at IS NULL;

COMMENT ON COLUMN member.onboarding_completed_at IS '온보딩을 마친 시각. NULL이면 온보딩 미완료 상태다';
