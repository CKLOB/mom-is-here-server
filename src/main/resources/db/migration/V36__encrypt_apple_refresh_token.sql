-- Apple refresh token을 AES-GCM으로 암호화해 저장한다 (#75). 암호문은 원문보다 길어 컬럼을 늘린다.
ALTER TABLE oauth_account ALTER COLUMN apple_refresh_token TYPE VARCHAR(1000);

-- 평문으로 저장된 기존 값은 지운다. 다음 Apple 로그인 때 암호화된 값으로 다시 저장된다.
UPDATE oauth_account SET apple_refresh_token = NULL WHERE apple_refresh_token IS NOT NULL;

COMMENT ON COLUMN oauth_account.apple_refresh_token IS 'Apple 로그인 때 받은 refresh token의 암호문. v1: + base64(IV 12바이트 + AES-256-GCM 암호문). 탈퇴할 때 Apple 연결 철회(/auth/revoke)에만 쓴다';
