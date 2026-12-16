package com.soragae.jipge.domain.auth.oauth2;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.Mockito.mock;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.security.config.oauth2.client.CommonOAuth2Provider;
import org.springframework.security.oauth2.client.oidc.userinfo.OidcUserRequest;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.userinfo.OAuth2UserService;
import org.springframework.security.oauth2.core.OAuth2AccessToken;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.oidc.OidcIdToken;
import org.springframework.security.oauth2.core.oidc.user.DefaultOidcUser;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.security.oauth2.core.oidc.user.OidcUserAuthority;

import com.soragae.jipge.domain.auth.service.SocialLoginService;
import com.soragae.jipge.domain.member.dto.LoginMember;
import com.soragae.jipge.domain.member.dto.SocialAccount;
import com.soragae.jipge.domain.member.entity.AuthProvider;
import com.soragae.jipge.domain.member.entity.MemberRole;
import com.soragae.jipge.domain.member.entity.MemberStatus;

/**
 * {@link MemberOidcUserService}가 구글이 확인한 사용자를 회원과 연결하는지 검증한다. ID 토큰 검증은 Spring Security가
 * 맡으므로, 여기서는 검증을 마친 사용자 정보를 받았다고 가정한다.
 */
class MemberOidcUserServiceTest {

	private static final Instant NOW = Instant.parse("2026-12-16T03:00:00Z");

	@SuppressWarnings("unchecked")
	private final OAuth2UserService<OidcUserRequest, OidcUser> delegate = mock(OAuth2UserService.class);

	private final SocialLoginService socialLoginService = mock(SocialLoginService.class);

	private final MemberOidcUserService memberOidcUserService = new MemberOidcUserService(delegate,
			socialLoginService);

	@Test
	void 구글_사용자를_sub로_회원과_연결하고_회원_정보를_담아_돌려준다() {
		// given
		OidcUserRequest request = googleRequest(Map.of("name", "홍길동", "email", "hong@example.com",
				"email_verified", true, "picture", "https://lh3.googleusercontent.com/a/photo"));
		LoginMember loginMember = new LoginMember(1L, MemberRole.USER, MemberStatus.PENDING, true);
		given(socialLoginService.loginOrRegister(any())).willReturn(loginMember);

		// when
		OidcUser user = memberOidcUserService.loadUser(request);

		// then
		ArgumentCaptor<SocialAccount> account = ArgumentCaptor.forClass(SocialAccount.class);
		then(socialLoginService).should().loginOrRegister(account.capture());
		assertThat(account.getValue()).isEqualTo(new SocialAccount(AuthProvider.GOOGLE, "google-sub", "홍길동",
				"hong@example.com", "https://lh3.googleusercontent.com/a/photo"));

		assertThat(user).isInstanceOf(LoginMemberOidcUser.class);
		assertThat(((LoginMemberOidcUser) user).getLoginMember()).isEqualTo(loginMember);
		assertThat(user.getSubject()).isEqualTo("google-sub");
	}

	@Test
	void 소유가_확인되지_않은_이메일은_저장하지_않는다() {
		// given
		OidcUserRequest request = googleRequest(Map.of("email", "hong@example.com", "email_verified", false));
		given(socialLoginService.loginOrRegister(any()))
			.willReturn(new LoginMember(1L, MemberRole.USER, MemberStatus.ACTIVE, false));

		// when
		memberOidcUserService.loadUser(request);

		// then
		ArgumentCaptor<SocialAccount> account = ArgumentCaptor.forClass(SocialAccount.class);
		then(socialLoginService).should().loginOrRegister(account.capture());
		assertThat(account.getValue().email()).isNull();
		assertThat(account.getValue().name()).isNull();
	}

	@Test
	void 회원_처리에_실패하면_로그인_실패로_처리되도록_인증_예외로_바꾼다() {
		// given
		OidcUserRequest request = googleRequest(Map.of());
		given(socialLoginService.loginOrRegister(any())).willThrow(new IllegalStateException("db down"));

		// when / then
		assertThatThrownBy(() -> memberOidcUserService.loadUser(request))
			.isInstanceOf(OAuth2AuthenticationException.class)
			.satisfies((ex) -> assertThat(((OAuth2AuthenticationException) ex).getError().getErrorCode())
				.isEqualTo(MemberOidcUserService.MEMBER_LOGIN_FAILED));
	}

	private OidcUserRequest googleRequest(Map<String, Object> claims) {
		OidcIdToken idToken = OidcIdToken.withTokenValue("id-token")
			.subject("google-sub")
			.issuedAt(NOW)
			.expiresAt(NOW.plusSeconds(3600))
			.claims((all) -> all.putAll(claims))
			.build();
		DefaultOidcUser oidcUser = new DefaultOidcUser(List.of(new OidcUserAuthority(idToken)), idToken);
		given(delegate.loadUser(any())).willReturn(oidcUser);

		ClientRegistration registration = CommonOAuth2Provider.GOOGLE.getBuilder("google")
			.clientId("client-id")
			.clientSecret("client-secret")
			.build();
		OAuth2AccessToken accessToken = new OAuth2AccessToken(OAuth2AccessToken.TokenType.BEARER, "access-token",
				NOW, NOW.plusSeconds(3600));
		return new OidcUserRequest(registration, accessToken, idToken);
	}

}
