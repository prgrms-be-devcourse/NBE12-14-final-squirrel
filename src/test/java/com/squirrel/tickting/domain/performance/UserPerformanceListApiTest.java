package com.squirrel.tickting.domain.performance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.squirrel.tickting.support.IntegrationTestSupport;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;

/**
 * 공연 목록. 공연장·공연·회차·좌석을 SQL 로 직접 넣고 확인한다. (판매자 공연 등록 API 는 다른 파트 작업이라 기대지 않는다)
 * 시각은 DB 의 NOW() 가 아니라 자바에서 만든 값을 넣는다. 컨테이너 DB 와 애플리케이션의 시간대가 달라도 어긋나지 않게 하려는 것이다.
 * MockMvc 는 테스트와 같은 스레드에서 돌아서, 요청도 이 테스트의 트랜잭션 안에서 실행되고 넣은 데이터를 읽는다.
 */
@Transactional
class UserPerformanceListApiTest extends IntegrationTestSupport {

	private static final String URL = "/api/v1/performances";

	private final LocalDateTime now = LocalDateTime.now().withNano(0);
	private Long venueId;
	private Long cancelPolicyId;
	private long venueSeatSequence;

	/**
	 * 테스트 DB 에는 로컬 시드 공연이 들어 있다. 그래서 지우지 않고,
	 * 이 테스트의 트랜잭션 안에서만 시드 공연을 목록에서 숨긴다(DRAFT). 테스트가 끝나면 넣은 데이터와 함께 되돌려진다.
	 */
	@BeforeEach
	void setUpPerformanceTables() {
		jdbc.update("UPDATE performance SET status = 'DRAFT'");
		cancelPolicyId = jdbc.queryForObject(
			"SELECT id FROM cancel_policy WHERE business_id IS NULL ORDER BY id LIMIT 1", Long.class);
		venueId = saveVenue("가상 아레나", "서울");
	}

	// ---- 데이터 만들기 ----

	private Long saveVenue(String name, String region) {
		return jdbc.queryForObject("""
			INSERT INTO venue (name, address, region, total_seats, status, created_at, updated_at)
			VALUES (?, '주소', ?, 100, 'ACTIVE', ?, ?) RETURNING id
			""", Long.class, name, region, now, now);
	}

	/** 판매 오픈은 어제, 판매 종료는 30일 뒤인 공연. */
	private Long savePerformance(String title, String genre, String status) {
		return savePerformance(title, genre, status, now.minusDays(1), now);
	}

	private Long savePerformance(String title, String genre, String status, LocalDateTime saleOpenAt,
		LocalDateTime createdAt) {
		return jdbc.queryForObject("""
			INSERT INTO performance (business_id, venue_id, created_by, cancel_policy_id, title, genre, age_limit,
			                         running_time, poster_url, status, sale_open_at, sale_close_at, max_per_person,
			                         receive_type, booking_fee, created_at, updated_at)
			VALUES (1, ?, 1, ?, ?, ?, 12, 120, 'https://cdn.example.com/p.png', ?, ?, ?, 4, 'ONSITE', 2000, ?, ?)
			RETURNING id
			""", Long.class, venueId, cancelPolicyId, title, genre, status, saleOpenAt, now.plusDays(30),
			createdAt, createdAt);
	}

	private Long saveSchedule(Long performanceId, LocalDateTime startAt, String status) {
		return jdbc.queryForObject("""
			INSERT INTO performance_schedule (performance_id, start_at, status, created_at, updated_at)
			VALUES (?, ?, ?, ?, ?) RETURNING id
			""", Long.class, performanceId, startAt, status, now, now);
	}

	/** 한 회차 안에서 같은 공연장 좌석이 두 번 나올 수 없어서(UNIQUE) 좌석 번호를 매번 바꾼다. */
	private void saveSeat(Long scheduleId, String status) {
		jdbc.update("""
			INSERT INTO schedule_seat (schedule_id, venue_seat_id, zone_id, status, version, updated_at)
			VALUES (?, ?, 1, ?, 0, ?)
			""", scheduleId, ++venueSeatSequence, status, now);
	}

