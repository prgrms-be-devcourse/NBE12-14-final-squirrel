package com.squirrel.tickting.domain.performance.controller;

import com.squirrel.tickting.domain.performance.dto.SellerCancelPolicyRequest;
import com.squirrel.tickting.domain.performance.dto.SellerCancelPolicyResponse;
import com.squirrel.tickting.domain.performance.dto.SellerGradeRequest;
import com.squirrel.tickting.domain.performance.dto.SellerGradeResponse;
import com.squirrel.tickting.domain.performance.dto.SellerPerformanceRequest;
import com.squirrel.tickting.domain.performance.dto.SellerPerformanceResponse;
import com.squirrel.tickting.domain.performance.facade.SellerPerformanceFacade;
import com.squirrel.tickting.domain.performance.service.CancelPolicyService;
import com.squirrel.tickting.domain.performance.service.GradeService;
import com.squirrel.tickting.domain.performance.service.SellerPerformanceService;
import com.squirrel.tickting.domain.performance.service.SellerScheduleService;
import com.squirrel.tickting.domain.performance.type.PerformanceStatus;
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
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 판매자의 내 공연·회차·취소 규정. 사업체 번호는 경로나 본문으로 받지 않고 항상 토큰에서 꺼낸다. */
@Tag(name = "Seller - Performance", description = "판매자의 내 공연 API")
@RestController
@RequestMapping("/api/v1/seller")
@RequiredArgsConstructor
public class SellerPerformanceController {

	/** 기본 크기와 최대 크기를 같게 둔다. 더 크게 요청해도 에러 없이 이 값으로 줄어든다. (공통 설정의 최대는 50) */
	private static final int DEFAULT_PAGE_SIZE = 20;
	private static final int MAX_PAGE_SIZE = 20;

	/** 쓰기는 감사 로그와 락을 함께 맡는 파사드를, 조회는 서비스를 바로 부른다. */
	private final SellerPerformanceFacade sellerPerformanceFacade;
	private final SellerPerformanceService sellerPerformanceService;
	private final SellerScheduleService sellerScheduleService;
	private final GradeService gradeService;
	private final CancelPolicyService cancelPolicyService;

	/** 사업체 번호를 경로나 쿼리로 받지 않고 토큰에서 꺼낸다. 받으면 남의 사업체 번호를 넣어 볼 수 있기 때문이다. */
	@Operation(summary = "내 공연 목록",
		description = "로그인한 판매자 사업체의 공연 목록이다. 상태를 주지 않으면 취소된 공연까지 모두 나온다. "
			+ "최신 등록이 먼저 나오고(정렬은 고정) 한 번에 최대 20개까지 준다. 판매자 토큰만 쓸 수 있다.")
	@GetMapping("/performances")
	public ResponseEntity<ApiResponse<PageResponse<SellerPerformanceResponse.Summary>>> list(
		@AuthenticationPrincipal CustomUserDetails account,
		@Parameter(description = "공연 상태. 비우면 전체")
		@RequestParam(required = false) PerformanceStatus status,
		@PageableDefault(size = DEFAULT_PAGE_SIZE) Pageable pageable
	) {
		// 클라이언트가 보낸 정렬(sort)은 쓰지 않고 페이지 번호와 크기만 받는다.
		Pageable pageRequest = PageRequest.of(pageable.getPageNumber(),
			Math.min(pageable.getPageSize(), MAX_PAGE_SIZE));

		PageResponse<SellerPerformanceResponse.Summary> response = PageResponse.from(
			sellerPerformanceService.searchMine(account.getBusinessId(), status, pageRequest));
		return ResponseEntity.ok(ApiResponse.success(response));
	}

