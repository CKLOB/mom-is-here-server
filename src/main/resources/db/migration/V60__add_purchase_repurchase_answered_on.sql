-- 다시 살 때 제안에 답한 날. 비어 있으면 아직 답하지 않은 구매다 (#215).
ALTER TABLE purchase
    ADD COLUMN repurchase_answered_on DATE;

COMMENT ON COLUMN purchase.repurchase_answered_on IS '이 구매를 마지막으로 산 때로 보고 만든 제안에 답한 날. 한동안 다시 제안하지 않고, 새로 사면 새 구매부터 다시 센다';
