package com.soragae.jipge.domain.auth.oauth2;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.time.Instant;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationRequest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.web.util.UriComponents;
import org.springframework.web.util.UriComponentsBuilder;
import org.springframework.web.util.UriUtils;

import com.soragae.jipge.domain.auth.history.LoginHistoryRepository;

import jakarta.servlet.http.Cookie;

/**
 * 구글 로그인 시작과 콜백 실패 흐름을 실제 Security 필터 체인으로 검증한다(jipge-infra DB 필요).
 *
 * <p>콜백 성공은 구글과 토큰을 교환해야 하므로 여기서 다루지 않고, 성공 후 처리는 {@link OAuth2LoginSuccessHandlerTest},
 * 회원 연결은 {@link MemberOidcUserServiceTest}에서 검증한다. 테스트는 기본 프로필로 실행되어 프론트엔드 주소가 비어
 * 있으므로, 리다이렉트는 상대 경로다.
 */
@SpringBootTest
@AutoConfigureMockMvc
class OAuth2LoginFlowTest {

	private static final String START_URI = "/api/v1/auth/oauth2/google";

	private static final String CALLBACK_URI = "/api/v1/auth/oauth2/callback/google";

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private LoginRequestCookieRepository repository;

	@Autowired
	private LoginHistoryRepository loginHistoryRepository;

	private final Instant startedAt = Instant.now();

	/** 콜백 실패로 남은 로그인 기록을 지운다. */
	@AfterEach
	void deleteLoginHistories() {
		loginHistoryRepository.deleteAll(loginHistoryRepository.findAll()
			.stream()
			.filter((history) -> history.getMemberId() == null && !history.getCreatedAt().isBefore(startedAt))
			.toList());
	}

	@Test
	void 로그인을_시작하면_PKCE와_nonce를_담아_구글_로그인으로_보낸다() throws Exception {
		// when
		MvcResult result = mockMvc.perform(get(START_URI).param("returnTo", "/chat/c_01"))
			.andExpect(status().isFound())
			.andReturn();

		// then
		UriComponents location = locationOf(result);
		assertThat(location.getHost()).isEqualTo("accounts.google.com");
		assertThat(param(location, "response_type")).isEqualTo("code");
		assertThat(param(location, "redirect_uri")).isEqualTo("http://localhost" + CALLBACK_URI);
		assertThat(param(location, "scope")).isEqualTo("openid profile email");
		assertThat(param(location, "state")).isNotBlank();
		assertThat(param(location, "nonce")).isNotBlank();
		assertThat(param(location, "code_challenge")).isNotBlank();
		assertThat(param(location, "code_challenge_method")).isEqualTo("S256");
	}

	@Test
	void 인증_요청을_서버_세션이_아닌_암호화한_쿠키에_10분_동안_보관한다() throws Exception {
		// when
		MvcResult result = mockMvc.perform(get(START_URI).param("returnTo", "/chat/c_01")).andReturn();

		// then: 서버에 로그인 대기 상태가 남지 않는다
		assertThat(result.getRequest().getSession(false)).isNull();
		assertThat(result.getResponse().getHeaders(HttpHeaders.SET_COOKIE)).singleElement()
			.satisfies((cookie) -> assertThat(cookie).startsWith(repository.cookieName() + "=")
				.contains("Path=/api/v1/auth/oauth2", "Max-Age=600", "HttpOnly", "SameSite=Lax")
				.doesNotContain("JSESSIONID")
				.doesNotContain("/chat/c_01"));
		// 쿠키 한 개의 브라우저 저장 한도(4096바이트)보다 충분히 작다
		assertThat(loginCookieOf(result).getValue().length()).isLessThan(3500);
	}

	@Test
	void 돌아갈_경로를_인증_요청과_함께_보관한다() throws Exception {
		// when
		MvcResult result = mockMvc.perform(get(START_URI).param("returnTo", "/chat/c_01")).andReturn();

		// then
		assertThat(returnToOf(result)).isEqualTo("/chat/c_01");
	}

	@Test
	void 다른_사이트로_가는_경로는_메인_화면으로_바꿔_보관한다() throws Exception {
		// when
		MvcResult result = mockMvc.perform(get(START_URI).param("returnTo", "//evil.example")).andReturn();

		// then
		assertThat(returnToOf(result)).isEqualTo(ReturnPaths.DEFAULT_PATH);
	}

	@Test
	void 등록되지_않은_제공자는_404로_응답한다() throws Exception {
		mockMvc.perform(get("/api/v1/auth/oauth2/kakao")).andExpect(status().isNotFound());
	}

