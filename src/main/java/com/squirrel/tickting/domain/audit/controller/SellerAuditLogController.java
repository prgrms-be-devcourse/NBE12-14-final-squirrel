package com.squirrel.tickting.domain.audit.controller;

import com.squirrel.tickting.domain.audit.dto.SellerAuditLogResponse;
import com.squirrel.tickting.domain.audit.service.AuditLogService;
import com.squirrel.tickting.global.response.ApiResponse;
import com.squirrel.tickting.global.response.PageResponse;
import com.squirrel.tickting.global.security.CustomUserDetails;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 내 사업체 변경 이력. 실제로 공연을 만지는 담당자도 "누가 바꿨는지" 확인해야 해서 대표·담당자 모두 쓴다.
 * (SecurityConfig 의 /api/v1/seller/**) 사업체 번호는 요청이 아니라 세션에서 꺼낸다.
 */
@Tag(name = "SellerAuditLog", description = "판매자 변경 이력 API")
@RestController
@RequestMapping("/api/v1/seller/audit-logs")
@RequiredArgsConstructor
public class SellerAuditLogController {

	private static final int DEFAULT_PAGE_SIZE = 20;
	private static final int MAX_PAGE_SIZE = 20;

	private final AuditLogService auditLogService;

	@Operation(summary = "내 사업체 변경 이력",
		description = "우리 사업체의 변경 내역(변경 전·후 값)을 최신순으로 준다. 관리자가 우리 회차·공연을 바꾼 것도 들어간다. 한 번에 최대 20개까지.")
	@GetMapping
	public ResponseEntity<ApiResponse<PageResponse<SellerAuditLogResponse.Summary>>> list(
		@AuthenticationPrincipal CustomUserDetails account,
		@PageableDefault(size = DEFAULT_PAGE_SIZE) Pageable pageable
	) {
		// 정렬은 서비스가 최신순으로 고정한다. 번호와 크기만 넘긴다.
		Pageable pageRequest = PageRequest.of(pageable.getPageNumber(), Math.min(pageable.getPageSize(), MAX_PAGE_SIZE));
		return ResponseEntity.ok(ApiResponse.success(
			PageResponse.from(auditLogService.getBusinessHistories(account.getBusinessId(), pageRequest))));
	}
}
