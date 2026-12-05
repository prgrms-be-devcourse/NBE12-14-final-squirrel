package com.squirrel.tickting.domain.payment.controller;

import com.squirrel.tickting.domain.payment.dto.PaymentRequest;
import com.squirrel.tickting.domain.payment.dto.PaymentResponse;
import com.squirrel.tickting.domain.payment.facade.PaymentFacade;
import com.squirrel.tickting.domain.payment.facade.RefundFacade;
import com.squirrel.tickting.domain.payment.service.RefundService;
import com.squirrel.tickting.domain.payment.type.RefundStatus;
import com.squirrel.tickting.global.response.ApiResponse;
import com.squirrel.tickting.global.response.PageResponse;
import com.squirrel.tickting.global.security.CustomUserDetails;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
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

@Tag(name = "Payment", description = "예매자 결제 API")
@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class PaymentController {

	private static final int DEFAULT_PAGE_SIZE = 20;
	private static final int MAX_PAGE_SIZE = 20;

	private final PaymentFacade paymentFacade;
	/** 환불 재처리는 감사 로그와 함께 처리하므로 파사드로 부른다. 조회는 서비스를 바로 부른다. */
	private final RefundFacade refundFacade;
	private final RefundService refundService;

	/** 예매자 번호는 요청이 아니라 토큰에서 꺼낸다. 남의 예매 번호를 넣어도 내 예매가 아니면 404 다. */
	@Operation(summary = "결제 준비",
		description = "수령 방법·배송 정보를 확정하고 결제 준비(READY) 건을 만든다. 이미 준비 건이 있으면 같은 주문 ID 를 다시 돌려준다.")
	@PostMapping("/bookings/{bookingId}/payments")
	public ResponseEntity<ApiResponse<PaymentResponse.Prepared>> prepare(
		@AuthenticationPrincipal CustomUserDetails account,
		@PathVariable Long bookingId,
		@Valid @RequestBody PaymentRequest.Prepare request
	) {
		PaymentResponse.Prepared prepared = paymentFacade.prepare(account.getId(), bookingId, request);
		return ResponseEntity.ok(ApiResponse.success(prepared));
	}

	/** 결제 금액은 요청으로 받은 값을 믿지 않는다. 서버가 저장한 금액과 비교만 하고 토스에도 저장한 금액을 보낸다. */
	@Operation(summary = "결제 승인",
		description = "토스 결제창이 성공한 뒤 paymentKey·orderId·amount 로 호출한다. 검증 → 토스 승인 → 예매 결제 완료(PAID)·좌석 판매 완료(SOLD)."
			+ " 토스 통신 오류로 승인 여부를 모르면 502 이고, 결제는 승인 중으로 남아 서버가 확정한다.")
	@PostMapping("/payments/confirm")
	public ResponseEntity<ApiResponse<PaymentResponse.Confirmed>> confirm(
		@AuthenticationPrincipal CustomUserDetails account,
		@Valid @RequestBody PaymentRequest.Confirm request
	) {
		PaymentResponse.Confirmed confirmed = paymentFacade.confirm(account.getId(), request);
		return ResponseEntity.ok(ApiResponse.success(confirmed));
	}

	// 관리자: 환불 실패 목록과 수동 재처리

	@Tag(name = "Admin - Refund", description = "관리자의 환불 관리 API")
	@Operation(summary = "환불 실패 목록 (ADM-05)",
		description = "기본은 자동 재시도를 다 쓰고도 실패한 환불, 즉 사람이 처리해야 하는 것만 준다. "
			+ "exhaustedOnly=false 면 재시도 중인 것까지 보인다. 오래 기다린 요청부터 나오고(정렬은 고정) 한 번에 최대 20개까지 준다.")
	@GetMapping("/admin/refunds")
	public ResponseEntity<ApiResponse<PageResponse<PaymentResponse.RefundSummary>>> refunds(
		@Parameter(description = "상태. 기본 FAILED")
		@RequestParam(defaultValue = "FAILED") RefundStatus status,
		@Parameter(description = "자동 재시도를 다 쓴 것만 볼지. 기본 true")
		@RequestParam(defaultValue = "true") boolean exhaustedOnly,
		@PageableDefault(size = DEFAULT_PAGE_SIZE) Pageable pageable
	) {
		// 클라이언트가 보낸 정렬(sort)은 쓰지 않고 페이지 번호와 크기만 받는다.
		Pageable pageRequest = PageRequest.of(pageable.getPageNumber(),
			Math.min(pageable.getPageSize(), MAX_PAGE_SIZE));

		var page = refundService.searchForAdmin(status, exhaustedOnly, pageRequest)
			.map(PaymentResponse.RefundSummary::from);
		return ResponseEntity.ok(ApiResponse.success(PageResponse.from(page)));
	}

	@Tag(name = "Admin - Refund", description = "관리자의 환불 관리 API")
	@Operation(summary = "환불 수동 재처리 (ADM-06)",
		description = "실패한 환불을 처음과 같은 멱등키로 토스에 다시 보내고 감사 로그를 남긴다. 토스가 또 실패해도 200 이고 "
			+ "status 가 FAILED 다. 없으면 404, 처리 중이거나 실패가 아니거나 요청한 지 15일이 지났으면 409.")
	@PostMapping("/admin/refunds/{refundId}/retry")
	public ResponseEntity<ApiResponse<PaymentResponse.RefundRetried>> retryRefund(
		@AuthenticationPrincipal CustomUserDetails admin,
		@PathVariable Long refundId
	) {
		return ResponseEntity.ok(ApiResponse.success(refundFacade.retryManually(admin.getId(), refundId)));
	}
}
