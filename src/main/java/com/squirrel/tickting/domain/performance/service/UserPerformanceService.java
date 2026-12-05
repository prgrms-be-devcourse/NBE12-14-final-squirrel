package com.squirrel.tickting.domain.performance.service;

import com.squirrel.tickting.domain.performance.dto.UserPerformanceResponse;
import com.squirrel.tickting.domain.performance.infra.entity.CancelPolicyRule;
import com.squirrel.tickting.domain.performance.infra.entity.CommonGuide;
import com.squirrel.tickting.domain.performance.infra.entity.Performance;
import com.squirrel.tickting.domain.performance.infra.entity.PerformanceImage;
import com.squirrel.tickting.domain.performance.infra.entity.PerformanceSchedule;
import com.squirrel.tickting.domain.performance.infra.entity.SchedulePostponement;
import com.squirrel.tickting.domain.performance.infra.entity.SeatGrade;
import com.squirrel.tickting.domain.performance.infra.repository.CancelPolicyRuleRepository;
import com.squirrel.tickting.domain.performance.infra.repository.PerformanceImageRepository;
import com.squirrel.tickting.domain.performance.infra.repository.PerformanceScheduleRepository;
import com.squirrel.tickting.domain.performance.infra.repository.UserPerformanceRepository;
import com.squirrel.tickting.domain.performance.infra.repository.UserPerformanceRepository.PublishedRow;
import com.squirrel.tickting.domain.performance.infra.repository.UserPerformanceRepository.ZoneName;
import com.squirrel.tickting.domain.performance.infra.repository.UserPerformanceRepository.ZoneRemaining;
import com.squirrel.tickting.domain.performance.infra.repository.UserPerformanceRepository.ZoneSeatRow;
import com.squirrel.tickting.domain.performance.type.Genre;
import com.squirrel.tickting.domain.performance.type.SaleStatus;
import com.squirrel.tickting.domain.performance.type.ScheduleStatus;
import com.squirrel.tickting.domain.performance.type.UserPerformanceSaleFilter;
import com.squirrel.tickting.domain.performance.type.UserPerformanceSortType;
import com.squirrel.tickting.global.exception.BusinessException;
import com.squirrel.tickting.global.exception.code.PerformanceExceptionCode;
import com.squirrel.tickting.global.util.LikeUtil;
import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 예매자 화면의 공연 조회. 공연장·사업체·회차·좌석은 읽기 전용 연관에서 꺼내므로, 지연 로딩이 되도록 응답을 이 트랜잭션 안에서 만든다. */
@Service
@RequiredArgsConstructor
public class UserPerformanceService {

	private final UserPerformanceRepository userPerformanceRepository;
	private final PerformanceImageRepository performanceImageRepository;
	private final PerformanceScheduleRepository performanceScheduleRepository;
	private final CancelPolicyRuleRepository cancelPolicyRuleRepository;

	/**
	 * 공개된 공연 목록·검색. 지역은 공연장에 있어서 공연장을 조인해 정확히 같은 공연만 찾고, 검색어는 제목·출연진의 부분 일치다. pageable 은 페이지 번호와 크기만 쓰고 정렬은 sortType 으로만 정한다.
	 * 첫·마지막 회차 일시와 남은 좌석 여부는 쿼리 안에서 계산하고 판매 상태만 여기서 계산한다. (엔티티를 읽지 않아 지연 로딩 쿼리도 없다) 현재 시각은 한 번만 구해 둘에 같이 쓴다.
	 * - 취소된 회차는 공연 일시에서 뺀다. 전부 취소되면 일시가 null 이고 판매 상태는 종료다.
	 * - 시작 전 회차에 일시 중지만 있고 판매 중이 없으면 일시 중지다. 판매 중·일시 중지가 없고 일정 미정 연기가 있으면 연기다.
	 * - 매진은 시작 전 판매 중 회차의 AVAILABLE 좌석만 본다. HELD 만 남았으면 매진이고, 풀리면 다음 조회부터 다시 판매 중이다. (상태를 저장하지 않고 계산한다)
	 */
	@Transactional(readOnly = true)
	public Page<UserPerformanceResponse.Summary> getPublishedList(Genre genre, String region, String keyword,
		UserPerformanceSaleFilter saleFilter, UserPerformanceSortType sortType, Pageable pageable) {
		LocalDateTime now = LocalDateTime.now();
		boolean allGenres = genre == null;
		boolean allRegions = region == null || region.isBlank();
		Pageable sorted = PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(), sortType.getSort());

