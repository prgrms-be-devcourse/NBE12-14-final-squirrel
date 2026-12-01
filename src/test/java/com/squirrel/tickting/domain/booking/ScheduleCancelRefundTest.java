package com.squirrel.tickting.domain.booking;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.squirrel.tickting.domain.booking.facade.BookingCancelFacade;
import com.squirrel.tickting.domain.booking.facade.BookingCancelFacade.ScheduleRefundRun;
import com.squirrel.tickting.domain.booking.scheduler.ScheduleCancelScheduler;
import com.squirrel.tickting.domain.payment.facade.PaymentReconcileFacade;
import com.squirrel.tickting.domain.payment.facade.RefundRetryFacade;
import com.squirrel.tickting.domain.payment.gateway.MockPaymentGateway;
import com.squirrel.tickting.domain.payment.gateway.MockPaymentGateway.CancelCall;
import com.squirrel.tickting.domain.payment.scheduler.RefundRetryScheduler;
import com.squirrel.tickting.domain.payment.service.RefundService;
import com.squirrel.tickting.domain.payment.type.RefundStatus;
import com.squirrel.tickting.global.security.AccountType;
import com.squirrel.tickting.global.security.CustomUserDetails;
import jakarta.servlet.http.Cookie;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;

/**
 * 회차·공연 취소 일괄 환불. (doc/part5-operations-area.md 5-2 ④) 예매는 실제 점유·결제 API 로 결제 완료까지 만들고, 판매자의 취소도
 * API 로 부른다. 주기 작업은 테스트에서 꺼 두고 스케줄러 객체를 직접 만들어 한 번씩 부른다. 토스 대신 Mock 게이트웨이를 쓴다.
 * 좌석 154,000원, 예매 수수료 장당 2,000원.
 */
class ScheduleCancelRefundTest extends BookingTestSupport {

	private static final int SEAT_PAID = 154000 + 2000;
	private static final String REASON = "출연자 사정";

	@Autowired
	MockPaymentGateway gateway;

	@Autowired
	BookingCancelFacade bookingCancelFacade;

	@Autowired
	RefundRetryFacade refundRetryFacade;

	@Autowired
	PaymentReconcileFacade paymentReconcileFacade;

	@Autowired
	RefundService refundService;

	@BeforeEach
	void resetPayments() {
		jdbc.execute("TRUNCATE TABLE payment, refund, schedule_postponement RESTART IDENTITY");
		gateway.reset();
	}

	@AfterEach
	void cleanUpPayments() {
		jdbc.execute("TRUNCATE TABLE payment, refund, schedule_postponement RESTART IDENTITY");
	}

	// ---------------------------------------------------------------- 정상 흐름

	@Test
	@DisplayName("회차 취소 API 뒤에 스케줄러가 돌면 환불이 완료되고 예매·결제는 취소, 좌석은 해제되고 회차에 완료 표시가 찍힌다")
	void refundsAfterScheduleCancel() throws Exception {
		Show canceled = show(4);
		Show onSale = show(2);
		Long first = pay(signup("first"), canceled, 0, 2, "pay_first");
		Long second = pay(signup("second"), canceled, 2, 1, "pay_second");
		Long untouched = pay(signup("other"), onSale, 0, 1, "pay_other");

		sellerPost("/api/v1/seller/schedules/" + canceled.scheduleId() + "/cancel");
		// 취소 요청은 환불을 만들지 않고, 예매는 환불에 성공할 때까지 결제 완료다
		assertThat(count("refund")).isZero();
		runCancelScheduler();
		assertThat(jdbc.queryForList("SELECT status FROM refund", String.class)).containsExactly("REQUESTED", "REQUESTED");
		assertThat(bookingStatus(first)).isEqualTo("PAID");
		assertThat(completedAt(canceled)).isNull();
		runRefundScheduler();
		runCancelScheduler();

		assertRefunded(first, 2);
		assertRefunded(second, 1);
		assertThat(gateway.cancelCalls()).containsExactlyInAnyOrder(
			new CancelCall("pay_first", 2 * SEAT_PAID, idempotencyKey(first)),
			new CancelCall("pay_second", SEAT_PAID, idempotencyKey(second)));
		canceled.seatIds().forEach(seatId -> assertThat(seatStatus(seatId)).isEqualTo("AVAILABLE"));
		assertThat(completedAt(canceled)).isNotNull();
		// 취소하지 않은 회차는 건드리지 않는다
		assertThat(bookingStatus(untouched)).isEqualTo("PAID");
		assertThat(seatStatus(onSale.seatIds().get(0))).isEqualTo("SOLD");
		assertThat(count("refund")).isEqualTo(2);
		assertThat(completedAt(onSale)).isNull();
	}