	/** 판매 중인 공연: 회차 하나와 판매 가능 좌석 하나. */
	private Long saveOnSale(String title, String genre, LocalDateTime startAt) {
		Long id = savePerformance(title, genre, "PUBLISHED");
		saveSeat(saveSchedule(id, startAt, "ON_SALE"), "AVAILABLE");
		return id;
	}

	private List<String> titles(MvcResult result) throws Exception {
		return JsonPath.read(result.getResponse().getContentAsString(), "$.data.content[*].title");
	}

	private MvcResult getList(String query) throws Exception {
		return mockMvc.perform(get(URL + query)).andExpect(status().isOk()).andReturn();
	}

	// ---- 테스트 ----

	@Test
	@DisplayName("작성 중(DRAFT)·취소(CANCELED) 공연은 목록에 보이지 않는다")
	void onlyPublished() throws Exception {
		saveOnSale("공개 공연", "CONCERT", now.plusDays(3));
		savePerformance("작성 중 공연", "CONCERT", "DRAFT");
		savePerformance("취소된 공연", "CONCERT", "CANCELED");

		assertThat(titles(getList(""))).containsExactly("공개 공연");
	}

	/** 응답 목록에서 제목이 같은 항목의 한 필드를 꺼낸다. */
	private String field(String body, String title, String field) {
		List<Object> values = JsonPath.read(body, "$.data.content[?(@.title=='" + title + "')]." + field);
		return String.valueOf(values.get(0));
	}

	@Test
	@DisplayName("목록은 취소된 회차를 뺀 첫·마지막 회차 일시와 판매 상태를 계산하고, 장르·지역으로 거를 수 있다")
	void summaryAndFilters() throws Exception {
		LocalDateTime first = now.plusDays(3);
		LocalDateTime last = now.plusDays(5);
		Long onSale = savePerformance("판매 중 콘서트", "CONCERT", "PUBLISHED");
		saveSeat(saveSchedule(onSale, first, "ON_SALE"), "AVAILABLE");
		saveSchedule(onSale, last, "ON_SALE");
		// 취소된 회차는 공연 일시에서 빠지고, 거기 남은 좌석은 판매 가능으로 세지 않는다
		saveSeat(saveSchedule(onSale, now.plusDays(10), "CANCELED"), "AVAILABLE");
		Long soldOut = savePerformance("매진 뮤지컬", "MUSICAL", "PUBLISHED");
		saveSeat(saveSchedule(soldOut, now.plusDays(4), "ON_SALE"), "HELD");
		Long seoulVenueId = venueId;
		venueId = saveVenue("부산 홀", "부산");
		Long busan = savePerformance("부산 콘서트", "CONCERT", "PUBLISHED");
		saveSeat(saveSchedule(busan, now.plusDays(2), "ON_SALE"), "AVAILABLE");
		venueId = seoulVenueId;

		String body = getList("").getResponse().getContentAsString();
		assertThat(titles(getList(""))).containsExactly("부산 콘서트", "매진 뮤지컬", "판매 중 콘서트");
		assertThat(field(body, "판매 중 콘서트", "saleStatus")).isEqualTo("ON_SALE");
		assertThat(LocalDateTime.parse(field(body, "판매 중 콘서트", "firstStartAt"))).isEqualTo(first);
		assertThat(LocalDateTime.parse(field(body, "판매 중 콘서트", "lastStartAt"))).isEqualTo(last);
		assertThat(field(body, "판매 중 콘서트", "venueName")).isEqualTo("가상 아레나");
		assertThat(field(body, "매진 뮤지컬", "saleStatus")).isEqualTo("SOLD_OUT");

		assertThat(titles(getList("?genre=MUSICAL"))).containsExactly("매진 뮤지컬");
		assertThat(titles(getList("?region=부산"))).containsExactly("부산 콘서트");
		assertThat(titles(getList("?genre=CONCERT&region=서울"))).containsExactly("판매 중 콘서트");
	}

