-- 회원별 AI 안내 스타일. 행이 없으면 기본 스타일(GENTLE)을 쓴다.
CREATE TABLE ai_style_setting (
    member_id BIGINT      PRIMARY KEY REFERENCES member (id) ON DELETE CASCADE,
    style     VARCHAR(20) NOT NULL,
    CONSTRAINT ck_ai_style_setting_style
        CHECK (style IN ('GENTLE', 'METICULOUS', 'CHEERFUL', 'PRACTICAL'))
);

COMMENT ON COLUMN ai_style_setting.style IS '스타일: GENTLE 부드러운 안내, METICULOUS 꼼꼼형, CHEERFUL 유쾌형, PRACTICAL 실용형';
