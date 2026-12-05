package com.squirrel.tickting.domain.performance.service;

import com.squirrel.tickting.domain.performance.dto.SellerGradeRequest;
import com.squirrel.tickting.domain.performance.dto.SellerGradeResponse;
import com.squirrel.tickting.domain.performance.infra.entity.Performance;
import com.squirrel.tickting.domain.performance.infra.entity.SeatGrade;
import com.squirrel.tickting.domain.performance.infra.entity.ZoneGrade;
import com.squirrel.tickting.domain.performance.infra.repository.PerformanceRepository;
import com.squirrel.tickting.domain.performance.infra.repository.PerformanceScheduleRepository;
import com.squirrel.tickting.domain.performance.infra.repository.SeatGradeRepository;
import com.squirrel.tickting.domain.performance.infra.repository.ZoneGradeRepository;
import com.squirrel.tickting.domain.performance.type.PerformanceStatus;
import com.squirrel.tickting.domain.performance.type.ScheduleStatus;
import com.squirrel.tickting.domain.performance.type.SeatGradeName;
import com.squirrel.tickting.domain.performance.type.ZoneAssignmentStatus;
import com.squirrel.tickting.global.exception.BusinessException;
import com.squirrel.tickting.global.exception.code.CommonExceptionCode;
import com.squirrel.tickting.global.exception.code.PerformanceExceptionCode;
import jakarta.persistence.EntityManager;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@EnableConfigurationProperties(PerformanceProperties.class)
public class GradeService {

	private final SeatGradeRepository seatGradeRepository;
	private final ZoneGradeRepository zoneGradeRepository;
	private final PerformanceRepository performanceRepository;
	private final PerformanceScheduleRepository performanceScheduleRepository;
	private final EntityManager entityManager;

	/**
	 * 내 공연의 등급과 구역 설정. 취소된 공연도 지난 판매 설정을 볼 수 있게 막지 않는다.
	 * locked 는 취소되지 않은 회차 중 하나라도 판매 좌석을 만들었으면 true 다. 가격은 좌석을 만들 때 복사되므로 일부 회차만 만든 뒤 고치면 회차끼리 가격이 어긋난다. 등급 추가·수정(SLR-09·10·11)도 같은 기준을 쓴다.
	 */
	@Transactional(readOnly = true)
	public SellerGradeResponse.Overview getOverview(Long businessId, Long performanceId) {
		Performance performance = getMine(businessId, performanceId);
		return SellerGradeResponse.Overview.from(performance,
			seatGradeRepository.findByPerformanceIdOrderByPriceDescIdAsc(performanceId),
			zoneGradeRepository.findAllWithGradeByPerformanceId(performanceId),
			isLocked(performanceId));
	}

	/** 내 공연에 등급을 추가한다. 남의 공연인지 먼저 보고 404 로 끝내서 남의 공연 상태(취소·locked)를 드러내지 않는다. 전석도 다른 등급과 함께 만들 수 있다. 구역에 지정되기 전에는 예매자 화면에 보이지 않기 때문이다. */
	@Transactional
	public SellerGradeResponse.Grade add(Long businessId, Long performanceId, SellerGradeRequest.Save request) {
		Performance performance = getMine(businessId, performanceId);
		if (performance.getStatus() == PerformanceStatus.CANCELED) {
			throw new BusinessException(PerformanceExceptionCode.PERFORMANCE_CANCELED);
		}
		if (seatGradeRepository.existsByPerformanceIdAndName(performanceId, request.name())) {
			throw new BusinessException(PerformanceExceptionCode.GRADE_NAME_DUPLICATED);
		}
		if (isLocked(performanceId)) {
			throw new BusinessException(PerformanceExceptionCode.GRADE_LOCKED);
		}

		SeatGrade grade = seatGradeRepository.save(SeatGrade.builder()
			.performance(performance)
			.name(request.name())
			.price(request.price())
			.build());
		return SellerGradeResponse.Grade.from(grade);
	}

	/** 감사 로그에 고치기 전 값을 남길 때 쓴다. 내 공연인지는 호출한 쪽이 먼저 확인한다. */
	@Transactional(readOnly = true)
	public Optional<SellerGradeResponse.Grade> findGrade(Long performanceId, Long gradeId) {
		return seatGradeRepository.findByIdAndPerformanceId(gradeId, performanceId).map(SellerGradeResponse.Grade::from);
	}

