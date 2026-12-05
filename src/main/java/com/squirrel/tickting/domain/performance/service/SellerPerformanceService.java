package com.squirrel.tickting.domain.performance.service;

import com.squirrel.tickting.domain.performance.dto.SellerPerformanceRequest;
import com.squirrel.tickting.domain.performance.dto.SellerPerformanceResponse;
import com.squirrel.tickting.domain.performance.infra.entity.CancelPolicy;
import com.squirrel.tickting.domain.performance.infra.entity.Performance;
import com.squirrel.tickting.domain.performance.infra.entity.PerformanceImage;
import com.squirrel.tickting.domain.performance.infra.entity.PerformanceSchedule;
import com.squirrel.tickting.domain.performance.infra.entity.SchedulePostponement;
import com.squirrel.tickting.domain.performance.infra.entity.ZoneGrade;
import com.squirrel.tickting.domain.performance.infra.repository.PerformanceImageRepository;
import com.squirrel.tickting.domain.performance.infra.repository.PerformanceRepository;
import com.squirrel.tickting.domain.performance.infra.repository.PerformanceScheduleRepository;
import com.squirrel.tickting.domain.performance.infra.repository.SchedulePostponementRepository;
import com.squirrel.tickting.domain.performance.infra.repository.ScheduleSeatRepository;
import com.squirrel.tickting.domain.performance.infra.repository.SeatGradeRepository;
import com.squirrel.tickting.domain.performance.infra.repository.UserPerformanceRepository;
import com.squirrel.tickting.domain.performance.infra.repository.ZoneGradeRepository;
import com.squirrel.tickting.domain.performance.type.PerformanceStatus;
import com.squirrel.tickting.domain.performance.type.ScheduleStatus;
import com.squirrel.tickting.domain.performance.type.SeatGradeName;
import com.squirrel.tickting.domain.performance.type.SeatStatus;
import com.squirrel.tickting.domain.performance.type.ZoneAssignmentStatus;
import com.squirrel.tickting.domain.venue.infra.entity.VenueZone;
import com.squirrel.tickting.domain.venue.type.VenueStatus;
import com.squirrel.tickting.global.exception.BusinessException;
import com.squirrel.tickting.global.exception.ExceptionCode;
import com.squirrel.tickting.global.exception.code.CommonExceptionCode;
import com.squirrel.tickting.global.exception.code.PerformanceExceptionCode;
import com.squirrel.tickting.global.exception.code.VenueExceptionCode;
import com.squirrel.tickting.global.lock.DistributedLockExecutor;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

@Slf4j
@Service
@RequiredArgsConstructor
public class SellerPerformanceService {

	/** (임시) 회차 사이 비워 두는 시간. 하루 두 번 하는 공연이 막히지 않게 2시간 대신 1시간으로 했다. */
	private static final Duration SCHEDULE_BUFFER = Duration.ofHours(1);
	/** (임시) 판매 오픈까지 남은 시간이 이 이하면 판매 좌석을 만들 때가 된 것이다. 스케줄러와 회차 추가가 같이 쓴다. */
	private static final Duration SEAT_GENERATION_LEAD_TIME = Duration.ofHours(24);
	/** 자동 생성에서 실패로 보지 않는 코드. 다음 실행에서 다시 만든다. */
	private static final Set<ExceptionCode> SKIPPED_SEAT_GENERATION_CODES = Set.of(
		PerformanceExceptionCode.SEATS_ALREADY_GENERATED, PerformanceExceptionCode.PERFORMANCE_CANCELED,
		PerformanceExceptionCode.SCHEDULE_CANCELED, PerformanceExceptionCode.SCHEDULE_ALREADY_STARTED,
		CommonExceptionCode.LOCK_ACQUISITION_FAILED);
	/** 연기할 때 마감을 비우면 주는 무료 취소 기간. 일정 미정이면 NOT NULL 컬럼을 채우는 데만 쓴다. */
	private static final Duration FREE_CANCEL_PERIOD = Duration.ofDays(14);
	/** (임시) 새 일정에서 최소한 보장하는 무료 취소 기간. 1분 뒤로 넣으면 무료 취소가 사실상 없어진다. */
	private static final Duration MIN_FREE_CANCEL_PERIOD = Duration.ofDays(7);
	private static final Set<ScheduleStatus> RESCHEDULABLE_STATUSES = EnumSet.of(ScheduleStatus.ON_SALE,
		ScheduleStatus.PAUSED);
	private static final DateTimeFormatter SCHEDULE_TIME_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
	private static final DateTimeFormatter TIME_ONLY_FORMAT = DateTimeFormatter.ofPattern("HH:mm");

	private final PerformanceRepository performanceRepository;
	private final PerformanceImageRepository performanceImageRepository;
	private final PerformanceScheduleRepository performanceScheduleRepository;
	private final ZoneGradeRepository zoneGradeRepository;
	private final SeatGradeRepository seatGradeRepository;
	private final ScheduleSeatRepository scheduleSeatRepository;
	private final SchedulePostponementRepository schedulePostponementRepository;
	private final UserPerformanceRepository userPerformanceRepository;
	private final DistributedLockExecutor lockExecutor;
	private final TransactionTemplate transactionTemplate;
	private final PerformanceProperties properties;

