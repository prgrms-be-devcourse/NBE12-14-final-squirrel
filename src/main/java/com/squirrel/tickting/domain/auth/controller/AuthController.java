package com.squirrel.tickting.domain.auth.controller;

import com.squirrel.tickting.domain.auth.dto.AuthRequest;
import com.squirrel.tickting.domain.auth.dto.AuthResponse;
import com.squirrel.tickting.domain.auth.facade.AuthSessionFacade;
import com.squirrel.tickting.domain.auth.facade.EmailVerificationFacade;
import com.squirrel.tickting.domain.auth.facade.PasswordFacade;
import com.squirrel.tickting.global.response.ApiResponse;
import com.squirrel.tickting.global.security.AccountType;
import com.squirrel.tickting.global.security.SessionAuthenticator;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 인증 API. 가입·로그인(세션), 가입 전 이메일 인증, 비밀번호 찾기. 공개 경로는 SecurityConfig 의 permitAll 에 있다. */
@Tag(name = "Auth", description = "인증 API")
@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
public class AuthController {

	private final AuthSessionFacade authSessionFacade;
	private final SessionAuthenticator sessionAuthenticator;
	private final EmailVerificationFacade emailVerificationFacade;
	private final PasswordFacade passwordFacade;

	// ---- 판매자 가입 신청(v1). 로그인(세션)을 만들지 않아서 경로를 v1 그대로 두었다. 프론트가 이 경로를 쓴다.

