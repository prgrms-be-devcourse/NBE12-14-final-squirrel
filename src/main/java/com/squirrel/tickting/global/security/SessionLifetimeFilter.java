package com.squirrel.tickting.global.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import java.io.IOException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * 끝난 세션과 로그인한 지 최대 수명이 지난 세션의 요청을 로그인하지 않은 요청으로 만든다. 인증이 필요한 경로는 평소와 같은 401 이 나간다.
 * 최대 수명이 필요한 이유: 유휴 만료만 있으면 요청이 이어지는 한 세션이 끝없이 연장된다.
 *
 * <p>끊긴 세션의 요청에는 쿠키를 건드리지 않는다. 비밀번호를 바꾼 브라우저의 다른 요청이 옛 쿠키로 늦게 답하며 새 쿠키를 지우면 안 된다.
 *
 * <p>세션은 스프링 MVC 가 요청마다 어차피 읽어서, 여기서 보는 것 때문에 Redis 명령이 늘지 않는다. (로그인 시각이 없는 세션의 첫 요청만 목록에 넣는다)
 * 빈으로 만들지 않는다. 빈이면 서블릿 필터로도 등록되어 시큐리티 필터 체인 밖에서 돈다.
 */
@RequiredArgsConstructor
class SessionLifetimeFilter extends OncePerRequestFilter {

	/**
	 * 끝난 세션의 요청이 오면 만료를 유휴 30분에서 "마지막 요청 후 이 시간"으로 줄인다. 가장 오래 걸리는 요청(결제 승인)보다 충분히 길게 둔다. (임시값)
	 * 사라지는 시각을 고정하지 않는 이유: 스프링 세션은 요청 끝에 두 번까지 저장하는데, 그 사이에 키가 만료되면 그 요청이 오류가 나고
	 * 필수 값이 빠진 세션이 생길 수 있다. 그래서 요청이 처리되는 동안에는 키가 사라지지 않게 한다.
	 */
	private static final Duration ENDED_IDLE_TIMEOUT = Duration.ofMinutes(5);

	private final Clock clock;
	private final Duration maxLifetime;
	private final SessionAuthenticator sessionAuthenticator;

	@Override
	protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
		throws ServletException, IOException {
		HttpSession session = request.getSession(false);
		if (session != null) {
			Instant now = clock.instant();
			if (session.getAttribute(SessionAuthenticator.ENDED) != null) {
				session.setMaxInactiveInterval((int) ENDED_IDLE_TIMEOUT.toSeconds());
				SecurityContextHolder.clearContext();
			} else if (!(session.getAttribute(SessionAuthenticator.LOGIN_AT) instanceof Instant loginAt)) {
				// 이 속성이 생기기 전에 로그인한 세션이다. 로그아웃시키지 않고 지금부터 센다.
				sessionAuthenticator.adopt(session, now);
			} else if (!now.isBefore(loginAt.plus(maxLifetime))) {
				sessionAuthenticator.logout(request, response);
			}
		}
		filterChain.doFilter(request, response);
	}

	/** 오류·비동기 처리로 다시 들어온 요청도 시큐리티가 세션에서 로그인 정보를 다시 읽으므로 똑같이 확인한다. */
	@Override
	protected boolean shouldNotFilterErrorDispatch() {
		return false;
	}

	@Override
	protected boolean shouldNotFilterAsyncDispatch() {
		return false;
	}
}
