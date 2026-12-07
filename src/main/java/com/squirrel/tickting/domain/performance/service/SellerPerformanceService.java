package com.squirrel.tickting.domain.performance.service;

import com.squirrel.tickting.domain.performance.dto.SellerPerformanceRequest;
import com.squirrel.tickting.domain.performance.dto.SellerPerformanceResponse;
import com.squirrel.tickting.domain.performance.infra.entity.CancelPolicy;
import com.squirrel.tickting.domain.performance.infra.entity.Performance;
import com.squirrel.tickting.domain.performance.infra.entity.PerformanceImage;
import com.squirrel.tickting.domain.performance.infra.entity.PerformanceSchedule;
import com.squirrel.tickting.domain.performance.infra.entity.ZoneGrade;
import com.squirrel.tickting.domain.performance.infra.repository.PerformanceImageRepository;
import com.squirrel.tickting.domain.performance.infra.repository.PerformanceRepository;
import com.squirrel.tickting.domain.performance.infra.repository.PerformanceScheduleRepository;
import com.squirrel.tickting.domain.performance.infra.repository.ScheduleSeatRepository;
import com.squirrel.tickting.domain.performance.infra.repository.SeatGradeRepository;
import com.squirrel.tickting.domain.performance.infra.repository.ZoneGradeRepository;
import com.squirrel.tickting.domain.performance.type.PerformanceStatus;
import com.squirrel.tickting.domain.performance.type.ScheduleStatus;
import com.squirrel.tickting.domain.performance.type.SeatGradeName;
import com.squirrel.tickting.domain.performance.type.ZoneAssignmentStatus;
import com.squirrel.tickting.domain.venue.infra.entity.VenueZone;
import com.squirrel.tickting.domain.venue.type.VenueStatus;
import com.squirrel.tickting.global.exception.BusinessException;
import com.squirrel.tickting.global.exception.code.CommonExceptionCode;
import com.squirrel.tickting.global.exception.code.PerformanceExceptionCode;
import com.squirrel.tickting.global.exception.code.VenueExceptionCode;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 판매자의 공연 관리. 공연 조회·등록·수정·공개·삭제·취소와 공개·수정 때의 검증을 맡는다.
 * 회차(추가·변경·연기·취소·판매 좌석 생성)는 {@link SellerScheduleService} 가 맡는다.
 */
@Service
@RequiredArgsConstructor
public class SellerPerformanceService {

	private static final DateTimeFormatter SCHEDULE_TIME_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

	private final PerformanceRepository performanceRepository;
	private final PerformanceImageRepository performanceImageRepository;
	private final PerformanceScheduleRepository performanceScheduleRepository;
	private final ZoneGradeRepository zoneGradeRepository;
	private final SeatGradeRepository seatGradeRepository;
	private final ScheduleSeatRepository scheduleSeatRepository;
	private final PerformanceProperties properties;

	/** 상태를 주지 않으면 취소된 공연까지 나온다. 지연 로딩이라 응답을 이 트랜잭션 안에서 만든다. */
	@Transactional(readOnly = true)
	public Page<SellerPerformanceResponse.Summary> searchMine(Long businessId, PerformanceStatus status, Pageable pageable) {
		var statuses = status == null ? EnumSet.allOf(PerformanceStatus.class) : EnumSet.of(status);
		return performanceRepository.search(businessId, statuses, pageable).map(SellerPerformanceResponse.Summary::from);
	}

	@Transactional(readOnly = true)
	public List<SellerPerformanceRequest.Image> getImages(Long performanceId) {
		return performanceImageRepository.findByPerformanceIdOrderBySortOrder(performanceId).stream()
			.map(image -> new SellerPerformanceRequest.Image(image.getUrl(), image.getSortOrder()))
			.toList();
	}

	@Transactional(readOnly = true)
	public SellerPerformanceResponse.Detail getMine(Long businessId, Long performanceId) {
		Performance performance = getMineEntity(businessId, performanceId);
		return SellerPerformanceResponse.Detail.from(performance,
			performanceImageRepository.findByPerformanceIdOrderBySortOrder(performanceId),
			performanceScheduleRepository.findByPerformanceIdOrderByStartAt(performanceId));
	}

