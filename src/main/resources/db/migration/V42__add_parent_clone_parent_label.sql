-- 클론이 된 부모의 호칭. AI 답변이 부모 발언의 출처를 엄마·아빠로 구분해 밝힌다 (기획서 04 AI 답변 원칙).
-- 기존 행은 연결 정보로 호칭을 알 수 없어 MOM으로 채운다. 아빠 클론은 부모가 프로필을 다시 승인하기 전까지 엄마로 표시된다.
ALTER TABLE parent_clone
    ADD COLUMN parent_label VARCHAR(10) NOT NULL DEFAULT 'MOM';
ALTER TABLE parent_clone
    ALTER COLUMN parent_label DROP DEFAULT;
ALTER TABLE parent_clone
    ADD CONSTRAINT ck_parent_clone_parent_label CHECK (parent_label IN ('MOM', 'DAD'));

COMMENT ON COLUMN parent_clone.parent_label IS '부모 호칭: MOM 엄마, DAD 아빠. 기존 행은 MOM으로 채웠다';
