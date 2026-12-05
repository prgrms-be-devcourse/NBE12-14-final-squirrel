package com.squirrel.tickting.domain.booking.facade;

import com.squirrel.tickting.domain.booking.dto.BookingCommand;
import com.squirrel.tickting.domain.booking.dto.BookingCommand.CancelPlan;
import com.squirrel.tickting.domain.booking.dto.BookingProperties;
import com.squirrel.tickting.domain.booking.dto.BookingRequest;
import com.squirrel.tickting.domain.booking.dto.BookingResponse;
import com.squirrel.tickting.domain.booking.service.BookingCancelService;
import com.squirrel.tickting.domain.booking.service.BookingService;
import com.squirrel.tickting.domain.booking.type.BookingStatus;
import com.squirrel.tickting.domain.booking.type.ReceiveMethod;
import com.squirrel.tickting.domain.payment.facade.PaymentReconcileProperties;
import com.squirrel.tickting.domain.payment.gateway.GatewayRejectedException;
import com.squirrel.tickting.domain.payment.gateway.GatewayUnavailableException;
import com.squirrel.tickting.domain.payment.gateway.PaymentGateway;
import com.squirrel.tickting.domain.payment.infra.entity.Payment;
import com.squirrel.tickting.domain.payment.infra.entity.Refund;
import com.squirrel.tickting.domain.payment.service.PaymentService;
import com.squirrel.tickting.domain.payment.service.RefundService;
import com.squirrel.tickting.domain.payment.type.RefundReasonType;
import com.squirrel.tickting.domain.payment.type.RefundStatus;
import com.squirrel.tickting.domain.performance.infra.entity.CancelPolicyRule;
import com.squirrel.tickting.domain.performance.infra.entity.Performance;
import com.squirrel.tickting.domain.performance.infra.entity.ScheduleSeat;
import com.squirrel.tickting.domain.performance.service.ScheduleSeatService;
import com.squirrel.tickting.domain.performance.service.ScheduleService;
import com.squirrel.tickting.domain.performance.service.ScheduleService.BookableSchedule;
import com.squirrel.tickting.domain.performance.type.ReceiveType;
import com.squirrel.tickting.domain.user.infra.entity.UserMember;
import com.squirrel.tickting.domain.user.service.UserMemberService;
import com.squirrel.tickting.domain.venue.infra.entity.VenueSeat;
import com.squirrel.tickting.global.exception.BusinessException;
import com.squirrel.tickting.global.exception.code.BookingExceptionCode;
import com.squirrel.tickting.global.exception.code.CommonExceptionCode;
import com.squirrel.tickting.global.exception.code.UserExceptionCode;
import com.squirrel.tickting.global.lock.DistributedLockExecutor;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 예매의 세 흐름(좌석 점유·예매 생성, 취소·환불, 결제하지 않고 떠난 좌석 정리)을 한 파사드에 모았다.
 * 공연·회원·결제 도메인에 쓰기가 걸리고, 락과 트랜잭션 경계를 직접 정해야 해서 서비스가 아니라 파사드가 맡는다.
 * 동시성은 Redis 분산락으로 막는다. (doc/part4-booking-area.md 4-7) 락을 먼저 잡고 그 안에서 트랜잭션을 열어 커밋한 뒤에 풀어야 해서 @Transactional 대신 TransactionTemplate 을 쓴다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
@EnableConfigurationProperties(BookingProperties.class)
public class BookingFacade {

	private final DistributedLockExecutor lockExecutor;
	private final TransactionTemplate transactionTemplate;
	private final BookingProperties properties;
	private final PaymentReconcileProperties reconcileProperties;
	private final ScheduleService scheduleService;
	private final ScheduleSeatService scheduleSeatService;
	private final UserMemberService userMemberService;
	private final BookingService bookingService;
	private final BookingCancelService bookingCancelService;
	private final PaymentService paymentService;
	private final RefundService refundService;
	private final PaymentGateway paymentGateway;

