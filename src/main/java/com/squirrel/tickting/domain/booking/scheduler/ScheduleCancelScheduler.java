package com.squirrel.tickting.domain.booking.scheduler;

import com.squirrel.tickting.domain.booking.facade.BookingCancelFacade;
import java.time.LocalDateTime;
import java.util.concurrent.TimeUnit;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 취소한 회차의 환불 만들기·반영·완료 표시를 1분마다 한다. (doc/part5-operations-area.md 5-2 ④)
 * 사이에서 토스에 보내는 일은 환불 스케줄러(RefundRetryScheduler)가 맡아서, 어느 한쪽이라도 끄면 회차 취소의 환불이 멈춘다.
 * 서버가 여러 대면 모두 이 작업을 돌리지만 예매 락, 예매 상태 조건, 환불의 UNIQUE 인덱스(uq_refund_performance_cancel)가
 * 같은 예매를 두 번 처리하지 않게 한다. 이전 실행이 끝난 뒤부터 간격을 재서(fixedDelay) 실행이 겹치지 않는다.
 *
 * 기본은 켜져 있다. 테스트에서는 app.booking.schedule-cancel.enabled=false 로 꺼서, 테스트가 만든 데이터를 이 작업이 먼저
 * 처리하지 않게 한다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(prefix = "app.booking.schedule-cancel", name = "enabled", havingValue = "true",
	matchIfMissing = true)
public class ScheduleCancelScheduler {

	/** 환불 만들기·예매 반영의 한 번 실행 상한(단계마다, 서버마다). 넘는 것은 다음 주기에 한다. */
	private static final int MAX_PER_STEP = 100;

	private final BookingCancelFacade bookingCancelFacade;

	@Scheduled(fixedDelay = 1, timeUnit = TimeUnit.MINUTES)
	public void processCanceledSchedules() {
		try {
			BookingCancelFacade.ScheduleRefundRun run =
				bookingCancelFacade.processCanceledSchedules(LocalDateTime.now(), MAX_PER_STEP);
			if (run.requested() + run.applied() + run.completed() > 0) {
				log.info("회차 취소: 환불 {}건을 만들고, 예매 {}건을 취소로 바꾸고, 회차 {}개의 환불을 마쳤다.",
					run.requested(), run.applied(), run.completed());
			}
		} catch (RuntimeException e) {
			log.error("회차 취소 환불 작업에 실패했다. 다음 주기에 다시 시도한다.", e);
		}
	}
}