	@Test
	void Security_기본_로그인_화면을_만들지_않는다() throws Exception {
		mockMvc.perform(get("/login")).andExpect(status().isNotFound());
	}

	@Test
	void 구글_화면에서_로그인을_취소하면_로그인_화면에_취소를_알리고_로그인_쿠키를_지운다() throws Exception {
		// given: 로그인을 시작해 쿠키에 인증 요청(state)이 보관된 상태
		MvcResult started = mockMvc.perform(get(START_URI)).andReturn();
		String state = param(locationOf(started), "state");

		// when: 구글이 동의 거부를 콜백으로 알린다
		MvcResult result = mockMvc
			.perform(get(CALLBACK_URI).cookie(loginCookieOf(started))
				.param("error", "access_denied")
				.param("state", state))
			.andExpect(status().isFound())
			.andExpect(redirectedUrl("/login?error=OAUTH_CANCELED"))
			.andReturn();

		// then
		assertThat(result.getResponse().getHeaders(HttpHeaders.SET_COOKIE))
			.anySatisfy((cookie) -> assertThat(cookie).startsWith(repository.cookieName() + "=;").contains("Max-Age=0"));
		assertThat(result.getRequest().getSession(false)).isNull();
	}

	@Test
	void 로그인을_취소하면_돌아갈_화면을_로그인_화면에_넘긴다() throws Exception {
		// given: 대화 화면에서 로그인을 시작했다
		MvcResult started = mockMvc.perform(get(START_URI).param("returnTo", "/chat/c_01")).andReturn();
		String state = param(locationOf(started), "state");

		// when, then: 다시 로그인하면 대화 화면으로 돌아갈 수 있다
		mockMvc
			.perform(get(CALLBACK_URI).cookie(loginCookieOf(started))
				.param("error", "access_denied")
				.param("state", state))
			.andExpect(redirectedUrl("/login?error=OAUTH_CANCELED&returnTo=%2Fchat%2Fc_01"));
	}

	@Test
	void 시작하지_않은_로그인의_콜백은_실패로_처리한다() throws Exception {
		mockMvc.perform(get(CALLBACK_URI).param("code", "forged-code").param("state", "forged-state"))
			.andExpect(status().isFound())
			.andExpect(redirectedUrl("/login?error=OAUTH_FAILED"));
	}

	@Test
	void state가_다른_콜백은_실패로_처리한다() throws Exception {
		// given
		MvcResult started = mockMvc.perform(get(START_URI)).andReturn();

		// when / then: 다른 사이트가 만든 콜백(CSRF)은 브라우저 쿠키의 state와 맞지 않는다
		mockMvc
			.perform(get(CALLBACK_URI).cookie(loginCookieOf(started)).param("code", "code").param("state", "other-state"))
			.andExpect(status().isFound())
			.andExpect(redirectedUrl("/login?error=OAUTH_FAILED"));
	}

	private static UriComponents locationOf(MvcResult result) {
		String location = result.getResponse().getHeader(HttpHeaders.LOCATION);
		assertThat(location).isNotNull();
		return UriComponentsBuilder.fromUriString(location).build();
	}

	/** 쿼리 값을 디코딩해 돌려준다. state는 Base64 패딩({@code =})이, scope는 공백이 인코딩되어 있다. */
	private static String param(UriComponents location, String name) {
		String value = location.getQueryParams().getFirst(name);
		assertThat(value).as("query parameter %s", name).isNotNull();
		return UriUtils.decode(value, StandardCharsets.UTF_8);
	}

	private Cookie loginCookieOf(MvcResult result) {
		Cookie cookie = result.getResponse().getCookie(repository.cookieName());
		assertThat(cookie).isNotNull();
		return cookie;
	}

	/** 시작 응답의 쿠키를 콜백처럼 다시 보내 보관된 돌아갈 경로를 꺼낸다. */
	private Object returnToOf(MvcResult result) {
		MockHttpServletRequest callback = new MockHttpServletRequest();
		callback.setCookies(loginCookieOf(result));
		callback.setParameter("state", param(locationOf(result), "state"));
		OAuth2AuthorizationRequest authorizationRequest = repository.loadAuthorizationRequest(callback);
		assertThat(authorizationRequest).isNotNull();
		return authorizationRequest.getAttribute(ReturnToAuthorizationRequestResolver.RETURN_TO_ATTRIBUTE);
	}

}
