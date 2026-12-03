package com.squirrel.tickting.domain.booking.service;

import com.squirrel.tickting.domain.booking.dto.BookingResponse;
import com.squirrel.tickting.domain.booking.infra.entity.Booking;
import com.squirrel.tickting.domain.booking.infra.entity.BookingSeat;
import com.squirrel.tickting.domain.booking.infra.repository.BookingRepository;
import com.squirrel.tickting.domain.booking.infra.repository.BookingSeatRepository;
import com.squirrel.tickting.domain.booking.type.BookingStatus;
import com.squirrel.tickting.domain.booking.type.ReceiveMethod;
import com.squirrel.tickting.domain.payment.infra.entity.Refund;
import com.squirrel.tickting.domain.payment.type.RefundReasonType;
import com.squirrel.tickting.domain.payment.type.RefundStatus;
import com.squirrel.tickting.domain.performance.infra.entity.PerformanceSchedule;
import com.squirrel.tickting.domain.performance.type.ScheduleStatus;
import com.squirrel.tickting.global.exception.BusinessException;
import com.squirrel.tickting.global.exception.code.BookingExceptionCode;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

@Slf4j
@Service
@RequiredArgsConstructor
public class BookingService {

	/** 좌석을 차지한 예매 상태. 전체 취소(CANCELED)와 만료(EXPIRED)는 좌석을 돌려줬으므로 뺀다. */
	private static final List<BookingStatus> OCCUPYING_STATUSES =
		List.of(BookingStatus.PENDING, BookingStatus.PAID, BookingStatus.PARTIAL_CANCELED);
	/** 돈을 받았고 아직 다 돌려주지 않은 예매 상태. 회차를 취소하면 환불할 대상이다. */
	private static final List<BookingStatus> PAID_STATUSES =
		List.of(BookingStatus.PAID, BookingStatus.PARTIAL_CANCELED);

	private final BookingRepository bookingRepository;
	private final BookingSeatRepository bookingSeatRepository;
	private final ObjectMapper objectMapper;
	private final CancelPolicyCalculator cancelPolicyCalculator;

	/**
	 * 한 사람이 한 공연에서 이미 가진 활성 좌석 수. 결제 대기 좌석도 포함한다.
	 * 분산락(사용자·공연) 안에서 불러야 동시에 들어온 두 요청이 같은 값을 보고 함께 통과하지 않는다.
	 */
	@Transactional(readOnly = true)
	public long countActiveSeats(Long userId, Long performanceId) {
		return bookingSeatRepository.countActiveByUserAndPerformance(userId, performanceId);
	}

	/**
	 * 그 공연에 좌석을 차지한 예매(결제 대기·결제 완료·일부 취소)가 있는가. 전체 취소·만료된 예매는 좌석을 차지하지 않아 세지 않는다.
	 * 판매자가 1인 최대 매수를 줄일 수 있는지 판단하는 데 쓴다. 1인 매수 계산(취소·만료 제외)과 같은 기준이다.
	 * 결제 제한 시각이 지났어도 스케줄러가 만료 처리하기 전의 결제 대기 예매는 센다. (줄이지 못하는 쪽이 안전하다)
	 */
	@Transactional(readOnly = true)
	public boolean existsOccupying(Long performanceId) {
		return bookingRepository.existsByPerformanceIdAndStatusIn(performanceId, OCCUPYING_STATUSES);
	}

	/**
	 * 그 회차에 만료(EXPIRED)가 아닌 예매가 있는가. 판매자가 회차 일시를 바꿀 수 있는지 판단하는 데 쓴다.
	 * 좌석을 돌려준 전체 취소도 세는 점이 existsOccupying 과 다르다. 취소한 예매의 내역에도 지금 일시가 보이기 때문이다.
	 * 결제 제한 시각이 지났어도 만료 처리 전의 결제 대기 예매는 센다.
	 */
	@Transactional(readOnly = true)
	public boolean existsNotExpired(Long scheduleId) {
		return bookingRepository.existsByScheduleIdAndStatusNot(scheduleId, BookingStatus.EXPIRED);
	}