	@Tag(name = "Auth", description = "판매자 가입 신청 API")
	@Operation(summary = "판매자(대표자) 가입 신청",
		description = "사업체(승인 대기)와 대표자 계정을 함께 만든다. 관리자가 승인하기 전에는 로그인할 수 없다. "
			+ "로그인 이메일의 인증(/auth/sellers/email-verification)을 마쳐야 한다. 인증하지 않았거나 유효 시간(20분)이 지났으면 400(AUTH307)이다.")
	@PostMapping("/v1/auth/sellers/signup")
	public ResponseEntity<ApiResponse<AuthResponse.SellerSignup>> sellerSignup(
		@Valid @RequestBody AuthRequest.SellerSignup request
	) {
		AuthResponse.SellerSignup signup = authSessionFacade.sellerSignup(request);
		return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.success(signup));
	}

	// ---- 가입·로그인·로그아웃(v2, Redis 세션). 로그인하면 SESSION 쿠키가 내려가고 이후 업무 API 는 그 쿠키만 보내면 된다.

	@Tag(name = "Auth v2 (세션)", description = "Redis 세션 방식의 가입·로그인·로그아웃 API")
	@Operation(summary = "예매자 회원가입 (세션)", description = "가입하면 바로 로그인된다. SESSION 쿠키가 내려간다.")
	@PostMapping("/v2/auth/users/signup")
	public ResponseEntity<ApiResponse<AuthResponse.Session>> userSignup(
		@Valid @RequestBody AuthRequest.UserSignup request,
		HttpServletRequest httpRequest,
		HttpServletResponse httpResponse
	) {
		AuthResponse.Session session = authSessionFacade.userSignup(request, httpRequest, httpResponse);
		return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.success(session));
	}

	@Tag(name = "Auth v2 (세션)", description = "Redis 세션 방식의 가입·로그인·로그아웃 API")
	@Operation(summary = "예매자 로그인 (세션)")
	@PostMapping("/v2/auth/users/login")
	public ResponseEntity<ApiResponse<AuthResponse.Session>> userLogin(
		@Valid @RequestBody AuthRequest.Login request,
		HttpServletRequest httpRequest,
		HttpServletResponse httpResponse
	) {
		AuthResponse.Session session = authSessionFacade.userLogin(request, httpRequest, httpResponse);
		return ResponseEntity.ok(ApiResponse.success(session));
	}

	@Tag(name = "Auth v2 (세션)", description = "Redis 세션 방식의 가입·로그인·로그아웃 API")
	@Operation(summary = "판매자 로그인 (세션)", description = "사업체가 승인된 계정만 로그인할 수 있다. 판매자 가입 신청은 v1 의 API 를 쓴다.")
	@PostMapping("/v2/auth/sellers/login")
	public ResponseEntity<ApiResponse<AuthResponse.Session>> sellerLogin(
		@Valid @RequestBody AuthRequest.Login request,
		HttpServletRequest httpRequest,
		HttpServletResponse httpResponse
	) {
		AuthResponse.Session session = authSessionFacade.sellerLogin(request, httpRequest, httpResponse);
		return ResponseEntity.ok(ApiResponse.success(session));
	}

	@Tag(name = "Auth v2 (세션)", description = "Redis 세션 방식의 가입·로그인·로그아웃 API")
	@Operation(summary = "관리자 로그인 (세션)", description = "관리자는 가입이 없다. 개발 때는 db/seed 의 시드 계정으로 로그인한다.")
	@PostMapping("/v2/auth/admins/login")
	public ResponseEntity<ApiResponse<AuthResponse.Session>> adminLogin(
		@Valid @RequestBody AuthRequest.Login request,
		HttpServletRequest httpRequest,
		HttpServletResponse httpResponse
	) {
		AuthResponse.Session session = authSessionFacade.adminLogin(request, httpRequest, httpResponse);
		return ResponseEntity.ok(ApiResponse.success(session));
	}

	@Tag(name = "Auth v2 (세션)", description = "Redis 세션 방식의 가입·로그인·로그아웃 API")
	@Operation(summary = "로그아웃 (세션)",
		description = "세션을 Redis 에서 지운다. 같은 쿠키로는 더 이상 로그인되지 않는다. 로그인 상태가 아니어도 200 이다.")
	@PostMapping("/v2/auth/logout")
	public ResponseEntity<ApiResponse<Void>> logout(HttpServletRequest httpRequest, HttpServletResponse httpResponse) {
		sessionAuthenticator.logout(httpRequest, httpResponse);
		return ResponseEntity.ok(ApiResponse.noContentSuccess());
	}

	// ---- 가입 전 이메일 인증
	// 가입 전 이메일 인증. 예매자(/users/...)와 판매자(/sellers/...)가 같은 흐름을 쓰고, 인증 상태는 계정 종류별로 따로 둔다.
	// 경로가 /auth/** 라서 SecurityConfig 에서 이미 공개다. (가입 전이라 로그인이 없다)
	// 인증을 마친 이메일로만 가입할 수 있다. 확인은 가입 API 가 한다.
	// 발송 경로의 캡챠는 WebMvcConfig 에서 건다. 새 경로를 만들면 거기에도 넣는다.

	// ---------------------------------------------------------------- 예매자

	@Tag(name = "EmailVerification", description = "가입 전 이메일 인증 API (예매자·판매자)")
	@Operation(summary = "예매자 이메일 인증번호 발송",
		description = "입력한 이메일로 인증번호(숫자 6자리)를 보낸다. 발송을 접수하면 바로 응답하며 200 은 메일이 도착했다는 뜻이 아니다. "
			+ "재발송하면 이전 인증번호는 바로 무효다. 이미 가입한 이메일이면 409(USER000), 60초 안이면 429(AUTH302), "
			+ "하루 10회를 넘으면 429(AUTH303), 발송 대기가 가득 차면 503(AUTH304)이다.")
	@PostMapping("/v1/auth/users/email-verification")
	public ResponseEntity<ApiResponse<AuthResponse.EmailSent>> sendForUser(
		@Valid @RequestBody AuthRequest.EmailSend request
	) {
		return sendEmail(AccountType.USER, request);
	}

	@Tag(name = "EmailVerification", description = "가입 전 이메일 인증 API (예매자·판매자)")
	@Operation(summary = "예매자 이메일 인증번호 확인",
		description = "받은 인증번호가 맞으면 그 이메일을 인증한 것으로 기록한다. 응답의 verifiedUntil 까지 가입을 마쳐야 한다. "
			+ "틀리면 400(AUTH305, 남은 횟수 포함), 5번 틀리거나 만료됐거나 받은 적이 없으면 400(AUTH306)이라 다시 받아야 한다.")
	@PostMapping("/v1/auth/users/email-verification/confirm")
	public ResponseEntity<ApiResponse<AuthResponse.EmailConfirmed>> confirmForUser(
		@Valid @RequestBody AuthRequest.EmailConfirm request
	) {
		return confirmEmail(AccountType.USER, request);
	}

	// ---------------------------------------------------------------- 판매자

	@Tag(name = "EmailVerification", description = "가입 전 이메일 인증 API (예매자·판매자)")
	@Operation(summary = "판매자 이메일 인증번호 발송",
		description = "판매자 가입 신청 전에 로그인 이메일의 주인을 확인한다. 동작은 예매자와 같고, 인증 상태와 한도는 예매자와 따로 센다. "
			+ "이미 판매자로 가입한 이메일이면 409(SELLER000), 60초 안이면 429(AUTH302), "
			+ "하루 10회를 넘으면 429(AUTH303), 발송 대기가 가득 차면 503(AUTH304)이다. 캡챠 토큰(X-Captcha-Token)이 필요하다.")
	@PostMapping("/v1/auth/sellers/email-verification")
	public ResponseEntity<ApiResponse<AuthResponse.EmailSent>> sendForSeller(
		@Valid @RequestBody AuthRequest.EmailSend request
	) {
		return sendEmail(AccountType.SELLER, request);
	}

	@Tag(name = "EmailVerification", description = "가입 전 이메일 인증 API (예매자·판매자)")
	@Operation(summary = "판매자 이메일 인증번호 확인",
		description = "받은 인증번호가 맞으면 그 이메일을 판매자 가입용으로 인증한 것으로 기록한다. 응답의 verifiedUntil 까지 가입 신청을 마쳐야 한다. "
			+ "틀리면 400(AUTH305, 남은 횟수 포함), 5번 틀리거나 만료됐거나 받은 적이 없으면 400(AUTH306)이라 다시 받아야 한다.")
	@PostMapping("/v1/auth/sellers/email-verification/confirm")
	public ResponseEntity<ApiResponse<AuthResponse.EmailConfirmed>> confirmForSeller(
		@Valid @RequestBody AuthRequest.EmailConfirm request
	) {
		return confirmEmail(AccountType.SELLER, request);
	}

	private ResponseEntity<ApiResponse<AuthResponse.EmailSent>> sendEmail(
		AccountType type, AuthRequest.EmailSend request
	) {
		AuthResponse.EmailSent sent = emailVerificationFacade.send(type, request);
		return ResponseEntity.ok(ApiResponse.success(sent));
	}

	private ResponseEntity<ApiResponse<AuthResponse.EmailConfirmed>> confirmEmail(
		AccountType type, AuthRequest.EmailConfirm request
	) {
		AuthResponse.EmailConfirmed confirmed = emailVerificationFacade.confirm(type, request);
		return ResponseEntity.ok(ApiResponse.success(confirmed));
	}

	// ---- 비밀번호 찾기
	// 비밀번호 찾기. 로그아웃 상태에서 부르는 공개 API 다. (경로가 /api/v1/auth/** 라서 SecurityConfig 의 permitAll 에 이미 들어 있다)
	// 메일 요청만 계정 종류별 경로이고, 링크 확인·변경은 토큰이 계정 종류를 알고 있어서 공통 경로다.

	@Tag(name = "PasswordReset", description = "비밀번호 찾기 API")
	@Operation(summary = "예매자 비밀번호 재설정 메일 요청",
		description = "가입한 이메일로 재설정 링크(15분)를 보낸다. 발송을 접수하면 바로 응답하며 200 은 메일이 도착했다는 뜻이 아니다. "
			+ "가입되지 않은 이메일이면 404(AUTH308), 60초 안이면 429(AUTH302), 하루 10회를 넘으면 429(AUTH303), 발송 대기가 가득 차면 503(AUTH304)이다.")
	@PostMapping("/v1/auth/users/password-reset/request")
	public ResponseEntity<ApiResponse<AuthResponse.ResetSent>> requestForUser(
		@Valid @RequestBody AuthRequest.ResetMail request
	) {
		AuthResponse.ResetSent sent = passwordFacade.requestForUser(request);
		return ResponseEntity.ok(ApiResponse.success(sent));
	}

	@Tag(name = "PasswordReset", description = "비밀번호 찾기 API")
	@Operation(summary = "판매자 비밀번호 재설정 메일 요청",
		description = "대표·담당자 모두 대상이다. 계정·사업체 상태와 무관하게 요청할 수 있다. 에러는 예매자와 같다.")
	@PostMapping("/v1/auth/sellers/password-reset/request")
	public ResponseEntity<ApiResponse<AuthResponse.ResetSent>> requestForSeller(
		@Valid @RequestBody AuthRequest.ResetMail request
	) {
		AuthResponse.ResetSent sent = passwordFacade.requestForSeller(request);
		return ResponseEntity.ok(ApiResponse.success(sent));
	}

	@Tag(name = "PasswordReset", description = "비밀번호 찾기 API")
	@Operation(summary = "재설정 링크 확인",
		description = "링크가 유효한지만 알려 주고 토큰을 소모하지 않는다. 만료·사용됨·없는 토큰은 모두 200 + valid=false 이다.")
	@PostMapping("/v1/auth/password-reset/validate")
	public ResponseEntity<ApiResponse<AuthResponse.ResetValidity>> validateResetLink(
		@Valid @RequestBody AuthRequest.ResetValidate request
	) {
		AuthResponse.ResetValidity validity = passwordFacade.validateResetLink(request);
		return ResponseEntity.ok(ApiResponse.success(validity));
	}

	@Tag(name = "PasswordReset", description = "비밀번호 찾기 API")
	@Operation(summary = "비밀번호 재설정",
		description = "링크의 토큰과 새 비밀번호로 비밀번호를 바꾼다. 같은 링크로 동시에 요청해도 한 번만 성공한다. 성공하면 그 계정의 다른 재설정 링크가 모두 폐기되고 "
			+ "변경 알림 메일이 간다. 그 계정의 로그인은 모든 기기에서 끊긴다. 자동 로그인은 하지 않는다. 비밀번호 확인이 다르면 400(AUTH005), 링크가 만료·사용됨이면 400(AUTH309)이다.")
	@PostMapping("/v1/auth/password-reset/confirm")
	public ResponseEntity<ApiResponse<Void>> confirmReset(
		@Valid @RequestBody AuthRequest.ResetConfirm request,
		HttpServletRequest httpRequest,
		HttpServletResponse httpResponse
	) {
		passwordFacade.confirmReset(request, httpRequest, httpResponse);
		return ResponseEntity.ok(ApiResponse.noContentSuccess());
	}
}