		// 장르·지역을 고르지 않았을 때 넘기는 값은 쿼리가 보지 않는다. (null 파라미터는 PostgreSQL 에서 타입 오류를 낸다)
		Page<PublishedRow> rows = userPerformanceRepository.findPublished(allGenres,
			allGenres ? Genre.values()[0] : genre, allRegions, allRegions ? "" : region.trim(),
			LikeUtil.containsPattern(keyword), saleFilter == null, saleFilter == UserPerformanceSaleFilter.UPCOMING,
			now, sorted);
		return rows.map(row -> UserPerformanceResponse.Summary.from(row, SaleStatus.of(row.saleOpenAt(),
			row.saleCloseAt(), row.lastStartAt(), row.paused(), row.postponed(), row.hasAvailableSeat(), now)));
	}

	/**
	 * 공개된 공연 하나의 상세. 작성 중·취소된 공연은 없는 공연과 같은 404 다.
	 * - 회차: 취소된 회차는 뺀다. 판매 상태는 목록과 같은 SaleStatus 규칙으로 계산한다. 날짜를 바꿔 연기한 회차는 평소 판매 상태 그대로다.
	 * - 연기 안내: 일정 미정이면 늘, 날짜 연기면 무료 취소 마감 전까지 담는다.
	 * - 공통 안내: 아직 넣지 않은 유형은 응답에서 null 이다.
	 */
	@Transactional(readOnly = true)
	public UserPerformanceResponse.Detail getPublishedDetail(Long performanceId) {
		Performance performance = userPerformanceRepository.findPublishedById(performanceId)
			.orElseThrow(() -> new BusinessException(PerformanceExceptionCode.PERFORMANCE_NOT_FOUND));
		LocalDateTime now = LocalDateTime.now();

		List<PerformanceSchedule> schedules = performanceScheduleRepository.findByPerformanceIdOrderByStartAt(performanceId)
			.stream()
			.filter(schedule -> schedule.getStatus() != ScheduleStatus.CANCELED)
			.toList();
		Set<Long> scheduleIdsWithSeat = new HashSet<>(userPerformanceRepository.findScheduleIdsWithAvailableSeat(performanceId));
		List<ScheduleItem> scheduleItems = schedules.stream()
			.map(schedule -> toScheduleItem(performance, schedule, scheduleIdsWithSeat.contains(schedule.getId()), now))
			.toList();

		return UserPerformanceResponse.Detail.from(new Detail(
			performance,
			performanceImageRepository.findByPerformanceIdOrderBySortOrder(performanceId),
			scheduleItems,
			userPerformanceRepository.findAssignedGrades(performanceId),
			cancelPolicyRuleRepository.findByPolicyIdOrderByDaysFromDesc(performance.getCancelPolicy().getId()),
			userPerformanceRepository.findCommonGuides()));
	}

	/** 중지 사유는 PAUSED 회차에만 담는다. 연기 이력은 지연 로딩이고 default_batch_fetch_size 가 회차들의 이력을 한 번에 읽는다. */
	private ScheduleItem toScheduleItem(Performance performance, PerformanceSchedule schedule, boolean hasAvailableSeat,
		LocalDateTime now) {
		SaleStatus saleStatus = SaleStatus.of(performance.getSaleOpenAt(), performance.getSaleCloseAt(),
			schedule.getStartAt(), schedule.getStatus() == ScheduleStatus.PAUSED,
			schedule.getStatus() == ScheduleStatus.POSTPONED, hasAvailableSeat, now);
		return new ScheduleItem(schedule, saleStatus, saleStatus == SaleStatus.PAUSED ? schedule.getPauseReason() : null,
			schedule.findLatestPostponement().filter(latest -> latest.isFreeCancelOpen(now)).orElse(null));
	}

	/**
	 * 회차의 구역 요약. 공개 공연의 취소되지 않은 회차만 볼 수 있고, 그 밖은 없는 회차와 같은 404 다.
	 * - 미판매(INTENTIONALLY_UNSOLD) 구역은 등급이 없다.
	 * - 잔여석은 AVAILABLE 만 센다. 판매 좌석을 아직 만들지 않은 회차(판매 오픈 24시간 전보다 이전)는 모든 구역이 0 이다.
	 */
	@Transactional(readOnly = true)
	public UserPerformanceResponse.ZoneSummary getZoneSummary(Long scheduleId) {
		PerformanceSchedule schedule = userPerformanceRepository.findVisibleSchedule(scheduleId)
			.orElseThrow(() -> new BusinessException(PerformanceExceptionCode.USER_SCHEDULE_NOT_FOUND));

		List<ZoneRemaining> remainings = schedule.getSeatsGeneratedAt() == null ? List.of()
			: userPerformanceRepository.countAvailableSeatsByZone(scheduleId);
		return UserPerformanceResponse.ZoneSummary.from(schedule,
			userPerformanceRepository.findZoneGrades(schedule.getPerformance().getId()), remainings);
	}

	/** 회차의 한 구역 판매 좌석. 볼 수 있는 회차 기준은 구역 요약과 같고, 판매 좌석을 아직 만들지 않은 회차는 404 다. 다른 공연장의 구역 번호로 좌석이 섞이지 않게, 그 회차 공연장의 구역이 아니면 404 다. */
	@Transactional(readOnly = true)
	public UserPerformanceResponse.ZoneSeats getZoneSeats(Long scheduleId, Long zoneId) {
		PerformanceSchedule schedule = findSeatSelectableSchedule(scheduleId);
		// 공연장의 구역 전체를 읽어서 찾지 않고 그 공연장의 구역 한 건만 읽는다. (구역마다 좌석 수를 세는 서브쿼리가 같이 나가서 비쌌다)
		ZoneName zone = userPerformanceRepository.findZoneName(zoneId, schedule.getPerformance().getVenueId())
			.orElseThrow(() -> new BusinessException(PerformanceExceptionCode.USER_ZONE_NOT_FOUND));
		return UserPerformanceResponse.ZoneSeats.from(zone, userPerformanceRepository.findScheduleSeats(scheduleId, zoneId));
	}

	/** 회차의 여러 구역 판매 좌석(PFM-05). 기준은 PFM-04 와 같고, 구역 하나라도 그 회차 공연장의 구역이 아니면 404 다. (일부만 주면 화면이 빠진 구역을 알 수 없다) 구역은 보낸 순서대로 중복 없이 주고, 좌석 쿼리는 구역 수와 상관없이 한 번이다. */
	@Transactional(readOnly = true)
	public List<UserPerformanceResponse.ZoneSeats> getZonesSeats(Long scheduleId, List<Long> zoneIds) {
		PerformanceSchedule schedule = findSeatSelectableSchedule(scheduleId);
		List<Long> ids = zoneIds.stream().distinct().toList();
		List<ZoneName> zones = userPerformanceRepository.findZoneNames(ids, schedule.getPerformance().getVenueId());
		if (zones.size() != ids.size()) {
			throw new BusinessException(PerformanceExceptionCode.USER_ZONE_NOT_FOUND);
		}
		List<ZoneSeatRow> seats = userPerformanceRepository.findScheduleSeatsByZones(scheduleId, ids);
		// 구역은 최대 4개라서 번호로 찾는 표를 만들지 않고 목록에서 고른다.
		return ids.stream()
			.map(id -> zones.stream().filter(zone -> zone.getId().equals(id)).findFirst().orElseThrow())
			.map(zone -> UserPerformanceResponse.ZoneSeats.from(zone, seats.stream()
				.filter(seat -> seat.zoneId().equals(zone.getId()))
				.map(ZoneSeatRow::toZoneSeat)
				.toList()))
			.toList();
	}

	/** 예매자가 좌석을 볼 수 있는 회차: 공개 공연의 취소되지 않은 회차이고 판매 좌석을 만들었다. */
	private PerformanceSchedule findSeatSelectableSchedule(Long scheduleId) {
		PerformanceSchedule schedule = userPerformanceRepository.findVisibleSchedule(scheduleId)
			.orElseThrow(() -> new BusinessException(PerformanceExceptionCode.USER_SCHEDULE_NOT_FOUND));
		if (schedule.getSeatsGeneratedAt() == null) {
			throw new BusinessException(PerformanceExceptionCode.USER_SEATS_NOT_GENERATED);
		}
		return schedule;
	}

	/** 공연 상세의 재료. 공연장·사업체는 공연의 읽기 전용 연관에서 꺼내므로 담지 않는다. */
	public record Detail(
		Performance performance,
		List<PerformanceImage> images,
		List<ScheduleItem> schedules,
		List<SeatGrade> grades,
		List<CancelPolicyRule> cancelRules,
		List<CommonGuide> commonGuides
	) {
	}

	/** 상세의 회차 하나와 그 판매 상태. pauseReason·postponement 는 예매자에게 보여 줄 값이고 없으면 null 이다. */
	public record ScheduleItem(PerformanceSchedule schedule, SaleStatus saleStatus, String pauseReason,
		SchedulePostponement postponement) {
	}
}