	/** 주어진 회차들의 환불 대상 예매(결제 완료·일부 취소) 수. 판매자가 취소한 직후 몇 명이 환불받는지 알려 주는 데 쓴다. */
	@Transactional(readOnly = true)
	public long countRefundTargets(Collection<Long> scheduleIds) {
		return bookingRepository.countByScheduleIdInAndStatusIn(scheduleIds, PAID_STATUSES);
	}

	/** 주어진 회차들의 공연별 환불 대상·결제 대기 예매 수. 예매가 없는 공연은 빠진다. */
	@Transactional(readOnly = true)
	public List<BookingRepository.PerformanceBookingCount> countByPerformance(Collection<Long> scheduleIds) {
		return bookingRepository.countByPerformance(scheduleIds);
	}

	/**
	 * 결제할 수 있는 내 예매를 읽는다. 없거나 남의 예매면 같은 404, 결제 대기(PENDING)가 아니거나 결제 제한 시각이 지났으면 409 다.
	 * 스케줄러가 아직 정리하지 않았더라도 시각이 지난 예매는 여기서 막는다. 호출한 쪽의 트랜잭션에 참여한다.
	 */
	@Transactional
	public Booking getPayable(Long userId, Long bookingId, LocalDateTime now) {
		Booking booking = bookingRepository.findByIdAndUserId(bookingId, userId)
			.orElseThrow(() -> new BusinessException(BookingExceptionCode.BOOKING_NOT_FOUND));
		if (booking.getStatus() != BookingStatus.PENDING || !booking.getExpiresAt().isAfter(now)) {
			throw new BusinessException(BookingExceptionCode.BOOKING_NOT_PAYABLE);
		}
		return booking;
	}

	/**
	 * 취소되었거나 판매가 일시 중지되었거나 일정이 바뀐 회차의 예매는 결제할 수 없다. 판매자가 취소·중지·연기한 뒤에는 돈이 들어오면 안 된다.
	 * 다시 열릴 수 없는 것부터 알려서 취소 회차를 가장 먼저 본다. 이어서 일정 미정 회차와, 연기하기 전에 만든 예매(바뀌기 전 일시를 보고
	 * 고른 좌석)를 막는다. 중지와 겹치면 연기를 먼저 알린다. 그 예매는 재개해도 결제할 수 없어서 "중지"라고 하면 기다리게 되기 때문이다.
	 * 좌석 점유는 그대로 두어 만료 전에 재개되면(중지만 한 경우) 이어서 결제한다.
	 * 회차와 연기 이력을 지연 로딩으로 읽어서 호출한 쪽의 트랜잭션 안에서 부른다.
	 */
	@Transactional(readOnly = true)
	public void validateSchedulePayable(Booking booking) {
		PerformanceSchedule schedule = booking.getSchedule();
		if (schedule.getStatus() == ScheduleStatus.CANCELED) {
			throw new BusinessException(BookingExceptionCode.BOOKING_NOT_PAYABLE, "취소된 회차라 결제할 수 없습니다.");
		}
		boolean bookedBeforePostponement = schedule.findLatestPostponement()
			.filter(latest -> latest.isAnnouncedAfter(booking.getCreatedAt()))
			.isPresent();
		if (schedule.getStatus() == ScheduleStatus.POSTPONED || bookedBeforePostponement) {
			throw new BusinessException(BookingExceptionCode.SCHEDULE_POSTPONED,
				"공연 일정이 바뀌어 결제할 수 없습니다. 바뀐 일정을 확인한 뒤 다시 예매해 주세요.");
		}
		if (schedule.getStatus() == ScheduleStatus.PAUSED) {
			throw new BusinessException(BookingExceptionCode.SCHEDULE_SALE_PAUSED, "판매가 일시 중지된 회차라 결제할 수 없습니다.");
		}
	}

