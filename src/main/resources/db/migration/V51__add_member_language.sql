-- 회원 언어 설정(KO·EN·JA) 컬럼을 추가한다.
ALTER TABLE member
    ADD COLUMN language VARCHAR(10) NOT NULL DEFAULT 'KO';

COMMENT ON COLUMN member.language IS '회원 언어 코드 (KO, EN, JA)';
