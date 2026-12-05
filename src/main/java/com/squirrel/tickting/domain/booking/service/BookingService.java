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

	/** 전체 취소·만료는 좌석을 돌려줬으므로 뺀다. */
	private static final List<BookingStatus> OCCUPYING_STATUSES =
		List.of(BookingStatus.PENDING, BookingStatus.PAID, BookingStatus.PARTIAL_CANCELED);
	private static final List<BookingStatus> PAID_STATUSES =
		List.of(BookingStatus.PAID, BookingStatus.PARTIAL_CANCELED);

	private final BookingRepository bookingRepository;
	private final BookingSeatRepository bookingSeatRepository;
	private final ObjectMapper objectMapper;
	private final CancelPolicyCalculator cancelPolicyCalculator;

	/** 분산락(사용자·공연) 안에서 불러야 동시에 들어온 두 요청이 같은 값을 보고 함께 통과하지 않는다. */
	@Transactional(readOnly = true)
	public long countActiveSeats(Long userId, Long performanceId) {
		return bookingSeatRepository.countActiveByUserAndPerformance(userId, performanceId);
	}

	/** 결제 제한 시각이 지났어도 만료 처리 전의 결제 대기 예매는 센다. (줄이지 못하는 쪽이 안전하다) */
	@Transactional(readOnly = true)
	public boolean existsOccupying(Long performanceId) {
		return bookingRepository.existsByPerformanceIdAndStatusIn(performanceId, OCCUPYING_STATUSES);
	}

	/** existsOccupying 과 달리 전체 취소도 센다. 취소한 예매의 내역에도 지금 일시가 보이기 때문이다. */
	@Transactional(readOnly = true)
	public boolean existsNotExpired(Long scheduleId) {
		return bookingRepository.existsByScheduleIdAndStatusNot(scheduleId, BookingStatus.EXPIRED);
	}

	@Transactional(readOnly = true)
	public long countRefundTargets(Collection<Long> scheduleIds) {
		return bookingRepository.countByScheduleIdInAndStatusIn(scheduleIds, PAID_STATUSES);
	}

	@Transactional(readOnly = true)
	public List<BookingRepository.PerformanceBookingCount> countByPerformance(Collection<Long> scheduleIds) {
		return bookingRepository.countByPerformance(scheduleIds);
	}

	/** 없거나 남의 예매면 같은 404 다. 제한 시각이 지난 예매는 스케줄러가 정리하기 전이라도 여기서 막는다. */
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
	 * 판매자가 취소·중지·연기한 회차에는 돈이 들어오면 안 된다. 중지와 연기가 겹치면 연기를 먼저 알린다. (연기 전에 만든 예매는 재개해도 결제할 수 없다)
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

	@Transactional(readOnly = true)
	public Optional<Booking> findMine(Long userId, Long bookingId) {
		return bookingRepository.findByIdAndUserId(bookingId, userId);
	}

	@Transactional(readOnly = true)
	public List<Long> findActiveScheduleSeatIds(Long bookingId) {
		return bookingSeatRepository.findActiveScheduleSeatIds(List.of(bookingId));
	}

	@Transactional
	public void extendExpiry(Booking booking, LocalDateTime expiresAt) {
		booking.extendExpiry(expiresAt);
	}

	/**
	 * PAID 로 못 바꾸면 토스에서는 결제됐는데 예매가 어긋난 것이다.
	 * 호출한 쪽의 트랜잭션을 되돌려 결제를 PROCESSING 으로 남기고 스케줄러가 확정하게 한다.
	 */
	@Transactional
	public Booking markPaid(Long bookingId, LocalDateTime now) {
		if (bookingRepository.markPaid(bookingId, now) != 1) {
			throw new IllegalStateException("결제 대기 예매가 아니어서 결제 완료로 바꾸지 못했다. 예매 번호: " + bookingId);
		}
		return bookingRepository.findById(bookingId).orElseThrow();
	}

	@Transactional
	public void applyReceiveInfo(Booking booking, ReceiveMethod receiveType, String recipientName,
		String recipientPhone, String recipientAddress) {
		booking.changeReceiveInfo(receiveType, recipientName, recipientPhone, recipientAddress);
	}

	@Transactional(readOnly = true)
	public long countSeats(Long bookingId) {
		return bookingSeatRepository.countByBookingId(bookingId);
	}

	/**
	 * 예매 행은 트랜잭션이 끝날 때까지 잠기고, 다른 서버는 잠긴 행을 건너뛴다.
	 * 좌석 도메인 상태(HELD)는 바꾸지 않고 되돌릴 판매 좌석 번호만 돌려줘서 파사드가 같은 트랜잭션에서 되돌린다.
	 * @param excludedBookingIds 결제 결과를 아직 모르는 예매는 만료하지 않는다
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

	@Transactional(readOnly = true)
	public Booking getById(Long bookingId) {
		return bookingRepository.findById(bookingId)
			.orElseThrow(() -> new IllegalStateException("예매가 없다. 예매 번호: " + bookingId));
	}

	/** 좌석 도메인 상태는 바꾸지 않고 되돌릴 판매 좌석 번호만 돌려준다. 결제 대기가 아니면 아무것도 하지 않는다. */
	@Transactional
	public List<Long> expire(Long bookingId, LocalDateTime now) {
		if (bookingRepository.markExpired(List.of(bookingId), now) == 0) {
			return List.of();
		}
		List<Long> scheduleSeatIds = bookingSeatRepository.findActiveScheduleSeatIds(List.of(bookingId));
		bookingSeatRepository.deactivateByBookingIds(List.of(bookingId));
		return scheduleSeatIds;
	}

	/** 만료(EXPIRED) 예매만 바꾼다. 좌석은 만료될 때 이미 풀려서 다시 건드리지 않는다. */
	@Transactional
	public void cancelExpired(Long bookingId, LocalDateTime now) {
		bookingRepository.markExpiredAsCanceled(bookingId, now);
	}

	/**
	 * 호출한 쪽의 트랜잭션과 예매 단위 락 안에서 불러야 계산과 반영 사이에 다른 취소가 끼어들지 않는다.
	 * 판정 순서: 없거나 남의 예매 404 → 결제 완료·일부 취소가 아님 409 → 취소된 회차 409 → 취소 불가 기간 400 → 취소할 수 없는 좌석 400
	 * @param bookingSeatIds 비어 있으면(null 포함) 남은 좌석 전부다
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
	 * 취소 규정과 상관없이 수수료 없이 남은 좌석을 모두 취소한다. 락 안에서 불러야 한다.
	 * 락을 기다리는 사이 바뀐 예매(직접 전체 취소, 발송, 공연 시작)는 실패가 아니라 건너뛴다. 회차가 그 사이 취소됐으면 스케줄러가 환불할 예매라 409 다.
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
	 * 상태 조건이 있는 UPDATE 라서 그 사이 다른 요청이 먼저 취소했거나 회차가 취소됐으면 행 수가 모자라고, 예외로 트랜잭션 전체(환불 행 포함)를 되돌린다.
	 * 좌석 도메인 상태(SOLD)는 바꾸지 않고 되돌릴 판매 좌석 번호만 돌려준다. 끝난 회차의 좌석을 지워 번호가 없는 좌석은 빠진다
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

	@Transactional(readOnly = true)
	public List<Long> findScheduleRefundTargets(Long scheduleId, long afterId, int limit) {
		return bookingRepository.findScheduleRefundTargetIds(scheduleId, afterId, Limit.of(limit));
	}

	public record ScheduleRefund(int amount, String reason) {
	}

	/**
	 * 예매 행을 잠근 뒤에 읽어야 한다. 먼저 읽으면 진행 중이던 직접 취소의 좌석까지 환불 금액에 들어간다.
	 * 일부 취소한 예매는 남은 좌석분만이고, 이전 부분 취소에서 뗀 수수료는 돌려주지 않는다.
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

	@Transactional(readOnly = true)
	public List<Long> findScheduleCancelApplyTargets(Long scheduleId, long afterId, int limit) {
		return bookingRepository.findScheduleCancelApplyTargetIds(scheduleId, afterId, Limit.of(limit));
	}

	public record ScheduleCancel(BookingCancelPlan plan, Long refundId) {
	}

	/**
	 * 환불 금액이 남은 좌석의 합과 달라도 남은 좌석은 모두 취소한다. 돈은 이미 나갔고 반영하지 않으면 결제 완료로 남기 때문이다. 대신 오류 로그를 남겨 사람이 확인한다.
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

	/** 상태 조건은 applyCancel 과 같고 회차 조건만 없다. 좌석 도메인 상태는 바꾸지 않는다. */
	@Transactional
	public List<Long> applyScheduleCancel(BookingCancelPlan plan, Long refundId, LocalDateTime now) {
		List<Long> scheduleSeatIds = cancelSeats(plan, refundId, now);
		if (bookingRepository.markCanceledBySchedule(plan.bookingId(), now) != 1) {
			throw new BusinessException(BookingExceptionCode.BOOKING_NOT_CANCELABLE);
		}
		return scheduleSeatIds;
	}

	/** 그 사이 취소된 좌석이 있으면 트랜잭션 전체를 되돌린다. */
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

	/** 취소 수수료를 떼지 않은 금액이다. */
	static int paidAmount(List<BookingSeat> seats) {
		return seats.stream().mapToInt(seat -> seat.getPrice() + seat.getBookingFee()).sum();
	}

	/** 하나라도 이 예매의 활성 좌석이 아니면(이미 취소됨, 다른 예매의 좌석) 전체를 거절한다. */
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

	/** 좌석 점유와 같은 트랜잭션에서 불러야 "점유는 됐는데 예매는 없는" 좌석이 생기지 않는다. 예매번호 중복·활성 좌석 중복은 DB UNIQUE 인덱스가 막는다. */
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
