package com.squirrel.tickting.domain.auth.dto;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 인증 설정값. 값은 application.yaml 의 app.auth 에 있다. 값은 모두 임시 정책이다.
 *
 * @param login             로그인 실패 제한 (app.auth.login)
 * @param emailVerification 가입 전 이메일 인증 (app.auth.email-verification)
 * @param passwordReset     비밀번호 재설정 (app.auth.password-reset)
 */
@ConfigurationProperties(prefix = "app.auth")
public record AuthProperties(Login login, EmailVerification emailVerification, PasswordReset passwordReset) {

	/**
	 * 로그인 실패 제한. 같은 IP 에서 같은 이메일로 maxFailures 번 틀리면 lockDuration 동안 로그인을 막는다.
	 */
	public record Login(int maxFailures, Duration lockDuration) {
	}

	/**
	 * 이메일 인증.
	 *
	 * @param codeTtl        인증번호 유효 시간
	 * @param verifiedTtl    인증번호를 맞힌 뒤 가입을 마칠 때까지 그 이메일의 인증이 유효한 시간
	 * @param maxAttempts    이 횟수만큼 틀리면 그 인증번호를 폐기한다. 새로 받아야 한다
	 * @param resendInterval 재발송 간격. 발송이 나중에 실패해도 이 간격은 그대로다
	 * @param dailyLimit     하루 발송 한도. 한국 시간 자정에 초기화된다
	 * @param senderName     메일의 보낸 사람 이름과 제목에 쓰는 서비스 이름
	 * @param fromAddress    메일의 보낸 사람 주소. 운영은 메일 서비스에서 확인을 마친 주소여야 한다 (배포 때 정한다)
	 * @param sendThreads    발송 스레드 수. 서버마다 따로 센다
	 * @param sendQueue      발송 대기 수. 가득 차면 접수하지 않고 거절한다
	 */
	public record EmailVerification(
		Duration codeTtl,
		Duration verifiedTtl,
		int maxAttempts,
		Duration resendInterval,
		int dailyLimit,
		String senderName,
		String fromAddress,
		int sendThreads,
		int sendQueue
	) {
	}

	/**
	 * 비밀번호 재설정. 메일의 보낸 사람 이름·주소와 발송 스레드는 이메일 인증과 같이 쓴다.
	 *
	 * @param linkTtl         재설정 링크 유효 시간. 메일이 도착해서 새 비밀번호를 제출할 때까지를 모두 포함한다
	 * @param resendInterval  같은 계정 종류·이메일로 다시 요청할 수 있기까지의 간격. 발송이 나중에 실패해도 그대로다
	 * @param dailyLimit      계정 종류·이메일당 하루 요청 한도. 한국 시간 자정에 초기화된다
	 * @param frontendBaseUrl 메일 링크의 앞부분(프론트 주소). 끝에 / 가 있어도 없어도 된다
	 */
	public record PasswordReset(Duration linkTtl, Duration resendInterval, int dailyLimit, String frontendBaseUrl) {
	}
}
