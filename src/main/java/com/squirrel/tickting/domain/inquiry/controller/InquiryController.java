package com.squirrel.tickting.domain.inquiry.controller;

import com.squirrel.tickting.domain.inquiry.dto.AdminInquiryResponse;
import com.squirrel.tickting.domain.inquiry.dto.InquiryRequest;
import com.squirrel.tickting.domain.inquiry.dto.InquiryResponse;
import com.squirrel.tickting.domain.inquiry.service.InquiryService;
import com.squirrel.tickting.domain.inquiry.type.InquiryStatus;
import com.squirrel.tickting.global.response.ApiResponse;
import com.squirrel.tickting.global.response.PageResponse;
import com.squirrel.tickting.global.security.AccountType;
import com.squirrel.tickting.global.security.CustomUserDetails;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 문의 API. 예매자·판매자·관리자가 한 컨트롤러를 쓰고 역할은 경로로 나뉜다. (SecurityConfig)
 * 예매자: /api/v1/inquiries/** (예매자만), 판매자: /api/v1/seller/inquiries/** (대표·담당자), 관리자: /api/v1/admin/inquiries/**.
 * 작성자·사업체 번호는 요청이 아니라 세션에서 꺼낸다. 같은 사업체의 문의는 누가 썼든 함께 보고, 고치고 지우는 것은 작성자 본인만 한다.
 */
