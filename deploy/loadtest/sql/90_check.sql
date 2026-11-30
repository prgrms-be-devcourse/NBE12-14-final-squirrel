-- 실행 뒤 정합성 점검. 중복 점유는 0 이어야 한다.
SELECT '활성 예매 좌석이 같은 판매 좌석에 2개 이상 (0 이어야 함)' AS 점검, COUNT(*) AS 값
FROM (SELECT schedule_seat_id FROM booking_seat WHERE active AND schedule_seat_id IS NOT NULL
      GROUP BY schedule_seat_id HAVING COUNT(*) > 1) t
UNION ALL
SELECT '점유·판매 중인 판매 좌석 수', COUNT(*) FROM schedule_seat WHERE status IN ('HELD', 'SOLD')
UNION ALL
SELECT '활성 예매 좌석 수 (위 값과 같아야 함)', COUNT(*) FROM booking_seat WHERE active
UNION ALL
SELECT '예매 ' || status, COUNT(*) FROM booking GROUP BY status
UNION ALL
SELECT '결제 ' || status, COUNT(*) FROM payment GROUP BY status;
