package com.soragae.jipge.domain.auth.oauth2;

import org.jspecify.annotations.Nullable;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClient;
import org.springframework.security.oauth2.client.web.OAuth2AuthorizedClientRepository;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * 제공자가 발급한 토큰(access token, refresh token)을 저장하지 않고 버린다.
 *
 * <p>로그인 후에는 제공자 API를 호출하지 않으므로 이 토큰이 필요 없다. 기본 저장소는 서버 메모리나 HTTP 세션에 토큰을
 * 쌓으므로, 서버 세션 없이 로그인을 처리하기 위해 아무것도 저장하지 않는다.
 */
class DiscardingAuthorizedClientRepository implements OAuth2AuthorizedClientRepository {

	@Override
	public <T extends OAuth2AuthorizedClient> @Nullable T loadAuthorizedClient(String clientRegistrationId,
			@Nullable Authentication principal, HttpServletRequest request) {
		return null;
	}

	@Override
	public void saveAuthorizedClient(OAuth2AuthorizedClient authorizedClient, @Nullable Authentication principal,
			HttpServletRequest request, HttpServletResponse response) {
		// 저장하지 않는다.
	}

	@Override
	public void removeAuthorizedClient(String clientRegistrationId, @Nullable Authentication principal,
			HttpServletRequest request, HttpServletResponse response) {
		// 저장한 것이 없다.
	}

}
