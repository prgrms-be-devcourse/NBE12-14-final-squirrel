package com.squirrel.tickting.domain.user.controller;

import com.squirrel.tickting.domain.auth.dto.AuthRequest;
import com.squirrel.tickting.domain.auth.facade.PasswordFacade;
import com.squirrel.tickting.domain.user.dto.UserRequest;
import com.squirrel.tickting.domain.user.dto.UserResponse;
import com.squirrel.tickting.domain.user.facade.AdminUserFacade;
import com.squirrel.tickting.domain.user.service.UserMemberService;
import com.squirrel.tickting.domain.user.type.UserStatus;
import com.squirrel.tickting.global.response.ApiResponse;
import com.squirrel.tickting.global.response.PageResponse;
import com.squirrel.tickting.global.security.CustomUserDetails;
import com.squirrel.tickting.global.security.SessionAuthenticator;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 예매자 회원 API. 내 정보 조회·수정·비밀번호 변경·탈퇴와 관리자의 회원 목록·정지·해제. */
@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class UserController {

	/** 기본 크기와 최대 크기를 같게 둔다. 공연장 목록과 같다. */
	private static final int DEFAULT_PAGE_SIZE = 20;
	private static final int MAX_PAGE_SIZE = 20;

	private final UserMemberService userMemberService;
	private final SessionAuthenticator sessionAuthenticator;
	private final PasswordFacade passwordFacade;
	/** 예매·환불·세션이 엮이는 정지·해제와 미리보기는 파사드가 한다. 목록은 서비스를 바로 부른다. */
	private final AdminUserFacade adminUserFacade;

	// ---- 내 정보(예매자). 회원 번호는 경로가 아니라 로그인 정보에서 꺼낸다.

	/** 회원 번호를 경로로 받지 않고 토큰에서 꺼낸다. 경로로 받으면 남의 번호를 넣어 볼 수 있기 때문이다. */
	@Tag(name = "User", description = "예매자 내 정보 API")
	@Operation(summary = "내 정보 조회", description = "로그인한 예매자 본인의 정보를 준다. 판매자·관리자 토큰은 403 이다.")
	@GetMapping("/users/me")
	public ResponseEntity<ApiResponse<UserResponse.Me>> getMe(
		@AuthenticationPrincipal CustomUserDetails account
	) {
		UserResponse.Me me = UserResponse.Me.from(userMemberService.getMe(account.getId()));
		return ResponseEntity.ok(ApiResponse.success(me));
	}

	@Tag(name = "User", description = "예매자 내 정보 API")
	@Operation(summary = "내 정보 수정",
		description = "닉네임·휴대폰·프로필 이미지를 통째로 바꾼다. 이름은 바꾸지 않는다. 닉네임·휴대폰은 필수이고, profileImg 를 생략하거나 null 로 보내면 사진이 지워진다.")
	@PatchMapping("/users/me")
	public ResponseEntity<ApiResponse<UserResponse.UpdatedMe>> updateMe(
		@AuthenticationPrincipal CustomUserDetails account,
		@Valid @RequestBody UserRequest.UpdateMe request
	) {
		UserResponse.UpdatedMe updated = UserResponse.UpdatedMe.from(
			userMemberService.updateMe(account.getId(), request));
		return ResponseEntity.ok(ApiResponse.success(updated));
	}

	@Tag(name = "User", description = "예매자 내 정보 API")
	@Operation(summary = "비밀번호 변경",
		description = "현재 비밀번호를 확인하고 새 비밀번호로 바꾼다. 지금 로그인은 유지하고(새 SESSION 쿠키가 내려간다) 다른 기기의 로그인은 끊는다. 현재 비밀번호가 틀리면 400 AUTH311 이고, "
			+ "로그인 실패와 합쳐 여러 번 틀리면 429 AUTH004 로 로그인과 변경이 잠시 막힌다. 새 비밀번호가 현재와 같으면 400 AUTH312 다.")
	@PatchMapping("/users/me/password")
	public ResponseEntity<ApiResponse<Void>> changePassword(
		@AuthenticationPrincipal CustomUserDetails account,
		@Valid @RequestBody AuthRequest.PasswordChange request,
		HttpServletRequest httpRequest,
		HttpServletResponse httpResponse
	) {
		passwordFacade.changeForUser(account.getId(), request, httpRequest, httpResponse);
		return ResponseEntity.ok(ApiResponse.noContentSuccess());
	}

	@Tag(name = "User", description = "예매자 내 정보 API")
	@Operation(summary = "회원 탈퇴",
		description = "개인정보를 지우고 탈퇴 처리한 뒤 지금 로그인(세션)을 끝낸다. 결제 대기 중이거나 아직 시작하지 않은 공연의 "
			+ "결제 완료 예매가 있으면 409 USER003 이다. (예매를 취소하거나 공연이 시작된 뒤에 탈퇴할 수 있다)")
	@DeleteMapping("/users/me")
	public ResponseEntity<ApiResponse<Void>> withdraw(
		@AuthenticationPrincipal CustomUserDetails account,
		HttpServletRequest httpRequest,
		HttpServletResponse httpResponse
	) {
		userMemberService.withdraw(account.getId());
		// 탈퇴가 커밋된 뒤에 지금 세션을 지운다. 다른 기기의 세션은 지우지 않아서 그 세션으로 내 정보를 부르면 USER_NOT_FOUND 가 난다.
		sessionAuthenticator.logout(httpRequest, httpResponse);
		return ResponseEntity.ok(ApiResponse.noContentSuccess());
	}

	// ---- 회원 관리(관리자)

	@Tag(name = "Admin - User", description = "관리자의 예매자 회원 관리 API")
	@Operation(summary = "회원 목록",
		description = "탈퇴하지 않은 회원을 최근 가입순으로 준다. 이메일은 정확히 같은 것만(대소문자 무시) 찾고, 상태(ACTIVE·SUSPENDED)를 주면 "
			+ "그 상태만 준다. 둘 다 주면 모두 맞는 회원이다. 비우거나 빈 문자열이면 그 조건은 쓰지 않는다. "
			+ "잘못된 이메일 형식·상태는 400, 한 번에 최대 20개까지 준다.")
	@GetMapping("/admin/users")
	public ResponseEntity<ApiResponse<PageResponse<UserResponse.Summary>>> userList(
		@Parameter(description = "이메일. 정확히 같은 것만. 비우면 전체")
		@RequestParam(required = false) String email,
		@Parameter(description = "상태. 비우면 전체")
		@RequestParam(required = false) UserStatus status,
		@PageableDefault(size = DEFAULT_PAGE_SIZE) Pageable pageable
	) {
		// 클라이언트가 보낸 정렬(sort)은 쓰지 않고 페이지 번호와 크기만 받는다.
		Pageable pageRequest = PageRequest.of(pageable.getPageNumber(),
			Math.min(pageable.getPageSize(), MAX_PAGE_SIZE));

		var page = userMemberService.search(email, status, pageRequest).map(UserResponse.Summary::from);
		PageResponse<UserResponse.Summary> response = PageResponse.from(page);
		return ResponseEntity.ok(ApiResponse.success(response));
	}

	@Tag(name = "Admin - User", description = "관리자의 예매자 회원 관리 API")
	@Operation(summary = "회원 정지 영향 미리보기",
		description = "지금 정지하면 전액 환불할 예매와 합계, 정지를 막는 결제 대기·공연 취소 환불 중 예매, 발송해서 환불하지 않는 예매를 준다. "
			+ "읽기만 하고 이미 정지된 회원도 상태로 보여 준다. 없거나 탈퇴한 회원은 404 다.")
	@GetMapping("/admin/users/{userId}/suspend-impact")
	public ResponseEntity<ApiResponse<UserResponse.SuspendImpact>> suspendImpact(@PathVariable Long userId) {
		UserResponse.SuspendImpact response = adminUserFacade.getImpact(userId);
		return ResponseEntity.ok(ApiResponse.success(response));
	}

	@Tag(name = "Admin - User", description = "관리자의 예매자 회원 관리 API")
	@Operation(summary = "회원 정지",
		description = "환불할 예매를 취소 규정과 상관없이 전액 환불하고(수수료 없음) 정지한다. 환불할 예매가 있으면 refundBookings 가 true 여야 한다. "
			+ "환불이 하나라도 끝나지 않으면 정지하지 않고 200 으로 status ACTIVE 와 예매별 결과를 준다. 정지하면 그 회원의 세션을 끊고 메일을 보낸다. "
			+ "이미 정지 409 USER008, 결제 대기 409 USER005, 공연 취소 환불 중 409 USER006, 환불 확인 없음 409 USER007, "
			+ "같은 회원의 다른 정지·해제와 겹치면 409 COMMON004 다.")
	@PostMapping("/admin/users/{userId}/suspend")
	public ResponseEntity<ApiResponse<UserResponse.Suspended>> suspend(
		@AuthenticationPrincipal CustomUserDetails admin,
		@PathVariable Long userId,
		@Valid @RequestBody UserRequest.Suspend request,
		HttpServletRequest httpRequest,
		HttpServletResponse httpResponse
	) {
		UserResponse.Suspended response = adminUserFacade.suspend(admin.getId(), userId, request, httpRequest,
			httpResponse);
		return ResponseEntity.ok(ApiResponse.success(response));
	}

	@Tag(name = "Admin - User", description = "관리자의 예매자 회원 관리 API")
	@Operation(summary = "회원 정지 해제",
		description = "정지를 풀고 해제 메일을 보낸다. 환불한 예매는 되돌리지 않는다. 정지된 회원이 아니면 409 USER009, "
			+ "같은 회원의 다른 정지·해제와 겹치면 409 COMMON004 다.")
	@PostMapping("/admin/users/{userId}/unsuspend")
	public ResponseEntity<ApiResponse<UserResponse.Unsuspended>> unsuspend(
		@AuthenticationPrincipal CustomUserDetails admin,
		@PathVariable Long userId,
		@Valid @RequestBody UserRequest.Unsuspend request
	) {
		UserResponse.Unsuspended response = adminUserFacade.unsuspend(admin.getId(), userId, request);
		return ResponseEntity.ok(ApiResponse.success(response));
	}
}
