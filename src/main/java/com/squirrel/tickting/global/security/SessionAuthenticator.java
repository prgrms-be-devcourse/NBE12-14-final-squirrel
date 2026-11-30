package com.squirrel.tickting.global.security;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.session.data.redis.autoconfigure.SessionDataRedisProperties;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.RedisOperations;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.data.redis.serializer.GenericToStringSerializer;
import org.springframework.data.redis.serializer.RedisSerializer;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.session.Session;
import org.springframework.session.SessionRepository;
import org.springframework.session.data.redis.RedisSessionRepository;
import org.springframework.session.web.http.CookieSerializer;
import org.springframework.stereotype.Component;

/**
 * 로그인(Redis 세션)에서 세션을 만들고 끝내는 일만 한다. 계정 확인(이메일·비밀번호)은 하지 않는다.
 *
 * 세션은 Spring Session 이 Redis 에 저장하고 브라우저에는 SESSION 쿠키만 내려간다.
 * 이후 요청에서는 시큐리티가 쿠키로 세션을 찾아 SecurityContext 를 복원하므로,
 * 컨트롤러에서는 @AuthenticationPrincipal CustomUserDetails 로 받는다.
 *
 * <p><b>세션은 지우거나 번호를 바꾸지 않는다.</b> {@code HttpSession.invalidate()}, {@code changeSessionId()}, {@code deleteById} 를 쓰지 않는다.
 * Spring Session 은 요청 끝에 "키가 있는지 확인"한 뒤 따로 쓰기 때문에, 그 사이에 키가 사라지면 요청이 오류가 나거나
 * 필수 값이 빠진 세션이 새로 생겨 같은 쿠키의 요청이 모두 500 이 된다. 그래서 끝낼 때는 끝났다는 표시만 하고(session-end.lua),
 * 표시를 본 요청은 로그인하지 않은 요청으로 처리한다(SessionLifetimeFilter). 번호를 바꿔야 하면 새 세션을 만들고 옛 세션을 끝낸다.
 *
 * <p>계정의 세션을 한꺼번에 끊을 수 있도록 로그인할 때 계정별 목록에 세션 번호를 적어 둔다.
 * {@code tickting:account-sessions:{계정 종류}:{번호}} Sorted Set. 값은 세션 번호, 점수는 로그인 시각(ms). 마지막 로그인 후 최대 수명이 지나면 사라진다.
 * 목록은 로그인·비밀번호 변경·재설정 때(와 로그인 시각이 없는 세션의 첫 요청에 한 번)만 건드려서 평소 요청에는 Redis 명령이 늘지 않는다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class SessionAuthenticator {

	/** 로그인한 시각(Instant)을 담는 세션 속성. 최대 수명을 여기서부터 센다. (SessionLifetimeFilter) */
	static final String LOGIN_AT = "tickting.loginAt";
	/** 끝난 세션 표시. 있으면 로그인한 세션이 아니다. */
	static final String ENDED = "tickting.ended";
	/** Spring Session 이 Redis 해시에 속성을 담을 때 붙이는 접두사. 공개된 상수가 아니어서 여기에 적는다. */
	private static final String ATTRIBUTE_FIELD_PREFIX = "sessionAttr:";
	private static final String SESSIONS_PREFIX = "tickting:account-sessions:";
	private static final DefaultRedisScript<Long> END_SCRIPT = endScript();

	private final RedisSessionRepository sessionRepository;
	private final SessionDataRedisProperties sessionProperties;
	private final CookieSerializer cookieSerializer;
	private final StringRedisTemplate redis;
	private final AuthSessionProperties properties;
	private final Clock clock;

	/** 로그인한 계정의 새 세션을 만든다. 요청에 실려 온 세션은 끝낸다. */
	public void login(CustomUserDetails account, HttpServletRequest request, HttpServletResponse response) {
		// 로그인 전에 있던 세션은 이어 쓰지 않는다. (미리 알아낸 세션 번호로 로그인 후 세션을 가로채는 공격 방어)
		HttpSession previous = request.getSession(false);

		var authentication = UsernamePasswordAuthenticationToken.authenticated(account, null, account.getAuthorities());
		SecurityContext context = SecurityContextHolder.createEmptyContext();
		context.setAuthentication(authentication);

		Instant now = clock.instant();
		// 최대 수명이 지난 번호는 반드시 끝난 세션이라 확인 없이 뺀다.
		redis.opsForZSet().removeRangeByScore(sessionsKey(account.getAccountType(), account.getId()), 0,
			now.minus(properties.maxLifetime()).toEpochMilli());
		create(sessionRepository, context, now, request, response);
		SecurityContextHolder.setContext(context);

		if (previous != null) {
			quietly(account.getAccountType(), account.getId(), () -> end(previous.getId()));
		}
	}

	/** 지금 세션을 끝내고 SESSION 쿠키를 지운다. 같은 쿠키로는 더 이상 로그인되지 않는다. 로그인 상태가 아니어도 오류 없이 지나간다. */
	public void logout(HttpServletRequest request, HttpServletResponse response) {
		HttpSession session = request.getSession(false);
		if (session != null && session.getAttribute(ENDED) == null) {
			end(session.getId());
			// 값이 빈 쿠키는 만료된 쿠키로 내려간다.
			cookieSerializer.writeCookieValue(new CookieSerializer.CookieValue(request, response, ""));
		}
		SecurityContextHolder.clearContext();
	}

	/**
	 * 로그인한 본인이 비밀번호를 바꾼 뒤 부른다. 그 계정의 다른 세션을 끊고, 지금 로그인은 새 세션(새 쿠키)으로 옮긴다.
	 * 비밀번호는 이미 바뀌었으므로 끊지 못해도 예외를 내보내지 않는다.
	 */
	public void revokeOtherSessions(AccountType type, Long id, HttpServletRequest request, HttpServletResponse response) {
		HttpSession current = request.getSession(false);
		SecurityContext context = SecurityContextHolder.getContext();
		quietly(type, id, () -> {
			endTracked(type, id, current.getId());
			// 옛 세션을 먼저 끝내면 새 세션을 만들지 못했을 때 로그아웃되므로, 새 세션을 만든 뒤에 끝낸다.
			create(sessionRepository, context, (Instant) current.getAttribute(LOGIN_AT), request, response);
			end(current.getId());
		});
	}

	/** 비밀번호를 재설정한 뒤 부른다. 그 계정의 모든 세션을 끊는다. 끊지 못해도 예외를 내보내지 않는다. */
	public void revokeAllSessions(AccountType type, Long id, HttpServletRequest request, HttpServletResponse response) {
		quietly(type, id, () -> {
			// 이 요청이 그 계정의 세션을 싣고 왔으면 쿠키도 지운다. 목록에 없는 세션이어도 끊긴다.
			if (isLoggedInAs(type, id)) {
				logout(request, response);
			}
			endTracked(type, id, null);
		});
	}

	/**
	 * 로그인 시각이 없는 세션(이 속성이 생기기 전에 로그인)을 지금 로그인한 것으로 적고 목록에도 넣는다.
	 * 로그인한 사용자의 평소 요청에서 부르므로, 목록에 넣지 못해도 요청은 그대로 처리한다. 최대 수명은 속성만으로 센다.
	 */
	void adopt(HttpSession session, Instant now) {
		session.setAttribute(LOGIN_AT, now);
		Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
		if (authentication != null && authentication.getPrincipal() instanceof CustomUserDetails account) {
			try {
				track(sessionsKey(account.getAccountType(), account.getId()), session.getId(), now);
			} catch (RuntimeException e) {
				log.error("로그인 시각이 없던 세션을 목록에 넣지 못했습니다. type={}, memberId={}, error={}", account.getAccountType(),
					account.getId(), e.getClass().getSimpleName());
			}
		}
	}

	/**
	 * 새 세션을 바로 저장하고 SESSION 쿠키를 내린다. 목록에 먼저 적어서, 적지 못하면 세션이 만들어지지 않는다.
	 * (목록에 없는 세션은 비밀번호를 바꿔도 끊지 못한다)
	 */
	private <S extends Session> void create(SessionRepository<S> repository, SecurityContext context, Instant loginAt,
		HttpServletRequest request, HttpServletResponse response) {
		CustomUserDetails account = (CustomUserDetails) context.getAuthentication().getPrincipal();
		S session = repository.createSession();
		session.setAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY, context);
		session.setAttribute(LOGIN_AT, loginAt);
		track(sessionsKey(account.getAccountType(), account.getId()), session.getId(), loginAt);
		repository.save(session);
		cookieSerializer.writeCookieValue(new CookieSerializer.CookieValue(request, response, session.getId()));
	}

	private void track(String key, String sessionId, Instant loginAt) {
		redis.opsForZSet().add(key, sessionId, loginAt.toEpochMilli());
		redis.expire(key, properties.maxLifetime());
	}

	/**
	 * 목록의 세션을 끝낸다. 번호는 목록에 남겨 두고 최대 수명이 지나면 로그인 때 뺀다.
	 * 아직 저장되지 않았거나 끝내다 실패한 세션을 다음 비밀번호 변경 때 다시 끝내려는 것이다. 없거나 이미 끝난 세션은 아무 일도 하지 않는다.
	 */
	private void endTracked(AccountType type, Long id, String keptId) {
		redis.opsForZSet().range(sessionsKey(type, id), 0, -1).stream()
			.filter(sessionId -> !sessionId.equals(keptId))
			.forEach(this::end);
	}

	@SuppressWarnings("unchecked")
	private void end(String sessionId) {
		RedisOperations<String, Object> operations = sessionRepository.getSessionRedisOperations();
		RedisSerializer<Object> values = (RedisSerializer<Object>) operations.getHashValueSerializer();
		operations.execute(END_SCRIPT, RedisSerializer.byteArray(), new GenericToStringSerializer<>(Long.class),
			List.of(sessionProperties.getNamespace() + ":sessions:" + sessionId),
			RedisSerializer.string().serialize(ATTRIBUTE_FIELD_PREFIX + ENDED), values.serialize(Boolean.TRUE));
	}

	/** 로그에 세션 번호를 남기지 않으려고 예외는 종류만 남긴다. */
	private void quietly(AccountType type, Long id, Runnable revocation) {
		try {
			revocation.run();
		} catch (RuntimeException e) {
			log.error("계정의 이전 세션을 끊지 못했습니다. type={}, memberId={}, error={}", type, id, e.getClass().getSimpleName());
		}
	}

	private boolean isLoggedInAs(AccountType type, Long id) {
		Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
		return authentication != null && authentication.getPrincipal() instanceof CustomUserDetails account
			&& account.getAccountType() == type && account.getId().equals(id);
	}

	private static String sessionsKey(AccountType type, Long id) {
		return SESSIONS_PREFIX + type.name() + ":" + id;
	}

	private static DefaultRedisScript<Long> endScript() {
		DefaultRedisScript<Long> script = new DefaultRedisScript<>();
		script.setLocation(new ClassPathResource("redis/session-end.lua"));
		script.setResultType(Long.class);
		return script;
	}
}