	/** 전체 교체로 고친다. 파사드가 공연 락을 잡고 트랜잭션을 연 상태에서 부른다. 락을 기다리는 사이 공연이 취소되거나 좌석이 만들어졌을 수 있어서 락 밖의 판단은 믿지 않고 다시 읽는다. */
	@Transactional
	public SellerGradeResponse.Grade update(Long businessId, Long performanceId, Long gradeId,
		SellerGradeRequest.Save request) {
		Performance performance = getMine(businessId, performanceId);
		if (performance.getStatus() == PerformanceStatus.CANCELED) {
			throw new BusinessException(PerformanceExceptionCode.PERFORMANCE_CANCELED);
		}
		SeatGrade grade = seatGradeRepository.findByIdAndPerformanceId(gradeId, performanceId)
			.orElseThrow(() -> new BusinessException(PerformanceExceptionCode.GRADE_NOT_FOUND));
		if (seatGradeRepository.existsByPerformanceIdAndNameAndIdNot(performanceId, request.name(), gradeId)) {
			throw new BusinessException(PerformanceExceptionCode.GRADE_NAME_DUPLICATED);
		}
		if (mixesAllAfterRename(performanceId, grade, request.name())) {
			throw new BusinessException(PerformanceExceptionCode.GRADE_ALL_MIXED);
		}
		if (isLocked(performanceId)) {
			throw new BusinessException(PerformanceExceptionCode.GRADE_LOCKED);
		}

		grade.update(request.name(), request.price());
		return SellerGradeResponse.Grade.from(grade);
	}

	/** 같은 구역이 두 번 오면 어느 값이 맞는지 추측하지 않고 400 이다. (프론트 버그를 드러낸다) 요청 안에서만 판단해서 남의 공연에 보내도 정보가 드러나지 않는다. */
	public void validateAssignments(List<SellerGradeRequest.Item> assignments) {
		Set<Long> zoneIds = new HashSet<>();
		for (SellerGradeRequest.Item item : assignments) {
			if (!zoneIds.add(item.zoneId())) {
				throw new BusinessException(CommonExceptionCode.INVALID_INPUT);
			}
		}
		for (SellerGradeRequest.Item item : assignments) {
			boolean assigned = item.assignmentStatus() == ZoneAssignmentStatus.ASSIGNED;
			if (assigned != (item.gradeId() != null)) {
				throw new BusinessException(PerformanceExceptionCode.ZONE_ASSIGNMENT_INVALID);
			}
		}
	}

	/**
	 * 요청에 있는 구역의 상태와 등급만 바꾼다. 하나라도 틀리면 아무것도 바꾸지 않는다. (일부만 적용되면 판매자가 어느 구역이 바뀌었는지 알기 어렵다)
	 * 파사드가 validateAssignments 를 먼저 하고, 공연 락을 잡고 트랜잭션을 연 상태에서 부른다. 좌석 생성이 먼저 끝나면 수정은 locked 409 로 거절된다.
	 */
	@Transactional
	public SellerGradeResponse.Overview updateZoneGrades(Long businessId, Long performanceId,
		SellerGradeRequest.ZoneAssign request) {
		Performance performance = getMine(businessId, performanceId);
		if (performance.getStatus() == PerformanceStatus.CANCELED) {
			throw new BusinessException(PerformanceExceptionCode.PERFORMANCE_CANCELED);
		}
		List<ZoneGrade> zoneGrades = zoneGradeRepository.findAllWithGradeByPerformanceId(performanceId);
		List<SeatGrade> grades = seatGradeRepository.findByPerformanceIdOrderByPriceDescIdAsc(performanceId);
		// 구역 설정 행은 공연을 등록할 때 공연장의 구역마다 만들어서, 행이 없으면 이 공연의 공연장 구역이 아니다.

		List<SellerGradeRequest.Item> assignments = request.assignments();
		if (assignments.stream().anyMatch(item -> zoneGradeOf(zoneGrades, item.zoneId()) == null)) {
			throw new BusinessException(PerformanceExceptionCode.ZONE_NOT_FOUND_IN_VENUE);
		}
		if (assignments.stream().anyMatch(item -> item.gradeId() != null && gradeOf(grades, item.gradeId()) == null)) {
			throw new BusinessException(PerformanceExceptionCode.GRADE_NOT_IN_PERFORMANCE);
		}
		if (mixesAllAfterAssign(zoneGrades, assignments, grades)) {
			throw new BusinessException(PerformanceExceptionCode.GRADE_ALL_MIXED);
		}
		// 락을 얻은 뒤 여기서 처음 본다. 좌석 생성이 먼저 커밋됐으면 이 검사가 거른다.
		if (isLocked(performanceId)) {
			throw new BusinessException(PerformanceExceptionCode.GRADE_LOCKED);
		}

		assign(zoneGrades, assignments, grades);
		return SellerGradeResponse.Overview.from(performance, grades, zoneGrades, false);
	}

