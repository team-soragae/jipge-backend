package com.soragae.jipge.domain.auth.web;

import java.time.Duration;
import java.util.Optional;

import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.util.WebUtils;

import com.soragae.jipge.domain.auth.token.AuthProperties;

import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * 인증 쿠키를 읽고 쓴다(API 명세 "회원 인증", "리프레시", "비회원", "로컬 개발").
 *
 * <table>
 *   <tr><th>쿠키</th><th>운영(HTTPS)</th><th>로컬(HTTP)</th><th>Path</th><th>유효 기간</th></tr>
 *   <tr><td>세션 JWT</td><td>{@code __Host-session}</td><td>{@code session}</td><td>{@code /}</td><td>14일</td></tr>
 *   <tr><td>리프레시</td><td>{@code __Secure-refresh}</td><td>{@code refresh}</td><td>{@value #REFRESH_COOKIE_PATH}</td>
 *       <td>14일</td></tr>
 *   <tr><td>비회원</td><td>{@code __Host-guest}</td><td>{@code guest}</td><td>{@code /}</td><td>24시간</td></tr>
 * </table>
 *
 * <ul>
 *   <li>모두 {@code HttpOnly}라 JavaScript가 읽을 수 없다(XSS로 토큰을 빼 가지 못한다).</li>
 *   <li>{@code SameSite=Lax}: 다른 사이트에서 링크로 들어오거나 구글 로그인 후 돌아올 때(최상위 이동)는 쿠키를 보내고,
 *       다른 사이트가 보내는 POST 요청에는 보내지 않는다. CSRF는 #10의 이중 제출 검사로 한 번 더 막는다.</li>
 *   <li>세션 쿠키는 JWT(30분)보다 오래 유지한다. 만료된 JWT도 요청에 실려야 서버가 "만료된 회원"으로 판단해 401로
 *       응답하고, 프론트엔드가 재발급할 수 있다. 쿠키가 먼저 사라지면 회원이 비회원으로 처리된다.</li>
 *   <li>리프레시 쿠키는 재발급·로그아웃 경로({@value #REFRESH_COOKIE_PATH})에만 전송되어 노출을 줄인다.</li>
 *   <li>{@code __Host-} 쿠키는 {@code Secure}, {@code Path=/}, {@code Domain} 없음이 필수이며 다른 하위 도메인이 덮어쓸
 *       수 없다. 브라우저는 HTTP에서 이런 쿠키를 저장하지 않으므로 로컬에서는 접두어와 {@code Secure}를 뺀다.</li>
 * </ul>
 */
@Component
public class AuthCookies {

	/** 리프레시 쿠키를 보낼 경로. 재발급·로그아웃 API가 이 아래에 있다. */
	public static final String REFRESH_COOKIE_PATH = "/api/v1/auth";

	private static final String SESSION_COOKIE = "session";

	private static final String REFRESH_COOKIE = "refresh";

	private static final String GUEST_COOKIE = "guest";

	private static final String SAME_SITE = "Lax";

	private final boolean secure;

	private final String sessionCookieName;

	private final String refreshCookieName;

	private final String guestCookieName;

	public AuthCookies(AuthProperties properties) {
		this.secure = properties.cookie().secure();
		this.sessionCookieName = this.secure ? "__Host-" + SESSION_COOKIE : SESSION_COOKIE;
		this.refreshCookieName = this.secure ? "__Secure-" + REFRESH_COOKIE : REFRESH_COOKIE;
		this.guestCookieName = this.secure ? "__Host-" + GUEST_COOKIE : GUEST_COOKIE;
	}

	public String sessionCookieName() {
		return this.sessionCookieName;
	}

	public String refreshCookieName() {
		return this.refreshCookieName;
	}

	public Optional<String> readSession(HttpServletRequest request) {
		return read(request, this.sessionCookieName);
	}

	public Optional<String> readRefresh(HttpServletRequest request) {
		return read(request, this.refreshCookieName);
	}

	/** 비회원 쿠키에 담긴 비회원 ID를 읽는다. 세션이 유효한지는 확인하지 않는다. */
	public Optional<String> readGuest(HttpServletRequest request) {
		return read(request, this.guestCookieName);
	}

	/**
	 * 세션 JWT 쿠키를 쓴다.
	 *
	 * @param maxAge 쿠키 유효 기간. JWT가 아니라 기기 세션의 유효 기간을 준다(JWT 만료는 {@code exp}로 판단한다).
	 */
	public void writeSession(HttpServletResponse response, String value, Duration maxAge) {
		add(response, this.sessionCookieName, value, "/", maxAge);
	}

	/**
	 * 리프레시 쿠키를 쓴다.
	 *
	 * @param maxAge 쿠키 유효 기간. 기기 세션의 유효 기간을 준다.
	 */
	public void writeRefresh(HttpServletResponse response, String value, Duration maxAge) {
		add(response, this.refreshCookieName, value, REFRESH_COOKIE_PATH, maxAge);
	}

	/** 비회원 쿠키를 쓴다. 로그아웃해도 지우지 않는다. 지우면 로그인과 로그아웃으로 질문 횟수를 되돌릴 수 있다. */
	public void writeGuest(HttpServletResponse response, String guestId, Duration maxAge) {
		add(response, this.guestCookieName, guestId, "/", maxAge);
	}

	/** 회원의 두 쿠키(세션 JWT, 리프레시)를 모두 지운다. 브라우저는 이름·Path가 같은 쿠키를 {@code Max-Age=0}으로 받으면 삭제한다. */
	public void clear(HttpServletResponse response) {
		add(response, this.sessionCookieName, "", "/", Duration.ZERO);
		add(response, this.refreshCookieName, "", REFRESH_COOKIE_PATH, Duration.ZERO);
	}

	private void add(HttpServletResponse response, String name, String value, String path, Duration maxAge) {
		ResponseCookie cookie = ResponseCookie.from(name, value)
			.httpOnly(true)
			.secure(this.secure)
			.sameSite(SAME_SITE)
			.path(path)
			.maxAge(maxAge)
			.build();
		response.addHeader(HttpHeaders.SET_COOKIE, cookie.toString());
	}

	private static Optional<String> read(HttpServletRequest request, String name) {
		Cookie cookie = WebUtils.getCookie(request, name);
		return Optional.ofNullable(cookie).map(Cookie::getValue).filter(StringUtils::hasText);
	}

}
