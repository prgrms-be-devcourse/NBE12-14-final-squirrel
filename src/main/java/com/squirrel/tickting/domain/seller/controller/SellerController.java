package com.squirrel.tickting.domain.seller.controller;

import com.squirrel.tickting.domain.auth.dto.AuthRequest;
import com.squirrel.tickting.domain.auth.facade.PasswordFacade;
import com.squirrel.tickting.domain.seller.dto.SellerRequest;
import com.squirrel.tickting.domain.seller.dto.SellerResponse;
import com.squirrel.tickting.domain.seller.facade.SellerInvitationFacade;
import com.squirrel.tickting.domain.seller.service.SellerBusinessService;
import com.squirrel.tickting.domain.seller.service.SellerInvitationService;
import com.squirrel.tickting.domain.seller.service.SellerMemberService;
import com.squirrel.tickting.domain.seller.type.SellerBusinessSearchStatus;
import com.squirrel.tickting.global.response.ApiResponse;
import com.squirrel.tickting.global.response.PageResponse;
import com.squirrel.tickting.global.security.CustomUserDetails;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 판매자 도메인 API. 사업체 심사(관리자), 담당자 초대·관리, 판매자 내 계정. 비밀번호 변경은 PasswordFacade 가 한다. */
@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class SellerController {

	/** 한 번에 너무 많이 긁어가지 못하게 사업체 목록은 20개까지만 준다. (공통 설정은 50) */
	private static final int DEFAULT_PAGE_SIZE = 10;
	private static final int MAX_PAGE_SIZE = 20;

	private final SellerBusinessService sellerBusinessService;
	private final SellerMemberService sellerMemberService;
	private final SellerInvitationService sellerInvitationService;
	private final SellerInvitationFacade sellerInvitationFacade;
	private final PasswordFacade passwordFacade;

	// ---- 사업체 가입 신청 심사(관리자). 승인·반려는 서비스가 감사 로그까지 한 트랜잭션으로 남긴다.

	@Tag(name = "Admin - Seller Business", description = "관리자의 판매자 사업체 관리 API")
	@Operation(summary = "사업체 목록·검색",
		description = "상호·대표자명·사업자번호에서 검색어를 부분 일치로 찾는다. 상태를 주지 않으면 승인 대기만 보이고, "
			+ "ALL 이면 모든 상태가 보인다. 최신 신청이 먼저 나오고(정렬은 고정) 한 번에 최대 20개까지 준다.")
	@GetMapping("/admin/seller-businesses")
	public ResponseEntity<ApiResponse<PageResponse<SellerResponse.Summary>>> businessList(
		@Parameter(description = "검색어. 비우면 전체")
		@RequestParam(required = false) String keyword,
		@Parameter(description = "상태. 기본 PENDING, ALL 은 전체")
		@RequestParam(defaultValue = "PENDING") SellerBusinessSearchStatus status,
		@PageableDefault(size = DEFAULT_PAGE_SIZE) Pageable pageable
	) {
		// 클라이언트가 보낸 정렬(sort)은 쓰지 않고 페이지 번호와 크기만 받는다.
		Pageable pageRequest = PageRequest.of(pageable.getPageNumber(),
			Math.min(pageable.getPageSize(), MAX_PAGE_SIZE));

		var page = sellerBusinessService.search(status, keyword, pageRequest)
			.map(SellerResponse.Summary::from);
		PageResponse<SellerResponse.Summary> response = PageResponse.from(page);
		return ResponseEntity.ok(ApiResponse.success(response));
	}

	@Tag(name = "Admin - Seller Business", description = "관리자의 판매자 사업체 관리 API")
	@Operation(summary = "사업체 상세",
		description = "승인·반려를 판단할 사업체 정보와 신청과 함께 가입한 대표 계정(이메일·휴대폰·상태)을 준다. "
			+ "비밀번호는 주지 않는다. 없는 사업체는 404.")
	@GetMapping("/admin/seller-businesses/{businessId}")
	public ResponseEntity<ApiResponse<SellerResponse.Detail>> businessDetail(@PathVariable Long businessId) {
		SellerResponse.Detail response = SellerResponse.Detail.from(
			sellerBusinessService.getDetail(businessId));
		return ResponseEntity.ok(ApiResponse.success(response));
	}

	@Tag(name = "Admin - Seller Business", description = "관리자의 판매자 사업체 관리 API")
	@Operation(summary = "사업체 승인",
		description = "승인 대기 사업체를 승인한다. 승인하면 대표 계정이 로그인할 수 있다. "
			+ "처리한 관리자와 시각이 기록되고 감사 로그가 남는다. 이미 처리된 사업체는 409, 없으면 404.")
	@PostMapping("/admin/seller-businesses/{businessId}/approve")
	public ResponseEntity<ApiResponse<SellerResponse.Approval>> approve(
		@AuthenticationPrincipal CustomUserDetails admin,
		@PathVariable Long businessId
	) {
		SellerResponse.Approval response = SellerResponse.Approval.from(
			sellerBusinessService.approve(admin.getId(), businessId));
		return ResponseEntity.ok(ApiResponse.success(response));
	}

	@Tag(name = "Admin - Seller Business", description = "관리자의 판매자 사업체 관리 API")
	@Operation(summary = "사업체 반려",
		description = "승인 대기 사업체를 사유와 함께 반려한다. 반려된 사업체는 같은 사업자번호로 다시 신청할 수 없다. "
			+ "처리한 관리자와 시각이 기록되고 감사 로그가 남는다. 이미 처리된 사업체는 409, 없으면 404.")
	@PostMapping("/admin/seller-businesses/{businessId}/reject")
	public ResponseEntity<ApiResponse<SellerResponse.Rejection>> reject(
		@AuthenticationPrincipal CustomUserDetails admin,
		@PathVariable Long businessId,
		@Valid @RequestBody SellerRequest.Reject request
	) {
		SellerResponse.Rejection response = SellerResponse.Rejection.from(
			sellerBusinessService.reject(admin.getId(), businessId, request.reason()));
		return ResponseEntity.ok(ApiResponse.success(response));
	}

	// ---- 담당자 초대
	// 담당자 초대. 보내기는 판매자 대표만 쓰는 /api/v1/seller 경로이고, 링크 확인·가입은 로그인 전에 부르는 /api/v1/auth 경로다. 두 경로 모두 SecurityConfig 의 규칙(판매자 / permitAll)에 이미 들어 있다. 링크 확인·가입은 초대(seller 도메인)만 다뤄서 파사드 없이 서비스를 바로 부른다.

	@Tag(name = "SellerInvitation", description = "담당자 초대 API")
	@Operation(summary = "담당자 초대 (대표)",
		description = "담당자 이메일로 초대 링크(72시간)를 보낸다. 발송을 접수하면 바로 응답하며 200 은 메일이 도착했다는 뜻이 아니다. "
			+ "같은 이메일로 다시 초대하면 이전 링크는 무효가 된다. 대표가 아니면 403(AUTH100), 이미 판매자 계정이 있는 이메일이면 409(SELLER000), "
			+ "발송 대기가 가득 차면 503(AUTH304)이다.")
	@PreAuthorize("hasRole('SELLER_OWNER')")
	@PostMapping("/seller/invitations")
	public ResponseEntity<ApiResponse<SellerResponse.Invited>> invite(
		@AuthenticationPrincipal CustomUserDetails account,
		@Valid @RequestBody SellerRequest.Invite request
	) {
		SellerResponse.Invited invited = sellerInvitationFacade.invite(account.getBusinessId(), account.getId(),
			request);
		return ResponseEntity.ok(ApiResponse.success(invited));
	}

	@Tag(name = "SellerInvitation", description = "담당자 초대 API")
	@Operation(summary = "초대 링크 확인",
		description = "링크가 유효한지와 가입할 이메일·회사 이름을 알려 주고 토큰을 소모하지 않는다. 만료·사용됨·다시 초대해서 무효·없는 토큰은 모두 200 + valid=false 이다.")
	@PostMapping("/auth/sellers/invitations/validate")
	public ResponseEntity<ApiResponse<SellerResponse.Validity>> validateInvitation(
		@Valid @RequestBody SellerRequest.Validate request
	) {
		return ResponseEntity.ok(ApiResponse.success(sellerInvitationService.validate(request)));
	}

	@Tag(name = "SellerInvitation", description = "담당자 초대 API")
	@Operation(summary = "담당자 가입",
		description = "초대 링크의 토큰으로 초대한 회사의 담당자 계정을 만든다. 이메일은 초대받은 이메일 그대로다. 자동 로그인은 하지 않는다. "
			+ "같은 링크로 동시에 요청해도 한 번만 성공한다. 비밀번호 확인이 다르면 400(AUTH005), 링크가 없거나 만료·사용됨·무효면 400(SELLER008), "
			+ "그 사이 같은 이메일의 판매자 계정이 생겼으면 409(SELLER000)이고 이때 링크는 소모되지 않는다.")
	@PostMapping("/auth/sellers/invitations/accept")
	public ResponseEntity<ApiResponse<SellerResponse.Accepted>> acceptInvitation(
		@Valid @RequestBody SellerRequest.Accept request
	) {
		return ResponseEntity.ok(ApiResponse.success(sellerInvitationService.accept(request)));
	}

	// ---- 담당자 관리
	// 담당자 관리. 목록은 같은 회사 판매자 누구나 보고, 비활성화·복구·휴대폰 변경은 대표만 한다. (/api/v1/seller 라서 SecurityConfig 의 판매자 규칙에 이미 들어 있다) 사업체 번호는 로그인 정보에서 꺼내서, 다른 회사 계정은 목록에 나오지 않고 없는 계정과 같은 404 다.

	@Tag(name = "SellerMember", description = "담당자 관리 API")
	@Operation(summary = "담당자 목록", description = "내 회사의 모든 계정(대표 포함, 비활성 포함). 대표가 먼저, 나머지는 만든 순서다. 대표·담당자 모두 볼 수 있다.")
	@GetMapping("/seller/members")
	public ResponseEntity<ApiResponse<List<SellerResponse.Member>>> getMembers(
		@AuthenticationPrincipal CustomUserDetails account
	) {
		return ResponseEntity.ok(ApiResponse.success(sellerMemberService.getMembers(account.getBusinessId())));
	}

	@Tag(name = "SellerMember", description = "담당자 관리 API")
	@Operation(summary = "담당자 비활성화 (대표)",
		description = "계정은 지우지 않고 비활성으로 바꾼다. 이미 로그인해 있던 세션도 다음 요청에서 401(AUTH003)이 된다. "
			+ "없거나 다른 회사 계정이면 404(SELLER009), 대표 계정이면 400(SELLER010), 이미 비활성이면 409(SELLER011)이다.")
	@PreAuthorize("hasRole('SELLER_OWNER')")
	@PostMapping("/seller/members/{memberId}/deactivate")
	public ResponseEntity<ApiResponse<SellerResponse.Member>> deactivate(
		@AuthenticationPrincipal CustomUserDetails account,
		@PathVariable Long memberId
	) {
		return ResponseEntity.ok(ApiResponse.success(
			sellerMemberService.deactivate(account.getBusinessId(), account.getId(), memberId)));
	}

	@Tag(name = "SellerMember", description = "담당자 관리 API")
	@Operation(summary = "담당자 복구 (대표)",
		description = "비활성 담당자를 사용 중으로 바꾼다. 비밀번호는 예전 그대로다. 없거나 다른 회사 계정이면 404(SELLER009), 이미 활성이면 409(SELLER012), "
			+ "그 이메일의 활성 계정이 다른 회사에 있으면 409(SELLER013)이다.")
	@PreAuthorize("hasRole('SELLER_OWNER')")
	@PostMapping("/seller/members/{memberId}/reactivate")
	public ResponseEntity<ApiResponse<SellerResponse.Member>> reactivate(
		@AuthenticationPrincipal CustomUserDetails account,
		@PathVariable Long memberId
	) {
		return ResponseEntity.ok(ApiResponse.success(
			sellerMemberService.reactivate(account.getBusinessId(), account.getId(), memberId)));
	}

	@Tag(name = "SellerMember", description = "담당자 관리 API")
	@Operation(summary = "담당자 휴대폰 변경 (대표)",
		description = "내 회사의 사용 중인 계정의 휴대폰을 바꾼다. 없거나 다른 회사 계정이면 404(SELLER009), 비활성 계정이면 409(SELLER011)이다.")
	@PreAuthorize("hasRole('SELLER_OWNER')")
	@PatchMapping("/seller/members/{memberId}")
	public ResponseEntity<ApiResponse<SellerResponse.Member>> changeMemberPhone(
		@AuthenticationPrincipal CustomUserDetails account,
		@PathVariable Long memberId,
		@Valid @RequestBody SellerRequest.UpdatePhone request
	) {
		SellerResponse.Member member = sellerMemberService.changePhone(account.getBusinessId(), account.getId(),
			memberId, request);
		return ResponseEntity.ok(ApiResponse.success(member));
	}

	// ---- 내 계정
	// 로그인한 판매자 본인의 계정. 조회와 비밀번호 변경은 대표·담당자 모두, 휴대폰 변경은 대표만 한다. 계정 번호는 경로로 받지 않고 로그인 정보에서 꺼낸다.

	@Tag(name = "SellerMe", description = "판매자 내 계정 API")
	@Operation(summary = "내 정보 조회", description = "로그인한 판매자(대표·담당자) 본인의 정보를 준다.")
	@GetMapping("/seller/me")
	public ResponseEntity<ApiResponse<SellerResponse.Member>> getMe(
		@AuthenticationPrincipal CustomUserDetails account
	) {
		SellerResponse.Member me = sellerMemberService.getMe(account.getId());
		return ResponseEntity.ok(ApiResponse.success(me));
	}

	@Tag(name = "SellerMe", description = "판매자 내 계정 API")
	@Operation(summary = "내 휴대폰 변경 (대표)",
		description = "대표 본인의 휴대폰을 바꾼다. 담당자는 403(AUTH100)이고, 담당자 번호는 대표가 담당자 휴대폰 변경(AUTH-33)으로 바꾼다.")
	@PreAuthorize("hasRole('SELLER_OWNER')")
	@PatchMapping("/seller/me")
	public ResponseEntity<ApiResponse<SellerResponse.Member>> changeMyPhone(
		@AuthenticationPrincipal CustomUserDetails account,
		@Valid @RequestBody SellerRequest.UpdatePhone request
	) {
		SellerResponse.Member me = sellerMemberService.changePhone(account.getBusinessId(), account.getId(),
			account.getId(), request);
		return ResponseEntity.ok(ApiResponse.success(me));
	}

	@Tag(name = "SellerMe", description = "판매자 내 계정 API")
	@Operation(summary = "비밀번호 변경",
		description = "대표·담당자 본인의 비밀번호를 바꾼다. 지금 로그인은 유지하고(새 SESSION 쿠키가 내려간다) 다른 기기의 로그인은 끊는다. 현재 비밀번호가 틀리면 400 AUTH311 이고, "
			+ "로그인 실패와 합쳐 여러 번 틀리면 429 AUTH004 로 로그인과 변경이 잠시 막힌다. 새 비밀번호가 현재와 같으면 400 AUTH312 다.")
	@PatchMapping("/seller/me/password")
	public ResponseEntity<ApiResponse<Void>> changePassword(
		@AuthenticationPrincipal CustomUserDetails account,
		@Valid @RequestBody AuthRequest.PasswordChange request,
		HttpServletRequest httpRequest,
		HttpServletResponse httpResponse
	) {
		passwordFacade.changeForSeller(account.getId(), request, httpRequest, httpResponse);
		return ResponseEntity.ok(ApiResponse.noContentSuccess());
	}
}
