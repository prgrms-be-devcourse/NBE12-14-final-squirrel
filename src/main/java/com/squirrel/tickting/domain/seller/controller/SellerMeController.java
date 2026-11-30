package com.squirrel.tickting.domain.seller.controller;

import com.squirrel.tickting.domain.auth.dto.AuthRequest;
import com.squirrel.tickting.domain.auth.facade.PasswordChangeFacade;
import com.squirrel.tickting.domain.seller.dto.SellerMemberRequest;
import com.squirrel.tickting.domain.seller.dto.SellerMemberResponse;
import com.squirrel.tickting.domain.seller.facade.SellerMemberFacade;
import com.squirrel.tickting.domain.seller.service.SellerMemberService;
import com.squirrel.tickting.global.response.ApiResponse;
import com.squirrel.tickting.global.security.CustomUserDetails;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 로그인한 판매자 본인의 계정. 조회와 비밀번호 변경은 대표·담당자 모두, 휴대폰 변경은 대표만 한다. 계정 번호는 경로로 받지 않고 로그인 정보에서 꺼낸다. */
@Tag(name = "SellerMe", description = "판매자 내 계정 API")
@RestController
@RequestMapping("/api/v1/seller/me")
@RequiredArgsConstructor
public class SellerMeController {

	private final PasswordChangeFacade passwordChangeFacade;
	private final SellerMemberService sellerMemberService;
	private final SellerMemberFacade sellerMemberFacade;

	@Operation(summary = "내 정보 조회", description = "로그인한 판매자(대표·담당자) 본인의 정보를 준다.")
	@GetMapping
	public ResponseEntity<ApiResponse<SellerMemberResponse.Member>> getMe(
		@AuthenticationPrincipal CustomUserDetails account
	) {
		SellerMemberResponse.Member me = sellerMemberService.getMe(account.getId());
		return ResponseEntity.ok(ApiResponse.success(me));
	}

	@Operation(summary = "내 휴대폰 변경 (대표)",
		description = "대표 본인의 휴대폰을 바꾼다. 담당자는 403(AUTH100)이고, 담당자 번호는 대표가 담당자 휴대폰 변경(AUTH-33)으로 바꾼다.")
	@PreAuthorize("hasRole('SELLER_OWNER')")
	@PatchMapping
	public ResponseEntity<ApiResponse<SellerMemberResponse.Member>> changePhone(
		@AuthenticationPrincipal CustomUserDetails account,
		@Valid @RequestBody SellerMemberRequest.UpdatePhone request
	) {
		SellerMemberResponse.Member me = sellerMemberFacade.changePhone(account.getBusinessId(), account.getId(),
			account.getId(), request);
		return ResponseEntity.ok(ApiResponse.success(me));
	}

	@Operation(summary = "비밀번호 변경",
		description = "대표·담당자 본인의 비밀번호를 바꾼다. 지금 로그인은 유지하고(새 SESSION 쿠키가 내려간다) 다른 기기의 로그인은 끊는다. 현재 비밀번호가 틀리면 400 AUTH311 이고, "
			+ "로그인 실패와 합쳐 여러 번 틀리면 429 AUTH004 로 로그인과 변경이 잠시 막힌다. 새 비밀번호가 현재와 같으면 400 AUTH312 다.")
	@PatchMapping("/password")
	public ResponseEntity<ApiResponse<Void>> changePassword(
		@AuthenticationPrincipal CustomUserDetails account,
		@Valid @RequestBody AuthRequest.PasswordChange request,
		HttpServletRequest httpRequest,
		HttpServletResponse httpResponse
	) {
		passwordChangeFacade.changeForSeller(account.getId(), request, httpRequest, httpResponse);
		return ResponseEntity.ok(ApiResponse.noContentSuccess());
	}
}