	/** 내 예매를 찾는다. 없거나 남의 예매면 비어 있다. 호출한 쪽이 "없는 결제" 같은 자기 도메인의 404 로 바꿔 답할 때 쓴다. */
	@Transactional(readOnly = true)
	public Optional<Booking> findMine(Long userId, Long bookingId) {
		return bookingRepository.findByIdAndUserId(bookingId, userId);
	}

	/** 예매의 활성 좌석에 걸린 판매 좌석 번호. 승인을 시작할 때 점유를 늘리거나 승인 뒤 판매 완료로 바꿀 좌석을 정하는 데 쓴다. */
	@Transactional(readOnly = true)
	public List<Long> findActiveScheduleSeatIds(Long bookingId) {
		return bookingSeatRepository.findActiveScheduleSeatIds(List.of(bookingId));
	}

	/** 결제 승인을 시작할 때 결제 제한 시각을 늘린다. 읽어 온 예매가 같은 트랜잭션에 있어서 커밋 때 저장된다. */
	@Transactional
	public void extendExpiry(Booking booking, LocalDateTime expiresAt) {
		booking.extendExpiry(expiresAt);
	}

	/**
	 * 결제 완료 처리. 결제 대기였던 예매만 PAID 로 바꾼다. 이미 만료되었거나 다른 상태면 IllegalStateException 이다.
	 * 승인 시작 때 제한 시각을 늘려 두므로 정상 흐름에서는 일어나지 않고, 일어나면 토스에서는 결제가 됐는데 예매는 어긋난 것이라
	 * 호출한 쪽의 트랜잭션을 되돌려 결제를 승인 중(PROCESSING)으로 남기고 스케줄러가 확정하게 한다.
	 */
	@Transactional
	public Booking markPaid(Long bookingId, LocalDateTime now) {
		if (bookingRepository.markPaid(bookingId, now) != 1) {
			throw new IllegalStateException("결제 대기 예매가 아니어서 결제 완료로 바꾸지 못했다. 예매 번호: " + bookingId);
		}
		return bookingRepository.findById(bookingId).orElseThrow();
	}

	/** 결제 준비에서 확정한 수령 방법과 배송 정보를 예매에 넣는다. 읽어 온 예매가 같은 트랜잭션에 있어서 커밋 때 저장된다. */
	@Transactional
	public void applyReceiveInfo(Booking booking, ReceiveMethod receiveType, String recipientName,
		String recipientPhone, String recipientAddress) {
		booking.changeReceiveInfo(receiveType, recipientName, recipientPhone, recipientAddress);
	}

	/** 예매의 좌석 수. 결제창에 보여 줄 주문명에 쓴다. */
	@Transactional(readOnly = true)
	public long countSeats(Long bookingId) {
		return bookingSeatRepository.countByBookingId(bookingId);
	}

	/**
	 * 결제 제한 시각이 지난 결제 대기 예매를 최대 batchSize 건 만료(EXPIRED) 처리하고 좌석을 비활성(active=false)으로 바꾼다.
	 * 호출한 쪽의 트랜잭션에 참여한다. 예매 행은 이 트랜잭션이 끝날 때까지 잠기고, 다른 서버는 잠긴 행을 건너뛴다.
	 * 좌석 도메인의 상태(HELD)는 이 서비스가 바꾸지 않고, 되돌릴 판매 좌석 번호만 돌려줘서 파사드가 같은 트랜잭션에서 되돌린다.
	 *
	 * @param excludedBookingIds 제한 시각이 지났어도 만료하지 않을 예매. 결제 결과를 아직 모르는 예매다
	 * @return 이번에 만료 처리한 예매들의 판매 좌석 번호. 처리할 예매가 없으면 빈 목록이다
	 */
	@Transactional
	public List<Long> expireOverdue(LocalDateTime now, int batchSize, Collection<Long> excludedBookingIds) {
		List<Long> bookingIds = excludedBookingIds.isEmpty()
			? bookingRepository.lockOverdueIds(now, batchSize)
			: bookingRepository.lockOverdueIdsExcluding(now, excludedBookingIds, batchSize);
		if (bookingIds.isEmpty()) {
			return List.of();
		}
		bookingRepository.markExpired(bookingIds, now);
		List<Long> scheduleSeatIds = bookingSeatRepository.findActiveScheduleSeatIds(bookingIds);
		bookingSeatRepository.deactivateByBookingIds(bookingIds);
		return scheduleSeatIds;
	}