	// ==================== 좌석 점유·예매 생성 ====================

	/**
	 * 좌석을 점유하고 결제 대기 예매를 만든다. 요청한 좌석 중 하나라도 잡지 못하면 아무것도 잡지 않고 전체를 거절한다.
	 * 락 이름에 공연 번호가 필요해서 회차·공연은 락 밖에서 먼저 읽는다. 판매 중이 아닌 회차나 한도를 넘는 요청은 락을 잡기 전에 여기서 걸러 락 경쟁을 줄이고, 이 값은 락 안에서 다시 읽는다. 락을 기다리는 사이에 바뀔 수 있어서 락 밖의 판단은 믿지 않는다.
	 */
	public BookingResponse.Created createBooking(Long userId, Long scheduleId, BookingRequest.Create request) {
		Set<Long> seatIds = new LinkedHashSet<>(request.seatIds());
		if (seatIds.size() != request.seatIds().size()) {
			throw new BusinessException(CommonExceptionCode.INVALID_INPUT);
		}

		BookableSchedule preview = scheduleService.getBookable(scheduleId, LocalDateTime.now());
		if (seatIds.size() > preview.performance().getMaxPerPerson()) {
			throw new BusinessException(BookingExceptionCode.MAX_PER_PERSON_EXCEEDED);
		}

		// 주문자 이름·연락처는 사람마다 따로 읽는 값이라 경쟁하지 않는다. 락 안에서 읽으면 그만큼 락을 오래 쥐므로 밖에서 읽는다.
		UserMember user = userMemberService.getMe(userId);
		// 정지하면 세션을 끊지만 그 직전에 받은 요청과 끊지 못한 경우를 여기서 막는다. 결제 쪽은 점유를 막으면 새로 생기지 않아 두지 않는다.
		if (!user.isActive()) {
			throw new BusinessException(UserExceptionCode.USER_SUSPENDED);
		}

		List<String> lockNames = new ArrayList<>();
		seatIds.forEach(seatId -> lockNames.add("seat:" + seatId));
		lockNames.add("user-performance:" + userId + ":" + preview.performanceId());

		return lockExecutor.execute(lockNames, properties.lockWait(),
			() -> transactionTemplate.execute(status -> hold(userId, scheduleId, seatIds, preview.cancelRules(), user)));
	}

	/**
	 * 락을 잡은 상태에서 한 트랜잭션으로 실행한다. 하나라도 실패하면 점유와 예매 생성이 모두 되돌려진다. 락을 쥔 시간이 곧 같은 좌석을 두고 기다리는 요청의 대기 시간이라서 락 안의 DB 왕복을 줄이는 순서로 짰다. (doc/load-test-plan 19장)
	 * - 점유 UPDATE 를 가장 먼저 한다. 인기 좌석에서는 대부분의 요청이 이미 점유된 좌석에 부딪혀 실패하는데, 확인을 먼저 하면 실패까지 왕복이 몇 번 더 든다. 아래 확인에서 걸리면 예외로 점유도 함께 되돌려져 결과는 같다. 단, 둘 다 어긋난 드문 경우의 오류 코드는 점유 쪽이 먼저 나온다.
	 * - 회차는 판매 중인지만 다시 확인한다. 취소 규정은 락 밖에서 읽은 값을 쓴다.
	 */
	private BookingResponse.Created hold(Long userId, Long scheduleId, Set<Long> seatIds,
		List<CancelPolicyRule> cancelRules, UserMember user) {
		LocalDateTime now = LocalDateTime.now();
		LocalDateTime expiresAt = now.plus(properties.holdDuration());
		List<ScheduleSeat> held = scheduleSeatService.holdSeats(scheduleId, seatIds, userId, now, expiresAt);

		Performance performance = scheduleService.checkBookable(scheduleId, now);
		long owned = bookingService.countActiveSeats(userId, performance.getId());
		if (owned + seatIds.size() > performance.getMaxPerPerson()) {
			throw new BusinessException(BookingExceptionCode.MAX_PER_PERSON_EXCEEDED);
		}

		// 응답의 좌석 순서는 요청한 순서를 따른다. (좌석은 최대 몇 장이라 목록에서 순서를 찾아도 부담이 없다)
		List<Long> requestedOrder = List.copyOf(seatIds);
		List<BookingCommand.Create.SeatLine> lines = held.stream()
			.sorted(Comparator.comparingInt(seat -> requestedOrder.indexOf(seat.getId())))
			.map(BookingFacade::toLine)
			.toList();

		return bookingService.create(new BookingCommand.Create(
			userId,
			scheduleId,
			performance.getId(),
			performance.getBusinessId(),
			defaultReceiveMethod(performance.getReceiveType()),
			user.getName(),
			user.getPhone(),
			user.getEmail(),
			performance.getBookingFee() == null ? 0 : performance.getBookingFee(),
			lines,
			cancelRules.stream()
				.map(rule -> new BookingCommand.Create.CancelRule(
					rule.getDaysFrom(), rule.getDaysTo(), rule.getFeeRate(), rule.isCancelable()))
				.toList(),
			now.toLocalDate(),
			expiresAt));
	}