	/** 취소·연기·중지 회차와 취소·작성 중 공연도 막지 않는다. 취소 뒤 환불이 끝났는지 볼 수 있어야 해서다. */
	@Transactional(readOnly = true)
	public SellerPerformanceResponse.Sales getSales(Long businessId, Long performanceId) {
		Performance performance = getMineEntity(businessId, performanceId);
		List<PerformanceSchedule> schedules = performanceScheduleRepository.findByPerformanceIdOrderByStartAt(performanceId);
		List<Long> scheduleIds = schedules.stream().map(PerformanceSchedule::getId).toList();
		// 회차가 없으면 IN () 쿼리를 보내지 않는다.
		List<ScheduleSeatRepository.SeatStatusCount> counts = scheduleIds.isEmpty()
			? List.of() : scheduleSeatRepository.countByStatus(scheduleIds);
		Integer totalSeats = performance.getVenue().getTotalSeats();

		List<SellerPerformanceResponse.ScheduleSales> response = schedules.stream()
			.map(schedule -> SellerPerformanceResponse.ScheduleSales.of(schedule, totalSeats,
				counts.stream().filter(c -> c.getScheduleId().equals(schedule.getId())).toList()))
			.toList();
		return new SellerPerformanceResponse.Sales(response);
	}

	public record PublishLockTarget(Long venueId, Long cancelPolicyId) {
	}

	/** 락 밖에서 읽고 락 안에서 바뀌었는지 비교한다. 남의 공연은 락을 잡기 전에 404 로 끝내서 상태를 드러내지 않는다. */
	public PublishLockTarget getPublishLockTarget(Long businessId, Long performanceId) {
		Long venueId = getMineEntity(businessId, performanceId).getVenueId();
		return new PublishLockTarget(venueId,
			performanceRepository.findLockableCancelPolicyId(performanceId).orElse(null));
	}

	/**
	 * 공개하면 구역·등급·취소 규정을 되돌릴 수 없다. 파사드가 락과 트랜잭션을 연 상태에서 부르고, 락 밖의 판단은 믿지 않고 다시 읽는다.
	 * 검사 순서: 공연 한 행(작성 중) → 공연장 → 판매 정보 → 회차 → 구역 설정
	 */
	@Transactional
	public SellerPerformanceResponse.Published publish(Long businessId, Long performanceId,
		PublishLockTarget locked) {
		LocalDateTime now = LocalDateTime.now();
		Performance performance = getMineEntity(businessId, performanceId);

		// 락 밖에서 본 공연장·규정과 다르면 우리가 잡은 락이 지금 값을 지키지 못한다. 처음부터 다시 시도하게 한다.
		if (!locked.equals(new PublishLockTarget(performance.getVenueId(), lockableCancelPolicyId(performance)))) {
			throw new BusinessException(CommonExceptionCode.LOCK_ACQUISITION_FAILED);
		}
		validatePublishable(performance, now);

		List<PerformanceSchedule> schedules = performanceScheduleRepository
			.findByPerformanceIdAndStatusNotOrderByStartAt(performanceId, ScheduleStatus.CANCELED);
		if (schedules.isEmpty()) {
			throw new BusinessException(PerformanceExceptionCode.NO_ACTIVE_SCHEDULE);
		}
		validateSaleWindow(performance.getSaleOpenAt(), performance.getSaleCloseAt(), schedules);

		List<ZoneGrade> zoneGrades = zoneGradeRepository.findAllWithGradeByPerformanceId(performanceId);
		List<VenueZone> venueZones = performance.getVenue().getZones();
		validateZones(zoneGrades, venueZones);
		List<SellerPerformanceResponse.UnsoldZone> unsoldZones =
			ZoneGrade.zonesOf(zoneGrades, ZoneAssignmentStatus.INTENTIONALLY_UNSOLD, venueZones).stream()
				.map(zone -> new SellerPerformanceResponse.UnsoldZone(zone.getId(), zone.getName()))
				.toList();

		// 공개 두 번이나 공연 취소와 겹쳐 락이 듣지 않아도 작성 중일 때만 바뀐다. (0행이면 이미 다른 상태)
		if (performanceRepository.publishIfDraft(performanceId, now) == 0) {
			throw new BusinessException(PerformanceExceptionCode.PERFORMANCE_NOT_DRAFT);
		}
		return SellerPerformanceResponse.Published.builder()
			.performanceId(performanceId)
			.status(PerformanceStatus.PUBLISHED)
			.intentionallyUnsoldZones(unsoldZones)
			.build();
	}

