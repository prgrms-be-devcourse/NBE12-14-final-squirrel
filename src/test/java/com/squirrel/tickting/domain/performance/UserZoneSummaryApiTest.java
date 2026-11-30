package com.squirrel.tickting.domain.performance;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.squirrel.tickting.support.IntegrationTestSupport;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.annotation.Transactional;

/**
 * 구역 요약(PFM-03), 구역 좌석 상세(PFM-04), 여러 구역 좌석(PFM-05). 공연장·구역·좌석·공연·등급·회차·판매 좌석을 SQL 로 직접 넣고 확인한다.
 * (공연장 생성·판매 좌석 생성 API 는 다른 파트 작업이라 기대지 않는다)
 * 테스트 트랜잭션 안에서 넣고 끝나면 되돌려서 시드 데이터는 그대로 남는다.
 */
@Transactional
class UserZoneSummaryApiTest extends IntegrationTestSupport {

	private static final String URL = "/api/v1/schedules/%d/zones";
	private static final String SEATS_URL = "/api/v1/schedules/%d/zones/%d/seats";
	private static final String ZONES_SEATS_URL = "/api/v1/schedules/%d/zones/seats?zoneIds=%s";

	private final LocalDateTime now = LocalDateTime.now().withNano(0);
	private Long venueId;
	private Long cancelPolicyId;

	@BeforeEach
	void setUpData() {
		cancelPolicyId = jdbc.queryForObject(
			"SELECT id FROM cancel_policy WHERE business_id IS NULL ORDER BY id LIMIT 1", Long.class);
		venueId = saveVenue("sample-arena");
	}

	// ---- 데이터 만들기 ----

	private Long saveVenue(String layoutKey) {
		return jdbc.queryForObject("""
			INSERT INTO venue (name, address, region, total_seats, status, layout_key, created_at, updated_at)
			VALUES ('가상 아레나', '서울 가상구 1', '서울', 100, 'ACTIVE', ?, ?, ?) RETURNING id
			""", Long.class, layoutKey, now, now);
	}

	private Long saveZone(String name, String floor, int sortOrder) {
		return jdbc.queryForObject("""
			INSERT INTO venue_zone (venue_id, name, floor, sort_order) VALUES (?, ?, ?, ?) RETURNING id
			""", Long.class, venueId, name, floor, sortOrder);
	}

	private Long savePerformance(String status) {
		return jdbc.queryForObject("""
			INSERT INTO performance (business_id, venue_id, created_by, cancel_policy_id, title, genre, age_limit,
			                         running_time, poster_url, status, sale_open_at, sale_close_at, max_per_person,
			                         receive_type, booking_fee, created_at, updated_at)
			VALUES (1, ?, 1, ?, '가상 콘서트', 'CONCERT', 12, 150, 'https://cdn.example.com/p.png', ?, ?, ?, 4,
			        'ONSITE', 2000, ?, ?)
			RETURNING id
			""", Long.class, venueId, cancelPolicyId, status, now.minusDays(1), now.plusDays(30), now, now);
	}

	/** 판매 좌석을 이미 만든 회차. */
	private Long saveSchedule(Long performanceId, String status) {
		return jdbc.queryForObject("""
			INSERT INTO performance_schedule (performance_id, start_at, status, seats_generated_at, created_at, updated_at)
			VALUES (?, ?, ?, ?, ?, ?) RETURNING id
			""", Long.class, performanceId, now.plusDays(7), status, now, now, now);
	}

	// ---- 테스트 ----

	@Test
	@DisplayName("작성 중·취소된 공연의 회차, 취소된 회차, 없는 회차는 모두 404 PERFORMANCE200 이다")
	void invisibleSchedule() throws Exception {
		Long draft = saveSchedule(savePerformance("DRAFT"), "ON_SALE");
		Long canceledPerformance = saveSchedule(savePerformance("CANCELED"), "CANCELED");
		Long canceledSchedule = saveSchedule(savePerformance("PUBLISHED"), "CANCELED");
		Long missing = jdbc.queryForObject("SELECT COALESCE(MAX(id), 0) + 1000 FROM performance_schedule", Long.class);

		for (Long scheduleId : List.of(draft, canceledPerformance, canceledSchedule, missing)) {
			mockMvc.perform(get(URL.formatted(scheduleId)))
				.andExpect(status().isNotFound())
				.andExpect(jsonPath("$.code").value("PERFORMANCE200"));
		}
	}

	// ---- 구역 좌석 상세 (PFM-04) ----