	/** 예매에는 점유한 좌석의 구역·열·번호와 등급을 문자열로 복사해 둔다. (공연장·등급이 나중에 바뀌어도 예매 당시 그대로 보이게) 등급은 코드를 그대로 저장하고 화면 이름은 프론트가 정한다. */
	private static BookingCommand.Create.SeatLine toLine(ScheduleSeat seat) {
		VenueSeat venueSeat = seat.getVenueSeat();
		return new BookingCommand.Create.SeatLine(seat.getId(), venueSeat.getZone().getName(), venueSeat.getRowLabel(),
			venueSeat.getSeatNumber(), seat.getGrade().getName().name(), seat.getPrice());
	}

	/** 점유할 때는 수령 방법을 정하지 않아서 기본값을 넣고, 결제 준비 때 확정한다. 배송만 되는 공연이 아니면 현장 수령이다. */
	private static ReceiveMethod defaultReceiveMethod(ReceiveType allowed) {
		return allowed == ReceiveType.DELIVERY ? ReceiveMethod.DELIVERY : ReceiveMethod.ONSITE;
	}

	// ==================== 예매 취소·환불 ====================

	/**
	 * 예매 취소(전체·일부)와 환불. 예매·결제·공연(판매 좌석) 세 도메인에 쓰기가 걸린다. (doc/part4-booking-area.md "③ 일부 좌석 취소")
	 * 세 단계로 나뉘고 토스를 부르는 두 번째만 DB 트랜잭션과 락 밖이다.
	 * 1. 취소(예매 락 + 트랜잭션): 수수료 계산, 환불 행(PROCESSING) 생성, 좌석 취소, 판매 좌석 되돌리기, 예매·결제 상태 변경. 커밋하면 좌석 취소는 끝난 것이다.
	 * 2. 환불(트랜잭션 밖): 토스에 요청한다. 응답이 느려도 연결과 락을 붙잡지 않는다.
	 * 3. 반영(트랜잭션): 환불을 DONE 또는 FAILED 로 기록한다.
	 * 환불 행을 토스 요청 전에 PROCESSING 으로 커밋하는 이유: 요청 도중 서버가 죽어도 보내다 만 환불이 남아서, 재시도가 같은 멱등키로 이어서 처리한다.
	 * 같은 예매의 취소는 예매 단위 분산락(booking:{id})으로 하나씩 처리하고, 결제 승인과 같은 락이라 승인과도 겹치지 않는다. 락이 뚫려도 좌석 취소·예매 상태 UPDATE 의 상태 조건이 같은 좌석의 이중 환불을 막는다.
	 *
	 * @param request 본문 없이 오면 null 이고, 전체 취소로 본다
	 */
	public BookingResponse.Canceled cancel(Long userId, Long bookingId, BookingRequest.Cancel request) {
		List<Long> bookingSeatIds = request == null ? null : request.bookingSeatIds();
		Canceled canceled = lockExecutor.execute(List.of(bookingLock(bookingId)), properties.lockWait(),
			() -> transactionTemplate.execute(status -> cancelInTransaction(userId, bookingId, bookingSeatIds)));

		RefundStatus refundStatus = refund(canceled);

		CancelPlan plan = canceled.plan();
		return new BookingResponse.Canceled(
			bookingId,
			plan.fullyCanceled() ? BookingStatus.CANCELED : BookingStatus.PARTIAL_CANCELED,
			plan.bookingSeatIds(),
			plan.cancelFeeTotal(),
			new BookingResponse.RefundResult(canceled.refundId(), plan.refundAmount(), refundStatus));
	}

