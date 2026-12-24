-- 대화 중 웹에서 찾아 답하기의 회원 설정과 하루 횟수 (#310). 있던 데이터는 바꾸지 않는다. 행이 없으면 켜짐이고 찾은 적이 없는 것이다.
CREATE TABLE ai_web_search (
    member_id  BIGINT  PRIMARY KEY REFERENCES member (id) ON DELETE CASCADE,
    enabled    BOOLEAN NOT NULL DEFAULT true,
    used_on    DATE,
    used_count INT     NOT NULL DEFAULT 0
);

COMMENT ON COLUMN ai_web_search.enabled IS '회원 설정 "웹에서 찾아보기"';
COMMENT ON COLUMN ai_web_search.used_on IS '마지막으로 횟수를 센 한국 날짜. 오늘이 아니면 used_count는 0으로 본다';
COMMENT ON COLUMN ai_web_search.used_count IS 'used_on 하루 동안 센 횟수. 무엇을 찾았는지는 남기지 않는다';
