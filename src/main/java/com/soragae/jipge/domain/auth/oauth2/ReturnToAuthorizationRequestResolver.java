package com.soragae.jipge.domain.auth.oauth2;

import org.jspecify.annotations.Nullable;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.client.web.DefaultOAuth2AuthorizationRequestResolver;
import org.springframework.security.oauth2.client.web.OAuth2AuthorizationRequestCustomizers;
import org.springframework.security.oauth2.client.web.OAuth2AuthorizationRequestResolver;
import org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationRequest;

import jakarta.servlet.http.HttpServletRequest;

/**
 * 소셜 로그인 시작 요청({@code GET /api/v1/auth/oauth2/{제공자}?returnTo=/경로})을 제공자 인증 요청으로 바꾼다.
 *
 * <ul>
 *   <li>Spring Security 기본 구현에 PKCE를 더한다. 서버가 client secret을 가진 경우에도 인가 코드를 가로채 쓰는
 *       공격을 막기 위해 권장되는 방식이다.</li>
 *   <li>로그인 후 돌아갈 경로({@code returnTo})를 검증해 인증 요청의 속성에 넣는다. 인증 요청(state, nonce, PKCE 값)과
 *       함께 암호화한 쿠키에 보관되며({@link LoginRequestCookieRepository}), 서버 세션은 쓰지 않는다.</li>
 *   <li>등록되지 않은 제공자 경로는 인증 요청으로 처리하지 않고 넘겨 404로 응답되게 한다. 기본 구현은 이때
 *       {@code InvalidClientRegistrationIdException}(공개되지 않은 {@link IllegalArgumentException} 하위 타입)을 던져
 *       500으로 응답된다.</li>
 * </ul>
 */
public class ReturnToAuthorizationRequestResolver implements OAuth2AuthorizationRequestResolver {

	/** 로그인 후 돌아갈 경로를 받는 요청 파라미터 이름(API 명세). */
	public static final String RETURN_TO_PARAMETER = "returnTo";

	/** 돌아갈 경로를 담는 인증 요청 속성 이름이자, 콜백에서 옮겨 두는 요청 속성 이름. */
	static final String RETURN_TO_ATTRIBUTE = ReturnToAuthorizationRequestResolver.class.getName() + ".RETURN_TO";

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
	 * 로그인을 시작할 때 보관한 돌아갈 경로를 꺼낸다. 콜백에서 인증 요청을 꺼낼 때
	 * {@link LoginRequestCookieRepository}가 요청 속성에 옮겨 둔 값이다. 값이 없으면(인증 요청을 찾지 못한 콜백 등)
	 * 메인 화면 경로를 돌려준다.
	 *
	 * @param request 콜백 요청
	 * @return 검증을 마친 상대 경로
	 */
	public static String consumeReturnTo(HttpServletRequest request) {
		Object returnTo = request.getAttribute(RETURN_TO_ATTRIBUTE);
		request.removeAttribute(RETURN_TO_ATTRIBUTE);
		return (returnTo instanceof String path) ? ReturnPaths.sanitize(path) : ReturnPaths.DEFAULT_PATH;
	}

	private static @Nullable OAuth2AuthorizationRequest rememberReturnTo(HttpServletRequest request,
			@Nullable OAuth2AuthorizationRequest authorizationRequest) {
		if (authorizationRequest == null) {
			return null;
		}
		String returnTo = ReturnPaths.sanitize(request.getParameter(RETURN_TO_PARAMETER));
		return OAuth2AuthorizationRequest.from(authorizationRequest)
			.attributes((attributes) -> attributes.put(RETURN_TO_ATTRIBUTE, returnTo))
			.build();
	}

}
