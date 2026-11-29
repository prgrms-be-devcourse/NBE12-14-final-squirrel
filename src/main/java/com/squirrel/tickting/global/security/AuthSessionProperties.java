package com.squirrel.tickting.global.security;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 로그인 세션 설정 (app.auth.session.*). 마지막 요청 뒤 만료(유휴)는 spring.session.timeout 이 맡는다.
 *
 * @param maxLifetime 로그인한 지 이 시간이 지나면 요청이 이어져도 세션을 끝낸다
 */
@ConfigurationProperties(prefix = "app.auth.session")
public record AuthSessionProperties(Duration maxLifetime) {
}