	/**
	 * 이미 시작한 회차는 관람이 끝난 예매까지 환불되지 않게 그대로 둔다. 회차가 없거나 모두 따로 취소한 공연은 취소할 수 있다.
	 * 검사 순서: 이미 취소한 공연 → 작성 중 → 취소할 회차 없이 모두 시작함. 호출 조건과 0행 처리는 cancelSchedule 과 같다.
	 */
	@Transactional
	public List<Long> cancel(Performance performance, String reason, LocalDateTime now) {
		if (performance.getStatus() == PerformanceStatus.CANCELED) {
			throw new BusinessException(PerformanceExceptionCode.PERFORMANCE_CANCELED, "이미 취소된 공연입니다.");
		}
		if (performance.getStatus() == PerformanceStatus.DRAFT) {
			throw new BusinessException(PerformanceExceptionCode.DRAFT_CANCEL_NOT_ALLOWED);
		}
		List<PerformanceSchedule> schedules = performanceScheduleRepository
			.findByPerformanceIdAndStatusNotOrderByStartAt(performance.getId(), ScheduleStatus.CANCELED);
		List<Long> targetIds = schedules.stream()
			.filter(schedule -> schedule.isCancelable(now))
			.map(PerformanceSchedule::getId)
			.toList();
		if (!schedules.isEmpty() && targetIds.isEmpty()) {
			throw new BusinessException(PerformanceExceptionCode.ALL_SCHEDULES_STARTED,
				"회차가 모두 시작한 공연은 취소할 수 없습니다.");
		}
		if (performanceRepository.cancelIfPublished(performance.getId(), now) == 0
			|| performanceScheduleRepository.cancelAll(targetIds, reason, now) != targetIds.size()) {
			throw new BusinessException(CommonExceptionCode.LOCK_ACQUISITION_FAILED);
		}
		return targetIds;
	}

	/** 공개한 적이 없어 예매·결제가 없다. 공개와 겹쳐도 "작성 중일 때만" 지우는 쿼리가 마지막으로 막는다. */
	@Transactional
	public String delete(Long businessId, Long performanceId) {
		Performance performance = getMineEntity(businessId, performanceId);
		if (performance.getStatus() != PerformanceStatus.DRAFT) {
			throw new BusinessException(PerformanceExceptionCode.DELETE_NOT_DRAFT);
		}
		String title = performance.getTitle();
		if (performanceRepository.deleteIfDraft(performanceId) == 0) {
			throw new BusinessException(CommonExceptionCode.LOCK_ACQUISITION_FAILED);
		}
		// 판매 좌석은 회차를 통해 찾으므로 회차보다 먼저 지운다.
		scheduleSeatRepository.deleteByPerformanceId(performanceId);
		performanceScheduleRepository.deleteByPerformanceId(performanceId);
		zoneGradeRepository.deleteByPerformanceId(performanceId);
		seatGradeRepository.deleteByPerformanceId(performanceId);
		performanceImageRepository.deleteByPerformanceId(performanceId);
		return title;
	}

	@Transactional(readOnly = true)
	public List<Long> findPublishedIdsOfVenue(Long venueId) {
		return performanceRepository.findIdsByVenueIdAndStatus(venueId, PerformanceStatus.PUBLISHED);
	}

	@Transactional(readOnly = true)
	public List<Performance> findDraftsOfVenue(Long venueId) {
		return performanceRepository.findByVenueIdAndStatusOrderById(venueId, PerformanceStatus.DRAFT);
	}

	/**
	 * 공연장이 중지되면 회차를 더 넣을 수 없어 쓸모없는 공연이라 취소한다. 지난 회차가 남은 공연은 그대로 둔다.
	 * @return 취소한 공연. 취소하지 않았으면 비어 있다
	 */
	@Transactional
	public Optional<Performance> cancelIfNoScheduleLeft(Long performanceId, LocalDateTime now) {
		if (performanceScheduleRepository.existsByPerformanceIdAndStatusNot(performanceId, ScheduleStatus.CANCELED)) {
			return Optional.empty();
		}
		Performance performance = performanceRepository.findById(performanceId).orElseThrow();
		if (performanceRepository.cancelIfPublished(performanceId, now) == 0) {
			throw new BusinessException(CommonExceptionCode.LOCK_ACQUISITION_FAILED);
		}
		return Optional.of(performance);
	}

