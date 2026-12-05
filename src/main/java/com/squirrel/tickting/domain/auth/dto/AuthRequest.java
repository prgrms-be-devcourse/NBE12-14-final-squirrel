package com.squirrel.tickting.domain.auth.dto;

import com.squirrel.tickting.global.validation.ValidPassword;
import com.squirrel.tickting.global.validation.ValidPhone;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.List;

public class AuthRequest {

	private AuthRequest() {
	}

	@Schema(name = "UserSignupRequest", description = "예매자 회원가입 요청")
	public record UserSignup(

		@NotBlank @Email @Size(max = 255)
		@Schema(description = "로그인 이메일 (대소문자 구분 없이 같은 이메일로 본다)", example = "user@example.com")
		String email,

		@NotBlank @ValidPassword
		@Schema(description = "비밀번호 (8~25자, 영문·숫자·특수문자 포함)", example = "password1!")
		String password,

		@NotBlank
		@Schema(description = "비밀번호 확인. 비밀번호와 같아야 한다 (서비스에서 확인, 다르면 400 AUTH005)", example = "password1!")
		String passwordConfirm,

		@NotBlank @Size(min = 2, max = 20, message = "닉네임은 2글자 이상 20글자 이하로 입력해 주세요.")
		@Schema(description = "화면에 보이는 닉네임", example = "홍길동")
		String nickname,

		@NotBlank @Size(max = 50)
		@Schema(description = "이름. 예매할 때 주문자 정보로 채워진다", example = "홍길동")
		String name,

		@NotBlank @ValidPhone
		@Schema(description = "휴대폰 번호 (하이픈 없이 숫자만). 예매할 때 주문자 정보로 채워진다", example = "01012345678")
		String phone,

		@NotNull
		@Schema(description = "동의한 약관 번호 목록. 최신 필수 약관을 모두 포함해야 한다", example = "[1, 2]")
		List<Long> agreedTermIds
	) {

		public UserSignup {
			email = trim(email);
			name = trim(name);
		}
	}

	@Schema(name = "SellerSignupRequest", description = "판매자(대표자) 가입 신청 요청")
	public record SellerSignup(

		@NotBlank @Email @Size(max = 255)
		@Schema(description = "대표자 로그인 이메일", example = "owner@company.com")
		String email,

		@NotBlank @ValidPassword
		@Schema(description = "비밀번호 (8~25자, 영문·숫자·특수문자 포함)", example = "password1!")
		String password,

		@NotBlank
		@Schema(description = "비밀번호 확인. 비밀번호와 같아야 한다 (서비스에서 확인, 다르면 400 AUTH005)", example = "password1!")
		String passwordConfirm,

		@NotBlank @Size(max = 50)
		@Schema(description = "가입하는 대표자 본인의 이름 (계정 이름). 사업자등록증의 대표자명은 representativeName 으로 따로 받는다", example = "김대표")
		String name,

		@NotBlank @ValidPhone
		@Schema(description = "대표자 휴대폰 번호 (하이픈 없이 숫자만)", example = "01099998888")
		String phone,

		@NotBlank @Size(max = 100)
		@Schema(description = "사업체명(기획사 이름)", example = "(주)가상기획")
		String companyName,

		@NotBlank @Size(max = 50)
		@Schema(description = "사업자등록증의 대표자명", example = "김대표")
		String representativeName,

		@NotBlank @Pattern(regexp = "^\\d{10}$", message = "사업자등록번호는 하이픈 없이 숫자 10자리로 입력해 주세요.")
		@Schema(description = "사업자등록번호 (숫자 10자리)", example = "1234567890")
		String businessNumber,

		@NotBlank @ValidPhone
		@Schema(description = "담당 연락처", example = "01012345678")
		String contactPhone,

		@NotBlank @Email @Size(max = 255)
		@Schema(description = "담당 연락 이메일", example = "contact@company.com")
		String contactEmail,

		@AssertTrue(message = "약관에 동의해야 가입 신청을 할 수 있습니다.")
		@Schema(description = "판매자 약관 동의 여부", example = "true")
		boolean termsAgreed
	) {

		public SellerSignup {
			email = trim(email);
			name = trim(name);
			contactEmail = trim(contactEmail);
		}
	}

