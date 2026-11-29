package com.squirrel.tickting.domain.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.squirrel.tickting.support.IntegrationTestSupport;
import jakarta.servlet.http.Cookie;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.MediaType;
import org.springframework.session.Session;
import org.springframework.session.SessionRepository;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;

/**
 * 세션을 끝내도 처리 중인 요청이 정상으로 끝나고, 필수 값이 빠진 세션(같은 쿠키의 요청이 모두 500 이 된다)이 생기지 않는지 본다.
 * Spring Session 의 저장은 키 확인과 쓰기가 한 번에 되지 않아서, 세션 키를 지우거나 이름을 바꾸는 방식으로 끝내면 깨진다.
 */
class SessionEndApiTest extends IntegrationTestSupport {

	private static final String EMAIL = "member@example.com";
	private static final String NEW_PASSWORD = "newPassw0rd!";
	private static final String LOGIN = "/api/v2/auth/users/login";
	private static final String LOGOUT = "/api/v2/auth/logout";
	private static final String ME = "/api/v1/users/me";
	private static final String SESSION_KEY = "tickting:session:sessions:";

	@Autowired
	StringRedisTemplate redis;

	@Autowired
	SessionRepository<?> sessions;

	@BeforeEach
	void clearSessions() {
		Set<String> keys = redis.keys(SESSION_KEY + "*");
		if (keys != null && !keys.isEmpty()) {
			redis.delete(keys);
		}
	}

	private Cookie signup() throws Exception {
		return sessionCookie(postJson("/api/v2/auth/users/signup", userSignupBody(EMAIL))
			.andExpect(status().isCreated()).andReturn());
	}

	private Cookie login() throws Exception {
		return sessionCookie(postJson(LOGIN, loginBody(EMAIL, PASSWORD)).andExpect(status().isOk()).andReturn());
	}

	private ResultActions me(Cookie session) throws Exception {
		return mockMvc.perform(get(ME).cookie(session));
	}

	private ResultActions changePassword(Cookie session) throws Exception {
		return mockMvc.perform(patch("/api/v1/users/me/password").cookie(session)
			.contentType(MediaType.APPLICATION_JSON)
			.content(objectMapper.writeValueAsString(Map.of(
				"currentPassword", PASSWORD, "newPassword", NEW_PASSWORD, "newPasswordConfirm", NEW_PASSWORD))));
	}

	private static String sessionId(Cookie cookie) {
		return new String(Base64.getDecoder().decode(cookie.getValue()), StandardCharsets.UTF_8);
	}

	/** 요청이 세션을 읽은 시점을 만들고, 돌려받은 것을 실행하면 그 요청이 끝나며 세션을 저장한다. */
	private <S extends Session> Runnable startRequest(SessionRepository<S> repository, Cookie cookie) {
		S session = repository.findById(sessionId(cookie));
		return () -> {
			session.setLastAccessedTime(Instant.now());
			repository.save(session);
		};
	}

	private void assertEverySessionComplete() {
		assertThat(redis.keys(SESSION_KEY + "*")).allSatisfy(key -> {
			assertThat(redis.opsForHash().hasKey(key, "creationTime")).isTrue();
			assertThat(redis.opsForHash().hasKey(key, "maxInactiveInterval")).isTrue();
		});
	}

