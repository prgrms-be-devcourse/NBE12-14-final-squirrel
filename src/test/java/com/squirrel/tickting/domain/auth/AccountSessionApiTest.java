package com.squirrel.tickting.domain.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.squirrel.tickting.global.security.AccountType;
import com.squirrel.tickting.global.security.CustomUserDetails;
import com.squirrel.tickting.support.IntegrationTestSupport;
import jakarta.servlet.http.Cookie;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;

/** 비밀번호를 바꾸거나 재설정했을 때 세션 끊기와 세션 최대 수명. 실제 Redis(Testcontainers) 세션으로 확인한다. */
class AccountSessionApiTest extends IntegrationTestSupport {

	private static final String EMAIL = "member@example.com";
	private static final String OTHER_EMAIL = "other@example.com";
	private static final String NEW_PASSWORD = "newPassw0rd!";
	private static final String USER_LOGIN = "/api/v2/auth/users/login";
	private static final String SELLER_LOGIN = "/api/v2/auth/sellers/login";
	/** 로그인해야 부를 수 있는 조회 */
	private static final String USER_API = "/api/v1/users/me";
	private static final String SELLER_API = "/api/v1/seller/members";
	private static final LocalDateTime NOW = LocalDateTime.of(2026, 11, 29, 10, 0);

	@Autowired
	StringRedisTemplate redis;

	/** 테스트 뒤에도 지운다. 일부러 깨뜨린 값이 남으면 같은 번호의 계정을 쓰는 다른 테스트의 로그인이 실패한다. */
	@BeforeEach
	@AfterEach
	void clearAccountSessions() {
		Set<String> keys = redis.keys("tickting:account-sessions:*");
		if (keys != null && !keys.isEmpty()) {
			redis.delete(keys);
		}
	}

	private Cookie signupUser(String email) throws Exception {
		return sessionCookie(postJson("/api/v2/auth/users/signup", userSignupBody(email))
			.andExpect(status().isCreated()).andReturn());
	}

	private void signupApprovedSeller() throws Exception {
		postJson("/api/v1/auth/sellers/signup", sellerSignupBody(EMAIL, "1234567890")).andExpect(status().isCreated());
		jdbc.update("UPDATE seller_business SET status = 'APPROVED'");
	}

	private Cookie login(String url, String email) throws Exception {
		return sessionCookie(postJson(url, loginBody(email, PASSWORD)).andExpect(status().isOk()).andReturn());
	}

	private ResultActions call(String url, Cookie session) throws Exception {
		return mockMvc.perform(get(url).cookie(session));
	}

