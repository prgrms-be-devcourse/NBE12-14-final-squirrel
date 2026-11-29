package com.squirrel.tickting.domain.user;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.squirrel.tickting.global.security.AccountType;
import com.squirrel.tickting.global.security.CustomUserDetails;
import com.squirrel.tickting.support.IntegrationTestSupport;
import jakarta.servlet.http.Cookie;
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;

/** 내 정보 수정. 회원은 실제 가입 API 로 만들고, 바뀐 값은 응답뿐 아니라 DB 에서도 확인한다. */
class UserUpdateMeApiTest extends IntegrationTestSupport {

	private static final String SIGNUP = "/api/v2/auth/users/signup";
	private static final String URL = "/api/v1/users/me";
	private static final String IMG = "https://cdn.example.com/profiles/5.png";

	private Cookie signupAndGetSession() throws Exception {
		MvcResult result = postJson(SIGNUP, userSignupBody("user@example.com"))
			.andExpect(status().isCreated())
			.andReturn();
		return sessionCookie(result);
	}

	private ResultActions patchMe(Cookie token, Object body) throws Exception {
		return mockMvc.perform(patch(URL)
			.cookie(token)
			.contentType(MediaType.APPLICATION_JSON)
			.content(objectMapper.writeValueAsString(body)));
	}

	/** 필수 값(이름·휴대폰)은 가입 때와 같게 채우고, 테스트가 보려는 값만 덮어쓴다. */
	private Map<String, Object> updateBody(Map<String, Object> changes) {
		Map<String, Object> body = new LinkedHashMap<>(Map.of("name", "홍길동", "phone", "01012345678"));
		body.putAll(changes);
		return body;
	}

	private Map<String, Object> savedProfile() {
		return jdbc.queryForMap("SELECT nickname, profile_img FROM user_member");
	}

	private Map<String, Object> savedContact(String email) {
		return jdbc.queryForMap("SELECT name, phone FROM user_member WHERE email = ?", email);
	}

	@Test
	@DisplayName("닉네임과 프로필 이미지를 보내면 둘 다 바뀌고, 응답에 바뀐 값과 수정 일시가 온다")
	void updateBoth() throws Exception {
		Cookie token = signupAndGetSession();
		Long userId = jdbc.queryForObject("SELECT id FROM user_member", Long.class);

		patchMe(token, updateBody(Map.of("nickname", "길동이2", "profileImg", IMG)))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.success").value(true))
			.andExpect(jsonPath("$.data.userId").value(userId))
			.andExpect(jsonPath("$.data.name").value("홍길동"))
			.andExpect(jsonPath("$.data.nickname").value("길동이2"))
			.andExpect(jsonPath("$.data.phone").value("01012345678"))
			.andExpect(jsonPath("$.data.profileImg").value(IMG))
			.andExpect(jsonPath("$.data.updatedAt").isNotEmpty());

		assertThat(savedProfile())
			.containsEntry("nickname", "길동이2")
			.containsEntry("profile_img", IMG);
	}

	@Test
	@DisplayName("이름과 휴대폰을 보내면 앞뒤 공백을 지운 값으로 바뀌고, 내 정보 조회에도 반영된다")
	void updateNameAndPhone() throws Exception {
		Cookie token = signupAndGetSession();

		patchMe(token, updateBody(Map.of("nickname", "tester", "name", "  김철수 ", "phone", "01099998888")))
			.andExpect(status().isOk());

		assertThat(savedContact("user@example.com"))
			.containsEntry("name", "김철수")
			.containsEntry("phone", "01099998888");
		mockMvc.perform(get(URL).cookie(token))
			.andExpect(jsonPath("$.data.name").value("김철수"))
			.andExpect(jsonPath("$.data.phone").value("01099998888"));
	}

	@Test
	@DisplayName("내 정보를 수정해도 다른 예매자의 이름·휴대폰은 바뀌지 않는다")
	void otherUserIsUntouched() throws Exception {
		Cookie token = signupAndGetSession();
		postJson(SIGNUP, userSignupBody("other@example.com")).andExpect(status().isCreated());

		patchMe(token, updateBody(Map.of("nickname", "tester", "name", "김철수", "phone", "01099998888")))
			.andExpect(status().isOk());

		assertThat(savedContact("other@example.com"))
			.containsEntry("name", "홍길동")
			.containsEntry("phone", "01012345678");
	}

	@ParameterizedTest
	@ValueSource(strings = {"", "javascript:alert(1)", "ftp://cdn.example.com/a.png", "profile.png", "https://cdn.example.com/a b.png",
		"http://cdn.example.com/a.png", "https://other.example.com/a.png", "https://cdn.example.com.evil.com/a.png"})
	@DisplayName("프로필 이미지가 우리 저장소의 https 주소가 아니면 400 COMMON000 이다 (지우려면 빈 문자열이 아니라 생략한다)")
	void invalidProfileImg(String profileImg) throws Exception {
		Cookie token = signupAndGetSession();

		patchMe(token, updateBody(Map.of("nickname", "길동이2", "profileImg", profileImg)))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value("COMMON000"));

		assertThat(savedProfile().get("profile_img")).isNull();
	}

	@Test
	@DisplayName("판매자 토큰으로 호출하면 403 AUTH100 이고, 번호가 같은 예매자의 값은 바뀌지 않는다")
	void sellerIsForbidden() throws Exception {
		signupAndGetSession();
		Long userId = jdbc.queryForObject("SELECT id FROM user_member", Long.class);
		Cookie seller = sessionCookie(
			new CustomUserDetails(userId, AccountType.SELLER, "OWNER", 1L));

		patchMe(seller, updateBody(Map.of("nickname", "남이바꿈")))
			.andExpect(status().isForbidden())
			.andExpect(jsonPath("$.code").value("AUTH100"));

		assertThat(savedProfile()).containsEntry("nickname", "tester");
	}
}