	/** 사업체 번호와 등록자는 본문으로 받지 않고 토큰에서 꺼낸다. 대표·담당자 모두 등록할 수 있다. */
	@Operation(summary = "공연 등록",
		description = "공연을 작성 중(DRAFT)으로 등록하고 공연장의 모든 구역을 미설정(UNSET)으로 만든다. "
			+ "판매 필드는 비워 둘 수 있고 공개 때 모두 채워져 있어야 한다. "
			+ "취소 규정은 서비스 기본 규정이나 내 사업체 규정만 고를 수 있다.")
	@PostMapping("/performances")
	public ResponseEntity<ApiResponse<SellerPerformanceResponse.Created>> register(
		@AuthenticationPrincipal CustomUserDetails account,
		@Valid @RequestBody SellerPerformanceRequest.Save request
	) {
		SellerPerformanceResponse.Created response = sellerPerformanceFacade.register(account.getBusinessId(),
			account.getId(), request);
		return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.success(response));
	}

	@Operation(summary = "내 공연 상세",
		description = "로그인한 판매자 사업체의 공연 상세다. 다른 사업체의 공연이거나 없는 공연은 모두 404 이다.")
	@GetMapping("/performances/{performanceId}")
	public ResponseEntity<ApiResponse<SellerPerformanceResponse.Detail>> detail(
		@AuthenticationPrincipal CustomUserDetails account,
		@PathVariable Long performanceId
	) {
		SellerPerformanceResponse.Detail response = sellerPerformanceService.getMine(account.getBusinessId(),
			performanceId);
		return ResponseEntity.ok(ApiResponse.success(response));
	}

	@Operation(summary = "공연 판매 현황",
		description = "회차별 판매 좌석 상태 개수를 준다. 취소·연기·중지 회차도 공연 일시 빠른 순으로 모두 나온다. "
			+ "판매 좌석을 아직 만들지 않은 회차는 seatsGenerated=false 이고 좌석 수는 null 이다. "
			+ "총 좌석은 공연장 좌석 수다. 임시 점유(heldSeats)는 지금 상태 그대로라 만료됐지만 정리 전인 좌석(길어야 1분 정도)도 센다. "
			+ "취소·작성 중 공연도 조회할 수 있고 남의 공연은 404 다. 대표·담당자 모두 쓸 수 있다.")
	@GetMapping("/performances/{performanceId}/sales")
	public ResponseEntity<ApiResponse<SellerPerformanceResponse.Sales>> sales(
		@AuthenticationPrincipal CustomUserDetails account,
		@PathVariable Long performanceId
	) {
		SellerPerformanceResponse.Sales response = sellerPerformanceService.getSales(account.getBusinessId(),
			performanceId);
		return ResponseEntity.ok(ApiResponse.success(response));
	}

	/** 공연장·취소 규정·예매·판매 좌석을 함께 다뤄 파사드를 부른다. 사업체 번호는 토큰에서 꺼낸다. 대표·담당자 모두 수정할 수 있다. */
	@Operation(summary = "공연 수정",
		description = "공연 등록과 같은 본문으로 공연과 상세 이미지를 전체 교체한다. 취소된 공연은 409 다. "
			+ "공개(PUBLISHED)된 공연은 공연장·취소 규정을 다른 값으로 바꿀 수 없고(같은 값을 보내는 것은 된다, 409), "
			+ "판매 오픈·종료·1인 최대 매수·수령 방법·예매 수수료를 비울 수 없다. 판매 오픈 전에는 오픈을 옮길 수 있고 "
			+ "새 오픈이 3시간(임시) 넘게 남아야 하며, 오픈 후에는 오픈 일시를 바꿀 수 없다(409). 판매 종료는 늘리든 줄이든 지금보다 늦으면 된다. "
			+ "공개 후에도 모든 회차는 판매 오픈보다 늦게 시작하고 판매 종료는 마지막 회차 시작보다 늦지 않아야 한다. "
			+ "좌석을 차지한 예매(결제 대기·결제 완료·일부 취소)가 있으면 1인 최대 매수를 줄일 수 없다(409). "
			+ "작성 중에는 공연장을 바꿀 수 있고, 바꾸면 구역 설정이 새 공연장 기준 미설정(UNSET)으로 초기화되고(등급은 유지) "
			+ "판매 좌석(판매자 보류석 포함)이 지워져 스케줄러가 새 공연장으로 다시 만든다. "
			+ "공연장을 바꾸거나 러닝타임을 늘릴 때는 같은 공연장의 다른 회차와 시간(시작부터 러닝타임 + 1시간, 임시)이 겹치면 409 다. "
			+ "다른 사업체의 공연이거나 없는 공연은 404 다. 같은 공연의 등급·구역 수정, 공개, 판매 좌석 생성과 겹쳐 공연 락을 1초 안에 잡지 못하면 409 COMMON004(잠시 후 다시 시도)다.")
	@PutMapping("/performances/{performanceId}")
	public ResponseEntity<ApiResponse<SellerPerformanceResponse.Updated>> update(
		@AuthenticationPrincipal CustomUserDetails account,
		@PathVariable Long performanceId,
		@Valid @RequestBody SellerPerformanceRequest.Save request
	) {
		SellerPerformanceResponse.Updated response = sellerPerformanceFacade.update(account.getBusinessId(),
			account.getId(), performanceId, request);
		return ResponseEntity.ok(ApiResponse.success(response));
	}

	/** 감사 로그를 함께 남겨 파사드를 부른다. 대표·담당자 모두 공개할 수 있다. */
	@Operation(summary = "공연 공개",
		description = "작성 중(DRAFT) 공연을 공개(PUBLISHED)한다. 공개하면 구역·등급·취소 규정을 되돌릴 수 없다. "
			+ "판매 오픈·종료·1인 최대 매수·수령 방법·예매 수수료가 모두 설정되어 있고, 판매 종료가 지나지 않았고, "
			+ "판매 오픈까지 3시간 이상(임시) 남아 있어야 한다. 취소되지 않은 회차가 하나 이상 있고 모든 회차가 판매 오픈보다 늦게 시작하며 "
			+ "판매 종료가 마지막 회차 시작보다 늦지 않아야 한다. 설정하지 않은(UNSET) 구역이 없고 판매할(ASSIGNED) 구역이 하나 이상 있어야 하며 "
			+ "전석과 다른 등급이 함께 지정되면 안 된다. 조건을 어기면 400(전석 섞임은 409)이고 문제 구역·회차는 메시지에 나온다. "
			+ "작성 중이 아니면 409 다. 다른 사업체의 공연이거나 없는 공연은 404 다. "
			+ "공연 수정과 겹치면 잠시 기다리고, 1초 안에 끝나지 않으면 409 COMMON004(잠시 후 다시 시도)다.")
	@PostMapping("/performances/{performanceId}/publish")
	public ResponseEntity<ApiResponse<SellerPerformanceResponse.Published>> publish(
		@AuthenticationPrincipal CustomUserDetails account,
		@PathVariable Long performanceId
	) {
		SellerPerformanceResponse.Published response = sellerPerformanceFacade.publish(account.getBusinessId(),
			account.getId(), performanceId);
		return ResponseEntity.ok(ApiResponse.success(response));
	}

	/** 감사 로그와 환불 대상 수가 다른 도메인이라 파사드를 부른다. 대표·담당자 모두 취소할 수 있다. */
	@Operation(summary = "공연 취소",
		description = "공개(PUBLISHED)된 공연을 취소한다. 되돌릴 수 없다. 아직 시작하지 않은 회차와 일정 미정으로 연기한 회차를 취소하고, "
			+ "이미 시작한 회차와 그 예매는 그대로 둔다. 취소 사유(500자 이하)가 필요하다(400). 이미 취소한 공연, 작성 중 공연(삭제를 쓴다), "
			+ "취소되지 않은 회차가 모두 시작한 공연은 409 다. 회차가 없거나 모두 따로 취소한 공연은 취소할 수 있다. "
			+ "응답의 refundRequestedCount 는 이번에 취소한 회차의 결제 완료·일부 취소 예매 수다. 환불은 수수료 없이 이 요청 뒤에 차례로 처리하고, "
			+ "예매는 환불에 성공한 뒤에 취소로 바뀐다. 다른 사업체의 공연이거나 없는 공연은 404 다. "
			+ "같은 공연의 다른 변경과 겹쳐 1초 안에 끝나지 않으면 409 COMMON004(잠시 후 다시 시도)다.")
	@PostMapping("/performances/{performanceId}/cancel")
	public ResponseEntity<ApiResponse<SellerPerformanceResponse.Canceled>> cancel(
		@AuthenticationPrincipal CustomUserDetails account,
		@PathVariable Long performanceId,
		@Valid @RequestBody SellerPerformanceRequest.Cancel request
	) {
		SellerPerformanceResponse.Canceled response = sellerPerformanceFacade.cancel(account.getBusinessId(),
			account.getId(), performanceId, request);
		return ResponseEntity.ok(ApiResponse.success(response));
	}

	/** 감사 로그를 함께 남겨 파사드를 부른다. 대표·담당자 모두 삭제할 수 있다. */
	@Operation(summary = "작성 중 공연 삭제",
		description = "작성 중(DRAFT) 공연을 회차·등급·구역 설정·판매 좌석·상세 이미지와 함께 지운다. 되돌릴 수 없다. "
			+ "공개했거나 취소한 공연은 409 다. 다른 사업체의 공연이거나 없는 공연은 404 다. "
			+ "같은 공연의 다른 변경과 겹쳐 1초 안에 끝나지 않으면 409 COMMON004(잠시 후 다시 시도)다.")
	@DeleteMapping("/performances/{performanceId}")
	public ResponseEntity<ApiResponse<Void>> delete(
		@AuthenticationPrincipal CustomUserDetails account,
		@PathVariable Long performanceId
	) {
		sellerPerformanceFacade.delete(account.getBusinessId(), account.getId(), performanceId);
		return ResponseEntity.ok(ApiResponse.noContentSuccess());
	}

	/** 등급은 공연의 하위 자원이라 공연 컨트롤러에 둔다. 대표·담당자 모두 조회할 수 있다. */
	@Operation(summary = "등급·구역 조회",
		description = "공연의 등급과 구역별 상태·등급이다. locked 가 true 면 취소되지 않은 회차 중 하나라도 판매 좌석이 만들어져 "
			+ "등급·가격·구역 설정을 고칠 수 없다. 등급은 가격 높은 순, 구역은 공연장 구역 순서(sortOrder)순이다. "
			+ "취소된 공연도 조회할 수 있고, 다른 사업체의 공연이거나 없는 공연은 모두 404 이다.")
	@GetMapping("/performances/{performanceId}/grades")
	public ResponseEntity<ApiResponse<SellerGradeResponse.Overview>> grades(
		@AuthenticationPrincipal CustomUserDetails account,
		@PathVariable Long performanceId
	) {
		SellerGradeResponse.Overview response = gradeService.getOverview(account.getBusinessId(),
			performanceId);
		return ResponseEntity.ok(ApiResponse.success(response));
	}

	/** 감사 로그를 함께 남겨 파사드를 부른다. 대표·담당자 모두 추가할 수 있다. */
	@Operation(summary = "등급 추가",
		description = "공연에 좌석 등급을 추가한다. 등급은 정해진 코드(VIP, R, S ...) 중 하나이고 가격은 0원 이상 10,000,000원 이하다. "
			+ "같은 공연에 같은 등급이 있거나, 판매 좌석이 생성되었거나(locked), 취소된 공연이면 409 다. "
			+ "다른 사업체의 공연이거나 없는 공연은 모두 404 이다.")
	@PostMapping("/performances/{performanceId}/grades")
	public ResponseEntity<ApiResponse<SellerGradeResponse.Grade>> addGrade(
		@AuthenticationPrincipal CustomUserDetails account,
		@PathVariable Long performanceId,
		@Valid @RequestBody SellerGradeRequest.Save request
	) {
		SellerGradeResponse.Grade response = sellerPerformanceFacade.addGrade(account.getBusinessId(),
			account.getId(), performanceId, request);
		return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.success(response));
	}

	/** 감사 로그를 함께 남겨 파사드를 부른다. 대표·담당자 모두 수정할 수 있다. */
	@Operation(summary = "등급 수정",
		description = "등급과 가격을 전체 교체한다. 입력 규칙은 등급 추가와 같고 자기 등급은 그대로 써도 된다. "
			+ "이 공연의 등급이 아니면 404, 취소된 공연이거나 같은 등급이 이미 있거나 전석과 다른 등급이 함께 구역에 지정되거나 "
			+ "판매 좌석이 생성되었으면(locked) 409 다. "
			+ "판매 좌석 생성과 겹치면 잠시 기다리고, 1초 안에 끝나지 않으면 409 COMMON004(잠시 후 다시 시도)다.")
	@PutMapping("/performances/{performanceId}/grades/{gradeId}")
	public ResponseEntity<ApiResponse<SellerGradeResponse.Grade>> updateGrade(
		@AuthenticationPrincipal CustomUserDetails account,
		@PathVariable Long performanceId,
		@PathVariable Long gradeId,
		@Valid @RequestBody SellerGradeRequest.Save request
	) {
		SellerGradeResponse.Grade response = sellerPerformanceFacade.updateGrade(account.getBusinessId(),
			account.getId(), performanceId, gradeId, request);
		return ResponseEntity.ok(ApiResponse.success(response));
	}

	/** 감사 로그를 함께 남겨 파사드를 부른다. 대표·담당자 모두 설정할 수 있다. */
	@Operation(summary = "구역 상태·등급 설정",
		description = "요청에 포함된 구역의 상태와 등급만 바꾸고 빠진 구역은 그대로 둔다. 하나라도 틀리면 아무것도 바꾸지 않는다. "
			+ "ASSIGNED 는 gradeId 가 필요하고 UNSET·INTENTIONALLY_UNSOLD 는 gradeId 를 null 로 보낸다. "
			+ "응답은 등급·구역 조회와 같은 모양이다. 빈 목록이나 같은 구역 중복, 상태와 gradeId 조합 오류, "
			+ "이 공연의 공연장에 없는 구역이나 이 공연에 없는 등급은 400 이다. 취소된 공연, 전석과 다른 등급이 함께 지정됨"
			+ "(요청을 적용한 뒤의 최종 상태로 판단), 판매 좌석 생성 후(locked)는 409 다. 다른 사업체의 공연이거나 없는 공연은 404 다. "
			+ "판매 좌석 생성과 겹치면 잠시 기다리고, 1초 안에 끝나지 않으면 409 COMMON004(잠시 후 다시 시도)다.")
	@PatchMapping("/performances/{performanceId}/zone-grades")
	public ResponseEntity<ApiResponse<SellerGradeResponse.Overview>> updateZoneGrades(
		@AuthenticationPrincipal CustomUserDetails account,
		@PathVariable Long performanceId,
		@Valid @RequestBody SellerGradeRequest.ZoneAssign request
	) {
		SellerGradeResponse.Overview response = sellerPerformanceFacade.updateZoneGrades(account.getBusinessId(),
			account.getId(), performanceId, request);
		return ResponseEntity.ok(ApiResponse.success(response));
	}

	// 회차

	/** 감사 로그를 함께 남겨 파사드를 부른다. 대표·담당자 모두 추가할 수 있다. */
	@Operation(summary = "회차 추가",
		description = "공연에 회차를 하나 추가한다. 시작 시각은 지금보다 늦어야 하고(400), 판매 오픈이 설정되어 있으면 그보다 늦어야 한다(400). "
			+ "작성 중(DRAFT) 공연은 지금부터 3시간 뒤의 회차부터 추가할 수 있다(400). 공개(PUBLISHED) 공연은 회차가 모두 시작했으면 409, 판매가 끝났으면 400이다. "
			+ "취소된 공연(409), 사용이 중지된 공연장(400), 같은 공연장의 다른 회차와 시간이 겹치는 경우(409, 시작부터 러닝타임 + 1시간)는 막는다. "
			+ "겹친 회차가 내 사업체 것이면 메시지에 공연명과 일시를 알려 준다. "
			+ "공개 공연이고 판매 오픈 24시간 전부터는 판매 좌석을 바로 만든다. 만든 순간부터 그 공연의 등급·가격·구역을 고칠 수 없고 되돌릴 수 없으며, "
			+ "설정하지 않은 구역이 있거나 판매 구역이 없으면 400이고 회차도 추가되지 않는다. "
			+ "공개 공연의 아직 시작하지 않은 회차가 모두 일시 중지면 409 PERFORMANCE018 이고 추가하지 않는다. "
			+ "다른 사업체의 공연이거나 없는 공연은 404 다. 같은 공연의 다른 변경과 겹쳐 1초 안에 끝나지 않으면 409 COMMON004(잠시 후 다시 시도)다.")
	@PostMapping("/performances/{performanceId}/schedules")
	@Tag(name = "Seller - Schedule", description = "판매자의 회차 API")
	public ResponseEntity<ApiResponse<SellerPerformanceResponse.ScheduleCreated>> addSchedule(
		@AuthenticationPrincipal CustomUserDetails account,
		@PathVariable Long performanceId,
		@Valid @RequestBody SellerPerformanceRequest.ScheduleSave request
	) {
		SellerPerformanceResponse.ScheduleCreated response = sellerPerformanceFacade.addSchedule(account.getBusinessId(),
			account.getId(), performanceId, request);
		return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.success(response));
	}

	/** 예매 확인이 예매 도메인이라 파사드를 부른다. 대표·담당자 모두 바꿀 수 있다. */
	@Operation(summary = "회차 수정",
		description = "회차의 공연 일시를 바꾼다. 판매 중·일시 중지이고 아직 시작하지 않은 회차만 바꿀 수 있다. 취소된 공연·취소 회차·연기 회차는 409, "
			+ "이미 시작한 회차는 400이다. 지금과 같은 일시를 보내면 아무것도 바꾸지 않고 200이다. "
			+ "새 일시는 지금보다 늦어야 하고(400), 판매 오픈이 설정되어 있으면 그보다 늦어야 하며(400), 작성 중(DRAFT) 공연은 지금부터 3시간 뒤여야 한다(400). "
			+ "공개(PUBLISHED) 공연은 만료가 아닌 예매(취소 포함)가 있으면 409, 바꾼 뒤 판매 종료가 마지막 회차 시작보다 늦어지면 400이다. "
			+ "같은 공연장의 다른 회차와 시간이 겹치면 409다. 회차 상태와 판매 좌석은 바뀌지 않고 바꾸기 전 일시는 감사 로그에 남는다. "
			+ "다른 사업체의 회차이거나 없는 회차는 404 다. 같은 공연의 다른 변경과 겹쳐 1초 안에 끝나지 않으면 409 COMMON004(잠시 후 다시 시도)다.")
	@PutMapping("/schedules/{scheduleId}")
	@Tag(name = "Seller - Schedule", description = "판매자의 회차 API")
	public ResponseEntity<ApiResponse<SellerPerformanceResponse.ScheduleUpdated>> updateSchedule(
		@AuthenticationPrincipal CustomUserDetails account,
		@PathVariable Long scheduleId,
		@Valid @RequestBody SellerPerformanceRequest.ScheduleSave request
	) {
		SellerPerformanceResponse.ScheduleUpdated response = sellerPerformanceFacade.updateSchedule(account.getBusinessId(),
			account.getId(), scheduleId, request);
		return ResponseEntity.ok(ApiResponse.success(response));
	}

	/** 감사 로그와 환불 대상 수가 다른 도메인이라 파사드를 부른다. 대표·담당자 모두 취소할 수 있다. */
	@Operation(summary = "회차 취소",
		description = "아직 시작하지 않은 회차를 취소한다. 되돌릴 수 없다. 판매 중·일시 중지·연기 회차, 일정 미정으로 연기한 회차(원래 일시가 지났어도), "
			+ "작성 중 공연의 회차, 마지막 남은 회차도 취소할 수 있다. 취소 사유(500자 이하)가 필요하다(400). "
			+ "취소된 공연·이미 취소한 회차는 409, 이미 시작한 회차는 400이다. "
			+ "응답의 refundRequestedCount 는 취소 시점의 결제 완료·일부 취소 예매 수다. 환불은 수수료 없이 이 요청 뒤에 차례로 처리하고, "
			+ "예매는 환불에 성공한 뒤에 취소로 바뀐다. 취소 회차는 결제와 예매자의 직접 취소가 막힌다. "
			+ "다른 사업체의 회차이거나 없는 회차는 404 다. 같은 공연의 다른 변경과 겹쳐 1초 안에 끝나지 않으면 409 COMMON004(잠시 후 다시 시도)다.")
	@PostMapping("/schedules/{scheduleId}/cancel")
	@Tag(name = "Seller - Schedule", description = "판매자의 회차 API")
	public ResponseEntity<ApiResponse<SellerPerformanceResponse.ScheduleCanceled>> cancelSchedule(
		@AuthenticationPrincipal CustomUserDetails account,
		@PathVariable Long scheduleId,
		@Valid @RequestBody SellerPerformanceRequest.Cancel request
	) {
		SellerPerformanceResponse.ScheduleCanceled response = sellerPerformanceFacade.cancelSchedule(account.getBusinessId(),
			account.getId(), scheduleId, request);
		return ResponseEntity.ok(ApiResponse.success(response));
	}

	/** 감사 로그를 함께 남겨 파사드를 부른다. 대표·담당자 모두 중지할 수 있다. */
	@Operation(summary = "회차 판매 일시 중지",
		description = "공개(PUBLISHED) 공연의 회차 판매를 모두(all: true) 또는 골라서(scheduleIds) 일시 중지한다. 둘 중 하나만 보낸다. "
			+ "중지 사유(reason)는 필수이고 예매자 공연 상세에 보인다. 판매 중이고 아직 시작하지 않은 회차만 바꾸고 나머지는 skipped 에 이유와 함께 준다. "
			+ "중지하면 대기열 입장·좌석 점유·결제 준비와 승인이 막힌다. 중지 전에 승인을 시작한 결제는 완료된다. "
			+ "취소된 공연·작성 중 공연·바꿀 회차가 하나도 없으면 409, 다른 사업체의 공연(404)이나 이 공연의 회차가 아닌 번호가 섞이면(404) "
			+ "아무것도 바꾸지 않는다. 같은 공연의 다른 변경과 겹쳐 1초 안에 끝나지 않으면 409 COMMON004(잠시 후 다시 시도)다.")
	@PostMapping("/performances/{performanceId}/schedules/pause")
	@Tag(name = "Seller - Schedule", description = "판매자의 회차 API")
	public ResponseEntity<ApiResponse<SellerPerformanceResponse.ScheduleSaleChanged>> pauseSchedules(
		@AuthenticationPrincipal CustomUserDetails account,
		@PathVariable Long performanceId,
		@Valid @RequestBody SellerPerformanceRequest.SchedulePause request
	) {
		SellerPerformanceResponse.ScheduleSaleChanged response = sellerPerformanceFacade.pauseSchedules(
			account.getBusinessId(), account.getId(), performanceId, request);
		return ResponseEntity.ok(ApiResponse.success(response));
	}

	/** 감사 로그를 함께 남겨 파사드를 부른다. 대표·담당자 모두 재개할 수 있다. */
	@Operation(summary = "회차 판매 재개",
		description = "일시 중지한 회차를 모두(all: true) 또는 골라서(scheduleIds) 다시 판매 중으로 바꾼다. 모두 재개는 따로 중지한 회차도 연다. "
			+ "일시 중지이고 아직 시작하지 않은 회차만 바꾸고 나머지는 skipped 에 이유와 함께 준다. 중지 사유는 비운다. "
			+ "검사와 에러는 판매 일시 중지와 같고, 바꿀 회차가 하나도 없으면 409다.")
	@PostMapping("/performances/{performanceId}/schedules/resume")
	@Tag(name = "Seller - Schedule", description = "판매자의 회차 API")
	public ResponseEntity<ApiResponse<SellerPerformanceResponse.ScheduleSaleChanged>> resumeSchedules(
		@AuthenticationPrincipal CustomUserDetails account,
		@PathVariable Long performanceId,
		@Valid @RequestBody SellerPerformanceRequest.ScheduleResume request
	) {
		SellerPerformanceResponse.ScheduleSaleChanged response = sellerPerformanceFacade.resumeSchedules(
			account.getBusinessId(), account.getId(), performanceId, request);
		return ResponseEntity.ok(ApiResponse.success(response));
	}

	/** 감사 로그를 함께 남겨 파사드를 부른다. 대표·담당자 모두 연기할 수 있다. */
	@Operation(summary = "회차 연기",
		description = "공개(PUBLISHED) 공연의 아직 시작하지 않은 판매 중·일시 중지 회차를 연기한다. newStartAt 을 비우면 일정 미정(POSTPONED)이 되어 "
			+ "대기열 입장·좌석 점유·결제가 막히고, 넣으면 상태는 그대로 두고 공연 일시만 바꾼다(앞당기기도 된다). 연기 전에 만든 결제 대기 예매는 결제할 수 없다. "
			+ "예매는 바꾸지 않고, 연기 전에 예매한 사람이 직접 취소하면 수수료가 없다. 일정 미정이면 확정 전까지, 날짜를 바꾸면 freeCancelUntil 까지다. "
			+ "사유(reason)는 필수이고 예매자 공연 상세에 보인다. freeCancelUntil 은 newStartAt 이 있을 때만 보내며, 비우면 14일 뒤(남은 이전 마감이 "
			+ "더 늦으면 그때, 새 일시를 넘지 않음)다. 보내면 새 일시 이하이고 7일 뒤(남은 이전 마감이 더 늦으면 그때, 새 일시가 이르면 새 일시) 이상이어야 한다. "
			+ "취소된 공연·작성 중 공연·취소 회차·일정 미정 회차는 409, 이미 시작한 회차·지금과 같은 일시·판매 오픈 이전·판매 종료가 마지막 회차보다 "
			+ "늦어지는 일시·마감 범위 밖은 400, 같은 공연장 시간 겹침은 409다. 다른 사업체의 회차이거나 없는 회차는 404 다. "
			+ "같은 공연의 다른 변경과 겹쳐 1초 안에 끝나지 않으면 409 COMMON004(잠시 후 다시 시도)다.")
	@PostMapping("/schedules/{scheduleId}/postpone")
	@Tag(name = "Seller - Schedule", description = "판매자의 회차 API")
	public ResponseEntity<ApiResponse<SellerPerformanceResponse.SchedulePostponed>> postponeSchedule(
		@AuthenticationPrincipal CustomUserDetails account,
		@PathVariable Long scheduleId,
		@Valid @RequestBody SellerPerformanceRequest.SchedulePostpone request
	) {
		SellerPerformanceResponse.SchedulePostponed response = sellerPerformanceFacade.postponeSchedule(
			account.getBusinessId(), account.getId(), scheduleId, request);
		return ResponseEntity.ok(ApiResponse.success(response));
	}

	/** 감사 로그를 함께 남겨 파사드를 부른다. 대표·담당자 모두 확정할 수 있다. */
	@Operation(summary = "연기 회차 새 일정 확정",
		description = "일정 미정(POSTPONED)인 회차의 새 공연 일시를 정하고 판매 중으로 바꾼다. 중지한 상태에서 연기했어도 판매 중이 된다. "
			+ "원래 일시를 다시 골라도 된다. 연기 전에 예매한 사람은 freeCancelUntil 까지 수수료 없이 취소할 수 있고, 비우면 14일 뒤(새 일시를 넘지 않음)다. "
			+ "보내면 새 일시 이하이고 7일 뒤(새 일시가 이르면 새 일시) 이상이어야 한다. 새 일시의 조건과 404·409 COMMON004 는 회차 연기와 같고, "
			+ "일정 미정 회차가 아니면 409 PERFORMANCE021 이다.")
	@PostMapping("/schedules/{scheduleId}/postpone/confirm")
	@Tag(name = "Seller - Schedule", description = "판매자의 회차 API")
	public ResponseEntity<ApiResponse<SellerPerformanceResponse.SchedulePostponed>> confirmPostponement(
		@AuthenticationPrincipal CustomUserDetails account,
		@PathVariable Long scheduleId,
		@Valid @RequestBody SellerPerformanceRequest.SchedulePostponeConfirm request
	) {
		SellerPerformanceResponse.SchedulePostponed response = sellerPerformanceFacade.confirmPostponement(
			account.getBusinessId(), account.getId(), scheduleId, request);
		return ResponseEntity.ok(ApiResponse.success(response));
	}

	/** 대표·담당자 모두 만들 수 있다. */
	@Operation(summary = "판매 좌석 생성",
		description = "한 회차의 판매 좌석을 공연장 좌석에서 복사해 만든다. 작성 중(DRAFT) 공연은 판매 오픈·종료·1인 최대 매수·수령 방법·예매 수수료가 "
			+ "모두 설정되어 있어야 하고(아니면 400), 공개(PUBLISHED) 공연은 언제든 가능하다. 판매할 구역은 AVAILABLE, 의도적 미판매 구역은 BLOCKED 로 만든다. "
			+ "만든 순간부터 그 공연의 등급·가격·구역을 고칠 수 없고 되돌릴 수 없다. "
			+ "설정하지 않은(UNSET) 구역이 있거나 판매 구역이 하나도 없으면 400, 이미 시작한 회차도 400이다. "
			+ "취소된 공연·취소된 회차·이미 생성된 회차는 409다. 다른 사업체의 회차이거나 없는 회차는 404 다. "
			+ "등급·구역 수정과 겹치면 잠시 기다리고, 1초 안에 끝나지 않으면 409 COMMON004(잠시 후 다시 시도)다.")
	@PostMapping("/schedules/{scheduleId}/seats/generate")
	@Tag(name = "Seller - Schedule", description = "판매자의 회차 API")
	public ResponseEntity<ApiResponse<SellerPerformanceResponse.SeatsGenerated>> generateSeats(
		@AuthenticationPrincipal CustomUserDetails account,
		@PathVariable Long scheduleId
	) {
		SellerPerformanceResponse.SeatsGenerated response = sellerPerformanceFacade.generateSeats(account.getBusinessId(),
			account.getId(), scheduleId);
		return ResponseEntity.ok(ApiResponse.success(response));
	}

	/** 공연 도메인 안의 조회라 서비스를 바로 부른다. 대표·담당자 모두 볼 수 있다. */
	@Operation(summary = "회차의 구역별 보류석 현황",
		description = "도면 이름표와 구역마다의 판매 가능·보류 좌석 수를 준다. 작성 중·취소된 공연과 회차도 보인다. "
			+ "판매 좌석을 만들지 않은 회차는 seatsGenerated 가 false 이고 좌석 수가 null 이다. 다른 사업체의 회차이거나 없는 회차는 404 다.")
	@GetMapping("/schedules/{scheduleId}/zones")
	@Tag(name = "Seller - Schedule", description = "판매자의 회차 API")
	public ResponseEntity<ApiResponse<SellerPerformanceResponse.ScheduleZones>> getScheduleZones(
		@AuthenticationPrincipal CustomUserDetails account,
		@PathVariable Long scheduleId
	) {
		SellerPerformanceResponse.ScheduleZones response = sellerScheduleService.getScheduleZones(account.getBusinessId(),
			scheduleId);
		return ResponseEntity.ok(ApiResponse.success(response));
	}

	@Operation(summary = "회차의 구역 좌석",
		description = "한 구역의 판매 좌석과 상태를 구역 안의 표시 순서대로 준다. 작성 중·취소된 공연과 회차도 보인다. "
			+ "판매 좌석을 만들지 않은 회차는 409 PERFORMANCE600, 그 회차 공연장의 구역이 아니면 404 PERFORMANCE201, "
			+ "다른 사업체의 회차이거나 없는 회차는 404 PERFORMANCE008 이다.")
	@GetMapping("/schedules/{scheduleId}/zones/{zoneId}/seats")
	@Tag(name = "Seller - Schedule", description = "판매자의 회차 API")
	public ResponseEntity<ApiResponse<SellerPerformanceResponse.ZoneSeats>> getZoneSeats(
		@AuthenticationPrincipal CustomUserDetails account,
		@PathVariable Long scheduleId,
		@PathVariable Long zoneId
	) {
		SellerPerformanceResponse.ZoneSeats response = sellerScheduleService.getZoneSeats(account.getBusinessId(),
			scheduleId, zoneId);
		return ResponseEntity.ok(ApiResponse.success(response));
	}

	/** 감사 로그를 함께 남겨 파사드를 부른다. 대표·담당자 모두 지정할 수 있다. */
	@Operation(summary = "보류석 지정",
		description = "판매 가능(AVAILABLE) 좌석을 판매자 보류(RESERVED)로 바꾼다. seatIds(최대 500)와 zoneIds 중 하나만 보낸다. "
			+ "판매 오픈 전까지만 지정할 수 있다(지났으면 409 PERFORMANCE604). 바꿀 수 없는 좌석은 건너뛰고, 하나도 바뀌지 않으면 409 PERFORMANCE602 다. "
			+ "취소된 공연·회차는 409, 시작한 회차는 400, 좌석 미생성은 409 PERFORMANCE600, 이 회차의 좌석·구역이 아닌 번호가 섞이면 404 이고 "
			+ "아무것도 바꾸지 않는다. 같은 공연의 다른 변경과 겹쳐 1초 안에 끝나지 않으면 409 COMMON004(잠시 후 다시 시도)다.")
	@PostMapping("/schedules/{scheduleId}/seats/reserve")
	@Tag(name = "Seller - Schedule", description = "판매자의 회차 API")
	public ResponseEntity<ApiResponse<SellerPerformanceResponse.ReservationChanged>> reserveSeats(
		@AuthenticationPrincipal CustomUserDetails account,
		@PathVariable Long scheduleId,
		@Valid @RequestBody SellerPerformanceRequest.SeatSelection request
	) {
		SellerPerformanceResponse.ReservationChanged response = sellerPerformanceFacade.reserveSeats(account.getBusinessId(),
			account.getId(), scheduleId, request);
		return ResponseEntity.ok(ApiResponse.success(response));
	}

	/** 감사 로그를 함께 남겨 파사드를 부른다. 대표·담당자 모두 해제할 수 있다. */
	@Operation(summary = "보류석 해제",
		description = "보류석(RESERVED)을 판매 가능(AVAILABLE)으로 되돌린다. 판매 중이면 바로 예매할 수 있게 된다. 대상은 지정과 같이 보낸다. "
			+ "회차 시작 전까지 언제든 가능하고, 일정 미정으로 연기한 회차도 가능하다. 하나도 바뀌지 않으면 409 PERFORMANCE603 이고 "
			+ "나머지 거절 조건은 지정과 같다.")
	@PostMapping("/schedules/{scheduleId}/seats/release")
	@Tag(name = "Seller - Schedule", description = "판매자의 회차 API")
	public ResponseEntity<ApiResponse<SellerPerformanceResponse.ReservationChanged>> releaseSeats(
		@AuthenticationPrincipal CustomUserDetails account,
		@PathVariable Long scheduleId,
		@Valid @RequestBody SellerPerformanceRequest.SeatSelection request
	) {
		SellerPerformanceResponse.ReservationChanged response = sellerPerformanceFacade.releaseSeats(account.getBusinessId(),
			account.getId(), scheduleId, request);
		return ResponseEntity.ok(ApiResponse.success(response));
	}

	// 취소 규정

	/** 사업체 번호를 경로나 쿼리로 받지 않고 토큰에서 꺼낸다. 받으면 남의 사업체 번호를 넣어 볼 수 있기 때문이다. */
	@Operation(summary = "취소 규정 목록",
		description = "서비스 기본 규정과 로그인한 판매자 사업체의 규정 목록이다. 기본 규정이 첫 페이지 맨 앞에 나오고 "
			+ "내 규정은 최신순이다(정렬은 고정). 한 번에 최대 20개까지 주고, 항목마다 지금 수정할 수 있는지(editable)를 준다. "
			+ "판매자 토큰만 쓸 수 있다.")
	@GetMapping("/cancel-policies")
	@Tag(name = "Seller - Cancel Policy", description = "판매자의 취소 규정 API")
	public ResponseEntity<ApiResponse<PageResponse<SellerCancelPolicyResponse.Summary>>> cancelPolicies(
		@AuthenticationPrincipal CustomUserDetails account,
		@PageableDefault(size = DEFAULT_PAGE_SIZE) Pageable pageable
	) {
		// 클라이언트가 보낸 정렬(sort)은 쓰지 않고 페이지 번호와 크기만 받는다.
		Pageable pageRequest = PageRequest.of(pageable.getPageNumber(),
			Math.min(pageable.getPageSize(), MAX_PAGE_SIZE));

		PageResponse<SellerCancelPolicyResponse.Summary> response = PageResponse.from(
			cancelPolicyService.searchVisible(account.getBusinessId(), pageRequest));
		return ResponseEntity.ok(ApiResponse.success(response));
	}

	@Operation(summary = "취소 규정 상세",
		description = "서비스 기본 규정이나 로그인한 판매자 사업체의 규정 하나와 그 구간이다. 구간은 공연에서 먼 구간부터 준다. "
			+ "다른 사업체의 규정은 없는 규정과 같은 404다. 판매자 토큰만 쓸 수 있다.")
	@GetMapping("/cancel-policies/{cancelPolicyId}")
	@Tag(name = "Seller - Cancel Policy", description = "판매자의 취소 규정 API")
	public ResponseEntity<ApiResponse<SellerCancelPolicyResponse.Detail>> cancelPolicy(
		@AuthenticationPrincipal CustomUserDetails account,
		@PathVariable Long cancelPolicyId
	) {
		SellerCancelPolicyResponse.Detail response = cancelPolicyService.getVisibleDetail(cancelPolicyId,
			account.getBusinessId());
		return ResponseEntity.ok(ApiResponse.success(response));
	}

	@Operation(summary = "취소 규정 생성",
		description = "로그인한 판매자 사업체의 취소 규정을 만든다. 구간은 순서와 상관없이 보내도 되고, 응답은 상세와 같은 모양"
			+ "(공연에서 먼 구간부터)이다. 같은 사업체 안에서 같은 이름은 쓸 수 없다. 판매자 토큰만 쓸 수 있다.")
	@PostMapping("/cancel-policies")
	@Tag(name = "Seller - Cancel Policy", description = "판매자의 취소 규정 API")
	public ResponseEntity<ApiResponse<SellerCancelPolicyResponse.Detail>> createCancelPolicy(
		@AuthenticationPrincipal CustomUserDetails account,
		@Valid @RequestBody SellerCancelPolicyRequest.Save request
	) {
		SellerCancelPolicyResponse.Detail response = sellerPerformanceFacade.createCancelPolicy(account.getBusinessId(),
			account.getId(), request);
		return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.success(response));
	}

	@Operation(summary = "취소 규정 수정",
		description = "로그인한 판매자 사업체 규정의 이름과 구간을 전체 교체한다. 기본 규정과, 공개되었거나 취소된 공연이 쓰는 규정은 "
			+ "수정할 수 없다(409). 다른 사업체의 규정은 없는 규정과 같은 404다. 판매자 토큰만 쓸 수 있다.")
	@PutMapping("/cancel-policies/{cancelPolicyId}")
	@Tag(name = "Seller - Cancel Policy", description = "판매자의 취소 규정 API")
	public ResponseEntity<ApiResponse<SellerCancelPolicyResponse.Detail>> updateCancelPolicy(
		@AuthenticationPrincipal CustomUserDetails account,
		@PathVariable Long cancelPolicyId,
		@Valid @RequestBody SellerCancelPolicyRequest.Save request
	) {
		SellerCancelPolicyResponse.Detail response = sellerPerformanceFacade.updateCancelPolicy(account.getBusinessId(),
			account.getId(), cancelPolicyId, request);
		return ResponseEntity.ok(ApiResponse.success(response));
	}
}
