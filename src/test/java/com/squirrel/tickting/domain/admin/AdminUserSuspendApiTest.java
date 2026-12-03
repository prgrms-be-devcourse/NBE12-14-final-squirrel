package com.squirrel.tickting.domain.admin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.squirrel.tickting.domain.booking.BookingTestSupport;
import com.squirrel.tickting.domain.payment.gateway.MockPaymentGateway;
import com.squirrel.tickting.support.EmailTestConfiguration.FakeEmailSender.SuspendedMail;
import com.squirrel.tickting.global.security.AccountType;
import com.squirrel.tickting.global.security.CustomUserDetails;
import jakarta.servlet.http.Cookie;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;

/**
 * 관리자의 회원 정지·해제·목록(ADM-19~22). 예매는 실제 좌석 점유·결제 준비·결제 승인 API 로 결제 완료까지 만들고 토스 대신 Mock 게이트웨이를 쓴다.
 * 결제 키 접두사 refund_reject_ 는 Mock 이 환불을 거절한다. 좌석 154,000원, 예매 수수료 장당 2,000원.
 * 계정 종류별 403 은 SecurityConfigTest 가 확인한다.
 */
class AdminUserSuspendApiTest extends BookingTestSupport {

	private static final int PRICE = 154000;
	private static final int BOOKING_FEE = 2000;
	private static final String REASON = "결제 도용 의심";

	@Autowired
	MockPaymentGateway gateway;

	@BeforeEach
	void resetPayments() {
		jdbc.execute("TRUNCATE TABLE payment, refund, schedule_postponement RESTART IDENTITY");
		gateway.reset();
	}

	@AfterEach
	void cleanUpPayments() {
		jdbc.execute("TRUNCATE TABLE payment, refund, schedule_postponement RESTART IDENTITY");
	}

	private Cookie admin() {
		return sessionCookie(new CustomUserDetails(3L, AccountType.ADMIN, null, null));
	}

	private Long pay(User user, Show show, int seatCount, String paymentKey) throws Exception {
		Long bookingId = hold(user, show, seatCount);
		MvcResult prepared = mockMvc.perform(post("/api/v1/bookings/" + bookingId + "/payments")
				.cookie(user.session())
				.contentType(MediaType.APPLICATION_JSON)
				.content(objectMapper.writeValueAsString(Map.of("receiveType", "ONSITE"))))
			.andExpect(status().isOk())
			.andReturn();
		mockMvc.perform(post("/api/v1/payments/confirm")
				.cookie(user.session())
				.contentType(MediaType.APPLICATION_JSON)
				.content(objectMapper.writeValueAsString(Map.of(
					"paymentKey", paymentKey,
					"orderId", read(prepared, "$.data.orderId"),
					"amount", Integer.parseInt(read(prepared, "$.data.amount"))))))
			.andExpect(status().isOk());
		return bookingId;
	}

	/** 결제하지 않은 결제 대기 예매. */
	private Long hold(User user, Show show, int seatCount) throws Exception {
		return hold(user, show, 0, seatCount);
	}

	private Long hold(User user, Show show, int from, int seatCount) throws Exception {
		MvcResult booked = book(user.session(), show.scheduleId(), show.seatIds().subList(from, from + seatCount))
			.andExpect(status().isCreated())
			.andReturn();
		return Long.parseLong(read(booked, "$.data.bookingId"));
	}

	private ResultActions suspend(Long userId, boolean refundBookings) throws Exception {
		return mockMvc.perform(post("/api/v1/admin/users/" + userId + "/suspend")
			.cookie(admin())
			.contentType(MediaType.APPLICATION_JSON)
			.content(objectMapper.writeValueAsString(Map.of("reason", REASON, "refundBookings", refundBookings))));
	}

	private ResultActions unsuspend(Long userId) throws Exception {
		return mockMvc.perform(post("/api/v1/admin/users/" + userId + "/unsuspend")
			.cookie(admin())
			.contentType(MediaType.APPLICATION_JSON)
			.content(objectMapper.writeValueAsString(Map.of("reason", "본인 확인"))));
	}