	/** 예매를 번호로 읽는다. 사용자와 상관없이 처리하는 작업(결제 보정)이 예매의 현재 상태를 보는 데 쓴다. 없으면 IllegalStateException 이다. */
	@Transactional(readOnly = true)
	public Booking getById(Long bookingId) {
		return bookingRepository.findById(bookingId)
			.orElseThrow(() -> new IllegalStateException("예매가 없다. 예매 번호: " + bookingId));
	}

	/**
	 * 결제 대기 예매 하나를 제한 시각을 기다리지 않고 바로 만료(EXPIRED) 처리하고 좌석을 비활성(active=false)으로 바꾼다.
	 * 결제가 되지 않았다고 토스에서 확인된 예매를 닫을 때 쓴다. 결제 대기가 아니면(이미 만료·결제·취소) 아무것도 하지 않는다.
	 * 호출한 쪽의 트랜잭션에 참여하고, 좌석 도메인의 상태는 바꾸지 않고 되돌릴 판매 좌석 번호만 돌려준다.
	 *
	 * @return 되돌릴 판매 좌석 번호. 만료 처리하지 않았으면 빈 목록이다
	 */
	@Transactional
	public List<Long> expire(Long bookingId, LocalDateTime now) {
		if (bookingRepository.markExpired(List.of(bookingId), now) == 0) {
			return List.of();
		}
		List<Long> scheduleSeatIds = bookingSeatRepository.findActiveScheduleSeatIds(List.of(bookingId));
		bookingSeatRepository.deactivateByBookingIds(List.of(bookingId));
		return scheduleSeatIds;
	}

	/**
	 * 만료된 예매를 취소로 바꾼다. 만료된 뒤에 토스에서 결제된 것이 확인돼 환불할 때 쓴다. 만료(EXPIRED) 예매만 바꾸고 아니면 아무것도 하지 않는다.
	 * 좌석은 만료될 때 이미 풀려서 여기서 다시 건드리지 않는다.
	 */
	@Transactional
	public void cancelExpired(Long bookingId, LocalDateTime now) {
		bookingRepository.markExpiredAsCanceled(bookingId, now);
	}

