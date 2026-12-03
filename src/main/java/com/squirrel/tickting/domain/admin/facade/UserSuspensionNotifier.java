package com.squirrel.tickting.domain.admin.facade;

import com.squirrel.tickting.domain.auth.mail.EmailSendExecutor;
import com.squirrel.tickting.domain.auth.mail.EmailSender;
import com.squirrel.tickting.domain.auth.mail.EmailSender.SuspensionRefund;
import com.squirrel.tickting.domain.auth.mail.EmailSender.SuspensionShipped;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.RejectedExecutionException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * 회원 정지·해제 알림 메일. 정지·해제는 이미 커밋됐으므로 접수나 발송에 실패해도 예외를 내보내지 않고 로그와 지표만 남긴다.
 * (PasswordChangedNotifier 와 같은 방식이다. 메일 서버가 느려도 관리자 요청이 기다리지 않게 뒤에서 보낸다)
 * 로그에는 이메일을 남기지 않는다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
class UserSuspensionNotifier {

	/** 정지·해제 메일의 발송 지표. result 태그로 나눈다. */
	static final String SEND_METRIC = "email.user-suspension.send";

	private final EmailSender emailSender;
	private final EmailSendExecutor sendExecutor;
	private final MeterRegistry meterRegistry;

	void suspended(Long userId, String email, LocalDateTime suspendedAt, List<SuspensionRefund> refunds,
		List<SuspensionShipped> shipped) {
		send("suspended", userId, () -> emailSender.sendUserSuspended(email, suspendedAt, refunds, shipped));
	}

	void unsuspended(Long userId, String email) {
		send("unsuspended", userId, () -> emailSender.sendUserUnsuspended(email));
	}

	private void send(String kind, Long userId, Runnable mail) {
		try {
			sendExecutor.execute(() -> {
				try {
					mail.run();
					count(kind + "-success");
				} catch (RuntimeException e) {
					count(kind + "-failure");
					log.warn("회원 {} 메일 발송에 실패했습니다. userId={}, error={}", kind, userId, e.getClass().getSimpleName());
				}
			});
		} catch (RejectedExecutionException e) {
			count(kind + "-rejected");
			log.warn("발송 대기가 가득 차서 회원 {} 메일을 접수하지 못했습니다. userId={}", kind, userId);
		}
	}

	private void count(String result) {
		meterRegistry.counter(SEND_METRIC, "result", result).increment();
	}
}
