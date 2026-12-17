package com.soragae.jipge.domain.auth.oauth2;

import org.jspecify.annotations.Nullable;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.client.web.DefaultOAuth2AuthorizationRequestResolver;
import org.springframework.security.oauth2.client.web.OAuth2AuthorizationRequestCustomizers;
import org.springframework.security.oauth2.client.web.OAuth2AuthorizationRequestResolver;
import org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationRequest;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;

/**
 * 소셜 로그인 시작 요청({@code GET /api/v1/auth/oauth2/{제공자}?returnTo=/경로})을 제공자 인증 요청으로 바꾼다.
 *
 * <ul>
 *   <li>Spring Security 기본 구현에 PKCE를 더한다. 서버가 client secret을 가진 경우에도 인가 코드를 가로채 쓰는
 *       공격을 막기 위해 권장되는 방식이다.</li>
 *   <li>로그인 후 돌아갈 경로({@code returnTo})를 검증해 HTTP 세션에 보관한다. 같은 세션에 인증 요청(state, nonce,
 *       PKCE 값)도 보관되며, 콜백 처리가 끝나면 세션을 무효화한다({@link LoginRedirector}).</li>
 *   <li>로그인 세션은 {@value #LOGIN_SESSION_TIMEOUT_SECONDS}초 동안만 유지한다. 기본값(30분)이면 로그인 시작 URL만
 *       반복 호출해도 세션이 서버 메모리에 오래 쌓인다. 구글 로그인을 마치기에는 충분한 시간이다.</li>
 *   <li>등록되지 않은 제공자 경로는 인증 요청으로 처리하지 않고 넘겨 404로 응답되게 한다. 기본 구현은 이때
 *       {@code InvalidClientRegistrationIdException}(공개되지 않은 {@link IllegalArgumentException} 하위 타입)을 던져
 *       500으로 응답된다.</li>
 * </ul>
 */
public class ReturnToAuthorizationRequestResolver implements OAuth2AuthorizationRequestResolver {

	/** 로그인 후 돌아갈 경로를 받는 요청 파라미터 이름(API 명세). */
	public static final String RETURN_TO_PARAMETER = "returnTo";

	/** 로그인 세션 유지 시간(초). 이 시간 안에 구글 로그인을 마치지 않으면 다시 시작해야 한다. */
	static final int LOGIN_SESSION_TIMEOUT_SECONDS = 300;

	static final String RETURN_TO_SESSION_ATTRIBUTE = ReturnToAuthorizationRequestResolver.class.getName()
			+ ".RETURN_TO";

	private final DefaultOAuth2AuthorizationRequestResolver delegate;

	public ReturnToAuthorizationRequestResolver(ClientRegistrationRepository clientRegistrationRepository,
			String authorizationRequestBaseUri) {
		this.delegate = new DefaultOAuth2AuthorizationRequestResolver(clientRegistrationRepository,
				authorizationRequestBaseUri);
		this.delegate.setAuthorizationRequestCustomizer(OAuth2AuthorizationRequestCustomizers.withPkce());
	}

	@Override
	public @Nullable OAuth2AuthorizationRequest resolve(HttpServletRequest request) {
		try {
			return rememberReturnTo(request, this.delegate.resolve(request));
		}
		catch (IllegalArgumentException ex) {
			return null;
		}
	}

	@Override
	public @Nullable OAuth2AuthorizationRequest resolve(HttpServletRequest request, String clientRegistrationId) {
		try {
			return rememberReturnTo(request, this.delegate.resolve(request, clientRegistrationId));
		}
		catch (IllegalArgumentException ex) {
			return null;
		}
	}

	/**
	 * 로그인을 시작할 때 보관한 돌아갈 경로를 꺼낸다. 보관한 값이 없으면 메인 화면 경로를 돌려준다.
	 *
	 * @param request 콜백 요청
	 * @return 검증을 마친 상대 경로
	 */
	public static String consumeReturnTo(HttpServletRequest request) {
		HttpSession session = request.getSession(false);
		if (session == null) {
			return ReturnPaths.DEFAULT_PATH;
		}
		Object returnTo = session.getAttribute(RETURN_TO_SESSION_ATTRIBUTE);
		session.removeAttribute(RETURN_TO_SESSION_ATTRIBUTE);
		return (returnTo instanceof String path) ? ReturnPaths.sanitize(path) : ReturnPaths.DEFAULT_PATH;
	}

	private static @Nullable OAuth2AuthorizationRequest rememberReturnTo(HttpServletRequest request,
			@Nullable OAuth2AuthorizationRequest authorizationRequest) {
		if (authorizationRequest != null) {
			String returnTo = ReturnPaths.sanitize(request.getParameter(RETURN_TO_PARAMETER));
			HttpSession session = request.getSession();
			session.setMaxInactiveInterval(LOGIN_SESSION_TIMEOUT_SECONDS);
			session.setAttribute(RETURN_TO_SESSION_ATTRIBUTE, returnTo);
		}
		return authorizationRequest;
	}

}
