package com.squirrel.tickting.domain.booking.facade;

import com.squirrel.tickting.domain.booking.dto.BookingRequest;
import com.squirrel.tickting.domain.booking.dto.BookingResponse;
import com.squirrel.tickting.domain.booking.service.BookingCancelPlan;
import com.squirrel.tickting.domain.booking.service.BookingService;
import com.squirrel.tickting.domain.booking.type.BookingStatus;
import com.squirrel.tickting.domain.payment.gateway.GatewayRejectedException;
import com.squirrel.tickting.domain.payment.gateway.GatewayUnavailableException;
import com.squirrel.tickting.domain.payment.gateway.PaymentGateway;
import com.squirrel.tickting.domain.payment.infra.entity.Payment;
import com.squirrel.tickting.domain.payment.infra.entity.Refund;
import com.squirrel.tickting.domain.payment.service.PaymentService;
import com.squirrel.tickting.domain.payment.service.RefundService;
import com.squirrel.tickting.domain.payment.type.RefundReasonType;
import com.squirrel.tickting.domain.payment.type.RefundStatus;
import com.squirrel.tickting.domain.performance.service.ScheduleSeatService;
import com.squirrel.tickting.domain.performance.service.ScheduleService;
import com.squirrel.tickting.global.exception.BusinessException;
import com.squirrel.tickting.global.exception.code.CommonExceptionCode;
import com.squirrel.tickting.global.lock.DistributedLockExecutor;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.function.Predicate;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 예매 취소(전체·일부)와 환불. 예매(좌석 취소·상태), 결제(결제 상태·환불), 공연(판매 좌석 되돌리기) 세 도메인에 쓰기가 걸려서
 * 서비스끼리 부르지 않고 이 파사드가 엮는다. (doc/part4-booking-area.md "③ 일부 좌석 취소")
 *
 * 세 단계로 나뉘고, 토스를 부르는 두 번째 단계만 DB 트랜잭션과 락 밖이다.
 *   1. 취소 (예매 락 + 트랜잭션): 수수료를 계산하고, 환불 행(PROCESSING)을 만들고, 좌석을 취소하고, 판매 좌석을 되돌리고,
 *      예매·결제 상태를 바꾼다. 여기서 커밋하면 좌석 취소는 끝난 것이다.
 *   2. 환불 (트랜잭션 밖): 토스에 환불을 요청한다. 응답이 느려도 DB 연결과 락을 붙잡지 않는다.
 *   3. 반영 (트랜잭션): 환불을 완료(DONE) 또는 실패(FAILED)로 기록한다.
 *
 * 환불 행을 토스 요청 전에 PROCESSING 으로 커밋해 두는 이유: 토스를 부르는 도중 서버가 죽어도 보내다 만 환불이 DB 에 남아서,
 * 재시도가 같은 멱등키로 이어서 처리할 수 있다. 같은 멱등키의 재요청은 토스가 두 번 돌려주지 않는다.
 *
 * 같은 예매의 취소는 예매 단위 분산락(booking:{id})으로 하나씩 처리한다. 결제 승인과 같은 락이라 승인과도 겹치지 않는다.
 * 락이 뚫려도 좌석 취소·예매 상태 UPDATE 의 상태 조건이 마지막으로 막아 같은 좌석이 두 번 환불되지 않는다.
 *
 * 판매자·관리자가 취소한 회차의 예매는 예매자가 아니라 스케줄러가 이 파사드로 처리한다. (processCanceledSchedules,
 * doc/part5-operations-area.md 5-2 ④) 순서가 반대라 환불에 성공한 뒤에 예매를 취소한다. (화면의 "결제 완료·취소"가 돈의 상태와
 * 맞게) 토스에 보내는 일은 환불 스케줄러(RefundRetryFacade)가 맡고 여기서는 부르지 않는다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class BookingCancelFacade {

	private final DistributedLockExecutor lockExecutor;
	private final TransactionTemplate transactionTemplate;
	private final BookingProperties properties;
	private final BookingService bookingService;
	private final PaymentService paymentService;
	private final RefundService refundService;
	private final ScheduleSeatService scheduleSeatService;
	private final ScheduleService scheduleService;
	private final PaymentGateway paymentGateway;

	/** @param request 본문 없이 오면 null 이고, 전체 취소로 본다 */
	public BookingResponse.Canceled cancel(Long userId, Long bookingId, BookingRequest.Cancel request) {
		List<Long> bookingSeatIds = request == null ? null : request.bookingSeatIds();
		Canceled canceled = lockExecutor.execute(List.of(bookingLock(bookingId)), properties.lockWait(),
			() -> transactionTemplate.execute(status -> cancelInTransaction(userId, bookingId, bookingSeatIds)));

		RefundStatus refundStatus = refund(canceled);

		BookingCancelPlan plan = canceled.plan();
		return new BookingResponse.Canceled(
			bookingId,
			plan.fullyCanceled() ? BookingStatus.CANCELED : BookingStatus.PARTIAL_CANCELED,
			plan.bookingSeatIds(),
			plan.cancelFeeTotal(),
			new BookingResponse.Refund(canceled.refundId(), plan.refundAmount(), refundStatus));
	}

	/** 회원 정지로 환불한 결과. 좌석 수는 이 환불로 취소한 좌석 수다. */
	public record AdminRefund(Long refundId, int amount, int seatCount, RefundStatus status) {
	}

	/**
	 * 회원 정지로 예매 하나를 전액 환불한다. 취소 규정과 상관없이 수수료가 없고 남은 좌석을 모두 취소한다. 단계는 cancel 과 같다.
	 * 락을 못 잡거나 회차가 그 사이 취소됐으면 BusinessException 이고, 그 예매는 아무것도 바뀌지 않는다.
	 *
	 * @return 환불할 것이 없으면(그 사이 전체 취소·발송·공연 시작) 비어 있다. 토스 환불이 실패해도 좌석 취소는 끝난 것이라 상태가 FAILED 인 값이 돌아온다
	 */
	public Optional<AdminRefund> cancelByAdmin(Long bookingId) {
		Optional<Canceled> canceled = lockExecutor.execute(List.of(bookingLock(bookingId)), properties.lockWait(),
			() -> transactionTemplate.execute(status -> cancelByAdminInTransaction(bookingId)));
		return canceled.map(value -> new AdminRefund(value.refundId(), value.plan().refundAmount(),
			value.plan().lines().size(), refund(value)));
	}

	private Optional<Canceled> cancelByAdminInTransaction(Long bookingId) {
		LocalDateTime now = LocalDateTime.now();
		return bookingService.planAdminCancel(bookingId, now)
			.map(plan -> applyCancel(plan, RefundReasonType.ADMIN, now));
	}

	/** processCanceledSchedules 한 번의 결과. 만든 환불 수, 취소로 바꾼 예매 수, 완료로 표시한 회차 수 */
	public record ScheduleRefundRun(int requested, int applied, int completed) {
	}

	/**
	 * 취소 회차의 예매에 환불(REQUESTED)을 만들고, 완료된 환불을 예매에 반영하고, 남은 것이 없는 회차를 완료로 표시한다.
	 * 한 번에 끝까지 처리하면 주기 작업 스레드를 오래 잡아 만료 점유 정리·결제 보정이 늦어져서, 만들기와 반영은 각각
	 * maxPerStep 건까지만 하고 남은 것은 다음 실행으로 넘긴다.
	 */
	public ScheduleRefundRun processCanceledSchedules(LocalDateTime now, int maxPerStep) {
		List<Long> scheduleIds = scheduleService.findRefundPendingIds();
		int requested = forEachBooking(scheduleIds, maxPerStep, bookingService::findScheduleRefundTargets,
			bookingId -> requestScheduleRefund(bookingId, now), "회차 취소 환불을 만들지 못했다");
		int applied = forEachBooking(scheduleIds, maxPerStep, bookingService::findScheduleCancelApplyTargets,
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
	 * 실패하거나 락을 못 잡은 예매는 상한에 세지 않는다. 세면 계속 실패하는 예매가 앞자리를 차지해 뒤의 예매가 영영 처리되지 않는다.
	 * 그 예매는 대상에 남아 다음 실행에서 다시 시도한다. 예매 락은 기다리지 않는다. 취소 회차는 결제·직접 취소가 막혀 겹치는 일이
	 * 드물고, 겹치는 것은 대부분 같은 작업을 하는 다른 서버다.
	 * shortcut: 실패하는 예매가 많으면 한 번의 시도 수가 상한을 넘는다. 그런 일이 생기면 시도 수의 상한과 이어 읽을 위치를 둔다.
	 *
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
		Optional<BookingService.ScheduleRefund> target = bookingService.prepareScheduleRefund(bookingId, now);
		target.ifPresent(refund -> refundService.request(paymentService.getRefundable(bookingId), bookingId,
			refund.amount(), RefundReasonType.PERFORMANCE_CANCEL, refund.reason(), now));
		return target.isPresent();
	}

	/**
	 * 끝난 환불을 예매에 반영했으면 true. 결제 상태 변경을 좌석 취소(일괄 UPDATE)보다 먼저 하는 이유는 cancelInTransaction 과 같다.
	 * 실패하면 환불 번호를 붙여 다시 던진다. 돈은 돌려줬는데 예매가 결제 완료로 남은 건이고 관리자 환불 목록에는 완료로만 보여서,
	 * 로그의 예매 번호·환불 번호로 찾아야 한다.
	 */
	private boolean applyScheduleCancel(Long bookingId, LocalDateTime now) {
		Optional<BookingService.ScheduleCancel> target = bookingService.planScheduleCancel(bookingId);
		target.ifPresent(cancel -> {
			try {
				paymentService.applyCancel(paymentService.getRefundable(bookingId), true);
				List<Long> scheduleSeatIds = bookingService.applyScheduleCancel(cancel.plan(), cancel.refundId(), now);
				scheduleSeatService.releaseSold(scheduleSeatIds, now);
			} catch (RuntimeException e) {
				throw new IllegalStateException("회차 취소 반영에 실패했다. 환불 번호: " + cancel.refundId(), e);
			}
		});
		return target.isPresent();
	}

	/** 1단계에서 정한 값. 토스에는 이 값만 보낸다. */
	private record Canceled(BookingCancelPlan plan, Long refundId, String paymentKey, String idempotencyKey,
							RefundReasonType reasonType) {
	}

	/**
	 * 결제 상태 변경과 환불 행 저장을 좌석 취소보다 먼저 한다. 좌석 취소·예매 상태는 일괄 UPDATE 라서 영속성 컨텍스트를 비우는데,
	 * 그 뒤에 엔티티를 고치면 저장되지 않기 때문이다. (일괄 UPDATE 가 비우기 전에 먼저 flush 한다)
	 */
	private Canceled cancelInTransaction(Long userId, Long bookingId, List<Long> bookingSeatIds) {
		LocalDateTime now = LocalDateTime.now();
		BookingCancelPlan plan = bookingService.planCancel(userId, bookingId, bookingSeatIds, now);
		return applyCancel(plan, reasonType(plan), now);
	}

	private Canceled applyCancel(BookingCancelPlan plan, RefundReasonType reasonType, LocalDateTime now) {
		Long bookingId = plan.bookingId();
		Payment payment = paymentService.getRefundable(bookingId);
		Refund refund = refundService.start(payment, bookingId, plan.refundAmount(), reasonType, now);
		paymentService.applyCancel(payment, plan.fullyCanceled());

		List<Long> scheduleSeatIds = bookingService.applyCancel(plan, refund.getId(), now);
		scheduleSeatService.releaseSold(scheduleSeatIds, now);
		return new Canceled(plan, refund.getId(), payment.getPaymentKey(), refund.getIdempotencyKey(), reasonType);
	}

	/**
	 * 토스에 환불을 요청하고 결과를 기록한다. 거절이든 결과를 모르는 경우든 실패(FAILED)로 남기고 예외를 던지지 않는다.
	 * 좌석 취소는 이미 커밋돼서 실패로 답하면 사용자가 실제 상태와 다른 결과를 보게 된다. 실패한 환불은 같은 멱등키로 다시 보낸다.
	 * 돌려줄 금액이 0원이면(수수료 100% 규정) 토스를 부르지 않고 바로 완료로 기록한다. (토스는 0원 취소를 받지 않는다)
	 */
	private RefundStatus refund(Canceled canceled) {
		BookingCancelPlan plan = canceled.plan();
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
	private static RefundReasonType reasonType(BookingCancelPlan plan) {
		return plan.postponed() ? RefundReasonType.POSTPONE_CANCEL : RefundReasonType.USER_CANCEL;
	}

	private static String bookingLock(Long bookingId) {
		return "booking:" + bookingId;
	}
}
