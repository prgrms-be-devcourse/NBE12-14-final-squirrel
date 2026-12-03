-- 회차·공연 취소 일괄 환불 (doc/part5-operations-area.md 5-2 ④)

-- 환불을 다 끝낸 취소 회차는 다시 보지 않으려는 표시. 예매 전체를 훑지 않고 '환불이 남은 취소 회차'에서 조회를 시작한다.
ALTER TABLE performance_schedule ADD COLUMN refunds_completed_at TIMESTAMP;

-- 이미 취소돼 있고 처리할 것이 없는 회차는 미리 표시한다. 조건은 스케줄러의 완료 표시와 같다.
UPDATE performance_schedule s
   SET refunds_completed_at = now()
 WHERE s.status = 'CANCELED'
   AND NOT EXISTS (SELECT 1 FROM booking b
                    WHERE b.schedule_id = s.id AND b.status IN ('PENDING', 'PAID', 'PARTIAL_CANCELED'))
   AND NOT EXISTS (SELECT 1 FROM booking b JOIN payment p ON p.booking_id = b.id
                    WHERE b.schedule_id = s.id AND p.status IN ('READY', 'PROCESSING'));

CREATE INDEX idx_performance_schedule_refund_pending ON performance_schedule (id)
    WHERE status = 'CANCELED' AND refunds_completed_at IS NULL;

-- 회차 취소 환불은 예매당 한 건 (예매 락이 듣지 않을 때의 마지막 방어선)
CREATE UNIQUE INDEX uq_refund_performance_cancel ON refund (booking_id)
    WHERE reason_type = 'PERFORMANCE_CANCEL';