	/**
	 * 예매 취소에서 취소할 좌석과 금액을 계산한다. 아무것도 바꾸지 않는다. 호출한 쪽의 트랜잭션과 예매 단위 락 안에서 불러야
	 * 계산한 뒤 반영하기 전에 다른 취소가 끼어들지 않는다.
	 *
	 * 판정 순서: 없거나 남의 예매 404 → 결제 완료·일부 취소가 아님 409 → 취소된 회차 409 → 취소 불가 기간 400 → 취소할 수 없는 좌석 400
	 *
	 * @param bookingSeatIds 취소할 예매 좌석. 비어 있으면(null 포함) 남은 좌석 전부다. 같은 번호가 여러 번 와도 한 번으로 본다
	 */
	@Transactional
	public BookingCancelPlan planCancel(Long userId, Long bookingId, List<Long> bookingSeatIds, LocalDateTime now) {
		Booking booking = bookingRepository.findByIdAndUserId(bookingId, userId)
			.orElseThrow(() -> new BusinessException(BookingExceptionCode.BOOKING_NOT_FOUND));
		if (booking.getStatus() != BookingStatus.PAID && booking.getStatus() != BookingStatus.PARTIAL_CANCELED) {
			throw new BusinessException(BookingExceptionCode.BOOKING_NOT_CANCELABLE);
		}
		// 계산기도 취소 불가로 답하지만, 그러면 "취소할 수 없는 기간"으로 보여 환불을 못 받는다고 오해한다.
		if (booking.getSchedule().getStatus() == ScheduleStatus.CANCELED) {
			throw new BusinessException(BookingExceptionCode.BOOKING_NOT_CANCELABLE,
				"취소된 회차입니다. 환불은 자동으로 처리됩니다.");
		}
		CancelPolicyCalculator.Quote quote = cancelPolicyCalculator.quote(booking, now);
		if (!quote.cancelable()) {
			throw new BusinessException(BookingExceptionCode.CANCEL_PERIOD_OVER);
		}

		List<BookingSeat> activeSeats = activeSeats(booking);
		List<BookingSeat> targets = selectTargets(activeSeats, bookingSeatIds);

		int feeRate = quote.feeRate();
		List<BookingCancelPlan.Line> lines = targets.stream()
			.map(seat -> new BookingCancelPlan.Line(seat.getId(), seat.getScheduleSeatId(),
				CancelPolicyCalculator.seatFee(seat.getPrice(), feeRate)))
			.toList();
		int cancelFeeTotal = lines.stream().mapToInt(BookingCancelPlan.Line::cancelFee).sum();
		// 예매 수수료는 취소한 좌석 몫만 돌려준다. (좌석 1장당 붙는 수수료라서. 임시 정책)
		int refundAmount = paidAmount(targets) - cancelFeeTotal;
		return new BookingCancelPlan(bookingId, feeRate, lines, cancelFeeTotal, refundAmount,
			targets.size() == activeSeats.size(), quote.freePostponement() != null);
	}

	/**
	 * 회원 정지로 예매 하나를 전액 환불할 계획을 세운다. 취소 규정과 상관없이 수수료가 없고 남은 좌석을 모두 취소한다.
	 * 아무것도 바꾸지 않는다. 호출한 쪽의 트랜잭션과 예매 단위 락 안에서 불러야 계산한 뒤 다른 취소가 끼어들지 않는다.
	 * 대상을 읽은 뒤 락을 기다리는 사이에 바뀐 예매는 실패가 아니라 건너뛴다. (회원이 직접 전체 취소함, 발송됨, 공연이 시작됨)
	 * 일부만 취소한 뒤라면 그 시점에 남은 좌석만 환불한다. 회차가 그 사이 취소됐으면 스케줄러가 환불할 예매라 409 다.
	 *
	 * @return 환불할 것이 없으면 비어 있다
	 */
	@Transactional
	public Optional<BookingCancelPlan> planAdminCancel(Long bookingId, LocalDateTime now) {
		Booking booking = getById(bookingId);
		if (!PAID_STATUSES.contains(booking.getStatus()) || booking.getShippedAt() != null) {
			return Optional.empty();
		}
		PerformanceSchedule schedule = booking.getSchedule();
		if (schedule.getStatus() == ScheduleStatus.CANCELED) {
			throw new BusinessException(BookingExceptionCode.BOOKING_NOT_CANCELABLE,
				"취소된 회차입니다. 환불은 자동으로 처리됩니다.");
		}
		if (schedule.getStatus() != ScheduleStatus.POSTPONED && !schedule.getStartAt().isAfter(now)) {
			return Optional.empty();
		}
		List<BookingSeat> activeSeats = activeSeats(booking);
		List<BookingCancelPlan.Line> lines = activeSeats.stream()
			.map(seat -> new BookingCancelPlan.Line(seat.getId(), seat.getScheduleSeatId(), 0))
			.toList();
		return Optional.of(new BookingCancelPlan(bookingId, 0, lines, 0, paidAmount(activeSeats), true, false));
	}