	/** 남의 회차는 없는 회차와 같은 404 다. 읽기 전용 화면이 이력을 봐야 해서 취소·연기 회차와 취소·작성 중 공연의 회차도 막지 않는다. */
	@Transactional(readOnly = true)
	public void validateMySchedule(Long businessId, Long scheduleId) {
		if (!performanceScheduleRepository.existsByIdAndPerformanceBusinessId(scheduleId, businessId)) {
			throw new BusinessException(PerformanceExceptionCode.SELLER_SCHEDULE_NOT_FOUND);
		}
	}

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
			zonesOf(zoneGrades, ZoneAssignmentStatus.INTENTIONALLY_UNSOLD, venueZones).stream()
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
	 * 공개 공연이고 판매 오픈이 가까우면 같은 트랜잭션에서 판매 좌석까지 만들고, 좌석을 못 만들면 회차도 남기지 않는다. (회차만 남으면 판매자는 성공으로 알고 예매자에게는 매진으로 보인다)
	 * 파사드가 공연 락·공연장 락을 잡은 상태에서 부른다. 지난 시각은 요청 DTO 가 막는다.
	 * 검사 순서: 공연 한 행(취소) → 공연장 → 새 회차의 시각 → (공개) 기존 회차 → 판매 종료 → 일시 중지 → (즉시 생성) 구역 설정 → 같은 공연장 겹침
	 */
	@Transactional
	public SellerPerformanceResponse.ScheduleCreated addSchedule(Long businessId, Long performanceId,
		Long lockedVenueId, LocalDateTime startAt) {
		LocalDateTime now = LocalDateTime.now();
		Performance performance = getMineEntity(businessId, performanceId);
		boolean published = performance.getStatus() == PerformanceStatus.PUBLISHED;
		// 락 밖에서 본 공연장과 다르면 잡은 공연장 락이 지금 공연장을 지키지 못한다.
		if (!performance.getVenueId().equals(lockedVenueId)) {
			throw new BusinessException(CommonExceptionCode.LOCK_ACQUISITION_FAILED);
		}

		if (performance.getStatus() == PerformanceStatus.CANCELED) {
			throw new BusinessException(PerformanceExceptionCode.PERFORMANCE_CANCELED, "취소된 공연에는 회차를 추가할 수 없습니다.");
		}
		// 사용 중지된 공연장에 회차를 더 팔면 환불해야 할 수 있다. 등록·공연장 변경과 같은 기준이다.
		if (performance.getVenue().getStatus() != VenueStatus.ACTIVE) {
			throw new BusinessException(VenueExceptionCode.VENUE_INACTIVE);
		}
		validateNewStartAt(performance, startAt, now, PerformanceExceptionCode.DRAFT_SCHEDULE_TOO_SOON.getMessage());
		if (published) {
			validateStillOnSale(performance, now);
		}
		// 작성 중 공연은 좌석을 만들면 공개 전에 등급·가격·구역이 잠기므로 만들지 않는다.
		boolean generatesSeats = isSeatGenerationDue(performance, now);
		if (generatesSeats) {
			validateZonesForSeats(zoneGradeRepository.findAllWithGradeByPerformanceId(performanceId),
				performance.getVenue().getZones(),
				"판매 좌석을 바로 만들어야 해서 회차를 추가할 수 없습니다. 설정하지 않은 구역이 있습니다",
				"판매 좌석을 바로 만들어야 해서 회차를 추가할 수 없습니다. 판매할 구역이 하나 이상 있어야 합니다.");
		}
		validateNewScheduleNoOverlap(businessId, performance, startAt, null);

		PerformanceSchedule schedule = performanceScheduleRepository.save(PerformanceSchedule.builder()
			.performance(performance)
			.startAt(startAt)
			.status(ScheduleStatus.ON_SALE)
			.build());
		if (generatesSeats) {
			createSeats(schedule.getId(), performance, now);
		}
		return SellerPerformanceResponse.ScheduleCreated.from(schedule, generatesSeats ? now : null);
	}

	/**
	 * 판매 오픈보다 늦게 시작해야 하고(오픈이 비어 있으면 보지 않는다), 작성 중 공연은 공개 준비 시간보다 뒤여야 한다. 메시지는 호출한 쪽이 정한다.
	 * 판매 종료가 마지막 회차보다 늦은지는 보지 않는다. 추가에서는 첫 회차부터 걸려서 공개·공연 수정이 확인한다.
	 */
	private void validateNewStartAt(Performance performance, LocalDateTime startAt, LocalDateTime now,
		String tooSoonMessage) {
		LocalDateTime saleOpenAt = performance.getSaleOpenAt();
		if (saleOpenAt != null && !startAt.isAfter(saleOpenAt)) {
			throw new BusinessException(PerformanceExceptionCode.SCHEDULE_BEFORE_SALE_OPEN,
				"회차는 판매 오픈 일시(" + SCHEDULE_TIME_FORMAT.format(saleOpenAt) + ")보다 늦게 시작해야 합니다.");
		}
		if (performance.getStatus() == PerformanceStatus.DRAFT && !startAt.isAfter(now.plus(properties.publishLeadTime()))) {
			throw new BusinessException(PerformanceExceptionCode.DRAFT_SCHEDULE_TOO_SOON, tooSoonMessage);
		}
	}

	/**
	 * 취소되지 않은 회차가 모두 시작했으면 끝난 공연이고, 판매가 끝났으면 새 회차를 팔 수 없다. 둘 다면 앞의 것을 알린다. (끝난 공연은 판매 종료를 늘릴 수 없어서 안내가 달라야 한다)
	 * 시작 전 회차를 모두 일시 중지한 동안에도 더할 수 없다. 멈춘 공연이 새 회차로 다시 팔리지 않게 한다.
	 */
	private void validateStillOnSale(Performance performance, LocalDateTime now) {
		List<PerformanceSchedule> schedules = performanceScheduleRepository
			.findByPerformanceIdAndStatusNotOrderByStartAt(performance.getId(), ScheduleStatus.CANCELED);
		if (!schedules.isEmpty() && !schedules.getLast().getStartAt().isAfter(now)) {
			throw new BusinessException(PerformanceExceptionCode.ALL_SCHEDULES_STARTED);
		}
		if (!performance.getSaleCloseAt().isAfter(now)) {
			throw new BusinessException(PerformanceExceptionCode.SALE_CLOSED,
				"판매가 끝난 공연에는 회차를 추가할 수 없습니다. 판매 종료 일시를 먼저 늘려 주세요.");
		}
		if (isEveryUpcomingSchedulePaused(schedules, now)) {
			throw new BusinessException(PerformanceExceptionCode.SCHEDULE_ADD_WHILE_PAUSED);
		}
	}

	private boolean isEveryUpcomingSchedulePaused(List<PerformanceSchedule> schedules, LocalDateTime now) {
		List<ScheduleStatus> upcoming = schedules.stream()
			.filter(schedule -> schedule.getStartAt().isAfter(now))
			.map(PerformanceSchedule::getStatus)
			.filter(status -> status == ScheduleStatus.ON_SALE || status == ScheduleStatus.PAUSED)
			.toList();
		return !upcoming.isEmpty() && upcoming.stream().allMatch(status -> status == ScheduleStatus.PAUSED);
	}

	/** DB 를 보지 않는 검사라 조회보다 먼저 한다. */
	public void validateSeatSelection(SellerPerformanceRequest.SeatSelection request) {
		if ((request.seatIds() == null) == (request.zoneIds() == null)) {
			throw new BusinessException(CommonExceptionCode.INVALID_INPUT, "seatIds와 zoneIds 중 하나만 보내 주세요.");
		}
	}

	/**
	 * 순서: 취소된 공연 → 취소 회차 → 이미 시작함 → (지정만) 판매 오픈 지남 → 좌석 미생성. 락 안에서 다시 읽은 회차로 부른다.
	 * 일정 미정(POSTPONED) 회차는 원래 일시가 지났어도 시작하지 않은 것으로 본다. 새 일정을 확정하는 순간 판매가 열려서 그 전에 풀 수 있어야 한다.
	 */
	public void validateSeatReservationChangeable(PerformanceSchedule schedule, boolean reserve, LocalDateTime now) {
		Performance performance = schedule.getPerformance();
		String action = reserve ? "지정" : "해제";
		if (performance.getStatus() == PerformanceStatus.CANCELED) {
			throw new BusinessException(PerformanceExceptionCode.PERFORMANCE_CANCELED,
				"취소된 공연은 보류석을 " + action + "할 수 없습니다.");
		}
		if (schedule.getStatus() == ScheduleStatus.CANCELED) {
			throw new BusinessException(PerformanceExceptionCode.SCHEDULE_CANCELED,
				"취소된 회차는 보류석을 " + action + "할 수 없습니다.");
		}
		if (schedule.getStatus() != ScheduleStatus.POSTPONED && !schedule.getStartAt().isAfter(now)) {
			throw new BusinessException(PerformanceExceptionCode.SCHEDULE_ALREADY_STARTED,
				"이미 시작한 회차는 보류석을 " + action + "할 수 없습니다.");
		}
		// 작성 중 공연은 판매 오픈이 비어 있을 수 있다. 정하지 않았으면 아직 오픈 전이다.
		if (reserve && performance.getSaleOpenAt() != null && !now.isBefore(performance.getSaleOpenAt())) {
			throw new BusinessException(PerformanceExceptionCode.SEAT_RESERVE_AFTER_SALE_OPEN);
		}
		validateSeatsGenerated(schedule);
	}

