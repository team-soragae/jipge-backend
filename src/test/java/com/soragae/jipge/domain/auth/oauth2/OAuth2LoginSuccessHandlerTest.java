package com.soragae.jipge.domain.auth.oauth2;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import java.time.Instant;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.oauth2.core.oidc.OidcIdToken;
import org.springframework.security.oauth2.core.oidc.user.DefaultOidcUser;
import org.springframework.security.oauth2.core.oidc.user.OidcUserAuthority;

import com.soragae.jipge.domain.auth.history.LoginHistoryService;
import com.soragae.jipge.domain.auth.history.LoginResult;
import com.soragae.jipge.domain.auth.service.AuthSessionService;
import com.soragae.jipge.domain.auth.service.GuestLoginMigrator;
import com.soragae.jipge.domain.member.dto.LoginMember;
import com.soragae.jipge.domain.member.entity.MemberRole;
import com.soragae.jipge.domain.member.entity.MemberStatus;
import com.soragae.jipge.global.config.FrontendProperties;

/**
 * {@link OAuth2LoginSuccessHandler}가 인증 쿠키 발급을 요청하고, 회원의 가입 단계와 돌아갈 경로에 맞는 화면으로
 * 보내는지 검증한다. 쿠키 내용은 {@code AuthSessionFlowTest}에서 검증한다.
 */
class OAuth2LoginSuccessHandlerTest {

	private static final Instant NOW = Instant.parse("2026-12-16T03:00:00Z");

	private final AuthSessionService authSessionService = mock(AuthSessionService.class);

	private final GuestLoginMigrator guestLoginMigrator = mock(GuestLoginMigrator.class);

	private final LoginHistoryService loginHistoryService = mock(LoginHistoryService.class);

	private final OAuth2LoginSuccessHandler handler = new OAuth2LoginSuccessHandler(authSessionService, guestLoginMigrator,
			loginHistoryService, new LoginRedirector(new FrontendProperties("")));

	@Test
	void 약관_동의_전_회원에게도_로그인_상태를_시작한다() throws Exception {
		// given
		MockHttpServletRequest request = callbackRequest("/chat/c_01");
		MockHttpServletResponse response = new MockHttpServletResponse();

		// when
		handler.onAuthenticationSuccess(request, response, authentication(MemberStatus.PENDING));

		// then
		verify(authSessionService).start(request, response, 1L, MemberRole.USER, MemberStatus.PENDING);
		verify(guestLoginMigrator).moveConversation(request, 1L, "/chat/c_01");
		verify(loginHistoryService).record(request, "google", 1L, LoginResult.SUCCESS);
	}

	@Test
	void 로그인_상태를_시작하지_못하면_로그인_실패로_알린다() throws Exception {
		// given: 기기 세션을 저장할 Valkey가 응답하지 않는다
		willThrow(new QueryTimeoutException("timeout")).given(authSessionService)
			.start(any(), any(), any(Long.class), any(), any());
		MockHttpServletRequest request = callbackRequest("/chat/c_01");
		MockHttpServletResponse response = new MockHttpServletResponse();

		// when
		handler.onAuthenticationSuccess(request, response, authentication(MemberStatus.ACTIVE));

		// then
		assertThat(response.getRedirectedUrl()).isEqualTo("/login?error=OAUTH_FAILED&returnTo=%2Fchat%2Fc_01");
		verifyNoInteractions(guestLoginMigrator);
		verify(loginHistoryService).record(request, "google", 1L, LoginResult.FAIL);
	}

	@Test
	void 예상하지_못한_오류도_로그인_실패로_알린다() throws Exception {
		// given
		willThrow(new IllegalStateException("unexpected")).given(authSessionService)
			.start(any(), any(), any(Long.class), any(), any());
		MockHttpServletResponse response = new MockHttpServletResponse();

		// when
		handler.onAuthenticationSuccess(callbackRequest("/chat/c_01"), response, authentication(MemberStatus.ACTIVE));

		// then: JSON 500 대신 로그인 화면으로 보낸다
		assertThat(response.getRedirectedUrl()).isEqualTo("/login?error=OAUTH_FAILED&returnTo=%2Fchat%2Fc_01");
	}