	private String userStatus(Long userId) {
		return jdbc.queryForObject("SELECT status FROM user_member WHERE id = ?", String.class, userId);
	}

	private void markSuspended(Long userId) {
		jdbc.update("UPDATE user_member SET status = 'SUSPENDED', suspended_at = now(), suspend_reason = ? WHERE id = ?",
			REASON, userId);
	}

	private String email(User user) {
		return jdbc.queryForObject("SELECT email FROM user_member WHERE id = ?", String.class, user.id());
	}

	// ---------------------------------------------------------------- 정지

	@Test
	@DisplayName("정지하면 예매를 수수료 없이 전액 환불하고 좌석을 돌려주고, 정지·감사 로그·메일 한 통이 남고, 기존 세션은 끊긴다")
	void suspendsWithFullRefund() throws Exception {
		Show show = show(3);
		User user = signup("first");
		Long bookingId = pay(user, show, 2, "pay_key_ok");
		// 공연 시작 6일 전이라 보통 취소하면 10% 수수료가 붙는 구간이다. 정지는 규정과 상관없이 전액이다.
		jdbc.update("UPDATE performance_schedule SET start_at = ? WHERE id = ?", now.plusDays(6), show.scheduleId());

		mockMvc.perform(get("/api/v1/admin/users/" + user.id() + "/suspend-impact").cookie(admin()))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.data.refundTargets.length()").value(1))
			.andExpect(jsonPath("$.data.refundTargets[0].seatCount").value(2))
			.andExpect(jsonPath("$.data.refundTotal").value(2 * (PRICE + BOOKING_FEE)));

		suspend(user.id(), true)
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.data.status").value("SUSPENDED"))
			.andExpect(jsonPath("$.data.refunds.length()").value(1))
			.andExpect(jsonPath("$.data.refunds[0].bookingId").value(bookingId))
			.andExpect(jsonPath("$.data.refunds[0].amount").value(2 * (PRICE + BOOKING_FEE)))
			.andExpect(jsonPath("$.data.refunds[0].refundStatus").value("DONE"));

		Map<String, Object> refund = jdbc.queryForMap("SELECT * FROM refund WHERE booking_id = ?", bookingId);
		assertThat(refund.get("reason_type")).isEqualTo("ADMIN");
		assertThat(refund.get("status")).isEqualTo("DONE");
		assertThat(refund.get("amount")).isEqualTo(2 * (PRICE + BOOKING_FEE));
		assertThat(gateway.cancelCalls()).hasSize(1);
		assertThat(gateway.cancelCalls().get(0).amount()).isEqualTo(2 * (PRICE + BOOKING_FEE));
		assertThat(jdbc.queryForObject("SELECT status FROM booking WHERE id = ?", String.class, bookingId))
			.isEqualTo("CANCELED");
		assertThat(seatStatus(show.seatIds().get(0))).isEqualTo("AVAILABLE");
		assertThat(seatStatus(show.seatIds().get(1))).isEqualTo("AVAILABLE");

		Map<String, Object> member = jdbc.queryForMap("SELECT * FROM user_member WHERE id = ?", user.id());
		assertThat(member.get("status")).isEqualTo("SUSPENDED");
		assertThat(member.get("suspended_at")).isNotNull();
		assertThat(member.get("suspend_reason")).isEqualTo(REASON);
		Map<String, Object> audit = jdbc.queryForMap("SELECT * FROM audit_log WHERE target_type = 'USER'");
		assertThat(audit.get("action")).isEqualTo("SUSPEND");
		assertThat(audit.get("actor_type")).isEqualTo("ADMIN");
		assertThat(audit.get("target_id")).isEqualTo(user.id());

		List<SuspendedMail> mails = fakeEmailSender.suspendedMails(email(user));
		assertThat(mails).hasSize(1);
		assertThat(mails.get(0).refunds()).hasSize(1);
		assertThat(mails.get(0).refunds().get(0).amount()).isEqualTo(2 * (PRICE + BOOKING_FEE));
		assertThat(mails.get(0).refunds().get(0).seatCount()).isEqualTo(2);

		// 정지 전에 받은 세션으로는 더 이상 요청할 수 없다
		mockMvc.perform(get("/api/v1/users/me").cookie(user.session())).andExpect(status().isUnauthorized());
	}