	public List<VenueZone> getScheduleZonesIn(PerformanceSchedule schedule, List<Long> zoneIds) {
		Set<Long> requested = new HashSet<>(zoneIds);
		List<VenueZone> zones = schedule.getPerformance().getVenue().getZones().stream()
			.filter(zone -> requested.contains(zone.getId()))
			.toList();
		if (zones.size() != requested.size()) {
			throw new BusinessException(PerformanceExceptionCode.USER_ZONE_NOT_FOUND);
		}
		return zones;
	}

	/** 판매 좌석을 만들지 않은 회차는 에러가 아니라 좌석 수를 비워 돌려준다. 화면이 좌석 생성을 안내해야 해서다. */
	@Transactional(readOnly = true)
	public SellerPerformanceResponse.ScheduleZones getScheduleZones(Long businessId, Long scheduleId) {
		PerformanceSchedule schedule = getMySchedule(businessId, scheduleId);
		Performance performance = schedule.getPerformance();
		boolean generated = schedule.getSeatsGeneratedAt() != null;
		return SellerPerformanceResponse.ScheduleZones.of(schedule,
			zoneGradeRepository.findAllWithGradeByPerformanceId(performance.getId()),
			generated ? scheduleSeatRepository.countAvailableAndReservedByZone(scheduleId) : List.of());
	}

	/** 예매자 조회(PFM-04)와 달리 작성 중·취소도 보여 준다. 검사 순서: 회차 404 → 좌석 미생성 → 구역 404. */
	@Transactional(readOnly = true)
	public SellerPerformanceResponse.ZoneSeats getZoneSeats(Long businessId, Long scheduleId, Long zoneId) {
		PerformanceSchedule schedule = getMySchedule(businessId, scheduleId);
		validateSeatsGenerated(schedule);
		UserPerformanceRepository.ZoneName zone = userPerformanceRepository
			.findZoneName(zoneId, schedule.getPerformance().getVenueId())
			.orElseThrow(() -> new BusinessException(PerformanceExceptionCode.USER_ZONE_NOT_FOUND));
		return SellerPerformanceResponse.ZoneSeats.of(zone,
			userPerformanceRepository.findScheduleSeats(scheduleId, zoneId));
	}

	private void validateSeatsGenerated(PerformanceSchedule schedule) {
		if (schedule.getSeatsGeneratedAt() == null) {
			throw new BusinessException(PerformanceExceptionCode.SEATS_NOT_GENERATED_FOR_RESERVATION);
		}
	}

	/** DB 를 보지 않는 검사라 조회보다 먼저 한다. all 이 false 면 보내지 않은 것과 같다. */
	public void validateScheduleSelection(Boolean all, List<Long> scheduleIds) {
		if (Boolean.TRUE.equals(all) == (scheduleIds != null)) {
			throw new BusinessException(CommonExceptionCode.INVALID_INPUT, "all: true와 scheduleIds 중 하나만 보내 주세요.");
		}
	}

	@Transactional
	public ScheduleSaleChange pauseSchedules(Long businessId, Long performanceId,
		SellerPerformanceRequest.SchedulePause request) {
		return changeScheduleSale(businessId, performanceId, request.scheduleIds(), ScheduleStatus.ON_SALE,
			ScheduleStatus.PAUSED, request.reason(), PerformanceExceptionCode.NO_SCHEDULE_TO_PAUSE);
	}

	/** "모두"는 따로 중지한 회차까지 모두다. */
	@Transactional
	public ScheduleSaleChange resumeSchedules(Long businessId, Long performanceId,
		SellerPerformanceRequest.ScheduleResume request) {
		return changeScheduleSale(businessId, performanceId, request.scheduleIds(), ScheduleStatus.PAUSED,
			ScheduleStatus.ON_SALE, null, PerformanceExceptionCode.NO_SCHEDULE_TO_RESUME);
	}

	/**
	 * 파사드가 공연 락을 잡고 트랜잭션을 연 상태에서 부른다. 검사 순서: 공연 한 행(취소 → 작성 중) → 이 공연의 회차 목록(남의 번호 404 → 바꿀 것 없음) → 조건부 UPDATE.
	 * 바뀐 행이 대상보다 적으면 락이 듣지 않아 그 사이 바뀐 것이라 전체를 되돌리고 COMMON004 로 답한다.
	 */
	private ScheduleSaleChange changeScheduleSale(Long businessId, Long performanceId, List<Long> scheduleIds,
		ScheduleStatus from, ScheduleStatus to, String reason, ExceptionCode noTargetCode) {
		LocalDateTime now = LocalDateTime.now();
		Performance performance = getMineEntity(businessId, performanceId);
		if (performance.getStatus() == PerformanceStatus.CANCELED) {
			throw new BusinessException(PerformanceExceptionCode.PERFORMANCE_CANCELED,
				"취소된 공연의 회차는 중지하거나 재개할 수 없습니다.");
		}
		if (performance.getStatus() == PerformanceStatus.DRAFT) {
			throw new BusinessException(PerformanceExceptionCode.SCHEDULE_SALE_DRAFT_PERFORMANCE);
		}

		List<PerformanceSchedule> schedules = performanceScheduleRepository.findByPerformanceIdOrderByStartAt(performanceId)
			.stream()
			.sorted(Comparator.comparing(PerformanceSchedule::getStartAt).thenComparing(PerformanceSchedule::getId))
			.toList();
		if (scheduleIds != null) {
			Set<Long> requested = new HashSet<>(scheduleIds);
			schedules = schedules.stream().filter(schedule -> requested.contains(schedule.getId())).toList();
			if (schedules.size() != requested.size()) {
				throw new BusinessException(PerformanceExceptionCode.SELLER_SCHEDULE_NOT_FOUND);
			}
		}

		List<PerformanceSchedule> changed = new ArrayList<>();
		List<SellerPerformanceResponse.SkippedSchedule> skipped = new ArrayList<>();
		for (PerformanceSchedule schedule : schedules) {
			SellerPerformanceResponse.SkipReason skipReason = findSkipReason(schedule, from, now);
			if (skipReason == null) {
				changed.add(schedule);
			} else {
				skipped.add(new SellerPerformanceResponse.SkippedSchedule(schedule.getId(), skipReason));
			}
		}
		if (changed.isEmpty()) {
			throw new BusinessException(noTargetCode);
		}

		List<Long> changedIds = changed.stream().map(PerformanceSchedule::getId).toList();
		if (performanceScheduleRepository.updateSaleStatus(changedIds, from, to, reason, now) != changedIds.size()) {
			throw new BusinessException(CommonExceptionCode.LOCK_ACQUISITION_FAILED);
		}
		return new ScheduleSaleChange(
			new SellerPerformanceResponse.ScheduleSaleChanged(performanceId, changedIds, skipped), changed);
	}

