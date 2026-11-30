-- 실행 전 초기화. 예매·결제를 비우고 점유·판매된 좌석을 되돌린다. (매 실행이 같은 상태여야 비교가 된다)
-- 판매 제외(BLOCKED)·판매자 보류(RESERVED) 좌석은 건드리지 않는다.
TRUNCATE booking_seat, booking, payment, refund RESTART IDENTITY;
UPDATE schedule_seat
   SET status = 'AVAILABLE', held_by = NULL, held_until = NULL, version = 0, updated_at = NOW()
 WHERE status IN ('HELD', 'SOLD');
SELECT status, COUNT(*) FROM schedule_seat GROUP BY status ORDER BY status;
