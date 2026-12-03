package com.squirrel.tickting.domain.admin.controller;

import com.squirrel.tickting.domain.admin.dto.AdminUserRequest;
import com.squirrel.tickting.domain.admin.dto.AdminUserResponse;
import com.squirrel.tickting.domain.admin.facade.AdminUserFacade;
import com.squirrel.tickting.domain.user.service.UserMemberService;
import com.squirrel.tickting.domain.user.type.UserStatus;
import com.squirrel.tickting.global.response.ApiResponse;
import com.squirrel.tickting.global.response.PageResponse;
import com.squirrel.tickting.global.security.CustomUserDetails;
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
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "Admin - User", description = "관리자의 예매자 회원 관리 API")
@RestController
@RequestMapping("/api/v1/admin/users")
@RequiredArgsConstructor
public class AdminUserController {

	/** 기본 크기와 최대 크기를 같게 둔다. 공연장 목록과 같다. */
	private static final int DEFAULT_PAGE_SIZE = 20;
	private static final int MAX_PAGE_SIZE = 20;

	private final UserMemberService userMemberService;
	/** 예매·환불·세션이 엮이는 정지·해제와 미리보기는 파사드가 한다. 목록은 서비스를 바로 부른다. */
	private final AdminUserFacade adminUserFacade;

	@Operation(summary = "회원 목록",
		description = "탈퇴하지 않은 회원을 최근 가입순으로 준다. 이메일은 정확히 같은 것만(대소문자 무시) 찾고, 상태(ACTIVE·SUSPENDED)를 주면 "
			+ "그 상태만 준다. 둘 다 주면 모두 맞는 회원이다. 비우거나 빈 문자열이면 그 조건은 쓰지 않는다. "
			+ "잘못된 이메일 형식·상태는 400, 한 번에 최대 20개까지 준다.")
	@GetMapping
	public ResponseEntity<ApiResponse<PageResponse<AdminUserResponse.Summary>>> list(
		@Parameter(description = "이메일. 정확히 같은 것만. 비우면 전체")
		@RequestParam(required = false) String email,
		@Parameter(description = "상태. 비우면 전체")
		@RequestParam(required = false) UserStatus status,
		@PageableDefault(size = DEFAULT_PAGE_SIZE) Pageable pageable
	) {
		// 클라이언트가 보낸 정렬(sort)은 쓰지 않고 페이지 번호와 크기만 받는다.
		Pageable pageRequest = PageRequest.of(pageable.getPageNumber(),
			Math.min(pageable.getPageSize(), MAX_PAGE_SIZE));

		var page = userMemberService.search(email, status, pageRequest).map(AdminUserResponse.Summary::from);
		PageResponse<AdminUserResponse.Summary> response = PageResponse.from(page);
		return ResponseEntity.ok(ApiResponse.success(response));
	}

	@Operation(summary = "회원 정지 영향 미리보기",
		description = "지금 정지하면 전액 환불할 예매와 합계, 정지를 막는 결제 대기·공연 취소 환불 중 예매, 발송해서 환불하지 않는 예매를 준다. "
			+ "읽기만 하고 이미 정지된 회원도 상태로 보여 준다. 없거나 탈퇴한 회원은 404 다.")
	@GetMapping("/{userId}/suspend-impact")
	public ResponseEntity<ApiResponse<AdminUserResponse.SuspendImpact>> suspendImpact(@PathVariable Long userId) {
		AdminUserResponse.SuspendImpact response = adminUserFacade.getImpact(userId);
		return ResponseEntity.ok(ApiResponse.success(response));
	}

	@Operation(summary = "회원 정지",
		description = "환불할 예매를 취소 규정과 상관없이 전액 환불하고(수수료 없음) 정지한다. 환불할 예매가 있으면 refundBookings 가 true 여야 한다. "
			+ "환불이 하나라도 끝나지 않으면 정지하지 않고 200 으로 status ACTIVE 와 예매별 결과를 준다. 정지하면 그 회원의 세션을 끊고 메일을 보낸다. "
			+ "이미 정지 409 USER008, 결제 대기 409 USER005, 공연 취소 환불 중 409 USER006, 환불 확인 없음 409 USER007, "
			+ "같은 회원의 다른 정지·해제와 겹치면 409 COMMON004 다.")
	@PostMapping("/{userId}/suspend")
	public ResponseEntity<ApiResponse<AdminUserResponse.Suspended>> suspend(
		@AuthenticationPrincipal CustomUserDetails admin,
		@PathVariable Long userId,
		@Valid @RequestBody AdminUserRequest.Suspend request,
		HttpServletRequest httpRequest,
		HttpServletResponse httpResponse
	) {
		AdminUserResponse.Suspended response = adminUserFacade.suspend(admin.getId(), userId, request, httpRequest,
			httpResponse);
		return ResponseEntity.ok(ApiResponse.success(response));
	}

	@Operation(summary = "회원 정지 해제",
		description = "정지를 풀고 해제 메일을 보낸다. 환불한 예매는 되돌리지 않는다. 정지된 회원이 아니면 409 USER009, "
			+ "같은 회원의 다른 정지·해제와 겹치면 409 COMMON004 다.")
	@PostMapping("/{userId}/unsuspend")
	public ResponseEntity<ApiResponse<AdminUserResponse.Unsuspended>> unsuspend(
		@AuthenticationPrincipal CustomUserDetails admin,
		@PathVariable Long userId,
		@Valid @RequestBody AdminUserRequest.Unsuspend request
	) {
		AdminUserResponse.Unsuspended response = adminUserFacade.unsuspend(admin.getId(), userId, request);
		return ResponseEntity.ok(ApiResponse.success(response));
	}
}
