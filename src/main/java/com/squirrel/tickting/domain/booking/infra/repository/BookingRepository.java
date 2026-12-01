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

	/** 내 예매만 찾는다. 남의 예매 번호로 조회하면 비어 있다. (번호가 존재하는지 알려주지 않으려고 호출한 쪽이 404 로 답한다) */
	Optional<Booking> findByIdAndUserId(Long id, Long userId);

	/** 그 공연에 주어진 상태의 예매가 하나라도 있는가. performance_id 는 예매 때 복사해 둔 값이라 조인 없이 본다. */
	boolean existsByPerformanceIdAndStatusIn(Long performanceId, Collection<BookingStatus> statuses);

	/** 그 회차에 주어진 상태가 아닌 예매가 하나라도 있는가. */
	boolean existsByScheduleIdAndStatusNot(Long scheduleId, BookingStatus status);

	/**
	 * 판매자의 회차별 예매 목록. 예매 시각 최신순, 같으면 번호가 큰 순으로 고정한다(페이지를 넘겨도 순서가 바뀌지 않게).
	 * PostgreSQL 에서 null 파라미터가 타입 오류를 내서 선택 조건은 null 대신 "전부 넘기기"로 쓴다:
	 * 상태·수령 방법은 허용할 값 목록을 항상 받고, 예매 번호는 빈 문자열이면 거르지 않는다. 예매 번호는 정확 일치다.
	 *
	 * @deprecated 역할별 예매 조회를 BookingQueryService 로 모았다. 새 코드는 BookingQueryRepository.searchOfBusiness 를 쓴다. 이미 쓰는 곳이 있어서 지우지 않고 남겨 둔다.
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
	 * 결제 제한 시각이 지난 결제 대기(PENDING) 예매를 잠그고 번호를 돌려준다. 가장 오래된 것부터 limit 건까지다.
	 * 서버가 여러 대여도 같은 예매를 두 번 처리하지 않게 이미 다른 곳에서 잠근 행은 기다리지 않고 건너뛴다. (SKIP LOCKED)
	 * 잠금은 호출한 트랜잭션이 끝날 때까지 이어지고, 결제 승인이 같은 예매를 바꾸는 동안에도 건너뛰므로 둘이 겹치지 않는다.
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

	/**
	 * lockOverdueIds 와 같고 excludedIds 의 예매는 고르지 않는다. 보정 작업이 결제 결과를 확인할 때까지 기다릴 예매를 빼는 데 쓴다.
	 * 빈 목록이면 SQL 의 IN () 이 문법 오류라 호출한 쪽이 lockOverdueIds 를 부른다. 뺄 예매를 LIMIT 앞에서 걸러야
	 * 그 예매가 계속 앞자리를 차지해 만료 정리가 같은 예매만 다시 고르며 끝나지 않는 일이 없다.
	 */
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
	 * 결제 완료 처리. 결제 대기(PENDING)인 예매만 PAID 로 바꾸고 바뀐 행 수를 돌려준다.
	 * 일괄 UPDATE 는 영속성 컨텍스트를 비우는데(clearAutomatically), 그 전에 flush 하지 않으면 같은 트랜잭션에서 엔티티로 바꿔 둔
	 * 값(예: 결제 DONE)이 DB 에 반영되기 전에 사라진다. 그래서 이 저장소의 일괄 UPDATE 는 모두 flushAutomatically 도 켠다.
	 * 상태 조건이 있어서 그 사이 만료 처리된 예매는 건드리지 않는다. (0 이면 호출한 쪽이 어긋난 상태로 보고 처리한다)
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

	/** 만료 처리. 잠근 예매의 상태를 PENDING 에서 EXPIRED 로 바꾸고 바뀐 행 수를 돌려준다. */
	@Modifying(flushAutomatically = true, clearAutomatically = true)
	@Query("""
		UPDATE Booking b
		   SET b.status = com.squirrel.tickting.domain.booking.type.BookingStatus.EXPIRED,
		       b.updatedAt = :now
		 WHERE b.id IN :ids
		   AND b.status = com.squirrel.tickting.domain.booking.type.BookingStatus.PENDING
		""")
	int markExpired(@Param("ids") Collection<Long> ids, @Param("now") LocalDateTime now);

	/**
	 * 만료된 예매를 취소로 바꾼다. 만료(EXPIRED)된 예매만 바꾸고 바뀐 행 수를 돌려준다. 결제 불일치 보정이 "예매는 만료됐는데
	 * 토스에서는 결제된" 건을 환불할 때 쓴다. 결제된 예매가 만료로 남아 있으면 사용자가 돈을 낸 기록과 어긋난다.
	 */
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

	/**
	 * 예매자의 일부 취소 처리. 결제 완료·일부 취소인 예매만 바꾸고 바뀐 행 수를 돌려준다.
	 * 회차가 취소되지 않았을 때만 바꾼다. 취소 회차의 환불은 따로 만들어져서, 예매 락이 듣지 않아도 직접 취소가 뒤늦게 반영되지 않게 한다.
	 */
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

	/**
	 * 판매자의 배송 대상(SLR-40): 배송이고 결제 완료·일부 취소인 예매. shipped 로 발송 전·후를 고르고, 회차를 거르지 않으면
	 * allSchedules 를 켠다(PostgreSQL 에서 null 파라미터가 타입 오류를 낸다). 파일 하나로 내려받아 페이징이 없어서,
	 * 좌석 수까지 쿼리 한 번에 읽는다.
	 */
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

	/**
	 * 송장 한 건을 넣거나 고친다. 내 사업체의 배송 예매이고 결제 완료·일부 취소일 때만 바꾸고 바뀐 행 수를 돌려준다.
	 * 상태 조건이 있어서 읽은 뒤 그사이 취소된 예매는 건드리지 않는다. 발송 일시는 처음 값을 남긴다.
	 */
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

	/**
	 * 일괄 입력할 예매들의 수령 방법·상태와 지금 송장(감사 로그의 변경 전 값)을 한 번에 읽는다. 보낸 번호마다 한 행을 보낸 순서대로 돌려주고,
	 * 없는 번호·이 공연의 예매가 아니면 모든 값이 null 이다.
	 */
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

	/**
	 * 송장 여러 건을 UPDATE 한 번으로 넣고 바뀐 예매 번호를 돌려준다. 세 배열은 같은 위치끼리 한 건이다.
	 * 조건은 ship 과 같다. 바뀐 번호를 돌려받아야 그사이 취소된 행을 알 수 있어서 @Modifying 대신 RETURNING 을 쓴다.
	 * 그래서 영속성 컨텍스트를 비우지 않으므로, 같은 트랜잭션에서 예매 엔티티를 읽어 두고 부르면 안 된다.
	 */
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

	/** 예매자의 전체 취소 처리. 결제 완료·일부 취소이고 회차가 취소되지 않은 예매만 바꾸고 전체 취소 일시를 남긴다. */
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

	/**
	 * 회차 취소 환불이 끝난 예매를 전체 취소로 바꾼다. 취소 회차의 예매를 바꾸는 것이라 markCanceled 와 달리 회차 조건이 없다.
	 * 결제 완료·일부 취소인 예매만 바꾸고 바뀐 행 수를 돌려준다.
	 */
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

	/**
	 * 결제 완료·일부 취소인 예매의 수정 시각만 바꿔 그 행을 트랜잭션이 끝날 때까지 잠근다. 0행이면 그 상태가 아니다.
	 * 회차 취소 환불을 만들기 전에 부른다. 같은 예매를 바꾸는 중인 직접 취소가 있으면 그 커밋을 기다리게 되어,
	 * 이 뒤에 읽는 남은 좌석에는 직접 취소가 반영돼 있다.
	 */
	@Modifying(flushAutomatically = true, clearAutomatically = true)
	@Query("""
		UPDATE Booking b
		   SET b.updatedAt = :now
		 WHERE b.id = :id
		   AND b.status IN (com.squirrel.tickting.domain.booking.type.BookingStatus.PAID,
		                    com.squirrel.tickting.domain.booking.type.BookingStatus.PARTIAL_CANCELED)
		""")
	int lockPaid(@Param("id") Long id, @Param("now") LocalDateTime now);

	/**
	 * 한 취소 회차에서 회차 취소 환불을 만들 예매(결제 완료·일부 취소이고 그 환불이 없음)를 afterId 뒤부터 번호 순으로 읽는다.
	 * 회차를 먼저 정해서 idx_booking_schedule 로 그 회차의 예매만 읽는다. 취소 회차만 넘겨야 하고,
	 * 환불을 만들기 직전에 회차 상태를 다시 확인한다.
	 */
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

	/** 한 취소 회차에서 회차 취소 환불이 끝났는데 아직 반영되지 않은 예매를 afterId 뒤부터 번호 순으로 읽는다. */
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

	/** 주어진 회차들에서 주어진 상태인 예매 수. */
	long countByScheduleIdInAndStatusIn(Collection<Long> scheduleIds, Collection<BookingStatus> statuses);

	/** 공연별 결제 완료·일부 취소(환불 대상) 예매 수와 결제 대기 예매 수. 공연장 사용 중지 미리보기(ADM-13)가 쓴다. */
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