	/**
	 * 계산한 취소를 반영한다. 좌석마다 취소 수수료와 환불 번호를 적고 예매 상태를 일부 취소·전체 취소로 바꾼다.
	 * 상태 조건이 있는 UPDATE 라서 계산한 뒤 다른 요청이 먼저 취소했거나 회차가 취소됐으면 바뀐 행 수가 모자라고,
	 * 예외로 트랜잭션 전체(환불 행 포함)를 되돌린다.
	 * 좌석 도메인의 상태(SOLD)는 바꾸지 않고, 되돌릴 판매 좌석 번호만 돌려줘서 파사드가 같은 트랜잭션에서 되돌린다.
	 *
	 * @return 다시 팔 수 있게 되돌릴 판매 좌석 번호. 끝난 회차의 좌석을 지워 번호가 없는 좌석은 빠진다
	 */
	@Transactional
	public List<Long> applyCancel(BookingCancelPlan plan, Long refundId, LocalDateTime now) {
		List<Long> scheduleSeatIds = cancelSeats(plan, refundId, now);
		int changed = plan.fullyCanceled()
			? bookingRepository.markCanceled(plan.bookingId(), now)
			: bookingRepository.markPartiallyCanceled(plan.bookingId(), now);
		if (changed != 1) {
			throw new BusinessException(BookingExceptionCode.BOOKING_NOT_CANCELABLE);
		}
		return scheduleSeatIds;
	}

	/** 한 취소 회차에서 회차 취소 환불을 만들 예매 번호를 afterId 뒤부터 limit 건까지. */
	@Transactional(readOnly = true)
	public List<Long> findScheduleRefundTargets(Long scheduleId, long afterId, int limit) {
		return bookingRepository.findScheduleRefundTargetIds(scheduleId, afterId, Limit.of(limit));
	}

	/** 만들 회차 취소 환불의 금액과 사유. */
	public record ScheduleRefund(int amount, String reason) {
	}

	/**
	 * 회차 취소 환불을 만들 예매의 행을 잠그고 환불 금액(남은 좌석의 가격 + 예매 수수료, 취소 수수료 없음)과 사유를 돌려준다.
	 * 일부 취소한 예매는 남은 좌석분만이고, 이전 부분 취소에서 뗀 수수료는 돌려주지 않는다. 예매·좌석 상태는 바꾸지 않는다.
	 * 호출한 쪽의 트랜잭션과 예매 단위 락 안에서 부른다. 잠근 뒤에 읽어야 해서 순서를 바꾸면 안 된다.
	 * (먼저 읽으면 진행 중이던 직접 취소의 좌석까지 환불 금액에 들어간다)
	 *
	 * @return 환불을 만들지 않아도 되면(상태가 바뀜, 이미 환불이 있음) 비어 있다
	 * @throws IllegalStateException 환불 대상인데 남은 좌석이 없다. 예매와 좌석이 어긋난 것이다
	 */
	@Transactional
	public Optional<ScheduleRefund> prepareScheduleRefund(Long bookingId, LocalDateTime now) {
		if (bookingRepository.lockPaid(bookingId, now) == 0) {
			return Optional.empty();
		}
		Booking booking = getById(bookingId);
		boolean requested = booking.getRefunds().stream()
			.anyMatch(refund -> refund.getReasonType() == RefundReasonType.PERFORMANCE_CANCEL);
		if (booking.getSchedule().getStatus() != ScheduleStatus.CANCELED || requested) {
			return Optional.empty();
		}
		List<BookingSeat> activeSeats = activeSeats(booking);
		if (activeSeats.isEmpty()) {
			throw new IllegalStateException("환불할 남은 좌석이 없다. 예매 번호: " + bookingId);
		}
		return Optional.of(new ScheduleRefund(paidAmount(activeSeats), booking.getSchedule().getCancelReason()));
	}

	/** 한 취소 회차에서 회차 취소 환불이 끝나 예매에 반영할 예매 번호를 afterId 뒤부터 limit 건까지. */
	@Transactional(readOnly = true)
	public List<Long> findScheduleCancelApplyTargets(Long scheduleId, long afterId, int limit) {
		return bookingRepository.findScheduleCancelApplyTargetIds(scheduleId, afterId, Limit.of(limit));
	}