	/** 순서: 작성 중 → 공연장 → 판매 필드 → 판매 종료 → 판매 오픈. */
	private void validatePublishable(Performance performance, LocalDateTime now) {
		if (performance.getStatus() != PerformanceStatus.DRAFT) {
			throw new BusinessException(PerformanceExceptionCode.PERFORMANCE_NOT_DRAFT);
		}
		// 작성 중 공연은 공연장을 바꿀 수 있어, 바꿀 칸이 초기화하는 구역·판매 필드 문제보다 먼저 알린다.
		if (performance.getVenue().getStatus() != VenueStatus.ACTIVE) {
			throw new BusinessException(VenueExceptionCode.VENUE_INACTIVE,
				"사용이 중지된 공연장이라 공개할 수 없습니다. 공연장을 바꿔 주세요.");
		}
		if (performance.hasMissingSaleField()) {
			throw new BusinessException(PerformanceExceptionCode.SALE_FIELDS_MISSING);
		}
		if (!performance.getSaleCloseAt().isAfter(now)) {
			throw new BusinessException(PerformanceExceptionCode.SALE_CLOSED);
		}
		if (!performance.getSaleOpenAt().isAfter(now.plus(properties.publishLeadTime()))) {
			throw new BusinessException(PerformanceExceptionCode.SALE_OPEN_TOO_SOON);
		}
	}

	/**
	 * 모든 회차가 판매 오픈보다 늦게 시작해야 하고, 판매 종료가 마지막 회차 시작보다 늦으면 안 된다. 판매 종료 뒤에 공연하는 회차는 미리 파는 것이라 막지 않는다.
	 * 공개(저장된 값)와 공개 후 수정(요청 값)이 같은 규칙을 쓰도록 오픈·종료를 값으로 받는다. 회차가 없으면 통과시킨다.
	 */
	private void validateSaleWindow(LocalDateTime saleOpenAt, LocalDateTime saleCloseAt,
		List<PerformanceSchedule> schedules) {
		if (schedules.isEmpty()) {
			return;
		}
		List<String> tooEarly = schedules.stream()
			.map(PerformanceSchedule::getStartAt)
			.filter(startAt -> !startAt.isAfter(saleOpenAt))
			.map(SCHEDULE_TIME_FORMAT::format)
			.toList();
		if (!tooEarly.isEmpty()) {
			throw new BusinessException(PerformanceExceptionCode.SCHEDULE_BEFORE_SALE_OPEN,
				PerformanceExceptionCode.SCHEDULE_BEFORE_SALE_OPEN.getMessage() + ": " + String.join(", ", tooEarly));
		}
		if (saleCloseAt.isAfter(schedules.getLast().getStartAt())) {
			throw new BusinessException(PerformanceExceptionCode.SALE_CLOSE_AFTER_LAST_SCHEDULE);
		}
	}

	/** 문제 구역은 에러 응답에 값을 담는 틀이 없어서 메시지에 이름을 넣는다. */
	private void validateZones(List<ZoneGrade> zoneGrades, List<VenueZone> venueZones) {
		List<VenueZone> unsetZones = ZoneGrade.zonesOf(zoneGrades, ZoneAssignmentStatus.UNSET, venueZones);
		if (!unsetZones.isEmpty()) {
			throw new BusinessException(PerformanceExceptionCode.ZONE_UNSET_REMAINS,
				PerformanceExceptionCode.ZONE_UNSET_REMAINS.getMessage() + ": "
					+ String.join(", ", unsetZones.stream().map(VenueZone::getName).toList()));
		}
		List<SeatGradeName> assignedNames = zoneGrades.stream()
			.filter(zoneGrade -> zoneGrade.getAssignmentStatus() == ZoneAssignmentStatus.ASSIGNED)
			.map(zoneGrade -> zoneGrade.getGrade().getName())
			.toList();
		if (assignedNames.isEmpty()) {
			throw new BusinessException(PerformanceExceptionCode.NO_ASSIGNED_ZONE);
		}
		if (SeatGradeName.mixesAll(assignedNames)) {
			throw new BusinessException(PerformanceExceptionCode.GRADE_ALL_MIXED);
		}
	}

