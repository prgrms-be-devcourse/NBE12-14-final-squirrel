package com.squirrel.tickting.domain.queue;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;

import com.squirrel.tickting.domain.booking.BookingTestSupport;
import com.squirrel.tickting.domain.captcha.interceptor.CaptchaInterceptor;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.ResultActions;

/**
 * 대기 중인 사람에게 알려 주는 다음 상태 확인 시간이 순번에 맞게 늘어나는지.
 * 최소 2초, 최대 5초, 순번 1칸당 1초로 줄여 두고 순번 1·3·7 번의 값을 본다. (실제 설정은 순번당 10ms)
 */
class QueuePollIntervalTest extends BookingTestSupport {

	@DynamicPropertySource
	static void queueOn(DynamicPropertyRegistry registry) {
		registry.add("app.queue.enabled", () -> "true");
		registry.add("app.queue.max-active", () -> "1");
		registry.add("app.queue.poll-min", () -> "2s");
		registry.add("app.queue.poll-max", () -> "5s");
		registry.add("app.queue.poll-per-position", () -> "1s");
	}

	@Autowired
	StringRedisTemplate redis;

	@BeforeEach
	void clearQueueKeys() {
		Set<String> keys = redis.keys("tickting:queue:*");
		if (keys != null && !keys.isEmpty()) {
			redis.delete(keys);
		}
	}

	@Test
	@DisplayName("다음 확인 시간은 순번에 비례해 늘고 최소·최대 안에 머문다. 입장한 사람에게는 없다")
	void nextPollGrowsWithPositionWithinBounds() throws Exception {
		Show show = show(1);
		User admitted = signup("admitted");
		enter(admitted, show).andExpect(jsonPath("$.data.status").value("ADMITTED"))
			.andExpect(jsonPath("$.data.nextPollMs").doesNotExist());
		User[] waiting = new User[7];
		for (int i = 0; i < waiting.length; i++) {
			waiting[i] = signup("waiting" + i);
			enter(waiting[i], show);
		}

		status(waiting[0], show).andExpect(jsonPath("$.data.position").value(1))
			.andExpect(jsonPath("$.data.nextPollMs").value(2000));
		status(waiting[2], show).andExpect(jsonPath("$.data.position").value(3))
			.andExpect(jsonPath("$.data.nextPollMs").value(3000));
		status(waiting[6], show).andExpect(jsonPath("$.data.position").value(7))
			.andExpect(jsonPath("$.data.nextPollMs").value(5000));
	}

	private ResultActions enter(User user, Show show) throws Exception {
		return mockMvc.perform(post("/api/v1/schedules/" + show.scheduleId() + "/queue")
			.cookie(user.session())
			.header(CaptchaInterceptor.TOKEN_HEADER, "pass"));
	}

	private ResultActions status(User user, Show show) throws Exception {
		return mockMvc.perform(get("/api/v1/schedules/" + show.scheduleId() + "/queue").cookie(user.session()));
	}
}
