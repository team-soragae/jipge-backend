package com.soragae.jipge.domain.auth.oauth2;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationRequest;
import org.springframework.security.oauth2.core.endpoint.PkceParameterNames;
import org.springframework.security.oauth2.core.oidc.endpoint.OidcParameterNames;

import com.soragae.jipge.domain.auth.token.AuthProperties;
import com.soragae.jipge.domain.auth.token.SessionSigningKey;

import jakarta.servlet.http.Cookie;

/**
 * {@link LoginRequestCookieRepository}가 인증 요청을 쿠키에 암호화해 보관하고, 변조·만료·state 불일치 쿠키를 거부하는지
 * 검증한다.
 */
class LoginRequestCookieRepositoryTest {

	private static final Instant NOW = Instant.parse("2026-12-17T03:00:00Z");

	private static final SessionSigningKey KEY = SessionSigningKey.generate();

	private final LoginRequestCookieRepository repository = repository(KEY, Clock.fixed(NOW, ZoneOffset.UTC), true);

	@Test
	void 운영_설정에서는_Secure_접두사_쿠키에_로그인_경로로만_10분_동안_보관한다() {
		// when
		MockHttpServletResponse response = save(repository);

		// then: code_verifier 같은 값이 평문으로 보이지 않는다
		String header = response.getHeader(HttpHeaders.SET_COOKIE);
		assertThat(header).startsWith("__Secure-oauth2-login=")
			.contains("Path=/api/v1/auth/oauth2", "Max-Age=600", "Secure", "HttpOnly", "SameSite=Lax")
			.doesNotContain("verifier-value")
			.doesNotContain("/chat/c_01");
		assertThat(response.getCookie(repository.cookieName()).getValue().length()).isLessThan(3500);
	}

	@Test
	void 같은_state의_콜백이면_인증_요청을_꺼내고_쿠키를_지우고_돌아갈_경로를_요청에_옮긴다() {
		// given
		Cookie cookie = save(repository).getCookie(repository.cookieName());
		MockHttpServletRequest callback = callback(cookie, "state-1");
		MockHttpServletResponse response = new MockHttpServletResponse();

		// when
		OAuth2AuthorizationRequest loaded = repository.removeAuthorizationRequest(callback, response);

		// then
		assertThat(loaded).isNotNull();
		assertThat(loaded.getState()).isEqualTo("state-1");
		assertThat(loaded.<String>getAttribute(PkceParameterNames.CODE_VERIFIER)).isEqualTo("verifier-value");
		assertThat(response.getHeader(HttpHeaders.SET_COOKIE)).startsWith("__Secure-oauth2-login=;")
			.contains("Max-Age=0");
		assertThat(ReturnToAuthorizationRequestResolver.consumeReturnTo(callback)).isEqualTo("/chat/c_01");
	}

	@Test
	void state가_다르면_인증_요청을_돌려주지_않는다() {
		Cookie cookie = save(repository).getCookie(repository.cookieName());

		assertThat(repository.loadAuthorizationRequest(callback(cookie, "other"))).isNull();
		assertThat(repository.removeAuthorizationRequest(callback(cookie, "other"), new MockHttpServletResponse()))
			.isNull();
	}

	@Test
	void 변조된_쿠키는_거부한다() {
		// given: 암호문 한 글자를 바꾼다
		String value = save(repository).getCookie(repository.cookieName()).getValue();
		char last = value.charAt(value.length() - 10);
		String tampered = value.substring(0, value.length() - 10) + (last == 'A' ? 'B' : 'A')
				+ value.substring(value.length() - 9);

		// when, then
		assertThat(repository.loadAuthorizationRequest(callback(new Cookie(repository.cookieName(), tampered), "state-1")))
			.isNull();
		assertThat(repository.loadAuthorizationRequest(callback(new Cookie(repository.cookieName(), "not-base64!"),
				"state-1")))
			.isNull();
	}

	@Test
	void 다른_키로_만든_쿠키는_거부한다() {
		// given: 서명 키가 바뀌었다(키 교체, 다른 환경)
		LoginRequestCookieRepository other = repository(SessionSigningKey.generate(),
				Clock.fixed(NOW, ZoneOffset.UTC), true);
		Cookie cookie = save(other).getCookie(other.cookieName());

		// when, then
		assertThat(repository.loadAuthorizationRequest(callback(cookie, "state-1"))).isNull();
	}

	@Test
	void 만료된_쿠키는_거부한다() {
		// given: 10분 넘게 지나 다시 보낸다(브라우저가 Max-Age를 지키지 않았거나 쿠키를 복사해 보냈다)
		Cookie cookie = save(repository).getCookie(repository.cookieName());
		LoginRequestCookieRepository later = repository(KEY,
				Clock.fixed(NOW.plus(Duration.ofMinutes(10)).plusSeconds(1), ZoneOffset.UTC), true);

		// when, then
		assertThat(later.loadAuthorizationRequest(callback(cookie, "state-1"))).isNull();
	}

	@Test
	void 로컬_설정에서는_접두사_없는_쿠키를_쓴다() {
		LoginRequestCookieRepository local = repository(KEY, Clock.fixed(NOW, ZoneOffset.UTC), false);

		assertThat(save(local).getHeader(HttpHeaders.SET_COOKIE)).startsWith("oauth2-login=").doesNotContain("Secure");
	}

	private static MockHttpServletResponse save(LoginRequestCookieRepository target) {
		OAuth2AuthorizationRequest request = OAuth2AuthorizationRequest.authorizationCode()
			.authorizationUri("https://accounts.google.com/o/oauth2/v2/auth")
			.clientId("client-id")
			.redirectUri("http://localhost/api/v1/auth/oauth2/callback/google")
			.scopes(Set.of("openid", "profile", "email"))
			.state("state-1")
			.additionalParameters(Map.of(OidcParameterNames.NONCE, "nonce-hash",
					PkceParameterNames.CODE_CHALLENGE, "challenge", PkceParameterNames.CODE_CHALLENGE_METHOD, "S256"))
			.attributes(Map.of("registration_id", "google", OidcParameterNames.NONCE, "nonce-value",
					PkceParameterNames.CODE_VERIFIER, "verifier-value",
					ReturnToAuthorizationRequestResolver.RETURN_TO_ATTRIBUTE, "/chat/c_01"))
			.build();
		MockHttpServletResponse response = new MockHttpServletResponse();
		target.saveAuthorizationRequest(request, new MockHttpServletRequest(), response);
		return response;
	}

	private static MockHttpServletRequest callback(Cookie cookie, String state) {
		MockHttpServletRequest request = new MockHttpServletRequest();
		request.setCookies(cookie);
		request.setParameter("state", state);
		return request;
	}

	private static LoginRequestCookieRepository repository(SessionSigningKey key, Clock clock, boolean secure) {
		AuthProperties properties = new AuthProperties(
				new AuthProperties.Jwt(null, true, "jipge-backend", "jipge", Duration.ofMinutes(30)),
				new AuthProperties.Refresh(Duration.ofDays(14), Duration.ofSeconds(30), Duration.ofDays(30), 5),
				new AuthProperties.Cookie(secure));
		return new LoginRequestCookieRepository(key, properties, clock);
	}

}