	/** 서비스 기본 규정(사업체 번호 없음)이면 null 이다. findLockableCancelPolicyId 와 같은 기준이다. */
	private Long lockableCancelPolicyId(Performance performance) {
		CancelPolicy cancelPolicy = performance.getCancelPolicy();
		return cancelPolicy.getBusinessId() == null ? null : cancelPolicy.getId();
	}

	private Performance getMineEntity(Long businessId, Long performanceId) {
		return performanceRepository.findByIdAndBusinessId(performanceId, businessId)
			.orElseThrow(() -> new BusinessException(PerformanceExceptionCode.PERFORMANCE_NOT_FOUND));
	}

	/** DB 를 쓰지 않아 조회보다 먼저 한다. 요청만 보는 검사라 남의 공연에 보내도 정보가 드러나지 않는다. */
	public void validate(SellerPerformanceRequest.Save request) {
		validateSalePeriod(request.saleOpenAt(), request.saleCloseAt());
		validateImageOrders(request.images());
	}

	/** 남의 공연은 없는 공연과 같은 404 다. 락 밖에서 부르면 번호만 쓰는 필드(공연장 번호, 러닝타임)만 믿고 지연 로딩 연관은 꺼내지 않는다. */
	@Transactional(readOnly = true)
	public Performance getMinePerformance(Long businessId, Long performanceId) {
		return getMineEntity(businessId, performanceId);
	}

	/**
	 * 취소된 공연은 막고, 공개된 공연은 공연장·취소 규정이 바뀌는지와 판매 일시가 규칙에 맞는지 본다. 작성 중은 요청 형식 검사 외에 제한이 없다.
	 * 공연장·취소 규정은 전체 교체 PUT 이라 매번 함께 오므로 같은 값이면 통과시키고 실제로 바뀔 때만 막는다. 순서: 취소 → 공연장 → 취소 규정 → 판매 필드 → 판매 오픈 → 판매 종료 → 오픈 3시간 전.
	 */
	public void validateUpdatable(Performance performance, SellerPerformanceRequest.Save request, Long venueId,
		Long cancelPolicyId, LocalDateTime now) {
		if (performance.getStatus() == PerformanceStatus.CANCELED) {
			throw new BusinessException(PerformanceExceptionCode.PERFORMANCE_CANCELED);
		}
		if (performance.getStatus() != PerformanceStatus.PUBLISHED) {
			return;
		}
		if (!performance.getVenueId().equals(venueId)) {
			throw new BusinessException(PerformanceExceptionCode.VENUE_CHANGE_NOT_ALLOWED);
		}
		if (!performance.getCancelPolicy().getId().equals(cancelPolicyId)) {
			throw new BusinessException(PerformanceExceptionCode.CANCEL_POLICY_CHANGE_NOT_ALLOWED);
		}
		// 공개된 공연은 판매 필드가 모두 있어야 예매가 판매 기간을 읽을 수 있다. 비워 보내면 공개 때와 같은 이유로 막는다.
		if (request.saleOpenAt() == null || request.saleCloseAt() == null || request.maxPerPerson() == null
			|| request.receiveType() == null || request.bookingFee() == null) {
			throw new BusinessException(PerformanceExceptionCode.SALE_FIELDS_MISSING,
				"공개된 공연은 판매 오픈·종료 일시, 1인 최대 매수, 수령 방법, 예매 수수료를 비울 수 없습니다.");
		}

		boolean saleOpened = !performance.getSaleOpenAt().isAfter(now);
		boolean openChanged = !request.saleOpenAt().equals(performance.getSaleOpenAt());
		if (saleOpened && openChanged) {
			throw new BusinessException(PerformanceExceptionCode.SALE_OPEN_CHANGE_NOT_ALLOWED);
		}
		// 종료는 늘리든 줄이든 새 종료가 지금보다 늦으면 된다. 판매자가 일찍 마감할 수 있게 기존 종료와 비교하지 않는다.
		if (!request.saleCloseAt().isAfter(now)) {
			throw new BusinessException(PerformanceExceptionCode.SALE_CLOSED);
		}
		// 판매 오픈 전에 오픈을 옮기는 경우만 공개 때와 같은 기준(3시간)을 본다. 오픈을 그대로 두면 이미 통과한 값이다.
		if (openChanged && !request.saleOpenAt().isAfter(now.plus(properties.publishLeadTime()))) {
			throw new BusinessException(PerformanceExceptionCode.SALE_OPEN_TOO_SOON);
		}
	}

