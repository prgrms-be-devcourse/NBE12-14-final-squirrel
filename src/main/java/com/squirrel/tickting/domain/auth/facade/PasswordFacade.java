package com.squirrel.tickting.domain.auth.facade;

import com.squirrel.tickting.domain.auth.dto.AuthProperties;
import com.squirrel.tickting.domain.auth.dto.AuthRequest;
import com.squirrel.tickting.domain.auth.dto.AuthResponse;
import com.squirrel.tickting.domain.auth.mail.EmailSendExecutor;
import com.squirrel.tickting.domain.auth.mail.EmailSender;
import com.squirrel.tickting.domain.auth.service.LoginAttemptService;
import com.squirrel.tickting.domain.auth.service.PasswordResetTokenService.Issued;
import com.squirrel.tickting.domain.auth.service.PasswordResetTokenService.Target;
import com.squirrel.tickting.domain.auth.service.PasswordResetTokenService;
import com.squirrel.tickting.domain.seller.infra.entity.SellerMember;
import com.squirrel.tickting.domain.seller.service.SellerMemberService;
import com.squirrel.tickting.domain.user.infra.entity.UserMember;
import com.squirrel.tickting.domain.user.service.UserMemberService;
import com.squirrel.tickting.global.exception.BusinessException;
import com.squirrel.tickting.global.exception.code.AuthExceptionCode;
import com.squirrel.tickting.global.security.AccountType;
import com.squirrel.tickting.global.security.SessionAuthenticator;
import com.squirrel.tickting.global.util.EmailUtil;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Optional;
import java.util.concurrent.RejectedExecutionException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