	@Test
	@DisplayName("토스 환불이 실패하면 정지하지 않고 200 으로 ACTIVE 와 실패한 예매를 돌려주고, 메일·감사 로그는 남지 않는다")
	void refundFailureKeepsUserActive() throws Exception {
		Show show = show(2);
		User user = signup("first");
		Long bookingId = pay(user, show, 1, "refund_reject_1");

		suspend(user.id(), true)
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.data.status").value("ACTIVE"))
			.andExpect(jsonPath("$.data.refunds[0].bookingId").value(bookingId))
			.andExpect(jsonPath("$.data.refunds[0].refundStatus").value("FAILED"));

		assertThat(userStatus(user.id())).isEqualTo("ACTIVE");
		assertThat(jdbc.queryForObject("SELECT suspended_at FROM user_member WHERE id = ?", Object.class, user.id()))
			.isNull();
		assertThat(count("audit_log")).isZero();
		assertThat(fakeEmailSender.suspendedMails(email(user))).isEmpty();
	}

	@Test
	@DisplayName("결제 대기 예매가 있으면 409 USER005 로 막고, 아무것도 환불하지 않는다")
	void blockedByPendingBooking() throws Exception {
		Show show = show(3);
		User user = signup("first");
		pay(user, show, 1, "pay_key_ok");
		hold(user, show, 1, 1);

		suspend(user.id(), true)
			.andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("USER005"));

