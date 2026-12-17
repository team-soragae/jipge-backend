package com.soragae.jipge.domain.auth.token;

/**
 * 기기 세션이 아직 살아 있는지 확인한다. 세션 JWT를 검증할 때 쓴다.
 *
 * <p>세션 JWT는 서명만으로는 만료 전까지 유효하다. 로그아웃·재사용 감지로 기기 세션을 지우면 그 세션의 JWT도 즉시
 * 거부되도록, 검증할 때마다 JWT의 {@code sid}로 세션이 있는지 확인한다. FastAPI도 같은 키로 확인한다.
 */
@FunctionalInterface
public interface ActiveSessions {

	/** 기기 세션이 있으면 {@code true}. 로그아웃했거나 만료·폐기된 세션이면 {@code false}다. */
	boolean isActive(String sessionId);

}