	/**
	 * 판매 상태 필터는 SaleStatus.of 와 같은 규칙을 쿼리에 한 번 더 쓴 것이다. 둘이 어긋나면 "판매 중" 목록에 일시 중지·매진 공연이 섞인다.
	 * 그래서 상태마다 공연을 하나씩 만들고, 거르지 않은 목록이 계산한 상태와 필터 결과가 정확히 같은지 본다.
	 */
	@Test
	@DisplayName("판매 상태 필터 결과는 목록이 계산한 판매 상태와 정확히 같다")
	void saleStatusFilterMatchesComputedStatus() throws Exception {
		saveOnSale("판매 중", "CONCERT", now.plusDays(3));

		Long soldOut = savePerformance("매진", "CONCERT", "PUBLISHED");
		saveSeat(saveSchedule(soldOut, now.plusDays(3), "ON_SALE"), "SOLD");

		Long upcoming = savePerformance("오픈 예정", "CONCERT", "PUBLISHED", now.plusDays(2), now);
		saveSchedule(upcoming, now.plusDays(5), "ON_SALE");
		Long upcomingLater = savePerformance("늦게 열림", "CONCERT", "PUBLISHED", now.plusDays(4), now);
		saveSchedule(upcomingLater, now.plusDays(6), "ON_SALE");

		// 판매 오픈 전이어도 남은 회차가 모두 중지면 일시 중지다
		Long pausedBeforeOpen = savePerformance("오픈 전 중지", "CONCERT", "PUBLISHED", now.plusDays(2), now);
		saveSchedule(pausedBeforeOpen, now.plusDays(5), "PAUSED");
		Long paused = savePerformance("일시 중지", "CONCERT", "PUBLISHED");
		saveSeat(saveSchedule(paused, now.plusDays(3), "PAUSED"), "AVAILABLE");
		Long postponed = savePerformance("일정 미정", "CONCERT", "PUBLISHED");
		saveSeat(saveSchedule(postponed, now.minusDays(1), "POSTPONED"), "AVAILABLE");

		// 판매 종료 시각이 지남, 마지막 회차가 시작됨, 회차가 모두 취소됨
		Long closed = savePerformance("판매 마감", "CONCERT", "PUBLISHED");
		saveSeat(saveSchedule(closed, now.plusDays(3), "ON_SALE"), "AVAILABLE");
		jdbc.update("UPDATE performance SET sale_close_at = ? WHERE id = ?", now.minusHours(1), closed);
		Long started = savePerformance("공연 시작됨", "CONCERT", "PUBLISHED");
		saveSeat(saveSchedule(started, now.minusHours(1), "ON_SALE"), "AVAILABLE");
		Long canceled = savePerformance("회차 취소", "CONCERT", "PUBLISHED");
		saveSeat(saveSchedule(canceled, now.plusDays(3), "CANCELED"), "AVAILABLE");

		String all = getList("").getResponse().getContentAsString();
		List<String> computedOnSale = JsonPath.read(all, "$.data.content[?(@.saleStatus=='ON_SALE')].title");
		List<String> computedUpcoming = JsonPath.read(all, "$.data.content[?(@.saleStatus=='UPCOMING')].title");

		assertThat(titles(getList("?saleStatus=ON_SALE"))).containsExactlyInAnyOrderElementsOf(computedOnSale)
			.containsExactly("판매 중");
		assertThat(titles(getList("?saleStatus=UPCOMING&sort=SALE_OPEN")))
			.containsExactlyInAnyOrderElementsOf(computedUpcoming)
			.containsExactly("오픈 예정", "늦게 열림");
		// 개수 쿼리에도 같은 조건이 걸려야 페이지 수가 맞는다
		Integer total = JsonPath.read(getList("?saleStatus=UPCOMING").getResponse().getContentAsString(),
			"$.data.totalElements");
		assertThat(total).isEqualTo(2);
	}
}
