-- 끝난 회차 좌석 정리 (doc/part3-performance-area.md 3-5, doc/part5-operations-area.md 5-3)
-- 공연 뒤 일정 기간이 지난 회차의 판매 좌석(schedule_seat)을 지운다. 지우면 판매 현황(SLR-17)이 셀 좌석이 없어지므로,
-- 지우기 직전의 상태별 좌석 수를 회차에 남겨 판매 현황이 그 값을 그대로 보여 주게 한다.
-- 공연 당일부터는 예매자가 취소할 수 없어서, 지울 무렵에는 판매 수가 더 바뀌지 않는다.
-- 대상 조회용 인덱스는 두지 않는다. 하루 한 번 회차 테이블(공연 수 × 회차 수)을 읽는 것이라 인덱스의 이득이 작다.
ALTER TABLE performance_schedule
    -- 판매 좌석을 지운 시각. 비어 있으면 아직 지우지 않은 회차다
    ADD COLUMN seats_purged_at       TIMESTAMP,
    -- 지우기 직전의 상태별 좌석 수. seats_purged_at 이 있을 때만 값이 있다
    ADD COLUMN final_sold_seats      INTEGER,
    ADD COLUMN final_held_seats      INTEGER,
    ADD COLUMN final_available_seats INTEGER,
    ADD COLUMN final_reserved_seats  INTEGER,
    ADD COLUMN final_blocked_seats   INTEGER;
