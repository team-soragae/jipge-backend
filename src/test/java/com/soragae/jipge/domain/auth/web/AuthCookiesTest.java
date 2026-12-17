package com.soragae.jipge.domain.auth.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import com.soragae.jipge.domain.auth.token.AuthProperties;

import jakarta.servlet.http.Cookie;

/**
 * {@link AuthCookies}가 운영(HTTPS)과 로컬(HTTP)에 맞는 이름·속성으로 인증 쿠키를 쓰고 지우는지 검증한다.
 */
class AuthCookiesTest {

	@Test
	void 운영에서는_접두어와_Secure를_붙여_쓴다() {
		// given
		AuthCookies cookies = cookies(true);
		MockHttpServletResponse response = new MockHttpServletResponse();

		// when
		cookies.writeSession(response, "jwt", Duration.ofMinutes(30));
		cookies.writeRefresh(response, "refresh-token", Duration.ofDays(14));

		// then
		assertThat(response.getHeaders(HttpHeaders.SET_COOKIE)).containsExactly(
				"__Host-session=jwt; Path=/; Max-Age=1800; Expires=" + expires(response, 0)
						+ "; Secure; HttpOnly; SameSite=Lax",
				"__Secure-refresh=refresh-token; Path=/api/v1/auth; Max-Age=1209600; Expires=" + expires(response, 1)
						+ "; Secure; HttpOnly; SameSite=Lax");
	}

	@Test
	void 로컬에서는_접두어와_Secure_없이_쓴다() {
		// given
		AuthCookies cookies = cookies(false);
		MockHttpServletResponse response = new MockHttpServletResponse();

		// when
		cookies.writeSession(response, "jwt", Duration.ofMinutes(30));

		// then
		assertThat(response.getHeader(HttpHeaders.SET_COOKIE)).startsWith("session=jwt; Path=/; Max-Age=1800")
			.doesNotContain("Secure")
			.contains("HttpOnly", "SameSite=Lax");
	}

	@Test
	void 지울_때는_같은_이름과_경로로_유효_기간을_0으로_보낸다() {
		// given
		MockHttpServletResponse response = new MockHttpServletResponse();

		// when
		cookies(true).clear(response);

		// then
		assertThat(response.getHeaders(HttpHeaders.SET_COOKIE)).satisfiesExactly(
				(session) -> assertThat(session).startsWith("__Host-session=; Path=/; Max-Age=0"),
				(refresh) -> assertThat(refresh).startsWith("__Secure-refresh=; Path=/api/v1/auth; Max-Age=0"));
	}

	@Test
	void 요청에서_인증_쿠키를_읽고_빈_값은_없는_것으로_본다() {
		// given
		MockHttpServletRequest request = new MockHttpServletRequest();
		request.setCookies(new Cookie("__Host-session", "jwt"), new Cookie("__Secure-refresh", ""));

		// when, then
		assertThat(cookies(true).readSession(request)).contains("jwt");
		assertThat(cookies(true).readRefresh(request)).isEmpty();
		assertThat(cookies(false).readSession(request)).isEmpty();
	}

	private static AuthCookies cookies(boolean secure) {
		return new AuthCookies(new AuthProperties(
				new AuthProperties.Jwt(null, true, "jipge-backend", "jipge", Duration.ofMinutes(30)),
				new AuthProperties.Refresh(Duration.ofDays(14), Duration.ofSeconds(10), Duration.ofDays(30), 5),
				new AuthProperties.Cookie(secure)));
	}

	/** {@code Expires}는 실제 현재 시각 기준이라 응답에서 그대로 꺼내 비교한다. */
	private static String expires(MockHttpServletResponse response, int index) {
		String header = response.getHeaders(HttpHeaders.SET_COOKIE).get(index);
		int start = header.indexOf("Expires=") + "Expires=".length();
		return header.substring(start, header.indexOf(';', start));
	}

}