	@Test
	@DisplayName("공연 취소 API 뒤에 스케줄러가 돌면 취소된 모든 회차의 예매가 환불·취소되고 회차마다 완료 표시가 찍힌다")
	void refundsAfterPerformanceCancel() throws Exception {
		Show show = show(2);
		Long secondScheduleId = jdbc.queryForObject("""
			INSERT INTO performance_schedule (performance_id, start_at, status, created_at, updated_at)
			VALUES (?, ?, 'ON_SALE', ?, ?) RETURNING id
			""", Long.class, show.performanceId(), now.plusDays(11), now, now);
		Long gradeId = jdbc.queryForObject("SELECT id FROM seat_grade WHERE performance_id = ?", Long.class,
			show.performanceId());
		Show second = new Show(show.performanceId(), secondScheduleId,
			List.of(saveSeat(secondScheduleId, venueSeatIds.get(0), gradeId, "AVAILABLE")));
		Long first = pay(signup("first"), show, 0, 2, "pay_first");
		Long other = pay(signup("second"), second, 0, 1, "pay_second");

		sellerPost("/api/v1/seller/performances/" + show.performanceId() + "/cancel");
		runCancelScheduler();
		runRefundScheduler();
		runCancelScheduler();

		assertRefunded(first, 2);
		assertRefunded(other, 1);
		assertThat(seatStatus(second.seatIds().get(0))).isEqualTo("AVAILABLE");
		assertThat(completedAt(show)).isNotNull();
		assertThat(completedAt(second)).isNotNull();
	}

	@Test
	@DisplayName("일부 취소한 예매는 남은 좌석 몫만 환불하고, 앞선 취소에서 뗀 수수료는 돌려주지 않는다")
	void refundsOnlyRemainingSeats() throws Exception {
		Show show = show(3);
		User user = signup("first");
		Long bookingId = pay(user, show, 0, 3, "pay_partial");
		// 3일 전이면 수수료 10%
		jdbc.update("UPDATE performance_schedule SET start_at = ? WHERE id = ?",
			LocalDate.now().plusDays(3).atTime(19, 0), show.scheduleId());
		Long canceledSeat = jdbc.queryForObject("SELECT min(id) FROM booking_seat WHERE booking_id = ?", Long.class,
			bookingId);
		mockMvc.perform(post("/api/v1/bookings/" + bookingId + "/cancel")
				.cookie(user.session())
				.contentType(MediaType.APPLICATION_JSON)
				.content(objectMapper.writeValueAsString(Map.of("bookingSeatIds", List.of(canceledSeat)))))
			.andExpect(status().isOk());

		sellerPost("/api/v1/seller/schedules/" + show.scheduleId() + "/cancel");
		runCancelScheduler();
		runRefundScheduler();
		runCancelScheduler();

		assertThat(jdbc.queryForMap("""
			SELECT amount, status, reason_detail FROM refund
			 WHERE booking_id = ? AND reason_type = 'PERFORMANCE_CANCEL'
			""", bookingId))
			.containsEntry("amount", 2 * SEAT_PAID)
			.containsEntry("status", "DONE")
			.containsEntry("reason_detail", REASON);
		assertThat(jdbc.queryForObject("""
			SELECT (SELECT SUM(amount) FROM payment) - (SELECT SUM(amount) FROM refund)
			""", Integer.class)).isEqualTo(15400);
		assertThat(bookingStatus(bookingId)).isEqualTo("CANCELED");
		assertThat(jdbc.queryForList("SELECT cancel_fee FROM booking_seat WHERE booking_id = ? ORDER BY id",
			Integer.class, bookingId)).containsExactly(15400, 0, 0);
	}

	@Test
	@DisplayName("완료 표시가 찍힌 회차는 다시 보지 않는다")
	void skipsCompletedSchedule() throws Exception {
		Show show = show(1);
		Long bookingId = pay(signup("first"), show, 0, 1, "pay_first");
		sellerPost("/api/v1/seller/schedules/" + show.scheduleId() + "/cancel");
		runCancelScheduler();
		runRefundScheduler();
		runCancelScheduler();
		LocalDateTime completedAt = completedAt(show);
		assertThat(completedAt).isNotNull();

		// 표시된 회차를 정말 읽지 않는지 보려고, 대상 조건에 맞는 상태를 억지로 되돌린다
		jdbc.update("DELETE FROM refund");
		jdbc.update("UPDATE booking SET status = 'PAID' WHERE id = ?", bookingId);
		runCancelScheduler();

		assertThat(count("refund")).isZero();
		assertThat(completedAt(show)).isEqualTo(completedAt);
	}