	private void assertEndedButKept(Cookie cookie) throws Exception {
		String key = SESSION_KEY + sessionId(cookie);
		assertThat(redis.opsForHash().hasKey(key, "sessionAttr:tickting.ended")).isTrue();
		assertThat(redis.getExpire(key)).isBetween(1L, 30 * 60L);
		me(cookie).andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("AUTH200"));
	}

	@Test
	@DisplayName("비밀번호를 바꿀 때 처리 중이던 다른 기기와 같은 브라우저의 요청은 정상으로 끝나고, 그 다음 요청부터 401 이다")
	void inFlightRequestsSurvivePasswordChange() throws Exception {
		Cookie current = signup();
		Cookie other = login();
		Runnable otherDevice = startRequest(sessions, other);
		Runnable sameBrowser = startRequest(sessions, current);

		changePassword(current).andExpect(status().isOk());
		otherDevice.run();
		sameBrowser.run();

		assertEverySessionComplete();
		assertEndedButKept(other);
		assertEndedButKept(current);
	}

	@Test
	@DisplayName("로그아웃은 200 과 함께 SESSION 쿠키를 지우고, 처리 중이던 다른 탭의 요청은 정상으로 끝난다")
	void inFlightRequestSurvivesLogout() throws Exception {
		Cookie session = signup();
		Runnable otherTab = startRequest(sessions, session);

		MvcResult result = mockMvc.perform(post(LOGOUT).cookie(session)).andExpect(status().isOk()).andReturn();
		otherTab.run();

		assertThat(result.getResponse().getHeaders("Set-Cookie")).singleElement().asString()
			.startsWith("SESSION=;").contains("Max-Age=0");
		assertEverySessionComplete();
		assertEndedButKept(session);
	}

	@Test
	@DisplayName("시큐리티 기본 로그아웃(/logout)도 세션을 지우지 않고 끝낸다")
	void defaultLogoutEndsSession() throws Exception {
		Cookie session = signup();
		Runnable otherTab = startRequest(sessions, session);

		mockMvc.perform(post("/logout").cookie(session)).andExpect(status().isFound());
		otherTab.run();

		assertEverySessionComplete();
		assertEndedButKept(session);
	}

	@Test
	@DisplayName("끊긴 세션의 요청은 401 이고 만료가 마지막 요청 후 5분으로 줄며, 쿠키는 건드리지 않는다")
	void endedSessionExpiresSooner() throws Exception {
		Cookie session = signup();
		String key = SESSION_KEY + sessionId(session);
		mockMvc.perform(post(LOGOUT).cookie(session)).andExpect(status().isOk());

		for (int i = 0; i < 2; i++) {
			MvcResult rejected = me(session).andExpect(status().isUnauthorized()).andReturn();
			assertThat(redis.getExpire(key)).isBetween(4 * 60L, 5 * 60L);
			// 늦게 온 옛 요청의 응답이 새 쿠키를 지우면 안 된다
			assertThat(rejected.getResponse().getHeaders("Set-Cookie")).isEmpty();
		}
		assertEverySessionComplete();
	}

	@Test
	@DisplayName("비밀번호 변경·로그아웃이 요청들과 실제로 겹쳐도 오류 없이 200 이나 401 만 나오고 깨진 세션이 없다")
	void concurrentRequestsWhileEnding() throws Exception {
		Cookie current = signup();
		Cookie otherDevice = login();
		Cookie loggingOut = login();
		List<Cookie> readers = List.of(current, otherDevice, loggingOut);
		AtomicInteger finished = new AtomicInteger();

		// 0번은 로그아웃, 1번은 비밀번호 변경, 나머지는 둘이 끝날 때까지 조회를 계속 보낸다
		List<List<Integer>> results = runConcurrently(8, i -> () -> {
			List<Integer> statuses = new ArrayList<>();
			if (i < 2) {
				Thread.sleep(50);
				statuses.add((i == 0 ? mockMvc.perform(post(LOGOUT).cookie(loggingOut)) : changePassword(current))
					.andReturn().getResponse().getStatus());
				finished.incrementAndGet();
				return statuses;
			}
			Cookie cookie = readers.get(i % readers.size());
			for (int extra = 0; finished.get() < 2 || extra < 5; extra += finished.get() < 2 ? 0 : 1) {
				statuses.add(me(cookie).andReturn().getResponse().getStatus());
			}
			return statuses;
		});

		assertThat(results.get(0)).containsExactly(200);
		assertThat(results.get(1)).containsExactly(200);
		assertThat(results.subList(2, 8)).allSatisfy(statuses -> assertThat(statuses).isSubsetOf(200, 401));
		assertEverySessionComplete();
	}
}
