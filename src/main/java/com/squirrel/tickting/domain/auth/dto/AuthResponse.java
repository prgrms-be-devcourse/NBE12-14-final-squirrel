package com.squirrel.tickting.domain.auth.dto;

import com.squirrel.tickting.global.security.AccountType;
import com.squirrel.tickting.global.security.CustomUserDetails;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalDateTime;
import lombok.Builder;

public class AuthResponse {

	private AuthResponse() {
	}

	/** 로그인·가입 결과. 토큰은 없고 SESSION 쿠키로 로그인 상태가 유지된다. */
	@Schema(name = "AuthSession", description = "v2 로그인·가입 결과. 세션 번호는 HttpOnly SESSION 쿠키로 내려간다")
	public record Session(
		@Schema(description = "계정 종류", example = "USER")
		AccountType accountType,
		@Schema(description = "판매자 역할(OWNER, STAFF). 판매자가 아니면 null")
		String role
	) {

		public static Session of(CustomUserDetails account) {
			return new Session(account.getAccountType(), account.getRole());
		}
	}

	@Schema(name = "SellerSignupResult", description = "판매자 가입 신청 결과")
	public record SellerSignup(
		@Schema(description = "사업체 번호")
		Long businessId,
		@Schema(description = "사업체 상태. 승인 전에는 PENDING 이라 로그인할 수 없다", example = "PENDING")
		String status
	) {
	}

	// ---- 가입 전 이메일 인증

	/** 발송을 접수한 결과. 메일이 도착했다는 뜻이 아니다. 두 시각은 서버가 정해 줘서 화면이 따로 계산하지 않는다. */
	@Builder
	@Schema(name = "EmailVerificationSent", description = "인증번호 발송 접수 결과")
	public record EmailSent(
		@Schema(description = "이번 인증번호의 유효 시각")
		LocalDateTime expiresAt,
		@Schema(description = "다시 보낼 수 있는 시각")
		LocalDateTime resendAvailableAt
	) {
	}

	@Builder
	@Schema(name = "EmailVerificationConfirmed", description = "이메일 인증 결과")
	public record EmailConfirmed(
		@Schema(description = "이 인증이 유효한 시각. 이때까지 가입을 마쳐야 하고, 넘기면 다시 인증해야 한다")
		LocalDateTime verifiedUntil
	) {
	}

	// ---- 비밀번호 찾기(재설정)

	/** 발송을 접수한 결과. 메일이 도착했다는 뜻이 아니다. 두 시각은 서버가 정해 줘서 화면이 따로 계산하지 않는다. */
	@Builder
	@Schema(name = "PasswordResetSent", description = "재설정 메일 발송 접수 결과")
	public record ResetSent(
		@Schema(description = "요청한 이메일 그대로. 화면에 \"○○로 보냈습니다\"를 보여 주려는 것")
		String email,
		@Schema(description = "이번 링크의 유효 시각")
		LocalDateTime expiresAt,
		@Schema(description = "다시 요청할 수 있는 시각")
		LocalDateTime resendAvailableAt
	) {
	}

	/** 링크가 유효한지. 만료·사용됨·없는 토큰은 모두 valid=false 이고 계정 종류는 null 이다. 이메일은 담지 않는다. */
	@Builder
	@Schema(name = "PasswordResetValidity", description = "재설정 링크 확인 결과")
	public record ResetValidity(
		@Schema(description = "링크가 유효한지")
		boolean valid,
		@Schema(description = "계정 종류(USER 예매자, SELLER 판매자). 유효하지 않으면 null")
		AccountType accountType
	) {
	}
}