	/** 값이 바뀌는 구역만 상태·등급이 같은 것끼리 묶어 저장한다. 변경 감지에 맡기면 구역 수만큼 UPDATE 가 나간다. 값을 바꾸기 전에 영속성 컨텍스트에서 떼어 내서 같은 UPDATE 가 커밋 때 한 번 더 나가지 않게 한다. */
	private void assign(List<ZoneGrade> zoneGrades, List<SellerGradeRequest.Item> assignments, List<SeatGrade> grades) {
		List<ZoneGrade> changed = new ArrayList<>();
		for (SellerGradeRequest.Item item : assignments) {
			ZoneGrade zoneGrade = zoneGradeOf(zoneGrades, item.zoneId());
			SeatGrade grade = item.gradeId() == null ? null : gradeOf(grades, item.gradeId());
			if (zoneGrade.getAssignmentStatus() != item.assignmentStatus()
				|| !Objects.equals(zoneGrade.getGrade(), grade)) {
				entityManager.detach(zoneGrade);
				zoneGrade.assign(item.assignmentStatus(), grade);
				changed.add(zoneGrade);
			}
		}
		changed.stream()
			.map(zoneGrade -> new Target(zoneGrade.getAssignmentStatus(), zoneGrade.getGrade()))
			.distinct()
			.forEach(target -> zoneGradeRepository.assignAll(changed.stream()
					.filter(zoneGrade -> target.equals(new Target(zoneGrade.getAssignmentStatus(), zoneGrade.getGrade())))
					.map(ZoneGrade::getId)
					.toList(),
				target.status(), target.grade()));
	}

	private record Target(ZoneAssignmentStatus status, SeatGrade grade) {
	}

	/** 요청을 적용한 뒤의 최종 상태에서 전석과 다른 등급이 함께 구역에 지정되는가. 구역 하나씩 보면 R·S 구역을 한 요청에서 모두 전석으로 바꾸는 것도 중간에 막힌다. */
	private boolean mixesAllAfterAssign(List<ZoneGrade> zoneGrades, List<SellerGradeRequest.Item> assignments,
		List<SeatGrade> grades) {
		Set<SeatGradeName> names = new HashSet<>();
		for (ZoneGrade zoneGrade : zoneGrades) {
			SellerGradeRequest.Item item = assignments.stream()
				.filter(candidate -> candidate.zoneId().equals(zoneGrade.getZoneId()))
				.findFirst().orElse(null);
			if (item == null) {
				if (zoneGrade.getAssignmentStatus() == ZoneAssignmentStatus.ASSIGNED) {
					names.add(zoneGrade.getGrade().getName());
				}
			} else if (item.assignmentStatus() == ZoneAssignmentStatus.ASSIGNED) {
				names.add(gradeOf(grades, item.gradeId()).getName());
			}
		}
		return SeatGradeName.mixesAll(names);
	}

	/** 구역은 많아야 수십 개라 목록을 훑는다. 없으면 null 이다. */
	private static ZoneGrade zoneGradeOf(List<ZoneGrade> zoneGrades, Long zoneId) {
		return zoneGrades.stream()
			.filter(zoneGrade -> zoneGrade.getZoneId().equals(zoneId))
			.findFirst().orElse(null);
	}

	private static SeatGrade gradeOf(List<SeatGrade> grades, Long gradeId) {
		return grades.stream()
			.filter(grade -> grade.getId().equals(gradeId))
			.findFirst().orElse(null);
	}

	/** 공연장의 모든 구역마다 UNSET 으로 만든다. 빠짐없이 한 번씩 만들어야 공개(SLR-04)가 "UNSET 구역이 남았는지"만 보고 판단할 수 있다. */
	@Transactional
	public void initializeZones(Performance performance, List<Long> zoneIds) {
		zoneGradeRepository.insertUnset(performance.getId(), zoneIds.toArray(Long[]::new));
	}

	/** 새 공연장의 모든 구역 기준으로 UNSET 으로 다시 만든다. 등급은 그대로 둔다. 새 구역을 빠뜨리면 공개 검사가 "UNSET 없음"으로 잘못 읽는다. */
	@Transactional
	public void resetZones(Performance performance, List<Long> zoneIds) {
		zoneGradeRepository.deleteByPerformanceId(performance.getId());
		initializeZones(performance, zoneIds);
	}

	/** 남의 공연은 없는 공연과 같은 404 다. */
	private Performance getMine(Long businessId, Long performanceId) {
		return performanceRepository.findByIdAndBusinessId(performanceId, businessId)
			.orElseThrow(() -> new BusinessException(PerformanceExceptionCode.PERFORMANCE_NOT_FOUND));
	}

	/** 이 등급을 newName 으로 바꾸면 전석과 다른 등급이 함께 구역에 지정되는가. 어느 구역에도 지정되지 않은 등급은 예매자 화면이 달라지지 않아 보지 않는다. */
	private boolean mixesAllAfterRename(Long performanceId, SeatGrade grade, SeatGradeName newName) {
		if (grade.getName() == newName) {
			return false;
		}
		List<SeatGrade> assigned = zoneGradeRepository.findAssignedGrades(performanceId);
		if (assigned.stream().noneMatch(assignedGrade -> assignedGrade.getId().equals(grade.getId()))) {
			return false;
		}
		return SeatGradeName.mixesAll(assigned.stream()
			.map(assignedGrade -> assignedGrade.getId().equals(grade.getId()) ? newName : assignedGrade.getName())
			.toList());
	}

	/** 조회의 locked 와 추가·수정의 409 가 같은 기준을 쓰게 한 곳에 둔다. */
	private boolean isLocked(Long performanceId) {
		return performanceScheduleRepository.existsSeatsGenerated(performanceId, ScheduleStatus.CANCELED);
	}
}