	@Test
	void 약관_동의_전_회원은_동의_화면으로_보내며_돌아갈_경로를_넘긴다() throws Exception {
		// given
		MockHttpServletRequest request = callbackRequest("/chat/c_01?tab=2");
		MockHttpServletResponse response = new MockHttpServletResponse();

		// when
		handler.onAuthenticationSuccess(request, response, authentication(MemberStatus.PENDING));

		// then: 동의를 마친 뒤 로그인 전에 보던 화면으로 돌아갈 수 있다
		assertThat(response.getRedirectedUrl()).isEqualTo("/consent?returnTo=%2Fchat%2Fc_01%3Ftab%3D2");
	}

	@Test
	void 돌아갈_경로가_메인이면_동의_화면에_넘기지_않는다() throws Exception {
		// given
		MockHttpServletResponse response = new MockHttpServletResponse();

		// when
		handler.onAuthenticationSuccess(new MockHttpServletRequest(), response, authentication(MemberStatus.PENDING));

		// then
		assertThat(response.getRedirectedUrl()).isEqualTo(OAuth2LoginSuccessHandler.CONSENT_PATH);
	}

	@Test
	void 이용_가능한_회원은_로그인_전에_보던_화면으로_돌려보낸다() throws Exception {
		// given
		MockHttpServletRequest request = callbackRequest("/chat/c_01");
		MockHttpServletResponse response = new MockHttpServletResponse();

		// when
		handler.onAuthenticationSuccess(request, response, authentication(MemberStatus.ACTIVE));

		// then
		assertThat(response.getRedirectedUrl()).isEqualTo("/chat/c_01");
	}

	@Test
	void 돌아갈_경로가_없으면_메인_화면으로_보낸다() throws Exception {
		// given
		MockHttpServletRequest request = new MockHttpServletRequest();
		MockHttpServletResponse response = new MockHttpServletResponse();

		// when
		handler.onAuthenticationSuccess(request, response, authentication(MemberStatus.ACTIVE));

		// then
		assertThat(response.getRedirectedUrl()).isEqualTo(ReturnPaths.DEFAULT_PATH);
	}

	@Test
	void 프론트엔드_주소가_있으면_전체_주소로_보낸다() throws Exception {
		// given: 로컬 개발처럼 프론트엔드가 다른 포트에서 실행된다
		OAuth2LoginSuccessHandler localHandler = new OAuth2LoginSuccessHandler(authSessionService, guestLoginMigrator,
				loginHistoryService, new LoginRedirector(new FrontendProperties("http://localhost:5173")));
		MockHttpServletResponse response = new MockHttpServletResponse();

		// when
		localHandler.onAuthenticationSuccess(callbackRequest("/chat/c_01"), response,
				authentication(MemberStatus.PENDING));

		// then
		assertThat(response.getRedirectedUrl()).isEqualTo("http://localhost:5173/consent?returnTo=%2Fchat%2Fc_01");
	}

	private static MockHttpServletRequest callbackRequest(String returnTo) {
		MockHttpServletRequest request = new MockHttpServletRequest();
		// 콜백에서 인증 요청을 꺼낼 때 LoginRequestCookieRepository가 옮겨 두는 값
		request.setAttribute(ReturnToAuthorizationRequestResolver.RETURN_TO_ATTRIBUTE, returnTo);
		return request;
	}

	private static OAuth2AuthenticationToken authentication(MemberStatus status) {
		OidcIdToken idToken = OidcIdToken.withTokenValue("id-token")
			.subject("google-sub")
			.issuedAt(NOW)
			.expiresAt(NOW.plusSeconds(3600))
			.build();
		DefaultOidcUser oidcUser = new DefaultOidcUser(List.of(new OidcUserAuthority(idToken)), idToken);
		LoginMemberOidcUser principal = new LoginMemberOidcUser(oidcUser, new LoginMember(1L, MemberRole.USER, status, false));
		return new OAuth2AuthenticationToken(principal, principal.getAuthorities(), "google");
	}

}