	@Test
	@DisplayName("구역 좌석은 표시 순서대로 열·번호·상태가 나오고, 다른 공연장의 구역 번호로는 404 PERFORMANCE201 이다")
	void zoneSeatsAreOrderedAndOtherVenueZoneIsHidden() throws Exception {
		Long zone = saveZone("F2구역", "1층", 1);
		Long otherVenue = saveVenue("other-arena");
		Long otherZone = jdbc.queryForObject("""
			INSERT INTO venue_zone (venue_id, name, floor, sort_order) VALUES (?, '다른 공연장 구역', NULL, 1) RETURNING id
			""", Long.class, otherVenue);
		Long scheduleId = saveSchedule(savePerformance("PUBLISHED"), "ON_SALE");
		// 표시 순서(sort_order)와 넣은 순서가 다르게 넣어서 정렬을 확인한다
		saveScheduleSeat(scheduleId, zone, "1열", "2", 2, "HELD");
		saveScheduleSeat(scheduleId, zone, "1열", "1", 1, "AVAILABLE");

		mockMvc.perform(get(SEATS_URL.formatted(scheduleId, zone)))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.data.zoneId").value(zone.intValue()))
			.andExpect(jsonPath("$.data.name").value("F2구역"))
			.andExpect(jsonPath("$.data.seats.length()").value(2))
			.andExpect(jsonPath("$.data.seats[0].row").value("1열"))
			.andExpect(jsonPath("$.data.seats[0].number").value("1"))
			.andExpect(jsonPath("$.data.seats[0].sortOrder").value(1))
			.andExpect(jsonPath("$.data.seats[0].status").value("AVAILABLE"))
			.andExpect(jsonPath("$.data.seats[1].number").value("2"))
			.andExpect(jsonPath("$.data.seats[1].status").value("HELD"));

		mockMvc.perform(get(SEATS_URL.formatted(scheduleId, otherZone)))
			.andExpect(status().isNotFound())
			.andExpect(jsonPath("$.code").value("PERFORMANCE201"));
	}

	// ---- 여러 구역 좌석 (PFM-05) ----

	@Test
	@DisplayName("여러 구역 좌석은 보낸 구역 순서대로 구역마다 제 좌석만 나오고, 같은 번호는 한 번만, 다른 공연장의 구역이 섞이면 404 PERFORMANCE201 이다")
	void zonesSeatsAreGroupedByZoneInRequestOrder() throws Exception {
		Long front = saveZone("F1구역", "1층", 1);
		Long back = saveZone("F2구역", "1층", 2);
		Long otherVenue = saveVenue("other-arena");
		Long otherZone = jdbc.queryForObject("""
			INSERT INTO venue_zone (venue_id, name, floor, sort_order) VALUES (?, '다른 공연장 구역', NULL, 1) RETURNING id
			""", Long.class, otherVenue);
		Long scheduleId = saveSchedule(savePerformance("PUBLISHED"), "ON_SALE");
		saveScheduleSeat(scheduleId, front, "1열", "2", 2, "SOLD");
		saveScheduleSeat(scheduleId, front, "1열", "1", 1, "AVAILABLE");
		saveScheduleSeat(scheduleId, back, "1열", "1", 1, "HELD");

		// 뒤 구역을 먼저 보내고 앞 구역을 두 번 보낸다
		mockMvc.perform(get(ZONES_SEATS_URL.formatted(scheduleId, back + "," + front + "," + front)))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.data.length()").value(2))
			.andExpect(jsonPath("$.data[0].zoneId").value(back.intValue()))
			.andExpect(jsonPath("$.data[0].seats.length()").value(1))
			.andExpect(jsonPath("$.data[0].seats[0].status").value("HELD"))
			.andExpect(jsonPath("$.data[1].zoneId").value(front.intValue()))
			.andExpect(jsonPath("$.data[1].name").value("F1구역"))
			.andExpect(jsonPath("$.data[1].seats.length()").value(2))
			.andExpect(jsonPath("$.data[1].seats[0].number").value("1"))
			.andExpect(jsonPath("$.data[1].seats[1].status").value("SOLD"));

		mockMvc.perform(get(ZONES_SEATS_URL.formatted(scheduleId, front + "," + otherZone)))
			.andExpect(status().isNotFound())
			.andExpect(jsonPath("$.code").value("PERFORMANCE201"));
	}

	/** 공연장 좌석 하나와 그 판매 좌석을 넣는다. (등급·가격은 이 조회와 상관없어서 비운다) */
	private void saveScheduleSeat(Long scheduleId, Long zoneId, String row, String number, int sortOrder, String status) {
		Long venueSeatId = jdbc.queryForObject("""
			INSERT INTO venue_seat (venue_id, zone_id, row_label, seat_number, sort_order) VALUES (?, ?, ?, ?, ?) RETURNING id
			""", Long.class, venueId, zoneId, row, number, sortOrder);
		jdbc.update("""
			INSERT INTO schedule_seat (schedule_id, venue_seat_id, zone_id, status, version, updated_at)
			VALUES (?, ?, ?, ?, 0, ?)
			""", scheduleId, venueSeatId, zoneId, status, now);
	}

	@Test
	@DisplayName("작성 중 공연의 회차와 취소된 회차의 구역 좌석은 404 PERFORMANCE200 이다")
	void zoneSeatsOfInvisibleSchedule() throws Exception {
		Long zone = saveZone("F2구역", "1층", 1);
		Long draft = saveSchedule(savePerformance("DRAFT"), "ON_SALE");
		Long canceled = saveSchedule(savePerformance("PUBLISHED"), "CANCELED");

		for (Long scheduleId : List.of(draft, canceled)) {
			mockMvc.perform(get(SEATS_URL.formatted(scheduleId, zone)))
				.andExpect(status().isNotFound())
				.andExpect(jsonPath("$.code").value("PERFORMANCE200"));
		}
	}
}