	private SellerPerformanceResponse.SkipReason findSkipReason(PerformanceSchedule schedule, ScheduleStatus from,
		LocalDateTime now) {
		if (schedule.getStatus() == ScheduleStatus.CANCELED) {
			return SellerPerformanceResponse.SkipReason.CANCELED;
		}
		if (schedule.getStatus() == ScheduleStatus.POSTPONED) {
			return SellerPerformanceResponse.SkipReason.POSTPONED;
		}
		if (!schedule.getStartAt().isAfter(now)) {
			return SellerPerformanceResponse.SkipReason.STARTED;
		}
		if (schedule.getStatus() == from) {
			return null;
		}
		return from == ScheduleStatus.ON_SALE ? SellerPerformanceResponse.SkipReason.ALREADY_PAUSED
			: SellerPerformanceResponse.SkipReason.ALREADY_ON_SALE;
	}

	/**
	 * 내 사업체 회차와 겹치면 입력 실수를 바로 고칠 수 있게 공연명·일시·사용 종료 시각을 알려 주고, 다른 판매자의 회차는 미발표 일정일 수 있어 알려 주지 않는다.
	 * excludedScheduleId 는 일시를 바꾸는 회차 자신이고, 새 회차면 null 이다.
	 */
	private void validateNewScheduleNoOverlap(Long businessId, Performance performance, LocalDateTime startAt,
		Long excludedScheduleId) {
		List<PerformanceScheduleRepository.OverlappingSchedule> overlapped = performanceScheduleRepository
			.findOverlappingSchedules(performance.getVenueId(), startAt, performance.getRunningTime(),
				(int) SCHEDULE_BUFFER.toMinutes(), excludedScheduleId);
		if (overlapped.isEmpty()) {
			return;
		}
		List<String> mine = overlapped.stream()
			.filter(schedule -> schedule.getBusinessId().equals(businessId))
			.map(this::describeOccupation)
			.toList();
		String message = mine.isEmpty() ? PerformanceExceptionCode.SCHEDULE_TIME_OVERLAP.getMessage()
			: "같은 공연장의 다른 회차와 시간이 겹칩니다: " + String.join(", ", mine);
		throw new BusinessException(PerformanceExceptionCode.SCHEDULE_TIME_OVERLAP, message);
	}

	/** "공연명 2026-12-20 18:00 (21:30까지 사용)". 끝나는 날이 다르면 날짜까지 적는다. */
	private String describeOccupation(PerformanceScheduleRepository.OverlappingSchedule schedule) {
		LocalDateTime startAt = schedule.getStartAt();
		LocalDateTime endAt = startAt.plusMinutes(schedule.getRunningTime()).plus(SCHEDULE_BUFFER);
		DateTimeFormatter endFormat = endAt.toLocalDate().equals(startAt.toLocalDate())
			? TIME_ONLY_FORMAT : SCHEDULE_TIME_FORMAT;
		return schedule.getTitle() + " " + SCHEDULE_TIME_FORMAT.format(startAt) + " (" + endFormat.format(endAt) + "까지 사용)";
	}

	/** 남의 회차는 없는 회차와 같은 404 다. 락 밖에서 부르면 공연 번호만 믿는다. */
	@Transactional(readOnly = true)
	public PerformanceSchedule getMySchedule(Long businessId, Long scheduleId) {
		return performanceScheduleRepository.findWithPerformanceById(scheduleId)
			.filter(found -> found.getPerformance().getBusinessId().equals(businessId))
			.orElseThrow(() -> new BusinessException(PerformanceExceptionCode.SELLER_SCHEDULE_NOT_FOUND));
	}

	/** 순서: 취소된 공연 → 취소 회차 → 연기 회차 → 이미 시작함. 시작한 회차를 뒤로 옮기면 지난 공연이 다시 팔리고 끝난 공연의 회차 추가 거절을 피해 갈 수 있어 막는다. */
	public void validateReschedulable(PerformanceSchedule schedule, LocalDateTime now) {
		if (schedule.getPerformance().getStatus() == PerformanceStatus.CANCELED) {
			throw new BusinessException(PerformanceExceptionCode.PERFORMANCE_CANCELED);
		}
		if (schedule.getStatus() == ScheduleStatus.CANCELED) {
			throw new BusinessException(PerformanceExceptionCode.SCHEDULE_CANCELED, "취소된 회차는 일시를 바꿀 수 없습니다.");
		}
		if (schedule.getStatus() == ScheduleStatus.POSTPONED) {
			throw new BusinessException(PerformanceExceptionCode.SCHEDULE_POSTPONED);
		}
		if (!schedule.getStartAt().isAfter(now)) {
			throw new BusinessException(PerformanceExceptionCode.SCHEDULE_ALREADY_STARTED, "이미 시작한 회차는 일시를 바꿀 수 없습니다.");
		}
	}

	public void validateRescheduleStartAt(Performance performance, LocalDateTime startAt, LocalDateTime now) {
		validateNewStartAt(performance, startAt, now, "작성 중인 공연의 회차는 지금부터 3시간 뒤의 일시로만 바꿀 수 있습니다.");
	}

	/**
	 * 상태·판매 좌석은 그대로다. 회차 상태, 새 일시, 예매는 호출한 쪽이 락 안에서 먼저 확인한다. 검사 순서: (공개) 판매 종료 → 같은 공연장 겹침 → 조건부 UPDATE.
	 * 0행이면 락이 듣지 않아 그 사이 바뀐 것이라, 다시 요청하면 정확한 에러가 나오게 COMMON004 로 답한다.
	 */
	@Transactional
	public SellerPerformanceResponse.ScheduleUpdated reschedule(Long businessId, PerformanceSchedule schedule,
		LocalDateTime startAt, LocalDateTime now) {
		Performance performance = schedule.getPerformance();
		if (performance.getStatus() == PerformanceStatus.PUBLISHED) {
			validateSaleCloseWithin(performance, schedule.getId(), startAt);
		}
		validateNewScheduleNoOverlap(businessId, performance, startAt, schedule.getId());

		if (performanceScheduleRepository.updateStartAt(schedule.getId(), startAt, RESCHEDULABLE_STATUSES, now) == 0) {
			throw new BusinessException(CommonExceptionCode.LOCK_ACQUISITION_FAILED);
		}
		// 일괄 UPDATE 는 엔티티에 반영되지 않아 저장한 값으로 응답한다.
		return scheduleUpdatedResponse(schedule.getId(), startAt, now);
	}

	public SellerPerformanceResponse.ScheduleUpdated unchangedScheduleResponse(PerformanceSchedule schedule) {
		return scheduleUpdatedResponse(schedule.getId(), schedule.getStartAt(), schedule.getUpdatedAt());
	}