	// ---------------------------------------------------------------- 상한·늦게 끝나는 결제

	@Test
	@DisplayName("한 번 실행은 환불 만들기·보내기·예매 반영을 각각 100건까지만 하고 나머지는 다음 실행에서 한다")
	void processesUpToHundredPerStep() {
		Show show = show(1);
		insertPaidBookings(show, 101);
		cancelBySql(show);

		runCancelScheduler();
		assertThat(count("refund")).isEqualTo(100);
		runCancelScheduler();
		assertThat(count("refund")).isEqualTo(101);
		runRefundScheduler();
		assertThat(gateway.cancelCalls()).hasSize(100);
		runRefundScheduler();
		assertThat(gateway.cancelCalls()).hasSize(101);
		runCancelScheduler();
		assertThat(countBookings("CANCELED")).isEqualTo(100);
		assertThat(completedAt(show)).isNull();
		runCancelScheduler();

		assertThat(countBookings("CANCELED")).isEqualTo(101);
		assertThat(completedAt(show)).isNotNull();
	}

	@Test
	@DisplayName("데이터가 깨진 예매는 되돌리고 상한에 세지 않아, 다른 예매의 환불은 이어서 만든다")
	void brokenBookingDoesNotBlockOthers() {
		Show show = show(1);
		insertPaidBookings(show, 2);
		cancelBySql(show);
		Long broken = jdbc.queryForObject("SELECT min(id) FROM booking", Long.class);
		jdbc.update("UPDATE payment SET status = 'FAILED' WHERE booking_id = ?", broken);
		LocalDateTime updatedAt = updatedAt(broken);

		ScheduleRefundRun run = bookingCancelFacade.processCanceledSchedules(LocalDateTime.now(), 1);

		assertThat(run.requested()).isEqualTo(1);
		assertThat(jdbc.queryForList("SELECT booking_id FROM refund", Long.class)).containsExactly(broken + 1);
		// 실패한 예매의 행 잠금용 수정도 함께 되돌린다
		assertThat(updatedAt(broken)).isEqualTo(updatedAt);
		assertThat(completedAt(show)).isNull();
	}

	@Test
	@DisplayName("승인 중이던 결제는 취소 직후에는 대상이 아니고, 결제가 확정된 다음 실행에서 환불한다")
	void refundsPaymentConfirmedLater() throws Exception {
		Show show = show(1);
		User user = signup("first");
		Order order = prepare(user, show, 0, 1);
		confirm(user, "lostpaid_key", order).andExpect(status().isBadGateway());
		sellerPost("/api/v1/seller/schedules/" + show.scheduleId() + "/cancel");

		runCancelScheduler();
		assertThat(count("refund")).isZero();
		assertThat(completedAt(show)).isNull();

		paymentReconcileFacade.reconcileDue(LocalDateTime.now().plusMinutes(10));
		assertThat(bookingStatus(order.bookingId())).isEqualTo("PAID");
		runCancelScheduler();
		runRefundScheduler();
		runCancelScheduler();

		assertRefunded(order.bookingId(), 1);
		assertThat(completedAt(show)).isNotNull();
	}

	// ---------------------------------------------------------------- 토스 실패

	@Test
	@DisplayName("토스가 계속 거절하면 3회 재시도 뒤 관리자 목록에 남고, 예매는 결제 완료이며 회차는 완료로 표시하지 않는다")
	void keepsBookingWhenRefundKeepsFailing() throws Exception {
		Show show = show(1);
		Long bookingId = pay(signup("first"), show, 0, 1, "refund_reject_key");
		sellerPost("/api/v1/seller/schedules/" + show.scheduleId() + "/cancel");
		runCancelScheduler();
		runRefundScheduler();
		for (int i = 1; i <= 4; i++) {
			refundRetryFacade.retryDue(LocalDateTime.now().plusMinutes(6L * i));
			runCancelScheduler();
		}

		// 첫 전송 1번 + 재시도 3번
		assertThat(gateway.cancelCalls()).hasSize(4);
		assertThat(gateway.cancelCalls()).extracting(CancelCall::idempotencyKey)
			.containsOnly(idempotencyKey(bookingId));
		assertThat(jdbc.queryForMap("SELECT status, retry_count FROM refund"))
			.containsEntry("status", "FAILED")
			.containsEntry("retry_count", 3);
		assertThat(refundService.searchForAdmin(RefundStatus.FAILED, true, PageRequest.of(0, 10)).getTotalElements())
			.isEqualTo(1);
		assertThat(bookingStatus(bookingId)).isEqualTo("PAID");
		assertThat(seatStatus(show.seatIds().get(0))).isEqualTo("SOLD");
		assertThat(completedAt(show)).isNull();
	}

