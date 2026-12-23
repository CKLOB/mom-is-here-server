-- 내 AI 가족마다 고른 기본 목소리(이슈 #230). NULL이면 고르지 않은 것이고 지금처럼 엄마·아빠 기본 음성으로 말한다.
ALTER TABLE ai_persona ADD COLUMN voice_key VARCHAR(40);

COMMENT ON COLUMN ai_persona.voice_key IS '고른 기본 목소리의 키. 서버 설정(ai.voice.options)의 key이고 공급자 음성 ID가 아니다';