	private SellerPerformanceResponse.ScheduleUpdated scheduleUpdatedResponse(Long scheduleId, LocalDateTime startAt,
		LocalDateTime updatedAt) {
		return SellerPerformanceResponse.ScheduleUpdated.builder()
			.scheduleId(scheduleId)
			.startAt(startAt)
			.updatedAt(updatedAt)
			.build();
	}

	/**
	 * 옮기는 회차는 새 일시로 보고 취소 회차는 뺀다. 어긋난 채 저장하면 이후의 공연 수정이 제목만 고쳐도 막혀서 여기서 거절한다.
	 * 다른 회차가 판매 오픈보다 늦은지는 보지 않는다. 이번에 바꾸는 값과 상관없는 회차 때문에 막히지 않게 하려는 것이다.
	 */
	private void validateSaleCloseWithin(Performance performance, Long movedScheduleId, LocalDateTime newStartAt) {
		LocalDateTime lastStartAt = performanceScheduleRepository
			.findByPerformanceIdAndStatusNotOrderByStartAt(performance.getId(), ScheduleStatus.CANCELED)
			.stream()
			.filter(other -> !other.getId().equals(movedScheduleId))
			.map(PerformanceSchedule::getStartAt)
			.reduce(newStartAt, (last, startAt) -> startAt.isAfter(last) ? startAt : last);
		if (performance.getSaleCloseAt().isAfter(lastStartAt)) {
			throw new BusinessException(PerformanceExceptionCode.SALE_CLOSE_AFTER_LAST_SCHEDULE,
				PerformanceExceptionCode.SALE_CLOSE_AFTER_LAST_SCHEDULE.getMessage() + " 판매 종료 일시를 "
					+ SCHEDULE_TIME_FORMAT.format(lastStartAt) + " 이전으로 먼저 앞당겨 주세요.");
		}
	}

	/** DB 를 보지 않는 검사라 조회보다 먼저 한다. */
	public void validateFreeCancelUntil(LocalDateTime newStartAt, LocalDateTime freeCancelUntil) {
		if (freeCancelUntil == null) {
			return;
		}
		if (newStartAt == null) {
			throw new BusinessException(CommonExceptionCode.INVALID_INPUT, "무료 취소 마감은 새 공연 일시와 함께 보내 주세요.");
		}
		// 마감이 시작 뒤면 공연을 보고 나서 수수료 없이 취소할 수 있다. (취소 계산은 무료 판정이 "시작함"보다 먼저다)
		if (freeCancelUntil.isAfter(newStartAt)) {
			throw new BusinessException(PerformanceExceptionCode.FREE_CANCEL_DEADLINE_INVALID);
		}
	}

	/**
	 * 새 일정이 없으면 상태를 POSTPONED 로 바꾸고(중지 사유는 비운다), 있으면 상태는 두고 공연 일시만 바꾼다. 예매는 바꾸지 않는다.
	 * 검사 순서: 공연·회차 상태(읽은 값) → (새 일정) 같은 일시 → 판매 오픈 → 판매 종료 → 겹침 → 마감 하한 → 조건부 UPDATE. 0행이면 락이 듣지 않아 COMMON004 로 답한다.
	 */
	@Transactional
	public PostponementChange postpone(Long businessId, Long changedBy, Long scheduleId,
		SellerPerformanceRequest.SchedulePostpone request) {
		LocalDateTime now = LocalDateTime.now();
		PerformanceSchedule schedule = getMySchedule(businessId, scheduleId);
		validatePostponable(schedule, now);

		LocalDateTime newStartAt = request.newStartAt();
		LocalDateTime freeCancelUntil;
		int updated;
		if (newStartAt == null) {
			freeCancelUntil = now.plus(FREE_CANCEL_PERIOD).truncatedTo(ChronoUnit.MINUTES);
			updated = performanceScheduleRepository.updateSaleStatus(List.of(scheduleId), schedule.getStatus(),
				ScheduleStatus.POSTPONED, null, now);
		} else {
			if (newStartAt.equals(schedule.getStartAt())) {
				throw new BusinessException(PerformanceExceptionCode.POSTPONE_SAME_START_AT);
			}
			validatePostponedStartAt(businessId, schedule, newStartAt, now);
			// 다시 연기해도 남은 무료 취소 기한이 줄지 않게 이전 마감을 이어받는다.
			LocalDateTime previousUntil = schedule.findLatestPostponement()
				.map(SchedulePostponement::getFreeCancelUntil)
				.orElse(now);
			freeCancelUntil = resolveFreeCancelUntil(request.freeCancelUntil(), newStartAt, previousUntil, now);
			updated = performanceScheduleRepository.updateStartAt(scheduleId, newStartAt, RESCHEDULABLE_STATUSES, now);
		}
		if (updated == 0) {
			throw new BusinessException(CommonExceptionCode.LOCK_ACQUISITION_FAILED);
		}

		SchedulePostponement postponement = schedulePostponementRepository.save(SchedulePostponement.builder()
			.schedule(schedule)
			.oldStartAt(schedule.getStartAt())
			.newStartAt(newStartAt)
			.reason(request.reason())
			.freeCancelUntil(freeCancelUntil)
			.changedBy(changedBy)
			.build());
		return postponementChange(schedule, newStartAt == null ? ScheduleStatus.POSTPONED : schedule.getStatus(),
			newStartAt == null ? schedule.getStartAt() : newStartAt, postponement);
	}

	/**
	 * 원래 일시와 같아도 되고 원래 일시가 지났어도 된다. 미정인 동안은 마감이 없었으므로 이전 마감은 이어받지 않는다.
	 * 호출 조건과 0행 처리는 postpone 과 같다. 검사 순서: 공연·회차 상태(읽은 값) → 판매 오픈 → 판매 종료 → 겹침 → 마감 하한 → 조건부 UPDATE.
	 */
	@Transactional
	public PostponementChange confirmPostponement(Long businessId, Long scheduleId,
		SellerPerformanceRequest.SchedulePostponeConfirm request) {
		LocalDateTime now = LocalDateTime.now();
		PerformanceSchedule schedule = getMySchedule(businessId, scheduleId);
		if (schedule.getPerformance().getStatus() == PerformanceStatus.CANCELED) {
			throw new BusinessException(PerformanceExceptionCode.PERFORMANCE_CANCELED);
		}
		if (schedule.getStatus() == ScheduleStatus.CANCELED) {
			throw new BusinessException(PerformanceExceptionCode.SCHEDULE_CANCELED, "취소된 회차는 새 일정을 확정할 수 없습니다.");
		}
		if (schedule.getStatus() != ScheduleStatus.POSTPONED) {
			throw new BusinessException(PerformanceExceptionCode.SCHEDULE_NOT_POSTPONED);
		}

		LocalDateTime newStartAt = request.newStartAt();
		validatePostponedStartAt(businessId, schedule, newStartAt, now);
		LocalDateTime freeCancelUntil = resolveFreeCancelUntil(request.freeCancelUntil(), newStartAt, now, now);
		SchedulePostponement postponement = schedule.findLatestPostponement().orElseThrow();
		if (performanceScheduleRepository.confirmPostponed(scheduleId, newStartAt, now) == 0) {
			throw new BusinessException(CommonExceptionCode.LOCK_ACQUISITION_FAILED);
		}
		postponement.confirm(newStartAt, freeCancelUntil);
		return postponementChange(schedule, ScheduleStatus.ON_SALE, newStartAt, postponement);
	}