	/** 회원 정지로 환불한 결과. 좌석 수는 이 환불로 취소한 좌석 수다. */
	public record AdminRefund(Long refundId, int amount, int seatCount, RefundStatus status) {
	}

	/**
	 * 회차 취소가 아니라 회원 정지로 예매 하나를 전액 환불한다. 수수료 없이 남은 좌석을 모두 취소하고 단계는 cancel 과 같다. 락을 못 잡거나 회차가 그 사이 취소됐으면 BusinessException 이다.
	 * @return 환불할 것이 없으면 비어 있다. 토스 환불이 실패해도 좌석 취소는 끝난 것이라 상태가 FAILED 인 값이 돌아온다
	 */
	public Optional<AdminRefund> cancelByAdmin(Long bookingId) {
		Optional<Canceled> canceled = lockExecutor.execute(List.of(bookingLock(bookingId)), properties.lockWait(),
			() -> transactionTemplate.execute(status -> cancelByAdminInTransaction(bookingId)));
		return canceled.map(value -> new AdminRefund(value.refundId(), value.plan().refundAmount(),
			value.plan().lines().size(), refund(value)));
	}

	private Optional<Canceled> cancelByAdminInTransaction(Long bookingId) {
		LocalDateTime now = LocalDateTime.now();
		return bookingCancelService.planAdminCancel(bookingId, now)
			.map(plan -> applyCancel(plan, RefundReasonType.ADMIN, now));
	}

	/** processCanceledSchedules 한 번의 결과. 만든 환불 수, 취소로 바꾼 예매 수, 완료로 표시한 회차 수 */
	public record ScheduleRefundRun(int requested, int applied, int completed) {
	}

	/**
	 * 판매자·관리자가 취소한 회차의 예매를 스케줄러가 처리한다. (doc/part5-operations-area.md 5-2 ④) 이 경로는 순서가 반대라 환불에 성공한 뒤에 예매를 취소한다. (화면의 "결제 완료·취소"가 돈의 상태와 맞게) 토스 전송은 환불 스케줄러(RefundRetryFacade)가 맡는다.
	 * 취소 회차의 예매에 환불(REQUESTED)을 만들고, 완료된 환불을 예매에 반영하고, 남은 것이 없는 회차를 완료로 표시한다. 주기 작업 스레드를 오래 잡지 않게 만들기와 반영은 각각 maxPerStep 건까지만 하고 나머지는 다음 실행으로 넘긴다.
	 */
	public ScheduleRefundRun processCanceledSchedules(LocalDateTime now, int maxPerStep) {
		List<Long> scheduleIds = scheduleService.findRefundPendingIds();
		int requested = forEachBooking(scheduleIds, maxPerStep, bookingCancelService::findScheduleRefundTargets,
			bookingId -> requestScheduleRefund(bookingId, now), "회차 취소 환불을 만들지 못했다");
		int applied = forEachBooking(scheduleIds, maxPerStep, bookingCancelService::findScheduleCancelApplyTargets,
			bookingId -> applyScheduleCancel(bookingId, now), "끝난 회차 취소 환불을 예매에 반영하지 못했다");
		int completed = 0;
		for (Long scheduleId : scheduleIds) {
			if (scheduleService.markRefundsCompleted(scheduleId, now)) {
				completed++;
			}
		}
		return new ScheduleRefundRun(requested, applied, completed);
	}

