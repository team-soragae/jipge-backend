package com.soragae.jipge.domain.auth.token;

import java.time.Instant;

/**
 * 로그아웃한 세션 JWT의 차단 목록(API 명세 {@code POST /api/v1/auth/logout}, 테이블 정의서 "테이블로 만들지 않는 것").
 *
 * <p>JWT는 만료 전까지 서명만으로 유효하므로, 로그아웃한 토큰은 만료될 때까지 이 목록으로 거부한다. FastAPI도 같은
 * 저장소를 검사하므로 저장 형식을 바꿀 때는 AI 담당과 함께 바꾼다.
 */
public interface TokenBlocklist {

	/**
	 * 토큰을 만료 시각까지 차단한다. 이미 만료된 토큰은 저장하지 않는다.
	 *
	 * @param tokenId 세션 JWT의 {@code jti}
	 * @param expiresAt 세션 JWT의 {@code exp}. 차단 기록은 이 시각에 함께 사라진다.
	 */
	void block(String tokenId, Instant expiresAt);

	boolean isBlocked(String tokenId);

}