	/**
	 * 검사 순서: 취소된 공연 → 이미 취소한 회차 → 이미 시작함(일정 미정 회차 제외). 시작한 회차는 새 예매가 없어 급히 막을 이유가 없고, 지난 회차를 잘못 고르면 전액 환불되어 막는다.
	 * 환불은 여기서 만들지 않는다. 0행이면 락이 듣지 않아 COMMON004 로 답한다.
	 */
	@Transactional
	public void cancelSchedule(PerformanceSchedule schedule, String reason, LocalDateTime now) {
		if (schedule.getPerformance().getStatus() == PerformanceStatus.CANCELED) {
			throw new BusinessException(PerformanceExceptionCode.PERFORMANCE_CANCELED);
		}
		if (schedule.getStatus() == ScheduleStatus.CANCELED) {
			throw new BusinessException(PerformanceExceptionCode.SCHEDULE_CANCELED, "이미 취소된 회차입니다.");
		}
		if (!isCancelable(schedule, now)) {
			throw new BusinessException(PerformanceExceptionCode.SCHEDULE_ALREADY_STARTED, "이미 시작한 회차는 취소할 수 없습니다.");
		}
		if (performanceScheduleRepository.cancelAll(List.of(schedule.getId()), reason, now) == 0) {
			throw new BusinessException(CommonExceptionCode.LOCK_ACQUISITION_FAILED);
		}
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
			.filter(schedule -> isCancelable(schedule, now))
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
	public List<PerformanceSchedule> findCancelableSchedulesOfVenue(Long venueId, LocalDateTime now) {
		return performanceScheduleRepository.findCancelableByVenueId(venueId, now);
	}

	@Transactional(readOnly = true)
	public List<Performance> findDraftsOfVenue(Long venueId) {
		return performanceRepository.findByVenueIdAndStatusOrderById(venueId, PerformanceStatus.DRAFT);
	}

	/**
	 * 관리자 흐름이라 사업체 조건 없이 판매자 공연 취소와 같은 대상 조건·조건부 UPDATE 를 쓴다. 호출한 쪽이 공연장 락·공연 락·트랜잭션을 연 상태에서 부른다.
	 * @return 취소한 회차. 엔티티에는 취소하기 전 상태가 남아 감사 로그에 쓴다
	 */
	@Transactional
	public List<PerformanceSchedule> cancelSchedulesForVenueSuspension(Long performanceId, String reason,
		LocalDateTime now) {
		List<PerformanceSchedule> targets = performanceScheduleRepository
			.findByPerformanceIdAndStatusNotOrderByStartAt(performanceId, ScheduleStatus.CANCELED).stream()
			.filter(schedule -> isCancelable(schedule, now))
			.toList();
		List<Long> targetIds = targets.stream().map(PerformanceSchedule::getId).toList();
		if (performanceScheduleRepository.cancelAll(targetIds, reason, now) != targets.size()) {
			throw new BusinessException(CommonExceptionCode.LOCK_ACQUISITION_FAILED);
		}
		return targets;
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

	/** cancelAll 의 조건과 같아야 한다. */
	private static boolean isCancelable(PerformanceSchedule schedule, LocalDateTime now) {
		return schedule.getStatus() == ScheduleStatus.POSTPONED || schedule.getStartAt().isAfter(now);
	}

	/** 순서: 취소된 공연 → 작성 중 공연 → 취소 회차 → 미정 연기 회차 → 이미 시작함. */
	private void validatePostponable(PerformanceSchedule schedule, LocalDateTime now) {
		if (schedule.getPerformance().getStatus() == PerformanceStatus.CANCELED) {
			throw new BusinessException(PerformanceExceptionCode.PERFORMANCE_CANCELED);
		}
		if (schedule.getPerformance().getStatus() == PerformanceStatus.DRAFT) {
			throw new BusinessException(PerformanceExceptionCode.POSTPONE_DRAFT_PERFORMANCE);
		}
		if (schedule.getStatus() == ScheduleStatus.CANCELED) {
			throw new BusinessException(PerformanceExceptionCode.SCHEDULE_CANCELED, "취소된 회차는 연기할 수 없습니다.");
		}
		if (schedule.getStatus() == ScheduleStatus.POSTPONED) {
			throw new BusinessException(PerformanceExceptionCode.SCHEDULE_ALREADY_POSTPONED);
		}
		if (!schedule.getStartAt().isAfter(now)) {
			throw new BusinessException(PerformanceExceptionCode.SCHEDULE_ALREADY_STARTED, "이미 시작한 회차는 연기할 수 없습니다.");
		}
	}

	private void validatePostponedStartAt(Long businessId, PerformanceSchedule schedule, LocalDateTime newStartAt,
		LocalDateTime now) {
		Performance performance = schedule.getPerformance();
		validateRescheduleStartAt(performance, newStartAt, now);
		validateSaleCloseWithin(performance, schedule.getId(), newStartAt);
		validateNewScheduleNoOverlap(businessId, performance, newStartAt, schedule.getId());
	}

	/**
	 * 비우면 14일 뒤(남은 이전 마감이 더 늦으면 그때)이고 새 일시를 넘지 않는다. 보낸 값은 7일 뒤보다 이를 수 없고, 새 일시가 그보다 이르면 새 일시가 하한이다.
	 * 이어받을 이전 마감이 없으면 previousUntil 에 now 를 넘긴다. 분 단위로 자르는 것은 에러 메시지의 시각을 그대로 넣어도 거절되지 않고 다음 연기의 하한에 초가 섞이지 않게 하려는 것이다.
	 */
	private LocalDateTime resolveFreeCancelUntil(LocalDateTime requested, LocalDateTime newStartAt,
		LocalDateTime previousUntil, LocalDateTime now) {
		if (requested == null) {
			return clampDeadline(now.plus(FREE_CANCEL_PERIOD), previousUntil, newStartAt);
		}
		LocalDateTime lowest = clampDeadline(now.plus(MIN_FREE_CANCEL_PERIOD), previousUntil, newStartAt);
		if (requested.isBefore(lowest)) {
			throw new BusinessException(PerformanceExceptionCode.FREE_CANCEL_DEADLINE_INVALID,
				"무료 취소 마감은 " + SCHEDULE_TIME_FORMAT.format(lowest) + " 이후여야 합니다.");
		}
		return requested;
	}

	/** min(max(base, previousUntil), newStartAt) 를 분 단위로 자른 값. */
	private LocalDateTime clampDeadline(LocalDateTime base, LocalDateTime previousUntil, LocalDateTime newStartAt) {
		LocalDateTime later = base.isAfter(previousUntil) ? base : previousUntil;
		return (later.isBefore(newStartAt) ? later : newStartAt).truncatedTo(ChronoUnit.MINUTES);
	}

	/** 일괄 UPDATE 는 읽어 둔 회차에 반영되지 않아 schedule 에는 바꾸기 전 값이 남아 있다. */
	private PostponementChange postponementChange(PerformanceSchedule schedule, ScheduleStatus status,
		LocalDateTime startAt, SchedulePostponement postponement) {
		return new PostponementChange(
			new SellerPerformanceResponse.SchedulePostponed(schedule.getId(), status, startAt,
				SellerPerformanceResponse.Postponement.from(postponement)),
			schedule.getPerformance().getId(), schedule.getStatus(), schedule.getStartAt());
	}

	/** 만든 순간부터 그 공연의 등급·가격·구역을 고칠 수 없고 되돌릴 수 없다. 공연 락과 트랜잭션을 연 파사드가 부른다. */
	@Transactional
	public SellerPerformanceResponse.SeatsGenerated generateSeats(Long scheduleId) {
		LocalDateTime now = LocalDateTime.now();
		return generateSeatsInTransaction(getScheduleWithPerformance(scheduleId), now);
	}

	/**
	 * 회차 하나가 락 하나·트랜잭션 하나라서 한 회차가 실패해도 만든 것은 남고, 실패한 회차는 다음 실행에서 다시 시도한다.
	 * 락 실행기가 트랜잭션 안을 거부해서 @Transactional 을 붙이지 않는다.
	 */
	public void generateDueSeats() {
		LocalDateTime now = LocalDateTime.now();
		performanceScheduleRepository.findSeatGenerationTargets(PerformanceStatus.PUBLISHED, ScheduleStatus.CANCELED,
				now, now.plus(SEAT_GENERATION_LEAD_TIME))
			.forEach(target -> generateDueSeatsOf(target.getPerformanceId(), target.getScheduleId()));
	}

	/** 다음 회차를 계속 만들 수 있게 예외를 밖으로 던지지 않는다. */
	private void generateDueSeatsOf(Long performanceId, Long scheduleId) {
		try {
			generateSeatsBySystem(performanceId, scheduleId).ifPresentOrElse(
				generated -> log.info("판매 좌석을 자동으로 만들었다. 공연 {}, 회차 {}, 좌석 {}개", performanceId, scheduleId,
					generated.totalSeats()),
				() -> log.debug("자동 생성 대상에서 빠져 건너뛴다. 공연 {}, 회차 {}", performanceId, scheduleId));
		} catch (BusinessException e) {
			if (SKIPPED_SEAT_GENERATION_CODES.contains(e.getExceptionCode())) {
				log.debug("판매 좌석 자동 생성을 건너뛴다. 공연 {}, 회차 {}, 코드 {}", performanceId, scheduleId,
					e.getExceptionCode().getCode());
			} else {
				log.warn("판매 좌석을 자동으로 만들지 못했다. 공연 {}, 회차 {}, 코드 {}: {}", performanceId, scheduleId,
					e.getExceptionCode().getCode(), e.getMessage());
			}
		} catch (RuntimeException e) {
			log.error("판매 좌석 자동 생성 중 오류가 났다. 공연 {}, 회차 {}", performanceId, scheduleId, e);
		}
	}

	/**
	 * 자동 생성 전용으로 소유 확인이 없다. 락을 잡기 전에 판매 오픈이 뒤로 바뀔 수 있고 좌석을 일찍 만들면 등급·가격·구역이 되돌릴 수 없이 잠겨서, 락 안에서 읽은 값으로 다시 확인한다.
	 * 락을 못 잡으면 COMMON004 다.
	 */
	public Optional<SellerPerformanceResponse.SeatsGenerated> generateSeatsBySystem(Long performanceId,
		Long scheduleId) {
		return inPerformanceLock(performanceId, () -> {
			LocalDateTime now = LocalDateTime.now();
			PerformanceSchedule schedule = getScheduleWithPerformance(scheduleId);
			if (!isSeatGenerationDue(schedule.getPerformance(), now)) {
				return Optional.empty();
			}
			return Optional.of(generateSeatsInTransaction(schedule, now));
		});
	}

	/** 락 performance:{공연 번호} 는 등급·구역 수정(SLR-10·11)·공개(SLR-04)와 같은 이름이라, 가격·구역을 복사하는 것과 고치는 것이 서로 막는다. */
	private <T> T inPerformanceLock(Long performanceId, Supplier<T> action) {
		return lockExecutor.execute(List.of(PerformanceLockNames.performance(performanceId)), properties.lockWait(),
			() -> transactionTemplate.execute(status -> action.get()));
	}

	private PerformanceSchedule getScheduleWithPerformance(Long scheduleId) {
		return performanceScheduleRepository.findWithPerformanceById(scheduleId)
			.orElseThrow(() -> new BusinessException(PerformanceExceptionCode.SELLER_SCHEDULE_NOT_FOUND));
	}

	/** 상태를 먼저 본다. 작성 중 공연은 판매 오픈이 비어 있을 수 있다. */
	private boolean isSeatGenerationDue(Performance performance, LocalDateTime now) {
		return performance.getStatus() == PerformanceStatus.PUBLISHED
			&& !now.isBefore(performance.getSaleOpenAt().minus(SEAT_GENERATION_LEAD_TIME));
	}

	/**
	 * 락과 트랜잭션이 이미 열려 있고 회차를 락 안에서 읽었다고 가정한다. 락 밖에서 읽은 값은 쓰지 않는다.
	 * 검사 순서: 공연 상태 → 회차 상태 → 이미 생성됨 → 시작 시각 → 판매 정보 → 구역 설정 → (조건부 UPDATE, 복사). 수천 행을 만드는 복사가 맨 끝이다.
	 */
	private SellerPerformanceResponse.SeatsGenerated generateSeatsInTransaction(PerformanceSchedule schedule,
		LocalDateTime now) {
		Performance performance = schedule.getPerformance();

		if (performance.getStatus() == PerformanceStatus.CANCELED) {
			throw new BusinessException(PerformanceExceptionCode.PERFORMANCE_CANCELED);
		}
		if (schedule.getStatus() == ScheduleStatus.CANCELED) {
			throw new BusinessException(PerformanceExceptionCode.SCHEDULE_CANCELED);
		}
		if (schedule.getSeatsGeneratedAt() != null) {
			throw new BusinessException(PerformanceExceptionCode.SEATS_ALREADY_GENERATED);
		}
		if (!schedule.getStartAt().isAfter(now)) {
			throw new BusinessException(PerformanceExceptionCode.SCHEDULE_ALREADY_STARTED);
		}
		// 공개된 공연은 공개 조건이 판매 정보를 보장한다. 작성 중 공연만 비어 있을 수 있어, 빈 초안에서 실수로 눌러 가격이 잠기지 않게 한다.
		if (performance.getStatus() == PerformanceStatus.DRAFT && hasMissingSaleField(performance)) {
			throw new BusinessException(PerformanceExceptionCode.SALE_FIELDS_MISSING,
				"판매 오픈·종료 일시, 1인 최대 매수, 수령 방법, 예매 수수료를 모두 설정해야 판매 좌석을 만들 수 있습니다.");
		}

		List<ZoneGrade> zoneGrades = zoneGradeRepository.findAllWithGradeByPerformanceId(performance.getId());
		validateZonesForSeats(zoneGrades, performance.getVenue().getZones(),
			PerformanceExceptionCode.ZONE_UNSET_REMAINS.getMessage(), "판매할 구역이 하나 이상 있어야 판매 좌석을 만들 수 있습니다.");

		createSeats(schedule.getId(), performance, now);
		return seatsGeneratedResponse(schedule.getId(), now);
	}

	private void createSeats(Long scheduleId, Performance performance, LocalDateTime now) {
		// 락이 듣지 않아도 한 회차는 한 번만 만든다. 0행이면 그 사이 만들어졌거나 취소됐다.
		if (performanceScheduleRepository.markSeatsGenerated(scheduleId, ScheduleStatus.CANCELED, now) == 0) {
			throw new BusinessException(PerformanceExceptionCode.SEATS_ALREADY_GENERATED);
		}
		int copied = scheduleSeatRepository.copyFromVenueSeats(scheduleId, performance.getId(), performance.getVenueId(), now);
		// 판매 구역이 있는데 복사할 공연장 좌석이 없는 깨진 데이터. 예외를 던지면 같은 트랜잭션이라 방금 채운 seats_generated_at 도 함께 되돌아간다.
		if (copied == 0) {
			throw new BusinessException(PerformanceExceptionCode.NO_VENUE_SEATS_TO_COPY);
		}
	}

	/**
	 * 설정하지 않은(UNSET) 구역이 없어야 하고 판매할(ASSIGNED) 구역이 하나 이상 있어야 한다. 메시지는 호출한 쪽이 정한다.
	 * 판매 구역이 0개면 전부 BLOCKED 인 회차가 만들어져 잠기고, 작성 중 공연은 공개 조건을 영영 채우지 못한다. 전석 섞임은 구역 설정(SLR-11)이 이미 막는다.
	 */
	private void validateZonesForSeats(List<ZoneGrade> zoneGrades, List<VenueZone> venueZones, String unsetMessage,
		String noAssignedMessage) {
		List<VenueZone> unsetZones = zonesOf(zoneGrades, ZoneAssignmentStatus.UNSET, venueZones);
		if (!unsetZones.isEmpty()) {
			throw new BusinessException(PerformanceExceptionCode.ZONE_UNSET_REMAINS,
				unsetMessage + ": " + String.join(", ", unsetZones.stream().map(VenueZone::getName).toList()));
		}
		boolean hasAssigned = zoneGrades.stream()
			.anyMatch(zoneGrade -> zoneGrade.getAssignmentStatus() == ZoneAssignmentStatus.ASSIGNED);
		if (!hasAssigned) {
			throw new BusinessException(PerformanceExceptionCode.NO_ASSIGNED_ZONE, noAssignedMessage);
		}
	}

	private SellerPerformanceResponse.SeatsGenerated seatsGeneratedResponse(Long scheduleId, LocalDateTime now) {
		long available = 0;
		long blocked = 0;
		for (ScheduleSeatRepository.SeatStatusCount count : scheduleSeatRepository.countByStatus(List.of(scheduleId))) {
			if (count.getStatus() == SeatStatus.AVAILABLE) {
				available = count.getCount();
			} else if (count.getStatus() == SeatStatus.BLOCKED) {
				blocked = count.getCount();
			}
		}
		return SellerPerformanceResponse.SeatsGenerated.builder()
			.scheduleId(scheduleId)
			.seatsGeneratedAt(now)
			.totalSeats(available + blocked)
			.availableSeats(available)
			.blockedSeats(blocked)
			.build();
	}

	/** 공개와 좌석 생성이 같은 기준을 쓴다. */
	private boolean hasMissingSaleField(Performance performance) {
		return performance.getSaleOpenAt() == null || performance.getSaleCloseAt() == null
			|| performance.getMaxPerPerson() == null || performance.getReceiveType() == null
			|| performance.getBookingFee() == null;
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
		if (hasMissingSaleField(performance)) {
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
		List<VenueZone> unsetZones = zonesOf(zoneGrades, ZoneAssignmentStatus.UNSET, venueZones);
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

	/** 구역 설정은 공연장 구역 번호로만 연결(논리 FK)돼서 맞는 구역이 없으면 데이터가 깨진 것이다. 조용히 빼지 않고 서버 오류로 드러낸다. */
	private List<VenueZone> zonesOf(List<ZoneGrade> zoneGrades, ZoneAssignmentStatus status, List<VenueZone> venueZones) {
		return zoneGrades.stream()
			.filter(zoneGrade -> zoneGrade.getAssignmentStatus() == status)
			.map(zoneGrade -> venueZones.stream()
				.filter(venueZone -> venueZone.getId().equals(zoneGrade.getZoneId()))
				.findFirst()
				.orElseThrow(() -> new IllegalStateException(
					"구역 설정이 가리키는 공연장 구역이 없습니다. zoneId=" + zoneGrade.getZoneId())))
			.sorted(Comparator.comparing(VenueZone::getSortOrder).thenComparing(VenueZone::getId))
			.toList();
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

	/**
	 * 락 없이 검사만 한다. 서로 다른 공연이 같은 순간에 같은 공연장의 같은 시간을 잡으면 둘 다 통과할 수 있지만, 공연장은 판매자가 미리 정해 오는 것이라 매우 드물다고 보고 감수한다. (DB 제약은 doc/seller-progress.md 의 TODO)
	 * 이 공연의 겹치는 회차 일시는 메시지로 알려 주고, 다른 공연의 회차 일시는 다른 판매자의 정보라 알려 주지 않는다.
	 */
	public void validateNoOverlap(Long performanceId, Long venueId, int runningTime) {
		List<LocalDateTime> overlapped = performanceScheduleRepository.findOverlappingStartAts(performanceId, venueId,
			runningTime, (int) SCHEDULE_BUFFER.toMinutes());
		if (!overlapped.isEmpty()) {
			throw new BusinessException(PerformanceExceptionCode.SCHEDULE_TIME_OVERLAP,
				PerformanceExceptionCode.SCHEDULE_TIME_OVERLAP.getMessage() + ": "
					+ String.join(", ", overlapped.stream().map(SCHEDULE_TIME_FORMAT::format).toList()));
		}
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

	/** changed 는 일괄 UPDATE 라 바꾸기 전 상태와 중지 사유가 남아 있어 감사 로그에 쓴다. */
	public record ScheduleSaleChange(SellerPerformanceResponse.ScheduleSaleChanged response,
		List<PerformanceSchedule> changed) {
	}

	/** previousStatus 와 previousStartAt 은 바꾸기 전 값이라 감사 로그에 쓴다. */
	public record PostponementChange(SellerPerformanceResponse.SchedulePostponed response, Long performanceId,
		ScheduleStatus previousStatus, LocalDateTime previousStartAt) {
	}
}