	/** 예매에 반영할 회차 취소. 좌석에는 refundId 를 환불 번호로 적는다. */
	public record ScheduleCancel(BookingCancelPlan plan, Long refundId) {
	}

	/**
	 * 끝난 회차 취소 환불을 예매에 반영할 내용을 계산한다. 아무것도 바꾸지 않는다. 호출한 쪽의 트랜잭션과 예매 단위 락 안에서 부른다.
	 * 환불 금액이 남은 좌석의 합과 달라도 남은 좌석은 모두 취소한다. 돈은 이미 나갔고, 반영하지 않으면 고칠 기능 없이 결제 완료로 남는다.
	 * 대신 사람이 확인하도록 오류 로그를 남긴다.
	 *
	 * @return 반영할 것이 없으면(끝난 환불이 없음, 이미 반영됨) 비어 있다
	 */
	@Transactional
	public Optional<ScheduleCancel> planScheduleCancel(Long bookingId) {
		Booking booking = getById(bookingId);
		Refund done = booking.getRefunds().stream()
			.filter(refund -> refund.getReasonType() == RefundReasonType.PERFORMANCE_CANCEL
				&& refund.getStatus() == RefundStatus.DONE)
			.findFirst()
			.orElse(null);
		if (done == null) {
			return Optional.empty();
		}
		if (!PAID_STATUSES.contains(booking.getStatus())) {
			boolean applied = booking.getBookingSeats().stream()
				.anyMatch(seat -> done.getId().equals(seat.getRefundId()));
			if (!applied) {
				log.error("회차 취소 환불이 아닌 경로로 끝난 예매에 완료된 회차 취소 환불이 있다. 이중 환불인지 확인해야 한다. "
					+ "예매 번호: {}, 환불 번호: {}", bookingId, refundIds(booking));
			}
			return Optional.empty();
		}
		List<BookingSeat> activeSeats = activeSeats(booking);
		int remaining = paidAmount(activeSeats);
		if (done.getAmount() != remaining) {
			log.error("회차 취소 환불 금액이 남은 좌석의 합과 다르다. 남은 좌석은 모두 취소하니 확인해야 한다. "
				+ "예매 번호: {}, 환불 번호: {}, 환불 금액: {}, 남은 좌석 합: {}",
				bookingId, refundIds(booking), done.getAmount(), remaining);
		}
		List<BookingCancelPlan.Line> lines = activeSeats.stream()
			.map(seat -> new BookingCancelPlan.Line(seat.getId(), seat.getScheduleSeatId(), 0))
			.toList();
		return Optional.of(new ScheduleCancel(
			new BookingCancelPlan(bookingId, 0, lines, 0, done.getAmount(), true, false), done.getId()));
	}

	/**
	 * 회차 취소 환불이 끝난 예매를 반영한다. 남은 좌석을 모두 취소하고 예매를 전체 취소로 바꾼다. 상태 조건은 applyCancel 과 같고
	 * 회차 조건만 없다. 좌석 도메인의 상태(SOLD)는 바꾸지 않고 되돌릴 판매 좌석 번호만 돌려준다.
	 */
	@Transactional
	public List<Long> applyScheduleCancel(BookingCancelPlan plan, Long refundId, LocalDateTime now) {
		List<Long> scheduleSeatIds = cancelSeats(plan, refundId, now);
		if (bookingRepository.markCanceledBySchedule(plan.bookingId(), now) != 1) {
			throw new BusinessException(BookingExceptionCode.BOOKING_NOT_CANCELABLE);
		}
		return scheduleSeatIds;
	}