	/** 공개 때와 같은 규칙이다. 작성 중 공연은 공개 때 보므로 여기서 보지 않는다. */
	public void validateScheduleRules(Performance performance, SellerPerformanceRequest.Save request) {
		if (performance.getStatus() != PerformanceStatus.PUBLISHED) {
			return;
		}
		List<PerformanceSchedule> schedules = performanceScheduleRepository
			.findByPerformanceIdAndStatusNotOrderByStartAt(performance.getId(), ScheduleStatus.CANCELED);
		validateSaleWindow(request.saleOpenAt(), request.saleCloseAt(), schedules);
	}

	/** 공연장·취소 규정은 작성 중에 실제로 바뀔 때만 값을 넘기고 아니면 null 이다. 구역 설정·판매 좌석 정리는 호출한 쪽이 한다. */
	@Transactional
	public Performance update(Performance performance, SellerPerformanceRequest.Save request, Long newVenueId,
		CancelPolicy newCancelPolicy) {
		performance.update(request.title(), request.genre(), request.ageLimit(), request.runningTime(),
			request.castInfo(), request.posterUrl(), request.notice(), request.guide(), request.saleOpenAt(),
			request.saleCloseAt(), request.maxPerPerson(), request.receiveType(), request.bookingFee());
		if (newVenueId != null) {
			performance.changeVenue(newVenueId);
		}
		if (newCancelPolicy != null) {
			performance.changeCancelPolicy(newCancelPolicy);
		}

		performanceImageRepository.deleteByPerformanceId(performance.getId());
		performanceImageRepository.saveAll(request.images().stream()
			.map(image -> PerformanceImage.builder()
				.performance(performance)
				.url(image.url())
				.sortOrder(image.sortOrder())
				.build())
			.toList());
		return performance;
	}

	/** 공연장·취소 규정은 파사드가 각 서비스로 확인한 값을 받는다. 판매 필드는 DRAFT 에서 비워 둘 수 있다. */
	@Transactional
	public Performance create(Long businessId, Long createdBy, Long venueId, CancelPolicy cancelPolicy,
		SellerPerformanceRequest.Save request) {
		validate(request);

		Performance performance = performanceRepository.save(Performance.builder()
			.businessId(businessId)
			.venueId(venueId)
			.createdBy(createdBy)
			.cancelPolicy(cancelPolicy)
			.title(request.title())
			.genre(request.genre())
			.ageLimit(request.ageLimit())
			.runningTime(request.runningTime())
			.castInfo(request.castInfo())
			.posterUrl(request.posterUrl())
			.notice(request.notice())
			.guide(request.guide())
			.status(PerformanceStatus.DRAFT)
			.saleOpenAt(request.saleOpenAt())
			.saleCloseAt(request.saleCloseAt())
			.maxPerPerson(request.maxPerPerson())
			.receiveType(request.receiveType())
			.bookingFee(request.bookingFee())
			.build());

		performanceImageRepository.saveAll(request.images().stream()
			.map(image -> PerformanceImage.builder()
				.performance(performance)
				.url(image.url())
				.sortOrder(image.sortOrder())
				.build())
			.toList());
		return performance;
	}

	/** 하나만 있는 것은 작성 중에 허용하고 공개에서 막는다. 과거 시각인지는 공개 시점에 따져야 의미가 있어서 여기서 보지 않는다. */
	private void validateSalePeriod(LocalDateTime saleOpenAt, LocalDateTime saleCloseAt) {
		if (saleOpenAt != null && saleCloseAt != null && !saleCloseAt.isAfter(saleOpenAt)) {
			throw new BusinessException(PerformanceExceptionCode.SALE_PERIOD_INVALID);
		}
	}

	/** 같은 순서값이 둘이면 보여줄 순서가 정해지지 않는다. 목록 안의 관계라 요청 DTO 어노테이션으로는 막기 어렵다. */
	private void validateImageOrders(List<SellerPerformanceRequest.Image> images) {
		long distinctOrders = images.stream().map(SellerPerformanceRequest.Image::sortOrder).distinct().count();
		if (distinctOrders != images.size()) {
			throw new BusinessException(CommonExceptionCode.INVALID_INPUT, "이미지 순서(sortOrder)가 중복되었습니다.");
		}
	}
}
