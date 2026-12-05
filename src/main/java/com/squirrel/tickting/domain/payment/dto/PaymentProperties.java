package com.squirrel.tickting.domain.payment.dto;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 결제 설정값. 값은 application.yaml 의 app.payment 에 있다. (주기와 켜고 끄기는 각 스케줄러가 읽는다)
 *
 * @param lockWait         예매 단위 락을 기다리는 최대 시간. 같은 예매에 결제 요청이 겹칠 때만 기다리므로 짧게 둔다. 넘으면 COMMON004
 * @param confirmExtension 승인을 시작할 때 점유를 늘리는 시간. 토스를 부르는 동안 스케줄러가 좌석을 풀지 않게 하려는 것이다. 예매당 한 번만 늘린다
 * @param refundRetry      환불 재시도 설정 (app.payment.refund-retry)
 * @param reconcile        결제 불일치 보정 설정 (app.payment.reconcile)
 */
@ConfigurationProperties(prefix = "app.payment")
public record PaymentProperties(Duration lockWait, Duration confirmExtension, RefundRetry refundRetry,
								Reconcile reconcile) {

	/**
	 * 환불 재시도 설정값.
	 *
	 * @param delay                  마지막으로 토스에 보낸 뒤 이만큼 지나야 다시 보낸다. 토스 응답 제한 시간보다 충분히 길어야 응답을 기다리는 중인 환불을 다시 보내지 않는다
	 * @param maxCount               실패한 환불을 자동으로 다시 보내는 횟수. 넘으면 관리자가 처리한다 (doc/part5-operations-area.md 5-2 ③)
	 * @param batchSize              한 번에 처리하는 환불 수. 토스에 하나씩 차례로 보내고, 남은 건은 다음 주기에 이어서 한다
	 * @param idempotencyKeyValidity 토스가 멱등키를 같은 요청으로 알아보는 기간. 지나면 같은 키도 새 요청이 될 수 있어서 관리자 재처리를 막는다
	 */
	public record RefundRetry(Duration delay, int maxCount, int batchSize, Duration idempotencyKeyValidity) {
	}

	/**
	 * 결제 불일치 보정 설정값. 모든 값은 임시 정책이다. (doc/part5-operations-area.md 5-2 ②는 "오래된 건"이라고만 정했다)
	 *
	 * @param readyAfter      결제를 준비한 지 이 시간이 지난 준비(READY) 건부터 닫는다. 예매 점유(7분)와 승인 때 늘리는 시간(2분),
	 *                        만료 정리 주기(1분)가 모두 지난 뒤여야 결제창을 열어 두고 결제 중인 사용자의 예매를 건드리지 않는다
	 * @param processingAfter 승인을 시작한 지 이 시간이 지난 승인 중(PROCESSING) 건부터 조회한다. 토스 응답 제한(10초)보다 충분히 길어야
	 *                        지금 응답을 기다리는 승인을 건드리지 않는다
	 * @param giveUpAfter     토스가 "아직 끝나지 않음"으로 답하는 결제를 이 시간이 지나면 결제되지 않은 것으로 닫는다.
	 *                        토스는 결제 요청 뒤 10분 안에 승인하지 않으면 결제 정보를 지우고, 우리는 승인을 다시 보내지 않아서 그 뒤에는 결제될 수 없다
	 * @param batchSize       한 번에 토스에 조회하는 승인 중 결제 수. 하나씩 차례로 조회하고, 남은 건은 다음 주기에 이어서 한다
	 * @param readyBatchSize  한 번에 닫는 준비 결제 수. 준비 건은 토스에 조회하지 않아서 batchSize 보다 많이 잡는다
	 */
	public record Reconcile(Duration readyAfter, Duration processingAfter, Duration giveUpAfter, int batchSize,
							int readyBatchSize) {
	}
}