	// ---------------------------------------------------------------- 동시성

	@Test
	@DisplayName("두 서버가 동시에 돌아도 예매마다 환불은 한 건이고 토스에는 한 번만 보낸다")
	void refundsOnceWhenServersRunTogether() throws Exception {
		Show show = show(8);
		List<Long> bookingIds = new ArrayList<>();
		for (int i = 0; i < 4; i++) {
			bookingIds.add(pay(signup("user" + i), show, i * 2, 2, "pay_" + i));
		}
		sellerPost("/api/v1/seller/schedules/" + show.scheduleId() + "/cancel");

		runConcurrently(4, i -> () -> bookingCancelFacade.processCanceledSchedules(LocalDateTime.now(), 100));
		assertThat(count("refund")).isEqualTo(4);
		runConcurrently(4, i -> () -> refundRetryFacade.sendRequested(LocalDateTime.now()));
		List<ScheduleRefundRun> runs = runConcurrently(4,
			i -> () -> bookingCancelFacade.processCanceledSchedules(LocalDateTime.now(), 100));

		assertThat(runs.stream().mapToInt(ScheduleRefundRun::applied).sum()).isEqualTo(4);
		assertThat(count("refund")).isEqualTo(4);
		assertThat(gateway.cancelCalls()).hasSize(4);
		assertThat(gateway.cancelCalls()).extracting(CancelCall::idempotencyKey).doesNotHaveDuplicates();
		bookingIds.forEach(bookingId -> assertRefunded(bookingId, 2));
		show.seatIds().forEach(seatId -> assertThat(seatStatus(seatId)).isEqualTo("AVAILABLE"));
		assertThat(completedAt(show)).isNotNull();
	}

	@Test
	@DisplayName("한 예매에 회차 취소 환불을 두 건 넣으면 DB 의 UNIQUE 인덱스가 막는다")
	void rejectsSecondCancelRefundByIndex() throws Exception {
		Show show = show(1);
		pay(signup("first"), show, 0, 1, "pay_first");
		sellerPost("/api/v1/seller/schedules/" + show.scheduleId() + "/cancel");
		runCancelScheduler();

		assertThatThrownBy(() -> jdbc.update("""
			INSERT INTO refund (payment_id, booking_id, amount, reason_type, idempotency_key, status, retry_count,
			                    requested_at, last_attempted_at)
			SELECT payment_id, booking_id, amount, reason_type, 'another-key', status, 0, requested_at, last_attempted_at
			  FROM refund
			"""))
			.isInstanceOf(DataIntegrityViolationException.class)
			.hasMessageContaining("uq_refund_performance_cancel");
	}

	// ---------------------------------------------------------------- 데이터 만들기·행동

	private record Order(Long bookingId, String orderId, int amount) {
	}

	private Order prepare(User user, Show show, int from, int count) throws Exception {
		MvcResult booked = book(user.session(), show.scheduleId(), show.seatIds().subList(from, from + count))
			.andExpect(status().isCreated())
			.andReturn();
		Long bookingId = Long.parseLong(read(booked, "$.data.bookingId"));
		MvcResult prepared = mockMvc.perform(post("/api/v1/bookings/" + bookingId + "/payments")
				.cookie(user.session())
				.contentType(MediaType.APPLICATION_JSON)
				.content(objectMapper.writeValueAsString(Map.of("receiveType", "ONSITE"))))
			.andExpect(status().isOk())
			.andReturn();
		return new Order(bookingId, read(prepared, "$.data.orderId"),
			Integer.parseInt(read(prepared, "$.data.amount")));
	}

	private ResultActions confirm(User user, String paymentKey, Order order)
		throws Exception {
		return mockMvc.perform(post("/api/v1/payments/confirm")
			.cookie(user.session())
			.contentType(MediaType.APPLICATION_JSON)
			.content(objectMapper.writeValueAsString(
				Map.of("paymentKey", paymentKey, "orderId", order.orderId(), "amount", order.amount()))));
	}

