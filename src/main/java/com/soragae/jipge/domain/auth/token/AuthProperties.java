package com.soragae.jipge.domain.auth.token;

import java.time.Duration;

import org.jspecify.annotations.Nullable;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.util.Assert;

/**
 * 회원 인증(세션 JWT, 리프레시 토큰, 인증 쿠키) 설정. 값은 {@code jipge.auth.*}에 둔다(API 명세 "공통", D-08).
 *
 * @param jwt 세션 JWT 서명·검증 설정
 * @param refresh 리프레시 토큰 설정
 * @param cookie 인증 쿠키 설정
 */
@ConfigurationProperties("jipge.auth")
public record AuthProperties(Jwt jwt, Refresh refresh, Cookie cookie) {

	public AuthProperties {
		Assert.notNull(jwt, "jipge.auth.jwt must be set");
		Assert.notNull(refresh, "jipge.auth.refresh must be set");
		Assert.notNull(cookie, "jipge.auth.cookie must be set");
	}

	/**
	 * 세션 JWT 설정. FastAPI도 같은 {@code issuer}·{@code audience}로 검증하므로, 바꿀 때는 AI 담당과 함께 바꾼다.
	 *
	 * @param privateKey RS256 서명용 RSA 개인키(PKCS#8). PEM 전체 또는 머리글·줄바꿈을 뺀 Base64 한 줄. 비어 있으면
	 *        {@code ephemeralKeyAllowed}일 때만 서버 시작 시 임시 키를 만든다.
	 * @param ephemeralKeyAllowed 개인키가 없을 때 임시 키를 허용할지. 로컬·테스트 전용이며, 임시 키는 서버를 재시작하면
	 *        바뀌어 이전에 발급한 세션이 모두 무효가 된다.
	 * @param issuer {@code iss} 클레임
	 * @param audience {@code aud} 클레임
	 * @param sessionTtl 세션 JWT와 세션 쿠키의 유효 기간(명세: 30분)
	 */
	public record Jwt(@Nullable String privateKey, boolean ephemeralKeyAllowed, String issuer, String audience,
			Duration sessionTtl) {

		public Jwt {
			Assert.hasText(issuer, "jipge.auth.jwt.issuer must not be blank");
			Assert.hasText(audience, "jipge.auth.jwt.audience must not be blank");
			Assert.isTrue(sessionTtl != null && sessionTtl.isPositive(),
					"jipge.auth.jwt.session-ttl must be positive");
		}

	}

	/**
	 * 리프레시 토큰 설정.
	 *
	 * @param ttl 기기 세션, 리프레시 토큰, 인증 쿠키의 유효 기간(명세: 14일). 회전할 때마다 새로 시작한다.
	 * @param reuseGrace 회전된(이미 쓴) 리프레시 토큰을 한 번 더 받아 주는 시간. 응답을 받지 못해 다시 요청하거나 여러
	 *        요청이 동시에 재발급하면 늦은 요청은 이미 회전된 토큰을 보내므로, 이 시간 안이면 새 토큰을 발급한다. 시간이
	 *        지나서 들어오면 탈취로 보고 기기 세션을 지운다.
	 * @param maxLifetime 기기 세션의 최대 수명. 재발급으로 계속 연장해도 로그인한 시각부터 이 기간이 지나면 다시
	 *        로그인해야 한다. 토큰이 탈취되었을 때 영구히 쓰이지 않게 한다. {@code ttl}보다 짧을 수 없다.
	 * @param maxSessions 회원 한 명이 동시에 유지할 수 있는 기기 세션 수. 넘으면 가장 오래된 세션부터 지운다.
	 */
	public record Refresh(Duration ttl, Duration reuseGrace, Duration maxLifetime, int maxSessions) {

		public Refresh {
			Assert.isTrue(ttl != null && ttl.isPositive(), "jipge.auth.refresh.ttl must be positive");
			Assert.isTrue(reuseGrace != null && !reuseGrace.isNegative() && reuseGrace.compareTo(ttl) < 0,
					"jipge.auth.refresh.reuse-grace must be zero or positive and shorter than ttl");
			Assert.isTrue(maxLifetime != null && maxLifetime.compareTo(ttl) >= 0,
					"jipge.auth.refresh.max-lifetime must not be shorter than ttl");
			Assert.isTrue(maxSessions > 0, "jipge.auth.refresh.max-sessions must be positive");
		}

	}

	/**
	 * 인증 쿠키 설정.
	 *
	 * @param secure HTTPS 전용 쿠키로 발급할지. 켜면 이름에 {@code __Host-}·{@code __Secure-} 접두어와
	 *        {@code Secure} 속성을 붙인다. 브라우저는 HTTP에서 이런 쿠키를 저장하지 않으므로 로컬 HTTP 개발에서만 끈다.
	 */
	public record Cookie(boolean secure) {

	}

}
