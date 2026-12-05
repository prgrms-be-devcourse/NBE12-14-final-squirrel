package com.squirrel.tickting.domain.booking.service;

import com.squirrel.tickting.domain.booking.dto.BookingCommand.CancelPlan;
import com.squirrel.tickting.domain.booking.infra.entity.Booking;
import com.squirrel.tickting.domain.booking.infra.entity.BookingSeat;
import com.squirrel.tickting.domain.booking.infra.repository.BookingRepository;
import com.squirrel.tickting.domain.booking.infra.repository.BookingSeatRepository;
import com.squirrel.tickting.domain.booking.type.BookingStatus;
import com.squirrel.tickting.domain.payment.infra.entity.Refund;
import com.squirrel.tickting.domain.payment.type.RefundReasonType;
import com.squirrel.tickting.domain.payment.type.RefundStatus;
import com.squirrel.tickting.domain.performance.infra.entity.PerformanceSchedule;
import com.squirrel.tickting.domain.performance.type.ScheduleStatus;
import com.squirrel.tickting.global.exception.BusinessException;
import com.squirrel.tickting.global.exception.code.BookingExceptionCode;
import java.time.LocalDateTime;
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

/**
 * 결제를 마친 예매를 취소하는 흐름. 예매자 취소, 관리자 취소, 회차 취소 환불, 회원 정지 때 보는 조회를 모았다.
 * 결제 전(생성·결제 연동·만료)은 {@link BookingService}가 맡는다.
 * 환불 행은 파사드가 계산(plan)과 반영(apply) 사이에 만들어서, 이 서비스는 환불 번호만 받는다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class BookingCancelService {

	private static final List<BookingStatus> PAID_STATUSES =
		List.of(BookingStatus.PAID, BookingStatus.PARTIAL_CANCELED);

	private final BookingRepository bookingRepository;
	private final BookingSeatRepository bookingSeatRepository;
	private final CancelPolicyCalculator cancelPolicyCalculator;

	// ---------- 예매자·관리자 취소 ----------

	/**
	 * 호출한 쪽의 트랜잭션과 예매 단위 락 안에서 불러야 계산과 반영 사이에 다른 취소가 끼어들지 않는다.
	 * 판정 순서: 없거나 남의 예매 404 → 결제 완료·일부 취소가 아님 409 → 취소된 회차 409 → 취소 불가 기간 400 → 취소할 수 없는 좌석 400
	 * @param bookingSeatIds 비어 있으면(null 포함) 남은 좌석 전부다
	 */
	@Transactional
	public CancelPlan planCancel(Long userId, Long bookingId, List<Long> bookingSeatIds, LocalDateTime now) {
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
		List<CancelPlan.Line> lines = targets.stream()
			.map(seat -> new CancelPlan.Line(seat.getId(), seat.getScheduleSeatId(),
				CancelPolicyCalculator.seatFee(seat.getPrice(), feeRate)))
			.toList();
		int cancelFeeTotal = lines.stream().mapToInt(CancelPlan.Line::cancelFee).sum();
		// 예매 수수료는 취소한 좌석 몫만 돌려준다. (좌석 1장당 붙는 수수료라서. 임시 정책)
		int refundAmount = paidAmount(targets) - cancelFeeTotal;
		return new CancelPlan(bookingId, feeRate, lines, cancelFeeTotal, refundAmount,
			targets.size() == activeSeats.size(), quote.freePostponement() != null);
	}

	/**
	 * 취소 규정과 상관없이 수수료 없이 남은 좌석을 모두 취소한다. 락 안에서 불러야 한다.
	 * 락을 기다리는 사이 바뀐 예매(직접 전체 취소, 발송, 공연 시작)는 실패가 아니라 건너뛴다. 회차가 그 사이 취소됐으면 스케줄러가 환불할 예매라 409 다.
	 * @return 환불할 것이 없으면 비어 있다
	 */
	@Transactional
	public Optional<CancelPlan> planAdminCancel(Long bookingId, LocalDateTime now) {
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
		List<CancelPlan.Line> lines = activeSeats.stream()
			.map(seat -> new CancelPlan.Line(seat.getId(), seat.getScheduleSeatId(), 0))
			.toList();
		return Optional.of(new CancelPlan(bookingId, 0, lines, 0, paidAmount(activeSeats), true, false));
	}

	/**
	 * 상태 조건이 있는 UPDATE 라서 그 사이 다른 요청이 먼저 취소했거나 회차가 취소됐으면 행 수가 모자라고, 예외로 트랜잭션 전체(환불 행 포함)를 되돌린다.
	 * 좌석 도메인 상태(SOLD)는 바꾸지 않고 되돌릴 판매 좌석 번호만 돌려준다. 끝난 회차의 좌석을 지워 번호가 없는 좌석은 빠진다
	 */
	@Transactional
	public List<Long> applyCancel(CancelPlan plan, Long refundId, LocalDateTime now) {
		List<Long> scheduleSeatIds = cancelSeats(plan, refundId, now);
		int changed = plan.fullyCanceled()
			? bookingRepository.markCanceled(plan.bookingId(), now)
			: bookingRepository.markPartiallyCanceled(plan.bookingId(), now);
		if (changed != 1) {
			throw new BusinessException(BookingExceptionCode.BOOKING_NOT_CANCELABLE);
		}
		return scheduleSeatIds;
	}

	// ---------- 회차 취소 환불 ----------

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

	public record ScheduleCancel(CancelPlan plan, Long refundId) {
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
		List<CancelPlan.Line> lines = activeSeats.stream()
			.map(seat -> new CancelPlan.Line(seat.getId(), seat.getScheduleSeatId(), 0))
			.toList();
		return Optional.of(new ScheduleCancel(
			new CancelPlan(bookingId, 0, lines, 0, done.getAmount(), true, false), done.getId()));
	}

	/** 상태 조건은 applyCancel 과 같고 회차 조건만 없다. 좌석 도메인 상태는 바꾸지 않는다. */
	@Transactional
	public List<Long> applyScheduleCancel(CancelPlan plan, Long refundId, LocalDateTime now) {
		List<Long> scheduleSeatIds = cancelSeats(plan, refundId, now);
		if (bookingRepository.markCanceledBySchedule(plan.bookingId(), now) != 1) {
			throw new BusinessException(BookingExceptionCode.BOOKING_NOT_CANCELABLE);
		}
		return scheduleSeatIds;
	}

	/** 그 사이 취소된 좌석이 있으면 트랜잭션 전체를 되돌린다. */
	private List<Long> cancelSeats(CancelPlan plan, Long refundId, LocalDateTime now) {
		for (CancelPlan.Line line : plan.lines()) {
			if (bookingSeatRepository.cancel(line.bookingSeatId(), plan.bookingId(), line.cancelFee(), refundId, now) != 1) {
				throw new BusinessException(BookingExceptionCode.SEAT_NOT_CANCELABLE);
			}
		}
		return plan.lines().stream()
			.map(CancelPlan.Line::scheduleSeatId)
			.filter(Objects::nonNull)
			.toList();
	}

	private static List<Long> refundIds(Booking booking) {
		return booking.getRefunds().stream().map(Refund::getId).toList();
	}

	// ---------- 회원 정지 때 보는 조회 ----------

	/** 회원 정지 직전의 결제 대기 예매(결제 제한 시각이 남은 것). 회원 정지를 막는 사유다. */
	@Transactional(readOnly = true)
	public List<Booking> findUnexpiredPending(Long userId, LocalDateTime now) {
		return bookingRepository.findUnexpiredPending(userId, now);
	}

	/** 회원 정지를 막는 예매. 취소된 회차의 환불을 스케줄러가 아직 반영하지 않은 것이다. */
	@Transactional(readOnly = true)
	public List<Booking> findScheduleCancelRefunding(Long userId) {
		return bookingRepository.findScheduleCancelRefunding(userId);
	}

	/** 회원 정지로 환불할 수 있는 예매와 이미 발송한 예매. 호출하는 쪽이 shippedAt 으로 나눈다. */
	@Transactional(readOnly = true)
	public List<Booking> findSuspendCandidates(Long userId, LocalDateTime now) {
		return bookingRepository.findSuspendCandidates(userId, now);
	}

	@Transactional(readOnly = true)
	public int activeSeatCount(Booking booking) {
		return activeSeats(booking).size();
	}

	/** 남은 좌석에 낸 돈(좌석 가격 + 예매 수수료). 회원 정지는 수수료 없이 이 금액을 모두 돌려준다. */
	@Transactional(readOnly = true)
	public int remainingPaidAmount(Booking booking) {
		return paidAmount(activeSeats(booking));
	}

	/** 회차 취소 환불의 진행 상태. 환불을 아직 만들지 않았으면 null 이다. */
	@Transactional(readOnly = true)
	public RefundStatus scheduleCancelRefundStatus(Booking booking) {
		return booking.getRefunds().stream()
			.filter(refund -> refund.getReasonType() == RefundReasonType.PERFORMANCE_CANCEL)
			.reduce((first, second) -> second)
			.map(Refund::getStatus)
			.orElse(null);
	}

	private Booking getById(Long bookingId) {
		return bookingRepository.findById(bookingId)
			.orElseThrow(() -> new IllegalStateException("예매가 없다. 예매 번호: " + bookingId));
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
}