	/** 계획한 좌석을 취소하고 되돌릴 판매 좌석 번호를 돌려준다. 그 사이 취소된 좌석이 있으면 트랜잭션 전체를 되돌린다. */
	private List<Long> cancelSeats(BookingCancelPlan plan, Long refundId, LocalDateTime now) {
		for (BookingCancelPlan.Line line : plan.lines()) {
			if (bookingSeatRepository.cancel(line.bookingSeatId(), plan.bookingId(), line.cancelFee(), refundId, now) != 1) {
				throw new BusinessException(BookingExceptionCode.SEAT_NOT_CANCELABLE);
			}
		}
		return plan.lines().stream()
			.map(BookingCancelPlan.Line::scheduleSeatId)
			.filter(Objects::nonNull)
			.toList();
	}

	private static List<Long> refundIds(Booking booking) {
		return booking.getRefunds().stream().map(Refund::getId).toList();
	}

	static List<BookingSeat> activeSeats(Booking booking) {
		return booking.getBookingSeats().stream().filter(BookingSeat::isActive).toList();
	}

	/** 좌석들에 낸 돈 = 좌석 가격 + 예매 수수료. 취소 수수료를 떼지 않은 금액이다. */
	static int paidAmount(List<BookingSeat> seats) {
		return seats.stream().mapToInt(seat -> seat.getPrice() + seat.getBookingFee()).sum();
	}

	/** 요청한 좌석이 모두 이 예매의 활성 좌석이어야 한다. 하나라도 아니면(이미 취소됨, 다른 예매의 좌석) 전체를 거절한다. */
	private static List<BookingSeat> selectTargets(List<BookingSeat> activeSeats, List<Long> bookingSeatIds) {
		if (bookingSeatIds == null || bookingSeatIds.isEmpty()) {
			return activeSeats;
		}
		Set<Long> requested = new LinkedHashSet<>(bookingSeatIds);
		List<BookingSeat> targets = activeSeats.stream().filter(seat -> requested.contains(seat.getId())).toList();
		if (targets.size() != requested.size()) {
			throw new BusinessException(BookingExceptionCode.SEAT_NOT_CANCELABLE);
		}
		return targets;
	}

	/**
	 * 결제 대기(PENDING) 예매와 예매 좌석을 만든다. 호출한 쪽의 트랜잭션에 참여한다.
	 * 좌석 점유와 같은 트랜잭션에서 불러야 "점유는 됐는데 예매는 없는" 좌석이 생기지 않는다.
	 * 예매번호가 겹치거나 같은 좌석이 이미 활성 예매에 있으면 DB 의 UNIQUE 인덱스가 막는다.
	 */
	@Transactional
	public BookingResponse.Created create(BookingCreateCommand command) {
		int ticketAmount = command.seats().stream().mapToInt(BookingCreateCommand.SeatLine::price).sum();
		int bookingFeeAmount = command.bookingFee() * command.seats().size();

		Booking booking = bookingRepository.save(Booking.builder()
			.bookingNo(BookingNumbers.next(command.today()))
			.userId(command.userId())
			.scheduleId(command.scheduleId())
			.performanceId(command.performanceId())
			.businessId(command.businessId())
			.status(BookingStatus.PENDING)
			.receiveType(command.receiveMethod())
			.ordererName(command.ordererName())
			.ordererPhone(command.ordererPhone())
			.ordererEmail(command.ordererEmail())
			.ticketAmount(ticketAmount)
			.bookingFeeAmount(bookingFeeAmount)
			.totalAmount(ticketAmount + bookingFeeAmount)
			.cancelPolicySnapshot(objectMapper.writeValueAsString(command.cancelRules()))
			.expiresAt(command.expiresAt())
			.build());

		List<BookingSeat> seats = bookingSeatRepository.saveAll(command.seats().stream()
			.map(line -> BookingSeat.builder()
				.bookingId(booking.getId())
				.scheduleSeatId(line.scheduleSeatId())
				.zoneName(line.zoneName())
				.rowLabel(line.rowLabel())
				.seatNumber(line.seatNumber())
				.gradeName(line.gradeName())
				.price(line.price())
				.bookingFee(command.bookingFee())
				.active(true)
				.build())
			.toList());
		return BookingResponse.Created.from(booking, seats);
	}
}