	@FunctionalInterface
	private interface TargetFinder {
		List<Long> find(Long scheduleId, long afterId, int limit);
	}

	/**
	 * 회차마다 대상 예매를 번호 순으로 처리한다. 예매 하나가 락 하나·트랜잭션 하나라 하나가 실패해도 나머지는 이어 간다.
	 * 실패하거나 락을 못 잡은 예매는 상한에 세지 않는다. 세면 계속 실패하는 예매가 앞자리를 차지해 뒤의 예매가 영영 처리되지 않는다. 그 예매는 다음 실행에서 다시 시도한다.
	 * 예매 락은 기다리지 않는다. 취소 회차는 결제·직접 취소가 막혀 겹치는 일이 드물고, 겹치면 대부분 같은 작업을 하는 다른 서버다.
	 * shortcut: 실패하는 예매가 많으면 한 번의 시도 수가 상한을 넘는다. 그런 일이 생기면 시도 수의 상한과 이어 읽을 위치를 둔다.
	 * @return 처리한 예매 수
	 */
	private int forEachBooking(List<Long> scheduleIds, int max, TargetFinder finder, Predicate<Long> process,
		String failMessage) {
		int processed = 0;
		for (Long scheduleId : scheduleIds) {
			long afterId = 0;
			while (processed < max) {
				List<Long> bookingIds = finder.find(scheduleId, afterId, max - processed);
				if (bookingIds.isEmpty()) {
					break;
				}
				for (Long bookingId : bookingIds) {
					afterId = bookingId;
					try {
						if (lockExecutor.execute(List.of(bookingLock(bookingId)), Duration.ZERO,
							() -> transactionTemplate.execute(status -> process.test(bookingId)))) {
							processed++;
						}
					} catch (BusinessException e) {
						if (e.getExceptionCode() != CommonExceptionCode.LOCK_ACQUISITION_FAILED) {
							log.error("{}. 예매 번호: {}", failMessage, bookingId, e);
						}
					} catch (RuntimeException e) {
						log.error("{}. 예매 번호: {}", failMessage, bookingId, e);
					}
				}
			}
		}
		return processed;
	}

	/** 환불을 만들었으면 true. 호출한 쪽의 트랜잭션과 예매 단위 락 안에서 부른다. */
	private boolean requestScheduleRefund(Long bookingId, LocalDateTime now) {
		Optional<BookingCancelService.ScheduleRefund> target = bookingCancelService.prepareScheduleRefund(bookingId, now);
		target.ifPresent(refund -> refundService.request(paymentService.getRefundable(bookingId), bookingId,
			refund.amount(), RefundReasonType.PERFORMANCE_CANCEL, refund.reason(), now));
		return target.isPresent();
	}

	/**
	 * 끝난 환불을 예매에 반영했으면 true. 결제 상태 변경을 좌석 취소보다 먼저 하는 이유는 cancelInTransaction 과 같다.
	 * 실패하면 환불 번호를 붙여 다시 던진다. 돈은 돌려줬는데 예매가 결제 완료로 남은 건이라, 로그의 예매 번호·환불 번호로 찾아야 한다.
	 */
	private boolean applyScheduleCancel(Long bookingId, LocalDateTime now) {
		Optional<BookingCancelService.ScheduleCancel> target = bookingCancelService.planScheduleCancel(bookingId);
		target.ifPresent(cancel -> {
			try {
				paymentService.applyCancel(paymentService.getRefundable(bookingId), true);
				List<Long> scheduleSeatIds = bookingCancelService.applyScheduleCancel(cancel.plan(), cancel.refundId(), now);
				scheduleSeatService.releaseSold(scheduleSeatIds, now);
			} catch (RuntimeException e) {
				throw new IllegalStateException("회차 취소 반영에 실패했다. 환불 번호: " + cancel.refundId(), e);
			}
		});
		return target.isPresent();
	}

