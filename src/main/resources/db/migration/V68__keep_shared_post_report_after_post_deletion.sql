-- 글쓴이가 소식을 지우거나 사진을 바꿔도 신고 기록을 남긴다 (#267). 신고한 날부터 90일이 지나면 서버가 지운다.
-- post_id는 지워진 소식의 번호로 남기고 FK만 없앤다. 번호는 다시 쓰이지 않는다.
ALTER TABLE shared_post_report
    DROP CONSTRAINT shared_post_report_post_id_fkey,
    ADD COLUMN author_member_id   BIGINT REFERENCES member (id) ON DELETE CASCADE,
    ADD COLUMN image_data         BYTEA,
    ADD COLUMN image_content_type VARCHAR(50);

-- 지금까지는 소식이 지워지면 신고도 지워졌으므로 남은 신고에는 모두 소식이 있다. 신고한 때의 사진은 알 수 없어 비워 둔다.
UPDATE shared_post_report r
SET author_member_id = p.author_member_id
FROM shared_post p
WHERE p.id = r.post_id;

ALTER TABLE shared_post_report
    ALTER COLUMN author_member_id SET NOT NULL;

COMMENT ON COLUMN shared_post_report.post_id IS '신고한 소식 ID. 소식이 지워져도 남으므로 FK가 아니다';
COMMENT ON COLUMN shared_post_report.author_member_id IS '소식을 쓴 회원 ID. 탈퇴하면 신고도 지운다';
COMMENT ON COLUMN shared_post_report.caption IS '신고한 때의 글. 글쓴이가 나중에 고치거나 지워도 확인할 수 있게 둔다';
COMMENT ON COLUMN shared_post_report.image_data IS '신고한 때의 사진. 사진이 없었거나 V68 전에 신고했으면 NULL';