	/** 결제 완료된 예매. 판매 좌석의 from 번째부터 count 석이다. */
	private Long pay(User user, Show show, int from, int count, String paymentKey) throws Exception {
		Order order = prepare(user, show, from, count);
		confirm(user, paymentKey, order).andExpect(status().isOk());
		return order.bookingId();
	}

	/** 상한처럼 예매가 많이 필요한 경우에 쓰는 결제 완료 예매(좌석 1장). 판매 좌석 번호는 비운다. */
	private void insertPaidBookings(Show show, int count) {
		jdbc.update("""
			INSERT INTO booking (booking_no, user_id, schedule_id, performance_id, business_id, status, receive_type,
			                     orderer_name, orderer_phone, orderer_email, ticket_amount, booking_fee_amount,
			                     total_amount, cancel_policy_snapshot, expires_at, created_at, updated_at)
			SELECT 'BULK-' || n, 1000 + n, ?, ?, 1, 'PAID', 'ONSITE', '홍길동', '01012345678', 'bulk@example.com',
			       154000, 2000, 156000, '[]', ?, ?, ?
			  FROM generate_series(1, ?) AS n
			""", show.scheduleId(), show.performanceId(), now, now, now, count);
		jdbc.update("""
			INSERT INTO booking_seat (booking_id, zone_name, row_label, seat_number, grade_name, price, booking_fee, active)
			SELECT id, 'F2구역', '9열', id::text, 'R', 154000, 2000, true FROM booking
			""");
		jdbc.update("""
			INSERT INTO payment (booking_id, order_id, payment_key, method, amount, status, approved_at, created_at)
			SELECT id, booking_no || '-01', 'pay_' || booking_no, '카드', 156000, 'DONE', ?, ? FROM booking
			""", now, now);
	}

	private void cancelBySql(Show show) {
		jdbc.update("UPDATE performance_schedule SET status = 'CANCELED', cancel_reason = ? WHERE id = ?",
			REASON, show.scheduleId());
	}

	private void sellerPost(String url) throws Exception {
		Cookie seller = sessionCookie(new CustomUserDetails(7L, AccountType.SELLER, "STAFF", 1L));
		mockMvc.perform(post(url)
				.cookie(seller)
				.contentType(MediaType.APPLICATION_JSON)
				.content(objectMapper.writeValueAsString(Map.of("reason", REASON))))
			.andExpect(status().isOk());
	}

	private void runCancelScheduler() {
		new ScheduleCancelScheduler(bookingCancelFacade).processCanceledSchedules();
	}

	private void runRefundScheduler() {
		new RefundRetryScheduler(refundRetryFacade).sendRefunds();
	}

	// ---------------------------------------------------------------- 확인

	private void assertRefunded(Long bookingId, int seats) {
		assertThat(jdbc.queryForList("SELECT reason_type || ':' || amount || ':' || status FROM refund WHERE booking_id = ?",
			String.class, bookingId)).containsExactly("PERFORMANCE_CANCEL:" + seats * SEAT_PAID + ":DONE");
		assertThat(bookingStatus(bookingId)).isEqualTo("CANCELED");
		assertThat(jdbc.queryForObject("SELECT status FROM payment WHERE booking_id = ?", String.class, bookingId))
			.isEqualTo("CANCELED");
		assertThat(jdbc.queryForObject("""
			SELECT count(*) FROM booking_seat bs JOIN refund r ON r.id = bs.refund_id
			 WHERE bs.booking_id = ? AND NOT bs.active AND bs.cancel_fee = 0
			""", Long.class, bookingId)).isEqualTo(seats);
	}

	private String bookingStatus(Long bookingId) {
		return jdbc.queryForObject("SELECT status FROM booking WHERE id = ?", String.class, bookingId);
	}

	private long countBookings(String status) {
		return jdbc.queryForObject("SELECT count(*) FROM booking WHERE status = ?", Long.class, status);
	}

	private LocalDateTime updatedAt(Long bookingId) {
		return jdbc.queryForObject("SELECT updated_at FROM booking WHERE id = ?", LocalDateTime.class, bookingId);
	}

	private String idempotencyKey(Long bookingId) {
		return jdbc.queryForObject("SELECT idempotency_key FROM refund WHERE booking_id = ?", String.class, bookingId);
	}

	private LocalDateTime completedAt(Show show) {
		return jdbc.queryForObject("SELECT refunds_completed_at FROM performance_schedule WHERE id = ?",
			LocalDateTime.class, show.scheduleId());
	}
}