	/** 1단계에서 정한 값. 토스에는 이 값만 보낸다. */
	private record Canceled(CancelPlan plan, Long refundId, String paymentKey, String idempotencyKey,
							RefundReasonType reasonType) {
	}

	/**
	 * 결제 상태 변경과 환불 행 저장을 좌석 취소보다 먼저 한다. 좌석 취소·예매 상태는 일괄 UPDATE 라서 영속성 컨텍스트를 비우는데,
	 * 그 뒤에 엔티티를 고치면 저장되지 않기 때문이다. (일괄 UPDATE 가 비우기 전에 먼저 flush 한다)
	 */
	private Canceled cancelInTransaction(Long userId, Long bookingId, List<Long> bookingSeatIds) {
		LocalDateTime now = LocalDateTime.now();
		CancelPlan plan = bookingCancelService.planCancel(userId, bookingId, bookingSeatIds, now);
		return applyCancel(plan, reasonType(plan), now);
	}

	private Canceled applyCancel(CancelPlan plan, RefundReasonType reasonType, LocalDateTime now) {
		Long bookingId = plan.bookingId();
		Payment payment = paymentService.getRefundable(bookingId);
		Refund refund = refundService.start(payment, bookingId, plan.refundAmount(), reasonType, now);
		paymentService.applyCancel(payment, plan.fullyCanceled());

		List<Long> scheduleSeatIds = bookingCancelService.applyCancel(plan, refund.getId(), now);
		scheduleSeatService.releaseSold(scheduleSeatIds, now);
		return new Canceled(plan, refund.getId(), payment.getPaymentKey(), refund.getIdempotencyKey(), reasonType);
	}

	/**
	 * 토스에 환불을 요청하고 결과를 기록한다. 거절이든 결과를 모르든 FAILED 로 남기고 예외를 던지지 않는다. 좌석 취소는 이미 커밋돼서 실패로 답하면 실제 상태와 다른 결과를 보게 된다. 실패한 환불은 같은 멱등키로 다시 보낸다.
	 * 돌려줄 금액이 0원이면(수수료 100% 규정) 토스를 부르지 않고 바로 완료로 기록한다. (토스는 0원 취소를 받지 않는다)
	 */
	private RefundStatus refund(Canceled canceled) {
		CancelPlan plan = canceled.plan();
		String failReason = null;
		if (plan.refundAmount() > 0) {
			try {
				paymentGateway.cancel(canceled.paymentKey(), plan.refundAmount(),
					canceled.reasonType().getGatewayReason(), canceled.idempotencyKey());
			} catch (GatewayRejectedException e) {
				failReason = e.getCode() + ": " + e.getMessage();
			} catch (GatewayUnavailableException e) {
				failReason = "환불 결과를 알 수 없음: " + e.getMessage();
			}
		}
		if (failReason != null) {
			log.warn("토스 환불에 실패해 재시도 대상으로 남긴다. 환불 번호: {}", canceled.refundId());
		}

		String reason = failReason;
		try {
			Refund refund = transactionTemplate.execute(status -> reason == null
				? refundService.complete(canceled.refundId(), LocalDateTime.now())
				: refundService.fail(canceled.refundId(), reason));
			return refund.getStatus();
		} catch (RuntimeException e) {
			// 결과 기록에 실패했다. 환불은 요청 중(PROCESSING)으로 남고, 재시도가 같은 멱등키로 확정한다.
			log.error("토스 환불 결과를 기록하지 못했다. 환불 번호: {}", canceled.refundId(), e);
			return RefundStatus.PROCESSING;
		}
	}

