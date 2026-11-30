-- 가상 콘서트(시드)의 회차를 늘려 판매 좌석을 약 6.5만 석으로 만든다 (새 아레나 시드는 회차당 10,813석이라 회차 6개로 맞춘다). (회차 6개 x 10,813석)
-- 시드는 2회차(6,044석)뿐이라 구매 흐름을 단계 증가로 돌리면 중간에 매진돼서 뒤 단계가 "매진 조회"만 재게 된다.
-- 시드 V101·V102 와 같은 방식으로 회차와 판매 좌석을 만든다. 이미 늘렸으면(회차 20개 이상) 아무것도 하지 않는다.
DO $$
BEGIN
    IF (SELECT COUNT(*) FROM performance_schedule s JOIN performance p ON p.id = s.performance_id
        WHERE p.title = '가상 월드투어 콘서트 (샘플)') >= 6 THEN
        RAISE NOTICE '회차가 이미 6개 이상입니다.';
        RETURN;
    END IF;

    INSERT INTO performance_schedule (performance_id, start_at, status, pause_reason, seats_generated_at, created_at, updated_at)
    SELECT p.id, DATE_TRUNC('day', NOW()) + (n || ' days 19 hours')::interval, 'ON_SALE', NULL, NOW(), NOW(), NOW()
    FROM performance p, generate_series(40, 43) AS n
    WHERE p.title = '가상 월드투어 콘서트 (샘플)';

    INSERT INTO schedule_seat (schedule_id, venue_seat_id, zone_id, grade_id, price, status, version, updated_at)
    SELECT s.id, vs.id, vs.zone_id, zg.grade_id, g.price,
           CASE WHEN zg.assignment_status = 'ASSIGNED' THEN 'AVAILABLE'
                WHEN zg.assignment_status = 'INTENTIONALLY_UNSOLD' THEN 'BLOCKED' END,
           0, NOW()
    FROM performance_schedule s
    JOIN performance p ON p.id = s.performance_id
    JOIN venue_seat vs ON vs.venue_id = p.venue_id
    JOIN zone_grade zg ON zg.performance_id = p.id AND zg.zone_id = vs.zone_id
    LEFT JOIN seat_grade g ON g.id = zg.grade_id AND zg.assignment_status = 'ASSIGNED'
    WHERE s.seats_generated_at IS NOT NULL
      AND NOT EXISTS (SELECT 1 FROM schedule_seat ss WHERE ss.schedule_id = s.id);
END
$$;

ANALYZE schedule_seat;
ANALYZE performance_schedule;
