package com.squirrel.tickting.domain.payment.facade;

import com.squirrel.tickting.domain.audit.service.AuditLogCommand;
import com.squirrel.tickting.domain.audit.service.AuditLogService;
import com.squirrel.tickting.domain.audit.type.ActorType;
import com.squirrel.tickting.domain.payment.dto.PaymentProperties;
import com.squirrel.tickting.domain.payment.dto.PaymentResponse;
import com.squirrel.tickting.domain.payment.gateway.RefundSender;
import com.squirrel.tickting.domain.payment.infra.entity.Refund;
import com.squirrel.tickting.domain.payment.service.RefundService;
import com.squirrel.tickting.domain.payment.type.RefundStatus;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 환불을 토스에 보내는 일. 스케줄러가 부르는 두 가지(보내기·다시 보내기)와 관리자 수동 재처리(ADM-06)를 맡는다.
 *
 * 스케줄러가 부르는 두 가지 일. 토스 호출을 DB 트랜잭션 밖에 두려고 트랜잭션을 나눠야 해서 파사드가 맡는다.
 * - 보내기(sendRequested): 쌓아 두고 아직 한 번도 보내지 않은 환불(REQUESTED, 회차·공연 취소의 일괄 환불)을 보낸다. (doc/part5-operations-area.md 5-2 ④)
 * - 다시 보내기(retryDue): 실패했거나 결과를 모르는 환불을 같은 멱등키로 다시 보낸다. (5-2 ③)
 * 둘 다 세 단계다. 1. 가져오기(트랜잭션): 조건부 UPDATE 로 환불을 요청 중(PROCESSING)으로 바꾸고 마지막 시도 시각을 올린다. 다시 보내기는 시도 횟수도 올린다. 2. 보내기(트랜잭션 밖): 처음 정한 멱등키·금액·사유로 토스에 요청한다. 3. 반영(트랜잭션): 완료(DONE) 또는 실패(FAILED)로 기록한다.
 * 보내기에서 실패한 환불은 FAILED(시도 횟수 0)가 되어 다시 보내기의 대상이 되고, 보내는 도중 서버가 죽으면 PROCESSING 으로 남아 다시 보내기가 확정한다. 다시 보내기의 대상은 마지막 시도 후 delay 가 지난 것만이다.
 * - 실패(FAILED): maxCount 회 미만일 때만 다시 보낸다. 넘으면 관리자가 처리한다. (ADM-05·06)
 * - 요청 중(PROCESSING): 돈이 나갔는지 모르는 상태라 횟수와 상관없이 다시 보내서 확정한다. 같은 멱등키라 이미 환불됐어도 토스가 두 번 돌려주지 않는다.
 * 서버 여러 대가 같은 환불을 가져가는 일은 1단계의 조건부 UPDATE 가 막는다. 보내기는 상태(REQUESTED) 조건 때문에, 다시 보내기는 먼저 바꾼 서버가 마지막 시도 시각을 지금으로 올려서 나머지 서버의 UPDATE 가 0행이 된다. 분산락을 쓰지 않는 이유는 환불 행 하나만 바뀌어서 좌석처럼 여러 행을 함께 지킬 일이 없어서다.
 *
 * 관리자 재처리(retryManually)는 같은 세 단계에 환불(payment)과 감사 로그(audit) 두 도메인을 엮는다. (doc/part5-operations-area.md 5-2 ③ 4단계)
 * 가져오기에서 스케줄러와 겹치면 한쪽만 가져가고 나머지는 409 이고, 3단계(기록)에서 결과 기록과 감사 로그를 한 트랜잭션으로 묶는다. 토스 호출은 되돌릴 수 없어서 함께 묶는 것은 기록과 로그뿐이다.
 * 3단계가 실패하면 환불은 요청 중으로 남고 관리자는 오류를 받는다. 재시도 스케줄러가 같은 멱등키로 다시 보내 확정한다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class RefundFacade {

	private static final String TARGET_TYPE = "REFUND";

	private final TransactionTemplate transactionTemplate;
	private final RefundService refundService;
	private final RefundSender refundSender;
	private final PaymentProperties properties;
	private final AuditLogService auditLogService;

	/**
	 * 쌓아 둔 환불을 먼저 요청된 것부터 batchSize 건까지 하나씩 차례로 보낸다. 한꺼번에 몰아서 보내지 않아 토스 호출이 몰리지 않고, 남은 건은 다음 주기에 이어서 보낸다. 한 건이 예외로 끝나도 나머지는 이어서 보낸다.
	 * @return 이 서버가 가져가서 토스에 보낸 환불 수
	 */
	public int sendRequested(LocalDateTime now) {
		int sent = 0;
		for (Long refundId : refundService.findRequested(properties.refundRetry().batchSize())) {
			try {
				if (sendClaimed(refundId, () -> refundService.claimRequested(refundId, now))) {
					sent++;
				}
			} catch (RuntimeException e) {
				// 가져간 뒤 실패했으면 환불은 요청 중으로 남아서 다시 보내기가 delay 뒤에 확정한다.
				log.error("쌓아 둔 환불을 보내지 못했다. 환불 번호: {}", refundId, e);
			}
		}
		return sent;
	}

	/**
	 * 다시 보낼 때가 된 환불을 batchSize 건까지 하나씩 보낸다. 한 건이 예외로 끝나도 나머지는 이어서 보낸다.
	 * @return 이 서버가 가져가서 토스에 보낸 환불 수
	 */
	public int retryDue(LocalDateTime now) {
		LocalDateTime cutoff = now.minus(properties.refundRetry().delay());
		List<Long> refundIds = refundService.findRetryDue(cutoff, properties.refundRetry().maxCount(), properties.refundRetry().batchSize());
		int retried = 0;
		for (Long refundId : refundIds) {
			try {
				if (sendClaimed(refundId,
					() -> refundService.claimForRetry(refundId, now, cutoff, properties.refundRetry().maxCount()))) {
					retried++;
				}
			} catch (RuntimeException e) {
				// 결과를 기록하지 못해도 환불은 요청 중으로 남아서 delay 뒤에 다시 확정한다.
				log.error("환불 재시도에 실패했다. 다음 주기에 다시 시도한다. 환불 번호: {}", refundId, e);
			}
		}
		return retried;
	}

	/** 환불을 가져가서(claim) 토스에 보내고 결과를 기록한다. 다른 서버가 먼저 가져갔으면 false 다. */
	private boolean sendClaimed(Long refundId, Supplier<Optional<Refund>> claim) {
		Optional<Refund> claimed = transactionTemplate.execute(status -> claim.get());
		if (claimed == null || claimed.isEmpty()) {
			return false;
		}
		Refund refund = claimed.get();
		String failReason = refundSender.send(refund);
		transactionTemplate.executeWithoutResult(status -> {
			if (failReason == null) {
				refundService.complete(refundId, LocalDateTime.now());
			} else {
				refundService.fail(refundId, failReason);
			}
		});
		if (failReason != null) {
			log.warn("환불을 토스에 보냈지만 실패했다. 환불 번호: {}, 재시도 횟수: {}", refundId, refund.getRetryCount());
		}
		return true;
	}

	/** 감사 로그의 전후 값. 완료되면 실패 사유가 비어서 null 을 담을 수 있게 record 로 둔다. */
	private record Snapshot(RefundStatus status, Integer retryCount, String failReason) {
	}

	public PaymentResponse.RefundRetried retryManually(Long adminId, Long refundId) {
		Refund claimed = transactionTemplate.execute(status -> refundService.claimForManualRetry(
			refundId, LocalDateTime.now(), properties.refundRetry().idempotencyKeyValidity()));
		// 가져오기에서 바뀌는 것은 상태와 횟수뿐이라, 바뀌기 전 값은 가져온 환불에서 되짚는다.
		Snapshot before = new Snapshot(RefundStatus.FAILED, claimed.getRetryCount() - 1, claimed.getFailReason());

		String failReason = refundSender.send(claimed);
		if (failReason != null) {
			log.warn("관리자 환불 재처리가 실패했다. 환불 번호: {}", refundId);
		}

		Refund result = transactionTemplate.execute(status -> {
			Refund recorded = failReason == null
				? refundService.complete(refundId, LocalDateTime.now())
				: refundService.fail(refundId, failReason);
			auditLogService.saveHistory(AuditLogCommand.builder()
				.actorType(ActorType.ADMIN)
				.actorId(adminId)
				.targetType(TARGET_TYPE)
				.targetId(refundId)
				.action("RETRY")
				.before(before)
				.after(new Snapshot(recorded.getStatus(), recorded.getRetryCount(), recorded.getFailReason()))
				.build());
			return recorded;
		});
		return PaymentResponse.RefundRetried.from(result);
	}
}