		assertThat(count("refund")).isZero();
		assertThat(userStatus(user.id())).isEqualTo("ACTIVE");
	}

	@Test
	@DisplayName("취소된 회차의 환불을 기다리는 예매가 있으면 409 USER006 으로 막고 직접 환불하지 않는다")
	void blockedByScheduleCancelRefund() throws Exception {
		Show show = show(2);
		User user = signup("first");
		pay(user, show, 1, "pay_key_ok");
		jdbc.update("UPDATE performance_schedule SET status = 'CANCELED' WHERE id = ?", show.scheduleId());

		suspend(user.id(), true)
			.andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("USER006"));

		assertThat(count("refund")).isZero();
		assertThat(gateway.cancelCalls()).isEmpty();
	}

	@Test
	@DisplayName("환불할 예매가 있는데 refundBookings 가 true 가 아니면 409 USER007 이고 환불하지 않는다")
	void requiresRefundConfirmation() throws Exception {
		Show show = show(2);
		User user = signup("first");
		pay(user, show, 1, "pay_key_ok");

		suspend(user.id(), false)
			.andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("USER007"));

		assertThat(count("refund")).isZero();
		assertThat(userStatus(user.id())).isEqualTo("ACTIVE");
	}

	@Test
	@DisplayName("이미 정지된 회원을 다시 정지하면 409 USER008 이다")
	void rejectsAlreadySuspended() throws Exception {
		User user = signup("first");
		markSuspended(user.id());

		suspend(user.id(), true)
			.andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("USER008"));
	}

	@Test
	@DisplayName("이미 발송한 예매는 환불하지 않고, 정지는 되고, 응답과 메일에 따로 알린다")
	void shippedBookingIsNotRefunded() throws Exception {
		Show show = show(2);
		User user = signup("first");
		Long bookingId = pay(user, show, 1, "pay_key_ok");
		jdbc.update("UPDATE booking SET receive_type = 'DELIVERY', carrier = 'CJ', tracking_no = '1', shipped_at = now() WHERE id = ?", bookingId);

		suspend(user.id(), false)
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.data.status").value("SUSPENDED"))
			.andExpect(jsonPath("$.data.refunds.length()").value(0))
			.andExpect(jsonPath("$.data.shippedBookingIds[0]").value(bookingId));

		assertThat(count("refund")).isZero();
		assertThat(jdbc.queryForObject("SELECT status FROM booking WHERE id = ?", String.class, bookingId))
			.isEqualTo("PAID");
		List<SuspendedMail> mails = fakeEmailSender.suspendedMails(email(user));
		assertThat(mails).hasSize(1);
		assertThat(mails.get(0).refunds()).isEmpty();
		assertThat(mails.get(0).shipped()).hasSize(1);
	}

	@Test
	@DisplayName("같은 회원의 정지를 동시에 두 번 요청하면 환불은 한 번만 일어나고 하나는 409 다")
	void concurrentSuspendRefundsOnce() throws Exception {
		Show show = show(2);
		User user = signup("first");
		pay(user, show, 1, "pay_key_ok");

		List<Integer> statuses = runConcurrently(2, i -> () -> suspend(user.id(), true).andReturn().getResponse().getStatus());

		assertThat(statuses).containsExactlyInAnyOrder(200, 409);
		assertThat(count("refund")).isEqualTo(1);
		assertThat(gateway.cancelCalls()).hasSize(1);
		assertThat(userStatus(user.id())).isEqualTo("SUSPENDED");
	}

	@Test
	@DisplayName("정지된 회원이 정지 직전에 받은 세션으로 좌석을 점유하면 403 USER004 다")
	void suspendedUserCannotHoldSeats() throws Exception {
		Show show = show(2);
		User user = signup("first");
		markSuspended(user.id());

		book(user.session(), show.scheduleId(), show.seatIds().subList(0, 1))
			.andExpect(status().isForbidden())
			.andExpect(jsonPath("$.code").value("USER004"));

		assertThat(seatStatus(show.seatIds().get(0))).isEqualTo("AVAILABLE");
	}

	// ---------------------------------------------------------------- 해제

	@Test
	@DisplayName("정지를 풀면 상태와 사유·시각이 비워지고 감사 로그와 메일이 남고, 정지된 회원이 아니면 409 USER009 다")
	void unsuspends() throws Exception {
		User user = signup("first");
		markSuspended(user.id());

		unsuspend(user.id())
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.data.status").value("ACTIVE"));

		Map<String, Object> member = jdbc.queryForMap("SELECT * FROM user_member WHERE id = ?", user.id());
		assertThat(member.get("status")).isEqualTo("ACTIVE");
		assertThat(member.get("suspended_at")).isNull();
		assertThat(member.get("suspend_reason")).isNull();
		assertThat(jdbc.queryForObject("SELECT action FROM audit_log WHERE target_type = 'USER'", String.class))
			.isEqualTo("UNSUSPEND");
		assertThat(fakeEmailSender.unsuspendedNoticeCount(email(user))).isEqualTo(1);

		unsuspend(user.id())
			.andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("USER009"));
	}

	// ---------------------------------------------------------------- 목록·제약

	@Test
	@DisplayName("회원 목록은 탈퇴한 회원을 빼고, 이메일은 대소문자와 상관없이 정확히 같은 회원만 찾는다")
	void listsUsers() throws Exception {
		User kept = signup("kept");
		User withdrawn = signup("gone");
		jdbc.update("UPDATE user_member SET deleted_at = now() WHERE id = ?", withdrawn.id());

		mockMvc.perform(get("/api/v1/admin/users").cookie(admin()))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.data.totalElements").value(1))
			.andExpect(jsonPath("$.data.content[0].userId").value(kept.id()));

		mockMvc.perform(get("/api/v1/admin/users").param("email", " KEPT@example.com ").cookie(admin()))
			.andExpect(jsonPath("$.data.content.length()").value(1));
		mockMvc.perform(get("/api/v1/admin/users").param("email", "kep@example.com").cookie(admin()))
			.andExpect(jsonPath("$.data.content.length()").value(0));
		mockMvc.perform(get("/api/v1/admin/users").param("email", "not-an-email").cookie(admin()))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value("COMMON000"));
	}

	@Test
	@DisplayName("사유 없이 SUSPENDED 로 바꾸는 SQL 은 CHECK 제약이 막는다")
	void checkConstraintRequiresReason() throws Exception {
		User user = signup("first");

		assertThatThrownBy(() -> jdbc.update("UPDATE user_member SET status = 'SUSPENDED' WHERE id = ?", user.id()))
			.isInstanceOf(DataIntegrityViolationException.class);
	}
}
