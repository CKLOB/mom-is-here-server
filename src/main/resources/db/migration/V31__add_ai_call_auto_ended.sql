-- 앱이 종료를 보내지 않아 서버가 닫은 통화를 구분한다(#66).
ALTER TABLE ai_call ADD COLUMN auto_ended BOOLEAN NOT NULL DEFAULT FALSE;

-- 열린 통화만 찾는 자동 종료 스케줄러용 부분 인덱스다.
CREATE INDEX idx_ai_call_open ON ai_call (started_at) WHERE ended_at IS NULL;

COMMENT ON COLUMN ai_call.auto_ended IS '서버가 최대 통화 시간 뒤에 자동으로 닫았으면 true. 이때 ended_at은 가능한 마지막 종료 시각이고 지연 지표는 비어 있다';
COMMENT ON COLUMN ai_call.ended_at IS '통화 종료 시각. 앱이 종료를 보내지 않았으면 최대 통화 시간이 지난 뒤 서버가 채운다';