	private void assertLoggedOut(String url, Cookie session) throws Exception {
		call(url, session).andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("AUTH200"));
	}

	/** 비밀번호를 바꾸고, 응답으로 받은 새 SESSION 쿠키를 돌려준다. */
	private Cookie changePassword(String url, Cookie session) throws Exception {
		MvcResult result = mockMvc.perform(patch(url).cookie(session)
				.contentType(MediaType.APPLICATION_JSON)
				.content(objectMapper.writeValueAsString(Map.of(
					"currentPassword", PASSWORD, "newPassword", NEW_PASSWORD, "newPasswordConfirm", NEW_PASSWORD))))
			.andExpect(status().isOk())
			.andReturn();
		return sessionCookie(result);
	}

	private Long userId() {
		return jdbc.queryForObject("SELECT id FROM user_member WHERE email = ?", Long.class, EMAIL);
	}

	@Test
	@DisplayName("예매자가 비밀번호를 바꾸면 지금 로그인은 새 세션으로 유지되고, 옛 쿠키와 다른 기기는 401 이며, 다른 계정은 그대로다")
	void changeRevokesOtherSessions() throws Exception {
		Cookie deviceA = signupUser(EMAIL);
		Cookie deviceB = login(USER_LOGIN, EMAIL);
		Cookie other = signupUser(OTHER_EMAIL);

		Cookie renewed = changePassword("/api/v1/users/me/password", deviceA);

		assertThat(renewed).isNotNull();
		assertThat(renewed.getValue()).isNotEqualTo(deviceA.getValue());
		call(USER_API, renewed).andExpect(status().isOk());
		assertLoggedOut(USER_API, deviceA);
		assertLoggedOut(USER_API, deviceB);
		call(USER_API, other).andExpect(status().isOk());
	}

	@Test
	@DisplayName("판매자가 비밀번호를 바꾸면 다른 기기는 401 이고, 같은 이메일·번호의 예매자 세션은 그대로다")
	void sellerChangeRevokesOnlySellerSessions() throws Exception {
		Cookie user = signupUser(EMAIL);
		signupApprovedSeller();
		Cookie deviceA = login(SELLER_LOGIN, EMAIL);
		Cookie deviceB = login(SELLER_LOGIN, EMAIL);

		Cookie renewed = changePassword("/api/v1/seller/me/password", deviceA);

		call(SELLER_API, renewed).andExpect(status().isOk());
		assertLoggedOut(SELLER_API, deviceB);
		call(USER_API, user).andExpect(status().isOk());
	}

	@Test
	@DisplayName("비밀번호 재설정을 확정하면 그 계정의 모든 세션이 401 이다. 그 계정의 쿠키를 실은 요청이어도 200 이고, 다른 계정은 그대로다")
	void resetRevokesAllSessions() throws Exception {
		Cookie deviceA = signupUser(EMAIL);
		Cookie deviceB = login(USER_LOGIN, EMAIL);
		Cookie other = signupUser(OTHER_EMAIL);
		postJson("/api/v1/auth/users/password-reset/request", Map.of("email", EMAIL)).andExpect(status().isOk());

		mockMvc.perform(post("/api/v1/auth/password-reset/confirm").cookie(deviceA)
				.contentType(MediaType.APPLICATION_JSON)
				.content(objectMapper.writeValueAsString(Map.of("token", fakeEmailSender.lastResetToken(EMAIL),
					"password", NEW_PASSWORD, "passwordConfirm", NEW_PASSWORD))))
			.andExpect(status().isOk());

		assertLoggedOut(USER_API, deviceA);
		assertLoggedOut(USER_API, deviceB);
		call(USER_API, other).andExpect(status().isOk());
	}

	@Test
	@DisplayName("동시에 두 번 로그인해도 비밀번호를 바꾸면 둘 다 끊긴다")
	void concurrentLoginsAreBothRevoked() throws Exception {
		Cookie current = signupUser(EMAIL);

		List<Cookie> logins = runConcurrently(2, i -> () -> login(USER_LOGIN, EMAIL));
		changePassword("/api/v1/users/me/password", current);

		for (Cookie session : logins) {
			assertLoggedOut(USER_API, session);
		}
	}

	@Test
	@DisplayName("로그인 때 목록 정리는 최대 수명이 지난 번호만 뺀다. 아직 저장되지 않아 없어 보이는 최근 번호는 남긴다")
	void loginPrunesOnlyExpiredEntries() throws Exception {
		emailClock.setNow(NOW);
		signupUser(EMAIL);
		String key = "tickting:account-sessions:USER:" + userId();
		long now = emailClock.millis();
		redis.opsForZSet().add(key, "expired", now - 24 * 60 * 60 * 1000L);
		redis.opsForZSet().add(key, "not-saved-yet", now);

		login(USER_LOGIN, EMAIL);

		assertThat(redis.opsForZSet().range(key, 0, -1)).contains("not-saved-yet").doesNotContain("expired").hasSize(3);
		assertThat(redis.getExpire(key)).isBetween(24 * 60 * 60L - 60, 24 * 60 * 60L);
	}

	@Test
	@DisplayName("로그인한 지 24시간이 되면 401 이다. 그 전에는 통하고, 중간에 비밀번호를 바꿔도 처음 로그인부터 센다")
	void maxLifetime() throws Exception {
		emailClock.setNow(NOW);
		Cookie session = signupUser(EMAIL);
		emailClock.setNow(NOW.plusHours(1));
		Cookie renewed = changePassword("/api/v1/users/me/password", session);

		emailClock.setNow(NOW.plusHours(24).minusSeconds(1));
		call(USER_API, renewed).andExpect(status().isOk());
		emailClock.setNow(NOW.plusHours(24));
		MvcResult expired = call(USER_API, renewed).andExpect(status().isUnauthorized())
			.andExpect(jsonPath("$.code").value("AUTH200"))
			.andReturn();
		assertThat(expired.getResponse().getHeaders("Set-Cookie")).anyMatch(header -> header.startsWith("SESSION=;"));
		// 거절만 하는 것이 아니라 세션을 끝냈다. 시각을 되돌려도 살아나지 않는다
		emailClock.setNow(NOW);
		assertLoggedOut(USER_API, renewed);
	}

	@Test
	@DisplayName("로그인 시각이 없는 세션은 로그아웃시키지 않고 처음 요청부터 24시간을 센다")
	void sessionWithoutLoginTime() throws Exception {
		signupUser(EMAIL);
		Cookie old = sessionCookie(new CustomUserDetails(userId(), AccountType.USER, null, null));

		emailClock.setNow(NOW);
		call(USER_API, old).andExpect(status().isOk());
		emailClock.setNow(NOW.plusHours(23));
		call(USER_API, old).andExpect(status().isOk());
		emailClock.setNow(NOW.plusHours(24));
		assertLoggedOut(USER_API, old);
	}

	@Test
	@DisplayName("로그인 시각이 없는 세션은 첫 요청 때 목록에 들어가서, 그 뒤 비밀번호를 바꾸면 끊긴다")
	void sessionWithoutLoginTimeIsRevocableAfterFirstRequest() throws Exception {
		Cookie current = signupUser(EMAIL);
		Cookie old = sessionCookie(new CustomUserDetails(userId(), AccountType.USER, null, null));
		call(USER_API, old).andExpect(status().isOk());

		changePassword("/api/v1/users/me/password", current);

		assertLoggedOut(USER_API, old);
	}

	@Test
	@DisplayName("세션 목록을 쓸 수 없으면 비밀번호 변경은 성공하고 지금 세션이 그대로이며, 로그인은 실패하고 세션을 남기지 않는다")
	void sessionListFailure() throws Exception {
		Cookie session = signupUser(EMAIL);
		String key = "tickting:account-sessions:USER:" + userId();
		// 다른 자료형의 값을 넣어 목록 명령이 실패하게 한다
		redis.delete(key);
		redis.opsForValue().set(key, "broken");

		assertThat(changePassword("/api/v1/users/me/password", session)).isNull();
		call(USER_API, session).andExpect(status().isOk());

		int before = redis.keys("tickting:session:sessions:*").size();
		MvcResult failed = postJson(USER_LOGIN, loginBody(EMAIL, NEW_PASSWORD))
			.andExpect(status().isInternalServerError())
			.andReturn();
		assertThat(sessionCookie(failed)).isNull();
		assertThat(redis.keys("tickting:session:sessions:*")).hasSize(before);
	}
}
