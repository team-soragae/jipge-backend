package com.soragae.jipge.domain.auth.oauth2;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.web.util.UriComponents;
import org.springframework.web.util.UriComponentsBuilder;
import org.springframework.web.util.UriUtils;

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
	void 돌아갈_경로를_세션에_보관한다() throws Exception {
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
	void 구글_화면에서_로그인을_취소하면_로그인_화면에_취소를_알리고_로그인_세션을_지운다() throws Exception {
		// given: 로그인을 시작해 세션에 인증 요청(state)이 보관된 상태
		MvcResult started = mockMvc.perform(get(START_URI)).andReturn();
		MockHttpSession session = (MockHttpSession) started.getRequest().getSession(false);
		String state = param(locationOf(started), "state");
		// 로그인 세션은 5분만 유지한다(기본 30분이면 시작 URL 반복 호출로 메모리에 쌓인다)
		assertThat(session.getMaxInactiveInterval()).isEqualTo(300);

		// when: 구글이 동의 거부를 콜백으로 알린다
		mockMvc.perform(get(CALLBACK_URI).session(session).param("error", "access_denied").param("state", state))
			.andExpect(status().isFound())
			.andExpect(redirectedUrl("/login?error=OAUTH_CANCELED"));

		// then
		assertThat(session.isInvalid()).isTrue();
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
		MockHttpSession session = (MockHttpSession) started.getRequest().getSession(false);

		// when / then: 다른 사이트가 만든 콜백(CSRF)은 세션의 state와 맞지 않는다
		mockMvc.perform(get(CALLBACK_URI).session(session).param("code", "code").param("state", "other-state"))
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

	private static Object returnToOf(MvcResult result) {
		MockHttpSession session = (MockHttpSession) result.getRequest().getSession(false);
		assertThat(session).isNotNull();
		return session.getAttribute(ReturnToAuthorizationRequestResolver.RETURN_TO_SESSION_ATTRIBUTE);
	}

}
