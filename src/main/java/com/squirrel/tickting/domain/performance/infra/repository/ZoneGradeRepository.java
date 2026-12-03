package com.squirrel.tickting.domain.performance.infra.repository;

import com.squirrel.tickting.domain.performance.infra.entity.SeatGrade;
import com.squirrel.tickting.domain.performance.infra.entity.ZoneGrade;
import com.squirrel.tickting.domain.performance.type.ZoneAssignmentStatus;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ZoneGradeRepository extends JpaRepository<ZoneGrade, Long> {

	/**
	 * 공연의 구역 설정 전체를 등급과 함께 읽는다. 등급이 없는 구역(UNSET, INTENTIONALLY_UNSOLD)도 나오도록 LEFT JOIN 이다.
	 * 정렬은 공연장 구역의 순서(sort_order)가 필요해서 여기서 하지 않고 공연장 정보와 합치는 쪽이 한다.
	 */
	@Query("SELECT z FROM ZoneGrade z LEFT JOIN FETCH z.grade WHERE z.performance.id = :performanceId")
	List<ZoneGrade> findAllWithGradeByPerformanceId(@Param("performanceId") Long performanceId);

	/**
	 * 구역마다 UNSET 설정 행을 한 문장으로 만든다. ID 가 IDENTITY 라 saveAll 은 구역 수만큼(수십 번) INSERT 를 보낸다.
	 * 영속성 컨텍스트에는 올라가지 않는다.
	 */
	@Modifying(flushAutomatically = true)
	@Query(value = """
		INSERT INTO zone_grade (performance_id, zone_id, assignment_status)
		SELECT :performanceId, zone_id, 'UNSET' FROM unnest(:zoneIds) AS zone_id
		""", nativeQuery = true)
	void insertUnset(@Param("performanceId") Long performanceId, @Param("zoneIds") Long[] zoneIds);

	/** 같은 상태·등급으로 바뀌는 구역 설정을 한 문장으로 고친다. 영속성 컨텍스트의 엔티티는 바뀌지 않으므로 호출한 쪽이 맞춘다. */
	@Modifying(flushAutomatically = true)
	@Query("UPDATE ZoneGrade z SET z.assignmentStatus = :status, z.grade = :grade WHERE z.id IN :ids")
	void assignAll(@Param("ids") List<Long> ids, @Param("status") ZoneAssignmentStatus status,
		@Param("grade") SeatGrade grade);

	/**
	 * 공연의 구역 설정을 모두 지운다. 작성 중 공연의 공연장을 바꿀 때 새 공연장 구역 기준으로 다시 만들려고 쓴다. (등급은 지우지 않는다)
	 * 영속성 컨텍스트는 비우지 않는다. 같은 트랜잭션에서 읽어 바꾼 공연 엔티티가 저장되지 않고 사라지기 때문이다.
	 */
	@Modifying(flushAutomatically = true)
	@Query("DELETE FROM ZoneGrade z WHERE z.performance.id = :performanceId")
	void deleteByPerformanceId(@Param("performanceId") Long performanceId);

	/** 구역에 지정(ASSIGNED)된 등급. 전석과 다른 등급이 함께 지정되는지 보는 데 쓴다. (여러 구역에 붙은 등급도 한 번) */
	@Query("""
		SELECT DISTINCT zg.grade
		FROM ZoneGrade zg
		WHERE zg.performance.id = :performanceId
		  AND zg.assignmentStatus = com.squirrel.tickting.domain.performance.type.ZoneAssignmentStatus.ASSIGNED
		""")
	List<SeatGrade> findAssignedGrades(@Param("performanceId") Long performanceId);
}