	@Schema(name = "LoginRequest", description = "이메일 로그인 요청")
	public record Login(

		@NotBlank @Email
		@Schema(description = "이메일", example = "user@example.com")
		String email,

		@NotBlank
		@Schema(description = "비밀번호", example = "password1!")
		String password
	) {

		public Login {
			email = trim(email);
		}
	}

	@Schema(name = "PasswordChangeRequest", description = "로그인한 계정의 비밀번호 변경 요청 (예매자·판매자 공통)")
	public record PasswordChange(

		@NotBlank
		@Schema(description = "현재 비밀번호", example = "oldPassw0rd!")
		String currentPassword,

		@NotBlank @ValidPassword
		@Schema(description = "새 비밀번호 (8~25자, 영문·숫자·특수문자 포함). 현재 비밀번호와 달라야 한다 (같으면 400 AUTH312)",
			example = "newPassw0rd!")
		String newPassword,

		@NotBlank
		@Schema(description = "새 비밀번호 확인. 새 비밀번호와 같아야 한다 (다르면 400 AUTH005)", example = "newPassw0rd!")
		String newPasswordConfirm
	) {
	}

	/** 붙여 넣다가 생긴 앞뒤 공백 때문에 이메일 형식 검증에서 떨어지지 않도록 검증 전에 잘라 낸다. */
	private static String trim(String value) {
		return value == null ? null : value.trim();
	}

	// ---- 가입 전 이메일 인증

	/** 인증번호 발송. 가입 전이라 로그인이 없어서 인증할 이메일을 요청으로 받는다. */
	@Schema(name = "EmailVerificationSendRequest", description = "가입 전 이메일 인증번호 발송 요청")
	public record EmailSend(

		@NotBlank @Email @Size(max = 255)
		@Schema(description = "가입할 이메일 (대소문자 구분 없이 같은 이메일로 본다)", example = "user@example.com")
		String email
	) {

		/** 가입 요청과 같이 앞뒤 공백을 지운다. (@Email 은 공백이 낀 값을 형식 오류로 본다) */
		public EmailSend {
			email = email == null ? null : email.trim();
		}
	}

	/** 인증번호 확인. 형식이 틀리면 Redis 를 보기 전에 400 으로 돌려보낸다. */
	@Schema(name = "EmailVerificationConfirmRequest", description = "가입 전 이메일 인증번호 확인 요청")
	public record EmailConfirm(

		@NotBlank @Email @Size(max = 255)
		@Schema(description = "인증번호를 받은 이메일", example = "user@example.com")
		String email,

		@NotBlank(message = "인증번호를 입력해 주세요.")
		@Pattern(regexp = "^[0-9]{6}$", message = "인증번호는 숫자 6자리입니다.")
		@Schema(description = "메일로 받은 인증번호 (숫자 6자리)", example = "123456")
		String code
	) {

		public EmailConfirm {
			email = email == null ? null : email.trim();
		}
	}

	// ---- 비밀번호 찾기(재설정)

	/** 재설정 메일 요청. 계정 종류는 경로(users, sellers)로 정한다. */
	@Schema(name = "PasswordResetMailRequest", description = "비밀번호 재설정 메일 요청")
	public record ResetMail(

		@NotBlank @Email @Size(max = 255)
		@Schema(description = "가입한 이메일 (대소문자 구분 없이 같은 이메일로 본다)", example = "user@example.com")
		String email
	) {
	}

	/** 링크 확인. 토큰이 주소·서버 로그에 남지 않도록 본문으로 받는다. */
	@Schema(name = "PasswordResetValidateRequest", description = "재설정 링크 확인 요청")
	public record ResetValidate(

		@NotBlank @Size(max = 200)
		@Schema(description = "메일 링크의 토큰")
		String token
	) {
	}

	@Schema(name = "PasswordResetConfirmRequest", description = "비밀번호 재설정 요청")
	public record ResetConfirm(

		@NotBlank @Size(max = 200)
		@Schema(description = "메일 링크의 토큰")
		String token,

		@NotBlank @ValidPassword
		@Schema(description = "새 비밀번호 (8~25자, 영문·숫자·특수문자 포함)", example = "newPassw0rd!")
		String password,

		@NotBlank
		@Schema(description = "새 비밀번호 확인. 비밀번호와 같아야 한다 (다르면 400 AUTH005)", example = "newPassw0rd!")
		String passwordConfirm
	) {
	}
}
