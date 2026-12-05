package com.squirrel.tickting.domain.performance.controller;

import com.squirrel.tickting.domain.performance.cache.UserPerformanceCache;
import com.squirrel.tickting.domain.performance.dto.PerformanceRequest;
import com.squirrel.tickting.domain.performance.dto.PerformanceResponse;
import com.squirrel.tickting.domain.performance.service.CommonGuideService;
import com.squirrel.tickting.domain.performance.service.UserPerformanceService;
import com.squirrel.tickting.domain.performance.type.Genre;
import com.squirrel.tickting.domain.performance.type.GuideType;
import com.squirrel.tickting.domain.performance.type.UserPerformanceSaleFilter;
import com.squirrel.tickting.domain.performance.type.UserPerformanceSortType;
import com.squirrel.tickting.global.response.ApiResponse;
import com.squirrel.tickting.global.response.PageResponse;
import com.squirrel.tickting.global.security.CustomUserDetails;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 예매자 화면의 공연·좌석 조회(로그인 없이 볼 수 있다. SecurityConfig 의 PUBLIC_READ_PATHS)와
 * 관리자의 공통 안내 관리.
 */
@Tag(name = "Performance", description = "예매자 공연 조회 API")
@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class PerformanceController {

	private static final int DEFAULT_PAGE_SIZE = 20;
	private static final int MAX_PAGE_SIZE = 20;

	/** 목록·상세·구역 요약은 몇 초 낡아도 되는 공개 조회라서 서비스 앞의 읽기 캐시를 거친다. 구역 좌석 상세는 좌석 상태라 항상 서비스에서 읽는다. */
	private final UserPerformanceCache userPerformanceCache;
	private final UserPerformanceService userPerformanceService;
	private final CommonGuideService commonGuideService;

	@Operation(summary = "공연 목록·검색",
		description = "공개된 공연을 보여 준다. 장르를 주지 않으면 전체, 주면 그 장르만 나온다. "
			+ "지역(region)은 공연장 지역과 정확히 같은 것만, 검색어(keyword)는 제목·출연진에 들어 있는 것을 찾는다. "
			+ "판매 상태(saleStatus)는 ON_SALE(판매 중, 남은 좌석 있음)·UPCOMING(오픈 예정)만 거를 수 있다. "
			+ "정렬은 LATEST(최신 등록순)·SALE_OPEN(판매 오픈 임박순)이고, 한 번에 최대 20개까지 준다.")
	@GetMapping("/performances")
	public ResponseEntity<ApiResponse<PageResponse<PerformanceResponse.Summary>>> list(
		@Parameter(description = "장르. 비우면 전체")
		@RequestParam(required = false) Genre genre,
		@Parameter(description = "공연장 지역 (정확히 일치). 비우면 전체", example = "서울")
		@RequestParam(required = false) String region,
		@Parameter(description = "검색어. 제목·출연진 부분 일치, 대소문자 무시. 비우면 전체")
		@RequestParam(required = false) String keyword,
		@Parameter(description = "판매 상태. 비우면 전체")
		@RequestParam(required = false) UserPerformanceSaleFilter saleStatus,
		@Parameter(description = "정렬. 기본 LATEST")
		@RequestParam(defaultValue = "LATEST") UserPerformanceSortType sort,
		@PageableDefault(size = DEFAULT_PAGE_SIZE) Pageable pageable
	) {
		// 정렬은 sort 값으로만 정한다. Pageable 이 같은 이름의 파라미터를 정렬 컬럼으로 읽어도 쓰지 않고 번호와 크기만 넘긴다.
		Pageable pageRequest = PageRequest.of(pageable.getPageNumber(),
			Math.min(pageable.getPageSize(), MAX_PAGE_SIZE));

		PageResponse<PerformanceResponse.Summary> response = userPerformanceCache.getPublishedList(genre, region, keyword, saleStatus, sort,
			pageRequest);
		return ResponseEntity.ok(ApiResponse.success(response));
	}

	@Operation(summary = "공연 상세",
		description = "공개된 공연 하나의 상세를 준다. 작성 중·취소된 공연은 404 다. "
			+ "취소된 회차는 빠지고, 등급은 구역에 지정된 것만 비싼 순으로 나온다.")
	@GetMapping("/performances/{performanceId}")
	public ResponseEntity<ApiResponse<PerformanceResponse.Detail>> detail(
		@Parameter(description = "공연 번호")
		@PathVariable Long performanceId
	) {
		PerformanceResponse.Detail response = userPerformanceCache.getPublishedDetail(performanceId);
		return ResponseEntity.ok(ApiResponse.success(response));
	}

	// 회차 좌석 조회. 구역 요약 → 구역 좌석 상세 2단계로 본다.

	@Operation(summary = "구역 요약",
		description = "회차의 구역별 등급·가격과 잔여석을 공연장의 화면 순서대로 준다. 공개된 공연의 취소되지 않은 회차만 볼 수 있고 그 밖은 404 다. "
			+ "판매하지 않는 구역은 등급·색·가격이 null 이고, 판매 좌석을 아직 만들지 않은 회차는 잔여석이 모두 0 이다.")
	@GetMapping("/schedules/{scheduleId}/zones")
	public ResponseEntity<ApiResponse<PerformanceResponse.ZoneSummary>> zones(
		@Parameter(description = "회차 번호")
		@PathVariable Long scheduleId
	) {
		PerformanceResponse.ZoneSummary response = userPerformanceCache.getZoneSummary(scheduleId);
		return ResponseEntity.ok(ApiResponse.success(response));
	}

	@Operation(summary = "구역 좌석 상세",
		description = "회차의 한 구역에 있는 좌석을 표시 순서대로 상태와 함께 준다. seatId 를 좌석 점유에 보낸다. "
			+ "볼 수 없는 회차, 그 회차 공연장의 구역이 아닌 구역, 판매 좌석을 아직 만들지 않은 회차는 404 다.")
	@GetMapping("/schedules/{scheduleId}/zones/{zoneId}/seats")
	public ResponseEntity<ApiResponse<PerformanceResponse.ZoneSeats>> seats(
		@Parameter(description = "회차 번호")
		@PathVariable Long scheduleId,
		@Parameter(description = "구역 번호")
		@PathVariable Long zoneId
	) {
		PerformanceResponse.ZoneSeats response = userPerformanceService.getZoneSeats(scheduleId, zoneId);
		return ResponseEntity.ok(ApiResponse.success(response));
	}

	/** 좌석 화면이 구역 하나를 누르면 붙어 있는 구역을 함께 보여 줘서, 구역마다 따로 부르지 않고 한 번에 받는다. */
	@Operation(summary = "여러 구역 좌석",
		description = "회차의 구역 1~4개의 좌석을 한 번에 준다. 구역은 보낸 순서대로, 각 구역 안은 구역 좌석 상세와 같은 표시 순서다. "
			+ "같은 번호는 한 번만 준다. 볼 수 없는 회차·판매 좌석을 아직 만들지 않은 회차는 구역 좌석 상세와 같은 404 이고, "
			+ "구역 하나라도 그 회차 공연장의 구역이 아니면 404 PERFORMANCE201, 구역이 없거나 5개 이상이면 400 이다.")
	@GetMapping("/schedules/{scheduleId}/zones/seats")
	public ResponseEntity<ApiResponse<List<PerformanceResponse.ZoneSeats>>> zonesSeats(
		@Parameter(description = "회차 번호")
		@PathVariable Long scheduleId,
		@ParameterObject @Valid @ModelAttribute PerformanceRequest.ZoneSeatsSearch request
	) {
		return ResponseEntity.ok(ApiResponse.success(userPerformanceService.getZonesSeats(scheduleId, request.zoneIds())));
	}

	// 관리자: 모든 공연 상세에 똑같이 붙는 공통 안내(예매 안내, 환불 안내)를 보고 고친다.

	@Operation(summary = "공통 안내 목록",
		description = "유형마다 한 줄씩 준다. 아직 넣지 않은 유형도 content 를 null 로 함께 준다.")
	@GetMapping("/admin/common-guides")
	@Tag(name = "Admin - Common Guide", description = "관리자의 공통 안내 관리 API")
	public ResponseEntity<ApiResponse<List<PerformanceResponse.Guide>>> list() {
		List<PerformanceResponse.Guide> response =
			PerformanceResponse.Guide.listOf(commonGuideService.getGuides());
		return ResponseEntity.ok(ApiResponse.success(response));
	}

	@Operation(summary = "공통 안내 수정",
		description = "그 유형의 내용을 통째로 바꾼다. 아직 없으면 새로 만든다. 공연 상세에는 다음 조회부터 바로 보인다. "
			+ "바뀌기 전·후 내용을 감사 로그에 남긴다. 없는 유형은 400 이다.")
	@PutMapping("/admin/common-guides/{type}")
	@Tag(name = "Admin - Common Guide", description = "관리자의 공통 안내 관리 API")
	public ResponseEntity<ApiResponse<PerformanceResponse.Guide>> updateGuide(
		@AuthenticationPrincipal CustomUserDetails admin,
		@Parameter(description = "안내 유형 (BOOKING_GUIDE 예매 안내 / REFUND_GUIDE 환불 안내)")
		@PathVariable GuideType type,
		@Valid @RequestBody PerformanceRequest.GuideUpdate request
	) {
		PerformanceResponse.Guide response = PerformanceResponse.Guide.from(
			commonGuideService.update(admin.getId(), type, request.content()));
		return ResponseEntity.ok(ApiResponse.success(response));
	}
}
