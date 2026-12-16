package com.soragae.jipge.domain.auth.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;

import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;

import com.soragae.jipge.domain.member.dto.LoginMember;
import com.soragae.jipge.domain.member.dto.SocialAccount;
import com.soragae.jipge.domain.member.entity.AuthProvider;
import com.soragae.jipge.domain.member.entity.MemberRole;
import com.soragae.jipge.domain.member.entity.MemberStatus;
import com.soragae.jipge.domain.member.service.MemberRegistrationService;

/**
 * {@link SocialLoginService}가 기존 회원은 찾아서, 새 계정은 가입시켜 돌려주고, 동시 가입 충돌은 기존 회원으로 해소하는지
 * 검증한다.
 */
class SocialLoginServiceTest {

	private static final SocialAccount ACCOUNT = new SocialAccount(AuthProvider.GOOGLE, "google-sub", "홍길동", null,
			null);

	private final MemberRegistrationService memberRegistrationService = mock(MemberRegistrationService.class);

	private final SocialLoginService socialLoginService = new SocialLoginService(memberRegistrationService);

	@Test
	void 가입한_계정이면_가입하지_않고_기존_회원을_돌려준다() {
		// given
		LoginMember existing = new LoginMember(1L, MemberRole.USER, MemberStatus.ACTIVE, false);
		given(memberRegistrationService.findBySocialAccount(AuthProvider.GOOGLE, "google-sub"))
			.willReturn(Optional.of(existing));

		// when
		LoginMember result = socialLoginService.loginOrRegister(ACCOUNT);

		// then
		assertThat(result).isEqualTo(existing);
		then(memberRegistrationService).should(never()).register(ACCOUNT);
	}

	@Test
	void 처음_로그인한_계정이면_가입시킨다() {
		// given
		LoginMember registered = new LoginMember(2L, MemberRole.USER, MemberStatus.PENDING, true);
		given(memberRegistrationService.findBySocialAccount(AuthProvider.GOOGLE, "google-sub"))
			.willReturn(Optional.empty());
		given(memberRegistrationService.register(ACCOUNT)).willReturn(registered);

		// when
		LoginMember result = socialLoginService.loginOrRegister(ACCOUNT);

		// then
		assertThat(result).isEqualTo(registered);
	}

	@Test
	void 동시에_가입되어_고유_제약에_걸리면_먼저_가입한_회원으로_로그인한다() {
		// given: 조회할 때는 없었지만, 가입하는 사이 다른 요청이 먼저 가입시켰다
		LoginMember concurrent = new LoginMember(3L, MemberRole.USER, MemberStatus.PENDING, false);
		given(memberRegistrationService.findBySocialAccount(AuthProvider.GOOGLE, "google-sub"))
			.willReturn(Optional.empty(), Optional.of(concurrent));
		given(memberRegistrationService.register(ACCOUNT))
			.willThrow(new DataIntegrityViolationException("uk_member_identities_provider_uid"));

		// when
		LoginMember result = socialLoginService.loginOrRegister(ACCOUNT);

		// then
		assertThat(result).isEqualTo(concurrent);
	}

	@Test
	void 가입에_실패하고_다시_조회해도_없으면_원래_예외를_던진다() {
		// given
		DataIntegrityViolationException failure = new DataIntegrityViolationException("other constraint");
		given(memberRegistrationService.findBySocialAccount(AuthProvider.GOOGLE, "google-sub"))
			.willReturn(Optional.empty());
		given(memberRegistrationService.register(ACCOUNT)).willThrow(failure);

		// when / then
		assertThatThrownBy(() -> socialLoginService.loginOrRegister(ACCOUNT)).isSameAs(failure);
	}

}
