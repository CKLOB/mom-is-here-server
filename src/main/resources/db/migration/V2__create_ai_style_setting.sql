-- 사용자별 AI 안내 스타일. 행이 없으면 기본 스타일(GENTLE)을 쓴다.
-- user_id는 인증(#6) 전 임시 식별자라 외래 키를 걸지 않는다.
CREATE TABLE ai_style_setting (
    user_id BIGINT      PRIMARY KEY,
    style   VARCHAR(20) NOT NULL,
    CONSTRAINT ck_ai_style_setting_style
        CHECK (style IN ('GENTLE', 'METICULOUS', 'CHEERFUL', 'PRACTICAL'))
);

COMMENT ON COLUMN ai_style_setting.style IS '스타일: GENTLE 부드러운 안내, METICULOUS 꼼꼼형, CHEERFUL 유쾌형, PRACTICAL 실용형';
