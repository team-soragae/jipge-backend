package com.soragae.jipge.domain.auth.oauth2;

import java.util.Locale;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.oauth2.client.oidc.userinfo.OidcUserRequest;
import org.springframework.security.oauth2.client.oidc.userinfo.OidcUserService;
import org.springframework.security.oauth2.client.userinfo.OAuth2UserService;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.stereotype.Component;

import com.soragae.jipge.domain.auth.service.SocialLoginService;
import com.soragae.jipge.domain.member.dto.LoginMember;
import com.soragae.jipge.domain.member.dto.SocialAccount;
import com.soragae.jipge.domain.member.entity.AuthProvider;

/**
 * 제공자가 확인한 OIDC 사용자를 우리 서비스의 회원과 연결한다. 처음 로그인한 계정이면 자동으로 가입시킨다.
 *
 * <p>ID 토큰의 서명·발급자·대상·nonce 검증은 Spring Security가 이 서비스를 부르기 전에 마친다. 회원 식별에는 바뀌지 않는
 * {@code sub}만 쓰고, 이메일은 제공자가 소유를 확인한 경우에만 표시용으로 저장한다.
 *
 * <p>회원 조회·가입이 실패하면 {@link OAuth2AuthenticationException}({@value #MEMBER_LOGIN_FAILED})으로 바꿔 던진다.
 * 그래야 서버 오류 화면이 아니라 로그인 실패 처리({@link OAuth2LoginFailureHandler})로 이어져 사용자가 로그인 화면으로
 * 돌아간다.
 */
@Component
public class MemberOidcUserService implements OAuth2UserService<OidcUserRequest, OidcUser> {

	/** 회원 조회·가입 실패를 나타내는 OAuth2 오류 코드. 로그인 실패 처리에서 {@code OAUTH_FAILED}로 바뀐다. */
	static final String MEMBER_LOGIN_FAILED = "member_login_failed";

	/** 등록은 되었지만 회원 연결을 지원하지 않는 제공자를 나타내는 OAuth2 오류 코드. */
	static final String UNSUPPORTED_PROVIDER = "unsupported_provider";

	private static final Logger log = LoggerFactory.getLogger(MemberOidcUserService.class);

	private final OAuth2UserService<OidcUserRequest, OidcUser> delegate;

	private final SocialLoginService socialLoginService;

	@Autowired
	public MemberOidcUserService(SocialLoginService socialLoginService) {
		this(new OidcUserService(), socialLoginService);
	}

	MemberOidcUserService(OAuth2UserService<OidcUserRequest, OidcUser> delegate,
			SocialLoginService socialLoginService) {
		this.delegate = delegate;
		this.socialLoginService = socialLoginService;
	}

	@Override
	public OidcUser loadUser(OidcUserRequest userRequest) {
		OidcUser oidcUser = this.delegate.loadUser(userRequest);
		AuthProvider provider = toProvider(userRequest.getClientRegistration().getRegistrationId());
		SocialAccount account = new SocialAccount(provider, oidcUser.getSubject(), oidcUser.getFullName(),
				verifiedEmail(oidcUser), oidcUser.getPicture());
		try {
			LoginMember loginMember = this.socialLoginService.loginOrRegister(account);
			return new LoginMemberOidcUser(oidcUser, loginMember);
		}
		catch (RuntimeException ex) {
			log.error("Failed to resolve member for social login: provider={}", provider, ex);
			throw new OAuth2AuthenticationException(new OAuth2Error(MEMBER_LOGIN_FAILED), ex);
		}
	}

	private static AuthProvider toProvider(String registrationId) {
		try {
			return AuthProvider.valueOf(registrationId.toUpperCase(Locale.ROOT));
		}
		catch (IllegalArgumentException ex) {
			throw new OAuth2AuthenticationException(new OAuth2Error(UNSUPPORTED_PROVIDER), ex);
		}
	}

	private static @Nullable String verifiedEmail(OidcUser oidcUser) {
		return Boolean.TRUE.equals(oidcUser.getEmailVerified()) ? oidcUser.getEmail() : null;
	}

}
