package com.soragae.jipge.domain.auth.token;

import java.time.Instant;

/**
 * 발급한 세션 JWT.
 *
 * @param value 서명된 JWT 문자열. 세션 쿠키 값이며 로그에 남기지 않는다.
 * @param id 토큰 ID({@code jti}). 로그에서 토큰을 구분하는 데 쓴다.
 * @param issuedAt 발급 시각({@code iat})
 * @param expiresAt 만료 시각({@code exp})
 */
public record SessionToken(String value, String id, Instant issuedAt, Instant expiresAt) {

	@Override
	public String toString() {
		return "SessionToken[id=" + this.id + ", expiresAt=" + this.expiresAt + "]";
	}

}
