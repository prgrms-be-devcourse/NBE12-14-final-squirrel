package com.squirrel.tickting.global.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.squirrel.tickting.support.IntegrationTestSupport;
import jakarta.servlet.http.Cookie;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Base64;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.testcontainers.containers.Container.ExecResult;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.utility.MountableFile;

/**
 * 이전 버전으로 되돌릴 때 쓰는 deploy/common/delete-ended-sessions.sh 를 실제 Redis 컨테이너 안에서 돌린다.
 * 지울 세션은 앱의 로그아웃 API 로 만들어서, 앱이 남기는 표시와 스크립트가 찾는 표시가 같은지도 함께 본다.
 */
class DeleteEndedSessionsScriptTest extends IntegrationTestSupport {

	private static final String SCRIPT = "/tmp/delete-ended-sessions.sh";
	private static final String SESSION_KEY = "tickting:session:sessions:";

	@Autowired
	@Qualifier("redisContainer")
	GenericContainer<?> redisContainer;

	@Autowired
	StringRedisTemplate redis;

	private String run(String mode) throws Exception {
		ExecResult result = redisContainer.execInContainer("sh", SCRIPT, mode);
		assertThat(result.getExitCode()).as(result.getStderr()).isZero();
		return result.getStdout();
	}

	private static String key(Cookie cookie) {
		return SESSION_KEY + new String(Base64.getDecoder().decode(cookie.getValue()), StandardCharsets.UTF_8);
	}

	@Test
	@DisplayName("끝난 세션만 지우고, 로그인해 있는 세션과 다른 키는 남긴다. 확인 모드는 아무것도 지우지 않는다")
	void deletesOnlyEndedSessions() throws Exception {
		Set<String> before = redis.keys(SESSION_KEY + "*");
		if (!before.isEmpty()) {
			redis.delete(before);
		}
		redisContainer.copyFileToContainer(
			MountableFile.forHostPath(Path.of("deploy/common/delete-ended-sessions.sh")), SCRIPT);

		Cookie alive = sessionCookie(postJson("/api/v2/auth/users/signup", userSignupBody("user@example.com"))
			.andExpect(status().isCreated()).andReturn());
		Cookie ended = sessionCookie(postJson("/api/v2/auth/users/login", loginBody("user@example.com", PASSWORD))
			.andExpect(status().isOk()).andReturn());
		mockMvc.perform(post("/api/v2/auth/logout").cookie(ended)).andExpect(status().isOk());
		// 한 번의 SCAN 으로 끝나지 않는 수. 표시가 있는 것과 없는 것을 섞는다
		for (int i = 0; i < 1200; i++) {
			redis.opsForHash().put(SESSION_KEY + "bulk-ended-" + i, "sessionAttr:tickting.ended", "x");
			redis.opsForHash().put(SESSION_KEY + "bulk-alive-" + i, "creationTime", "x");
		}
		// 세션이 아닌 키는 같은 표시 필드가 있어도 건드리지 않는다
		redis.opsForHash().put("tickting:queue:test-script", "sessionAttr:tickting.ended", "x");
		redis.opsForValue().set("tickting:lock:test-script", "x");
		String accountList = redis.keys("tickting:account-sessions:*").iterator().next();

		try {
			assertThat(run("--dry-run")).contains("1201개 (지우지 않았습니다)");
			assertThat(redis.hasKey(key(ended))).isTrue();

			assertThat(run("--delete")).contains("1201개를 지웠습니다");

			assertThat(redis.hasKey(key(ended))).isFalse();
			assertThat(redis.keys(SESSION_KEY + "bulk-ended-*")).isEmpty();
			assertThat(redis.keys(SESSION_KEY + "bulk-alive-*")).hasSize(1200);
			assertThat(redis.hasKey("tickting:queue:test-script")).isTrue();
			assertThat(redis.hasKey("tickting:lock:test-script")).isTrue();
			assertThat(redis.hasKey(accountList)).isTrue();
			mockMvc.perform(get("/api/v1/users/me").cookie(alive)).andExpect(status().isOk());
		} finally {
			redis.delete(redis.keys(SESSION_KEY + "bulk-*"));
			redis.delete(Set.of("tickting:queue:test-script", "tickting:lock:test-script"));
		}
	}

	@Test
	@DisplayName("모드를 주지 않거나 Redis 에 접속하지 못하면 성공으로 끝나지 않는다")
	void failsLoudly() throws Exception {
		redisContainer.copyFileToContainer(
			MountableFile.forHostPath(Path.of("deploy/common/delete-ended-sessions.sh")), SCRIPT);

		assertThat(redisContainer.execInContainer("sh", SCRIPT).getExitCode()).isEqualTo(2);
		ExecResult unreachable = redisContainer.execInContainer("sh", "-c", "REDIS_PORT=1 sh " + SCRIPT + " --delete");
		assertThat(unreachable.getExitCode()).isEqualTo(1);
		assertThat(unreachable.getStdout()).doesNotContain("지웠습니다");
	}
}