/**
 * 비밀번호 변경과 찾기. 계정(user·seller 도메인)과 로그인 실패 잠금·재설정 링크·메일(auth 도메인)을 엮는다.
 *
 * <p>변경(AUTH-29·30)은 로그인한 상태에서 한다. 확인 순서: 비밀번호 확인(400 AUTH005) → 새 비밀번호가 현재와 같음(400 AUTH312) → 계정 → 잠금(429 AUTH004) → 현재 비밀번호(400 AUTH311).
 * BCrypt 계산 동안 DB 연결을 쥐지 않도록 트랜잭션을 열지 않는다. (서비스가 각자 짧게 연다)
 * 바꾸면 지금 로그인은 새 세션(새 쿠키)으로 옮기고 다른 기기의 세션은 끊는다.
 *
 * <p>찾기는 로그아웃 상태에서 한다. 발송은 이메일 인증처럼 비동기다. 접수하면 바로 응답하고 메일은 발송 스레드(이메일 인증과 같이 쓴다)가 뒤에서 보낸다. 메일을 보내는 동안 DB 트랜잭션을 쥐지 않는다. 비밀번호를 바꾸면 그 계정의 로그인 세션을 모두 끊는다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class PasswordFacade {

	private final UserMemberService userMemberService;
	private final SellerMemberService sellerMemberService;
	private final LoginAttemptService loginAttemptService;
	private final PasswordResetTokenService tokenService;
	private final EmailSender emailSender;
	private final EmailSendExecutor sendExecutor;
	private final AuthProperties properties;
	private final PasswordChangedNotifier passwordChangedNotifier;
	private final SessionAuthenticator sessionAuthenticator;
	private final PasswordEncoder passwordEncoder;
	private final MeterRegistry meterRegistry;
	private final Clock clock;

	// ---- 로그인한 상태의 비밀번호 변경

	public void changeForUser(Long userId, AuthRequest.PasswordChange request, HttpServletRequest httpRequest,
		HttpServletResponse httpResponse) {
		requireNewPassword(request);
		UserMember user = userMemberService.getMe(userId);
		verifyCurrent(AccountType.USER, user.getEmail(), httpRequest.getRemoteAddr(), request.currentPassword(),
			user.getPassword());
		userMemberService.changePassword(userId, user.getPassword(), request.newPassword(), now());
		sessionAuthenticator.revokeOtherSessions(AccountType.USER, userId, httpRequest, httpResponse);
		passwordChangedNotifier.passwordChanged(new Target(AccountType.USER, userId), user.getEmail());
	}

	public void changeForSeller(Long memberId, AuthRequest.PasswordChange request, HttpServletRequest httpRequest,
		HttpServletResponse httpResponse) {
		requireNewPassword(request);
		SellerMember member = sellerMemberService.getPasswordChangeTarget(memberId);
		verifyCurrent(AccountType.SELLER, member.getEmail(), httpRequest.getRemoteAddr(), request.currentPassword(),
			member.getPassword());
		sellerMemberService.changePassword(memberId, member.getPassword(), request.newPassword(), now());
		sessionAuthenticator.revokeOtherSessions(AccountType.SELLER, memberId, httpRequest, httpResponse);
		passwordChangedNotifier.passwordChanged(new Target(AccountType.SELLER, memberId), member.getEmail());
	}

	/** DB 없이 끝낼 수 있는 검사라 계정 조회보다 먼저 한다. 요청자가 보낸 값끼리만 비교해서 남의 정보가 드러나지 않는다. */
	private void requireNewPassword(AuthRequest.PasswordChange request) {
		if (!request.newPassword().equals(request.newPasswordConfirm())) {
			throw new BusinessException(AuthExceptionCode.PASSWORD_CONFIRM_MISMATCH);
		}
		if (request.newPassword().equals(request.currentPassword())) {
			throw new BusinessException(AuthExceptionCode.NEW_PASSWORD_SAME_AS_CURRENT);
		}
	}

	/**
	 * 틀린 횟수는 로그인 실패와 같은 키에 합쳐 센다. 따로 세면 로그인과 변경을 번갈아 시도해 기회가 두 배가 된다.
	 * 로그인과 달리 성공해도 횟수를 지우지 않고 예약만 되돌린다. 지우면 변경 성공으로 로그인 잠금을 풀 수 있다.
	 */
	private void verifyCurrent(AccountType type, String email, String ip, String rawPassword, String storedHash) {
		loginAttemptService.reserve(type, email, ip);
		boolean matches;
		try {
			matches = passwordEncoder.matches(rawPassword, storedHash);
		} catch (RuntimeException e) {
			loginAttemptService.release(type, email, ip);
			throw e;
		}
		if (!matches) {
			throw new BusinessException(AuthExceptionCode.CURRENT_PASSWORD_MISMATCH);
		}
		loginAttemptService.release(type, email, ip);
	}

	private LocalDateTime now() {
		return LocalDateTime.now(clock).truncatedTo(ChronoUnit.SECONDS);
	}

	// ---- 비밀번호 찾기(재설정)

	/** 확인 순서: 이메일 가입 여부(404) → 재요청 간격(429) → 하루 한도(429) → 발송 대기(503). 가입되지 않은 이메일이면 간격·하루 키를 만들지 않는다. */
	public AuthResponse.ResetSent requestForUser(AuthRequest.ResetMail request) {
		Long userId = userMemberService.getPasswordResetTarget(request.email()).getId();
		return request(AccountType.USER, userId, request.email());
	}

	public AuthResponse.ResetSent requestForSeller(AuthRequest.ResetMail request) {
		Long memberId = sellerMemberService.getPasswordResetTarget(request.email()).getId();
		return request(AccountType.SELLER, memberId, request.email());
	}

	/** 링크가 유효한지만 본다. 토큰을 소모하지 않는다. */
	public AuthResponse.ResetValidity validateResetLink(AuthRequest.ResetValidate request) {
		Optional<Target> target = tokenService.peek(request.token());
		return AuthResponse.ResetValidity.builder()
			.valid(target.isPresent())
			.accountType(target.map(Target::type).orElse(null))
			.build();
	}

	/**
	 * 새 비밀번호를 정한다. 확인 순서: 비밀번호 확인(400) → 링크(400).
	 * 링크를 먼저 쓰고(같은 링크로 동시에 요청해도 하나만 성공) 비밀번호를 바꾼 뒤, 그 계정의 세션을 모두 끊고 다른 링크를 모두 폐기한다.
	 * 링크를 쓴 뒤 비밀번호 변경이 실패하면 사용자는 링크를 다시 받아야 한다. (드문 경우라 받아들인다)
	 */
	public void confirmReset(AuthRequest.ResetConfirm request, HttpServletRequest httpRequest,
		HttpServletResponse httpResponse) {
		// Redis 를 보기 전에 끝낼 수 있는 검사라 링크 확인보다 먼저 한다
		if (!request.password().equals(request.passwordConfirm())) {
			throw new BusinessException(AuthExceptionCode.PASSWORD_CONFIRM_MISMATCH);
		}
		Target target = tokenService.consume(request.token());

		LocalDateTime now = LocalDateTime.now(clock).truncatedTo(ChronoUnit.SECONDS);
		String email = switch (target.type()) {
			case USER -> userMemberService.resetPassword(target.id(), request.password(), now);
			case SELLER -> sellerMemberService.resetPassword(target.id(), request.password(), now);
			case ADMIN -> throw new BusinessException(AuthExceptionCode.PASSWORD_RESET_TOKEN_INVALID);
		};

		sessionAuthenticator.revokeAllSessions(target.type(), target.id(), httpRequest, httpResponse);
		passwordChangedNotifier.passwordChanged(target, email);
	}

	private AuthResponse.ResetSent request(AccountType type, Long memberId, String rawEmail) {
		String email = EmailUtil.normalize(rawEmail);
		Issued issued = tokenService.issue(type, memberId, email);
		String link = link(issued.token());
		try {
			sendExecutor.execute(() -> deliver(email, link, issued));
		} catch (RejectedExecutionException e) {
			// 접수하지 못했으니 사용자가 바로 다시 시도할 수 있게 링크·횟수·간격을 모두 되돌린다
			tokenService.cancel(issued);
			countSend("rejected");
			throw new BusinessException(AuthExceptionCode.EMAIL_SEND_QUEUE_FULL);
		}
		return AuthResponse.ResetSent.builder()
			.email(rawEmail)
			.expiresAt(issued.expiresAt())
			.resendAvailableAt(issued.resendAvailableAt())
			.build();
	}

	/** 링크는 # 뒤에 토큰을 둔다. 브라우저가 # 뒷부분을 서버로 보내지 않아서 Nginx 접근 로그에 토큰이 남지 않는다. */
	private String link(String token) {
		String base = properties.passwordReset().frontendBaseUrl();
		if (base.endsWith("/")) {
			base = base.substring(0, base.length() - 1);
		}
		return base + "/reset-password#token=" + token;
	}

	/** 발송 스레드에서 실행된다. 실패해도 예외를 밖으로 내보내지 않고 링크·횟수를 되돌린다. */
	private void deliver(String email, String link, Issued issued) {
		try {
			emailSender.sendPasswordReset(email, issued.type(), link, properties.passwordReset().linkTtl());
			countSend("success");
		} catch (RuntimeException e) {
			countSend("failure");
			// 메일 라이브러리의 예외 메시지에는 받는 주소가 들어 있을 수 있어서 종류만 남긴다. (로그에 개인정보를 남기지 않는다)
			log.warn("비밀번호 재설정 메일 발송에 실패했습니다. type={}, memberId={}, error={}", issued.type(),
				issued.memberId(), e.getClass().getSimpleName());
			discardQuietly(issued);
		}
	}

	private void discardQuietly(Issued issued) {
		try {
			tokenService.discardAfterSendFailure(issued);
		} catch (RuntimeException e) {
			log.error("발송 실패한 재설정 링크를 되돌리지 못했습니다. type={}, memberId={}, error={}", issued.type(),
				issued.memberId(), e.getClass().getSimpleName());
		}
	}

	private void countSend(String result) {
		meterRegistry.counter(PasswordChangedNotifier.SEND_METRIC, "result", result).increment();
	}
}
