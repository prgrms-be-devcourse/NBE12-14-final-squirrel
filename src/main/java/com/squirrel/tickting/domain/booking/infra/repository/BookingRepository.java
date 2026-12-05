package com.squirrel.tickting.domain.booking.infra.repository;

import com.squirrel.tickting.domain.booking.infra.entity.Booking;
import com.squirrel.tickting.domain.booking.type.BookingStatus;
import com.squirrel.tickting.domain.booking.type.ReceiveMethod;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface BookingRepository extends JpaRepository<Booking, Long> {

	/** 남의 예매 번호로 조회하면 비어 있다. (번호가 존재하는지 알려주지 않으려고 호출한 쪽이 404 로 답한다) */
	Optional<Booking> findByIdAndUserId(Long id, Long userId);

	/** performance_id 는 예매 때 복사해 둔 값이라 조인 없이 본다. */
	boolean existsByPerformanceIdAndStatusIn(Long performanceId, Collection<BookingStatus> statuses);

	boolean existsByScheduleIdAndStatusNot(Long scheduleId, BookingStatus status);

	/**
	 * 탈퇴를 막아야 하는 진행 중인 예매가 있는지. 결제 제한 시각이 남은 결제 대기 예매, 또는 공연이 시작하지 않은 결제 완료·일부 취소 예매다.
	 * 공연 당일은 취소 불가 구간이라 시작한 뒤에는 취소·환불로 돈이 오갈 일이 없어서 시작 시각까지만 막는다. 날짜를 바꿔 연기된 회차는 시작 시각이 바뀌어 다시 진행 중이 되고, 일정 미정(POSTPONED)이면 원래 시작 시각이 지나도 진행 중이다.
	 * 취소 회차의 예매는 환불이 반영돼 CANCELED 가 되기 전까지 시작 시각과 상관없이 진행 중이다. 탈퇴하면 받을 수 있는 환불을 잃는다.
	 * 결제 대기는 제한 시각이 지나면 이미 결제할 수 없어서, 주기 작업이 만료로 바꾸기 전이라도 막지 않는다.
	 */
	@Query("""
		SELECT COUNT(b) > 0
		FROM Booking b
		WHERE b.userId = :userId
		  AND ((b.status = com.squirrel.tickting.domain.booking.type.BookingStatus.PENDING AND b.expiresAt > :now)
		    OR (b.status IN (com.squirrel.tickting.domain.booking.type.BookingStatus.PAID,
		                     com.squirrel.tickting.domain.booking.type.BookingStatus.PARTIAL_CANCELED)
		        AND (b.schedule.startAt > :now
		          OR b.schedule.status IN (com.squirrel.tickting.domain.performance.type.ScheduleStatus.POSTPONED,
		                                   com.squirrel.tickting.domain.performance.type.ScheduleStatus.CANCELED))))
		""")
	boolean existsOngoing(@Param("userId") Long userId, @Param("now") LocalDateTime now);

	/** 회원 정지 직전의 결제 대기 예매. 결제 제한 시각이 남은 것만이다. (시각이 지났으면 이미 결제할 수 없다) idx_booking_user 로 그 회원의 예매만 읽고 상태·시각은 거른다. */
	@Query("""
		SELECT b
		FROM Booking b
		WHERE b.userId = :userId
		  AND b.status = com.squirrel.tickting.domain.booking.type.BookingStatus.PENDING
		  AND b.expiresAt > :now
		ORDER BY b.id
		""")
	List<Booking> findUnexpiredPending(@Param("userId") Long userId, @Param("now") LocalDateTime now);

	/** 회원 정지 직전의 "취소된 회차인데 환불이 반영되지 않은" 예매. 이 환불은 스케줄러가 처리해서 정지가 직접 환불하면 이중 환불이 된다. 환불이 반영돼 CANCELED 가 되면 빠진다. idx_booking_user 로 읽는다. */
	@Query("""
		SELECT b
		FROM Booking b
		WHERE b.userId = :userId
		  AND b.status IN (com.squirrel.tickting.domain.booking.type.BookingStatus.PAID,
		                   com.squirrel.tickting.domain.booking.type.BookingStatus.PARTIAL_CANCELED)
		  AND b.schedule.status = com.squirrel.tickting.domain.performance.type.ScheduleStatus.CANCELED
		ORDER BY b.id
		""")
	List<Booking> findScheduleCancelRefunding(@Param("userId") Long userId);

	/** 회원 정지로 환불할 수 있는 예매(결제 완료·일부 취소, 취소되지 않은 회차, 시작 전이거나 일정 미정)와 이미 발송한 예매. 호출하는 쪽이 shippedAt 으로 나눈다. 일정 미정(POSTPONED)은 공연이 다시 잡힐 예매라 원래 시작 시각이 지났어도 포함한다. idx_booking_user 로 읽는다. */
	@Query("""
		SELECT b
		FROM Booking b
		WHERE b.userId = :userId
		  AND b.status IN (com.squirrel.tickting.domain.booking.type.BookingStatus.PAID,
		                   com.squirrel.tickting.domain.booking.type.BookingStatus.PARTIAL_CANCELED)
		  AND b.schedule.status <> com.squirrel.tickting.domain.performance.type.ScheduleStatus.CANCELED
		  AND (b.schedule.startAt > :now
		    OR b.schedule.status = com.squirrel.tickting.domain.performance.type.ScheduleStatus.POSTPONED)
		ORDER BY b.id
		""")
	List<Booking> findSuspendCandidates(@Param("userId") Long userId, @Param("now") LocalDateTime now);

	/**
	 * 예매 시각 최신순, 같으면 번호가 큰 순이다. PostgreSQL 에서 null 파라미터가 타입 오류를 내서 선택 조건은 null 대신 "전부 넘기기"로 쓴다.
	 * @deprecated 역할별 예매 조회를 BookingService 로 모았다. 새 코드는 BookingQueryRepository.searchOfBusiness 를 쓴다. 이미 쓰는 곳이 있어서 지우지 않고 남겨 둔다.
	 */
	@Deprecated(since = "2026-11-25")
	@Query(value = """
		SELECT b
		  FROM Booking b
		 WHERE b.scheduleId = :scheduleId
		   AND b.status IN :statuses
		   AND b.receiveType IN :receiveTypes
		   AND (:bookingNo = '' OR b.bookingNo = :bookingNo)
		 ORDER BY b.createdAt DESC, b.id DESC
		""",
		countQuery = """
			SELECT COUNT(b)
			  FROM Booking b
			 WHERE b.scheduleId = :scheduleId
			   AND b.status IN :statuses
			   AND b.receiveType IN :receiveTypes
			   AND (:bookingNo = '' OR b.bookingNo = :bookingNo)
			""")
	Page<Booking> findBySchedule(@Param("scheduleId") Long scheduleId,
		@Param("statuses") Collection<BookingStatus> statuses,
		@Param("receiveTypes") Collection<ReceiveMethod> receiveTypes,
		@Param("bookingNo") String bookingNo, Pageable pageable);

	/**
	 * 이미 다른 곳에서 잠근 행은 건너뛰어(SKIP LOCKED) 서버가 여러 대여도 같은 예매를 두 번 처리하지 않는다. 잠금은 호출한 트랜잭션이 끝날 때까지 이어진다.
	 * JPQL 로는 SKIP LOCKED 를 확실하게 쓸 수 없어서 네이티브 쿼리다. idx_booking_pending_expires 를 탄다.
	 */
	@Query(value = """
		SELECT id FROM booking
		 WHERE status = 'PENDING' AND expires_at < :now
		 ORDER BY expires_at
		 LIMIT :limit
		 FOR UPDATE SKIP LOCKED
		""", nativeQuery = true)
	List<Long> lockOverdueIds(@Param("now") LocalDateTime now, @Param("limit") int limit);

	/** lockOverdueIds 와 같고 excludedIds 는 고르지 않는다. 빈 목록이면 IN () 이 문법 오류라 호출한 쪽이 lockOverdueIds 를 부른다. 뺄 예매를 LIMIT 앞에서 걸러야 그 예매가 앞자리를 차지해 만료 정리가 같은 예매만 다시 고르는 일이 없다. */
	@Query(value = """
		SELECT id FROM booking
		 WHERE status = 'PENDING' AND expires_at < :now
		   AND id NOT IN (:excludedIds)
		 ORDER BY expires_at
		 LIMIT :limit
		 FOR UPDATE SKIP LOCKED
		""", nativeQuery = true)
	List<Long> lockOverdueIdsExcluding(@Param("now") LocalDateTime now,
		@Param("excludedIds") Collection<Long> excludedIds, @Param("limit") int limit);

	/**
	 * 일괄 UPDATE 는 영속성 컨텍스트를 비우는데(clearAutomatically), 그 전에 flush 하지 않으면 같은 트랜잭션에서 엔티티로 바꿔 둔 값(예: 결제 DONE)이 DB 에 반영되기 전에 사라진다. 그래서 이 저장소의 일괄 UPDATE 는 모두 flushAutomatically 도 켠다.
	 * 상태 조건이 있어서 그 사이 만료 처리된 예매는 건드리지 않는다. (0 이면 호출한 쪽이 어긋난 상태로 본다)
	 */
	@Modifying(flushAutomatically = true, clearAutomatically = true)
	@Query("""
		UPDATE Booking b
		   SET b.status = com.squirrel.tickting.domain.booking.type.BookingStatus.PAID,
		       b.updatedAt = :now
		 WHERE b.id = :id
		   AND b.status = com.squirrel.tickting.domain.booking.type.BookingStatus.PENDING
		""")
	int markPaid(@Param("id") Long id, @Param("now") LocalDateTime now);

	@Modifying(flushAutomatically = true, clearAutomatically = true)
	@Query("""
		UPDATE Booking b
		   SET b.status = com.squirrel.tickting.domain.booking.type.BookingStatus.EXPIRED,
		       b.updatedAt = :now
		 WHERE b.id IN :ids
		   AND b.status = com.squirrel.tickting.domain.booking.type.BookingStatus.PENDING
		""")
	int markExpired(@Param("ids") Collection<Long> ids, @Param("now") LocalDateTime now);

	/** 결제 불일치 보정이 "예매는 만료됐는데 토스에서는 결제된" 건을 환불할 때 쓴다. */
	@Modifying(flushAutomatically = true, clearAutomatically = true)
	@Query("""
		UPDATE Booking b
		   SET b.status = com.squirrel.tickting.domain.booking.type.BookingStatus.CANCELED,
		       b.canceledAt = :now,
		       b.updatedAt = :now
		 WHERE b.id = :id
		   AND b.status = com.squirrel.tickting.domain.booking.type.BookingStatus.EXPIRED
		""")
	int markExpiredAsCanceled(@Param("id") Long id, @Param("now") LocalDateTime now);

	/** 회차가 취소되지 않았을 때만 바꾼다. 취소 회차의 환불은 따로 만들어져서, 예매 락이 듣지 않아도 직접 취소가 뒤늦게 반영되지 않게 한다. */
	@Modifying(flushAutomatically = true, clearAutomatically = true)
	@Query("""
		UPDATE Booking b
		   SET b.status = com.squirrel.tickting.domain.booking.type.BookingStatus.PARTIAL_CANCELED,
		       b.updatedAt = :now
		 WHERE b.id = :id
		   AND b.status IN (com.squirrel.tickting.domain.booking.type.BookingStatus.PAID,
		                    com.squirrel.tickting.domain.booking.type.BookingStatus.PARTIAL_CANCELED)
		   AND NOT EXISTS (SELECT s.id FROM PerformanceSchedule s
		                    WHERE s.id = b.scheduleId
		                      AND s.status = com.squirrel.tickting.domain.performance.type.ScheduleStatus.CANCELED)
		""")
	int markPartiallyCanceled(@Param("id") Long id, @Param("now") LocalDateTime now);

	/** shipped 로 발송 전·후를 고르고, 회차를 거르지 않으면 allSchedules 를 켠다. (PostgreSQL 에서 null 파라미터가 타입 오류를 낸다) 파일 하나로 내려받아 페이징이 없어서 좌석 수까지 쿼리 한 번에 읽는다. */
	@Query("""
		SELECT b.id AS bookingId, b.bookingNo AS bookingNo, b.scheduleId AS scheduleId, s.startAt AS scheduleStartAt,
		       b.recipientName AS recipientName, b.recipientPhone AS recipientPhone,
		       b.recipientAddress AS recipientAddress,
		       (SELECT COUNT(bs.id) FROM BookingSeat bs WHERE bs.bookingId = b.id AND bs.active = true) AS seatCount,
		       b.carrier AS carrier, b.trackingNo AS trackingNo, b.shippedAt AS shippedAt
		  FROM Booking b
		  JOIN b.schedule s
		 WHERE b.performanceId = :performanceId
		   AND b.businessId = :businessId
		   AND (:allSchedules = true OR b.scheduleId = :scheduleId)
		   AND b.receiveType = com.squirrel.tickting.domain.booking.type.ReceiveMethod.DELIVERY
		   AND b.status IN (com.squirrel.tickting.domain.booking.type.BookingStatus.PAID,
		                    com.squirrel.tickting.domain.booking.type.BookingStatus.PARTIAL_CANCELED)
		   AND ((:shipped = true AND b.shippedAt IS NOT NULL) OR (:shipped = false AND b.shippedAt IS NULL))
		 ORDER BY s.startAt, b.createdAt, b.id
		""")
	List<DeliveryTargetRow> findDeliveryTargets(@Param("performanceId") Long performanceId,
		@Param("businessId") Long businessId, @Param("allSchedules") boolean allSchedules,
		@Param("scheduleId") long scheduleId, @Param("shipped") boolean shipped);

	/** 내 사업체의 배송 예매이고 결제 완료·일부 취소일 때만 바꾼다. 상태 조건이 있어서 그사이 취소된 예매는 건드리지 않는다. 발송 일시는 처음 값을 남긴다. */
	@Modifying(flushAutomatically = true, clearAutomatically = true)
	@Query("""
		UPDATE Booking b
		   SET b.carrier = :carrier,
		       b.trackingNo = :trackingNo,
		       b.shippedAt = COALESCE(b.shippedAt, :now),
		       b.updatedAt = :now
		 WHERE b.id = :id
		   AND b.businessId = :businessId
		   AND b.receiveType = com.squirrel.tickting.domain.booking.type.ReceiveMethod.DELIVERY
		   AND b.status IN (com.squirrel.tickting.domain.booking.type.BookingStatus.PAID,
		                    com.squirrel.tickting.domain.booking.type.BookingStatus.PARTIAL_CANCELED)
		""")
	int ship(@Param("id") Long id, @Param("businessId") Long businessId, @Param("carrier") String carrier,
		@Param("trackingNo") String trackingNo, @Param("now") LocalDateTime now);

	/** 보낸 번호마다 한 행을 보낸 순서대로 돌려준다. 없는 번호·이 공연의 예매가 아니면 모든 값이 null 이다. */
	@Query(value = """
		SELECT b.id AS bookingId, b.receive_type AS receiveType, b.status AS status, b.carrier AS carrier,
		       b.tracking_no AS trackingNo
		  FROM unnest(:bookingNos) WITH ORDINALITY AS t(booking_no, ord)
		  LEFT JOIN booking b ON b.booking_no = t.booking_no
		   AND b.performance_id = :performanceId AND b.business_id = :businessId
		 ORDER BY t.ord
		""", nativeQuery = true)
	List<ShipmentCandidateRow> findShipmentCandidates(@Param("performanceId") Long performanceId,
		@Param("businessId") Long businessId, @Param("bookingNos") String[] bookingNos);

	/** 세 배열은 같은 위치끼리 한 건이다. 바뀐 번호를 돌려받아야 그사이 취소된 행을 알 수 있어서 @Modifying 대신 RETURNING 을 쓴다. 그래서 영속성 컨텍스트를 비우지 않으므로 같은 트랜잭션에서 예매 엔티티를 읽어 두고 부르면 안 된다. */
	@Query(value = """
		UPDATE booking b
		   SET carrier = t.carrier,
		       tracking_no = t.tracking_no,
		       shipped_at = COALESCE(b.shipped_at, :now),
		       updated_at = :now
		  FROM unnest(:bookingNos, :carriers, :trackingNos) AS t(booking_no, carrier, tracking_no)
		 WHERE b.booking_no = t.booking_no
		   AND b.performance_id = :performanceId
		   AND b.business_id = :businessId
		   AND b.receive_type = 'DELIVERY'
		   AND b.status IN ('PAID', 'PARTIAL_CANCELED')
		RETURNING b.booking_no
		""", nativeQuery = true)
	List<String> shipAll(@Param("performanceId") Long performanceId, @Param("businessId") Long businessId,
		@Param("bookingNos") String[] bookingNos, @Param("carriers") String[] carriers,
		@Param("trackingNos") String[] trackingNos, @Param("now") LocalDateTime now);

	@Modifying(flushAutomatically = true, clearAutomatically = true)
	@Query("""
		UPDATE Booking b
		   SET b.status = com.squirrel.tickting.domain.booking.type.BookingStatus.CANCELED,
		       b.canceledAt = :now,
		       b.updatedAt = :now
		 WHERE b.id = :id
		   AND b.status IN (com.squirrel.tickting.domain.booking.type.BookingStatus.PAID,
		                    com.squirrel.tickting.domain.booking.type.BookingStatus.PARTIAL_CANCELED)
		   AND NOT EXISTS (SELECT s.id FROM PerformanceSchedule s
		                    WHERE s.id = b.scheduleId
		                      AND s.status = com.squirrel.tickting.domain.performance.type.ScheduleStatus.CANCELED)
		""")
	int markCanceled(@Param("id") Long id, @Param("now") LocalDateTime now);

	/** 취소 회차의 예매를 바꾸는 것이라 markCanceled 와 달리 회차 조건이 없다. */
	@Modifying(flushAutomatically = true, clearAutomatically = true)
	@Query("""
		UPDATE Booking b
		   SET b.status = com.squirrel.tickting.domain.booking.type.BookingStatus.CANCELED,
		       b.canceledAt = :now,
		       b.updatedAt = :now
		 WHERE b.id = :id
		   AND b.status IN (com.squirrel.tickting.domain.booking.type.BookingStatus.PAID,
		                    com.squirrel.tickting.domain.booking.type.BookingStatus.PARTIAL_CANCELED)
		""")
	int markCanceledBySchedule(@Param("id") Long id, @Param("now") LocalDateTime now);

	/** 수정 시각만 바꿔 그 행을 트랜잭션이 끝날 때까지 잠근다. 0행이면 그 상태가 아니다. 같은 예매를 바꾸는 중인 직접 취소가 있으면 그 커밋을 기다리게 되어, 이 뒤에 읽는 남은 좌석에는 직접 취소가 반영돼 있다. */
	@Modifying(flushAutomatically = true, clearAutomatically = true)
	@Query("""
		UPDATE Booking b
		   SET b.updatedAt = :now
		 WHERE b.id = :id
		   AND b.status IN (com.squirrel.tickting.domain.booking.type.BookingStatus.PAID,
		                    com.squirrel.tickting.domain.booking.type.BookingStatus.PARTIAL_CANCELED)
		""")
	int lockPaid(@Param("id") Long id, @Param("now") LocalDateTime now);

	/** 회차를 먼저 정해서 idx_booking_schedule 로 그 회차의 예매만 읽는다. 취소 회차만 넘겨야 하고, 환불을 만들기 직전에 회차 상태를 다시 확인한다. */
	@Query("""
		SELECT b.id
		  FROM Booking b
		 WHERE b.scheduleId = :scheduleId
		   AND b.id > :afterId
		   AND b.status IN (com.squirrel.tickting.domain.booking.type.BookingStatus.PAID,
		                    com.squirrel.tickting.domain.booking.type.BookingStatus.PARTIAL_CANCELED)
		   AND NOT EXISTS (SELECT r.id FROM b.refunds r
		                    WHERE r.reasonType = com.squirrel.tickting.domain.payment.type.RefundReasonType.PERFORMANCE_CANCEL)
		 ORDER BY b.id
		""")
	List<Long> findScheduleRefundTargetIds(@Param("scheduleId") Long scheduleId, @Param("afterId") Long afterId,
		Limit limit);

	@Query("""
		SELECT b.id
		  FROM Booking b
		 WHERE b.scheduleId = :scheduleId
		   AND b.id > :afterId
		   AND b.status IN (com.squirrel.tickting.domain.booking.type.BookingStatus.PAID,
		                    com.squirrel.tickting.domain.booking.type.BookingStatus.PARTIAL_CANCELED)
		   AND EXISTS (SELECT r.id FROM b.refunds r
		                WHERE r.reasonType = com.squirrel.tickting.domain.payment.type.RefundReasonType.PERFORMANCE_CANCEL
		                  AND r.status = com.squirrel.tickting.domain.payment.type.RefundStatus.DONE)
		 ORDER BY b.id
		""")
	List<Long> findScheduleCancelApplyTargetIds(@Param("scheduleId") Long scheduleId, @Param("afterId") Long afterId,
		Limit limit);

	long countByScheduleIdInAndStatusIn(Collection<Long> scheduleIds, Collection<BookingStatus> statuses);

	@Query("""
		SELECT b.performanceId AS performanceId,
		       SUM(CASE WHEN b.status IN (com.squirrel.tickting.domain.booking.type.BookingStatus.PAID,
		                                  com.squirrel.tickting.domain.booking.type.BookingStatus.PARTIAL_CANCELED)
		                THEN 1 ELSE 0 END) AS refundTargetCount,
		       SUM(CASE WHEN b.status = com.squirrel.tickting.domain.booking.type.BookingStatus.PENDING
		                THEN 1 ELSE 0 END) AS pendingCount
		FROM Booking b
		WHERE b.scheduleId IN :scheduleIds
		GROUP BY b.performanceId
		""")
	List<PerformanceBookingCount> countByPerformance(@Param("scheduleIds") Collection<Long> scheduleIds);

	// ---------------------------------------------------------------- 조회 결과

	interface DeliveryTargetRow {
		Long getBookingId();

		String getBookingNo();

		Long getScheduleId();

		LocalDateTime getScheduleStartAt();

		String getRecipientName();

		String getRecipientPhone();

		String getRecipientAddress();

		Long getSeatCount();

		String getCarrier();

		String getTrackingNo();

		LocalDateTime getShippedAt();
	}

	interface ShipmentCandidateRow {
		Long getBookingId();

		ReceiveMethod getReceiveType();

		BookingStatus getStatus();

		String getCarrier();

		String getTrackingNo();
	}

	interface PerformanceBookingCount {
		Long getPerformanceId();

		long getRefundTargetCount();

		long getPendingCount();
	}
}