	/** 재시도(RefundSender)가 저장한 사유를 그대로 보내므로, 처음 요청도 저장하는 사유와 같아야 한다. */
	private static RefundReasonType reasonType(CancelPlan plan) {
		return plan.postponed() ? RefundReasonType.POSTPONE_CANCEL : RefundReasonType.USER_CANCEL;
	}

	private static String bookingLock(Long bookingId) {
		return "booking:" + bookingId;
	}

	// ==================== 결제하지 않고 떠난 좌석 정리 ====================

	/**
	 * 만료된 예매가 더 없을 때까지 batchSize 건씩 나눠 처리한다. 배치마다 트랜잭션을 따로 열어서 한 번에 몰아 하면 길어지는 잠금을 줄이고, 중간에 실패해도 앞 배치의 처리는 남는다.
	 * 예매를 만료 처리하는 것과 좌석을 되돌리는 것은 반드시 한 트랜잭션에서 함께 일어나야 한다. 좌석만 먼저 풀리면 낡은 예매 좌석이 활성으로 남아, 그 좌석을 새로 점유한 요청이 UNIQUE 인덱스(uq_booking_seat_active)와 부딪힌다. 그래서 좌석의 held_until 이 아니라 만료된 예매를 기준으로 그 예매의 좌석만 되돌린다.
	 * 승인 중(PROCESSING) 결제가 있는 예매는 제한 시각이 지나도 만료하지 않고 보정 작업이 결제 결과를 확인할 때까지 둔다. 승인 응답을 잃은 결제는 승인 시작 뒤 수 분이 지나야 보정 작업이 토스에 조회하는데 점유는 그보다 먼저 끝나서(승인 시작 뒤 2분 연장), 그 사이 만료하면 토스에서 결제됐어도 좌석이 풀려 사용자가 돈을 돌려받고 좌석을 잃는다. 보정 작업이 결제됨으로 확인하면 예매를 확정하고, 결제 안 됨으로 확인하면 만료시켜 좌석을 푼다.
	 * 다만 보정 작업이 포기하는 시간(giveUpAfter)이 지나도 승인 중이면(조회가 계속 실패하는 경우) 기다리지 않고 만료한다. 그래야 조회가 고쳐지지 않아도 좌석이 영원히 묶이지 않고, 그 뒤에 결제가 확인되면 보정 작업이 자동 환불한다.
	 * 기다릴 예매 목록은 배치를 돌기 전에 한 번 읽는다. 그 뒤에 승인을 시작한 결제의 예매는 지금(now) 기준으로 제한 시각이 지나지 않았으므로(승인 시작이 제한 시각 전인지 확인하고 점유를 늘린다) 만료하는 일은 없다.
	 * 분산락(Redis)은 쓰지 않는다. 여러 서버가 같은 예매를 두 번 처리하는 일은 DB 의 SKIP LOCKED 가 막는다.
	 *
	 * @return 되돌린 좌석 수
	 */
	public int expireOverdue(LocalDateTime now, int batchSize) {
		List<Long> awaitingReconcile = paymentService.findProcessingBookingIds(now.minus(reconcileProperties.giveUpAfter()));
		int released = 0;
		while (true) {
			List<Long> processed = transactionTemplate.execute(status -> {
				List<Long> scheduleSeatIds = bookingService.expireOverdue(now, batchSize, awaitingReconcile);
				int count = scheduleSeatService.releaseHeld(scheduleSeatIds, now);
				if (count != scheduleSeatIds.size()) {
					// 예매는 결제 대기인데 좌석이 점유 상태가 아니다. 두 테이블이 어긋난 것이라 원인을 찾아야 한다.
					log.warn("만료된 예매의 좌석 {}개 중 {}개만 점유 상태였다.", scheduleSeatIds.size(), count);
				}
				return scheduleSeatIds;
			});
			if (processed == null || processed.isEmpty()) {
				return released;
			}
			released += processed.size();
		}
	}
}