@Tag(name = "Inquiry", description = "문의 API")
@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class InquiryController {

	private static final int DEFAULT_PAGE_SIZE = 20;
	private static final int MAX_PAGE_SIZE = 20;

	private final InquiryService inquiryService;

	// ==================== 예매자 ====================

	@Operation(summary = "문의 유형 목록", description = "예매자가 고를 수 있는 문의 유형을 준다. 판매자 유형은 나오지 않는다.")
	@GetMapping("/inquiries/categories")
	public ResponseEntity<ApiResponse<List<InquiryResponse.Category>>> categories() {
		return ResponseEntity.ok(ApiResponse.success(inquiryService.getCategories(AccountType.USER)));
	}

	/** 작성자 번호는 요청이 아니라 토큰에서 꺼낸다. 요청으로 받으면 남의 이름으로 문의를 쓸 수 있다. */
	@Operation(summary = "문의 작성",
		description = "답변 대기 상태로 문의를 만든다. 예매는 고르지 않아도 되고, 고르면 내 예매여야 한다. 사진은 3장까지.")
	@PostMapping("/inquiries")
	public ResponseEntity<ApiResponse<InquiryResponse.Created>> create(
		@AuthenticationPrincipal CustomUserDetails account,
		@Valid @RequestBody InquiryRequest.Create request
	) {
		InquiryResponse.Created created = inquiryService.createForUser(account.getId(), request);
		return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.success(created));
	}

	@Operation(summary = "내 문의 목록", description = "최신 작성순으로 준다. 삭제한 문의는 나오지 않는다. 한 번에 최대 20개까지.")
	@GetMapping("/inquiries")
	public ResponseEntity<ApiResponse<PageResponse<InquiryResponse.Summary>>> list(
		@AuthenticationPrincipal CustomUserDetails account,
		@PageableDefault(size = DEFAULT_PAGE_SIZE) Pageable pageable
	) {
		// 정렬은 서비스가 최신 작성순으로 고정한다. 번호와 크기만 넘긴다.
		Pageable pageRequest = PageRequest.of(pageable.getPageNumber(), Math.min(pageable.getPageSize(), MAX_PAGE_SIZE));
		return ResponseEntity.ok(ApiResponse.success(
			PageResponse.from(inquiryService.getMyInquiries(account.getId(), pageRequest))));
	}

	@Operation(summary = "내 문의 상세", description = "남의 문의·삭제한 문의·없는 문의는 404 다.")
	@GetMapping("/inquiries/{inquiryId}")
	public ResponseEntity<ApiResponse<InquiryResponse.Detail>> detail(
		@AuthenticationPrincipal CustomUserDetails account,
		@Parameter(description = "문의 번호")
		@PathVariable Long inquiryId
	) {
		return ResponseEntity.ok(ApiResponse.success(inquiryService.getMyInquiry(account.getId(), inquiryId)));
	}

	@Operation(summary = "문의 수정",
		description = "답변 대기일 때만 내용을 통째로 바꾼다. 답변이 끝났으면 409, 남의 문의·삭제한 문의는 404 다.")
	@PutMapping("/inquiries/{inquiryId}")
	public ResponseEntity<ApiResponse<InquiryResponse.Detail>> update(
		@AuthenticationPrincipal CustomUserDetails account,
		@Parameter(description = "문의 번호")
		@PathVariable Long inquiryId,
		@Valid @RequestBody InquiryRequest.Update request
	) {
		return ResponseEntity.ok(ApiResponse.success(inquiryService.updateForUser(account.getId(), inquiryId, request)));
	}

	@Operation(summary = "문의 삭제",
		description = "답변 대기일 때만 지운다. 목록·상세에서 사라지고 이력은 남는다. 답변이 끝났으면 409 다.")
	@DeleteMapping("/inquiries/{inquiryId}")
	public ResponseEntity<ApiResponse<Void>> delete(
		@AuthenticationPrincipal CustomUserDetails account,
		@Parameter(description = "문의 번호")
		@PathVariable Long inquiryId
	) {
		inquiryService.deleteForUser(account.getId(), inquiryId);
		return ResponseEntity.ok(ApiResponse.noContentSuccess());
	}

	// ==================== 판매자 ====================


	@Operation(summary = "(판매자) 문의 유형 목록", description = "판매자가 고를 수 있는 문의 유형을 준다. 예매자 유형은 나오지 않는다.")
	@GetMapping("/seller/inquiries/categories")
	public ResponseEntity<ApiResponse<List<InquiryResponse.Category>>> sellerCategories() {
		return ResponseEntity.ok(ApiResponse.success(inquiryService.getCategories(AccountType.SELLER)));
	}

	@Operation(summary = "(판매자) 문의 작성",
		description = "답변 대기 상태로 문의를 만든다. 같은 사업체의 대표·담당자가 함께 본다. 사진은 3장까지.")
	@PostMapping("/seller/inquiries")
	public ResponseEntity<ApiResponse<InquiryResponse.Created>> sellerCreate(
		@AuthenticationPrincipal CustomUserDetails account,
		@Valid @RequestBody InquiryRequest.SellerCreate request
	) {
		InquiryResponse.Created created = inquiryService.createForSeller(account.getId(), account.getBusinessId(),
			request);
		return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.success(created));
	}

	@Operation(summary = "(판매자) 사업체 문의 목록",
		description = "우리 사업체의 문의(대표·담당자 모두)를 최신 작성순으로 준다. 삭제한 문의는 나오지 않는다. 한 번에 최대 20개까지.")
	@GetMapping("/seller/inquiries")
	public ResponseEntity<ApiResponse<PageResponse<InquiryResponse.SellerSummary>>> sellerList(
		@AuthenticationPrincipal CustomUserDetails account,
		@PageableDefault(size = DEFAULT_PAGE_SIZE) Pageable pageable
	) {
		// 정렬은 서비스가 최신 작성순으로 고정한다. 번호와 크기만 넘긴다.
		Pageable pageRequest = PageRequest.of(pageable.getPageNumber(), Math.min(pageable.getPageSize(), MAX_PAGE_SIZE));
		return ResponseEntity.ok(ApiResponse.success(
			PageResponse.from(inquiryService.getBusinessInquiries(account.getBusinessId(), pageRequest))));
	}

	@Operation(summary = "(판매자) 사업체 문의 상세", description = "다른 사업체의 문의·삭제한 문의·없는 문의는 404 다.")
	@GetMapping("/seller/inquiries/{inquiryId}")
	public ResponseEntity<ApiResponse<InquiryResponse.SellerDetail>> sellerDetail(
		@AuthenticationPrincipal CustomUserDetails account,
		@Parameter(description = "문의 번호")
		@PathVariable Long inquiryId
	) {
		return ResponseEntity.ok(ApiResponse.success(
			inquiryService.getBusinessInquiry(account.getBusinessId(), inquiryId)));
	}

	/** 수정·삭제는 같은 사업체라도 작성자 본인만 한다. 다른 계정이 쓴 문의는 없는 문의와 같은 404 다. */
	@Operation(summary = "(판매자) 문의 수정",
		description = "내가 쓴 문의를 답변 대기일 때만 통째로 바꾼다. 답변이 끝났으면 409, 다른 계정이 쓴 문의·삭제한 문의는 404 다.")
	@PutMapping("/seller/inquiries/{inquiryId}")
	public ResponseEntity<ApiResponse<InquiryResponse.SellerDetail>> sellerUpdate(
		@AuthenticationPrincipal CustomUserDetails account,
		@Parameter(description = "문의 번호")
		@PathVariable Long inquiryId,
		@Valid @RequestBody InquiryRequest.SellerUpdate request
	) {
		return ResponseEntity.ok(ApiResponse.success(inquiryService.updateForSeller(account.getId(), inquiryId, request)));
	}

	@Operation(summary = "(판매자) 문의 삭제",
		description = "내가 쓴 문의를 답변 대기일 때만 지운다. 목록·상세에서 사라지고 이력은 남는다. 답변이 끝났으면 409 다.")
	@DeleteMapping("/seller/inquiries/{inquiryId}")
	public ResponseEntity<ApiResponse<Void>> sellerDelete(
		@AuthenticationPrincipal CustomUserDetails account,
		@Parameter(description = "문의 번호")
		@PathVariable Long inquiryId
	) {
		inquiryService.deleteForSeller(account.getId(), inquiryId);
		return ResponseEntity.ok(ApiResponse.noContentSuccess());
	}

	// ==================== 관리자 ====================


	@Operation(summary = "(관리자) 문의 목록",
		description = "예매자·판매자 문의를 최신 작성순으로 준다(정렬은 고정, 한 번에 최대 20개). 작성자 종류·답변 상태로 거를 수 있고 "
			+ "비우면 전체다. 기본은 삭제하지 않은 문의이고, deleted=true 면 작성자가 삭제한 문의만 준다.")
	@GetMapping("/admin/inquiries")
	public ResponseEntity<ApiResponse<PageResponse<AdminInquiryResponse.Summary>>> adminList(
		@Parameter(description = "작성자 종류 (USER / SELLER). 비우면 전체")
		@RequestParam(required = false) AccountType authorType,
		@Parameter(description = "답변 상태 (WAITING / ANSWERED). 비우면 전체")
		@RequestParam(required = false) InquiryStatus status,
		@Parameter(description = "true 면 삭제된 문의만. 기본 false (삭제된 문의 제외)")
		@RequestParam(defaultValue = "false") boolean deleted,
		@PageableDefault(size = DEFAULT_PAGE_SIZE) Pageable pageable
	) {
		// 클라이언트가 보낸 정렬(sort)은 쓰지 않고 페이지 번호와 크기만 받는다.
		Pageable pageRequest = PageRequest.of(pageable.getPageNumber(),
			Math.min(pageable.getPageSize(), MAX_PAGE_SIZE));
		var page = inquiryService.searchForAdmin(authorType, status, deleted, pageRequest)
			.map(AdminInquiryResponse.Summary::from);
		return ResponseEntity.ok(ApiResponse.success(PageResponse.from(page)));
	}

	@Operation(summary = "(관리자) 문의 상세",
		description = "문의 하나와 작성·수정·삭제·답변 이력을 준다. 작성자가 삭제한 문의도 볼 수 있다. 없는 문의는 404 다.")
	@GetMapping("/admin/inquiries/{inquiryId}")
	public ResponseEntity<ApiResponse<AdminInquiryResponse.Detail>> adminDetail(
		@Parameter(description = "문의 번호")
		@PathVariable Long inquiryId
	) {
		AdminInquiryResponse.Detail response = inquiryService.getForAdmin(inquiryId, AdminInquiryResponse.Detail::of);
		return ResponseEntity.ok(ApiResponse.success(response));
	}

	@Operation(summary = "(관리자) 문의 답변",
		description = "답변 대기인 문의에 답변한다. 답변은 문의 하나에 하나뿐이고 고치거나 지울 수 없다. "
			+ "이미 답변했거나 그 사이 작성자가 지운 문의는 409, 없거나 삭제된 문의는 404 다.")
	@PostMapping("/admin/inquiries/{inquiryId}/answer")
	public ResponseEntity<ApiResponse<AdminInquiryResponse.Detail>> adminAnswer(
		@AuthenticationPrincipal CustomUserDetails admin,
		@Parameter(description = "문의 번호")
		@PathVariable Long inquiryId,
		@Valid @RequestBody InquiryRequest.Answer request
	) {
		AdminInquiryResponse.Detail response = inquiryService.answer(admin.getId(), inquiryId, request.answer(),
			AdminInquiryResponse.Detail::of);
		return ResponseEntity.ok(ApiResponse.success(response));
	}
}
