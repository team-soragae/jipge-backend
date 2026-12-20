package com.soragae.jipge.domain.member.service;

import org.springframework.context.annotation.Profile;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;

import com.soragae.jipge.domain.member.dto.LoginMember;
import com.soragae.jipge.domain.member.dto.SocialAccount;
import com.soragae.jipge.domain.member.entity.AuthProvider;
import com.soragae.jipge.domain.member.entity.Member;
import com.soragae.jipge.domain.member.repository.MemberRepository;

/**
 * 점검용 테스트 회원을 만든다. <b>local 프로필에서만</b> 빈으로 등록되며 운영에는 존재하지 않는다.
 *
 * <p>구글 개발 키가 없는 팀원도 회원 기능을 확인할 수 있도록, 약관 동의를 마친 것으로 보는 회원(ACTIVE)을 만든다.
 * 테스트 회원은 로그인 수단의 계정 ID가 {@value #PROVIDER_UID_PREFIX}로 시작한다. 구글이 발급하는 계정 ID는 숫자
 * 문자열이라 실제 계정과 겹치지 않는다.
 */
@Service
@Profile("local")
public class TestMemberService {

	/** 테스트 회원 번호의 범위. 여러 회원이 필요한 확인(남의 대화 접근 차단 등)에 쓴다. */
	public static final int MIN_ACCOUNT = 1;

	public static final int MAX_ACCOUNT = 99;

	static final String PROVIDER_UID_PREFIX = "test-login-";

	private final MemberRegistrationService memberRegistrationService;

	private final MemberRepository memberRepository;

	public TestMemberService(MemberRegistrationService memberRegistrationService, MemberRepository memberRepository) {
		this.memberRegistrationService = memberRegistrationService;
		this.memberRepository = memberRepository;
	}

	/**
	 * 번호에 해당하는 테스트 회원을 찾고, 없으면 만든다. 항상 ACTIVE 상태로 돌려준다.
	 *
	 * @param account 테스트 회원 번호({@value #MIN_ACCOUNT}~{@value #MAX_ACCOUNT})
	 * @throws IllegalArgumentException 번호가 범위를 벗어날 때
	 */
	public LoginMember getOrCreate(int account) {
		if (account < MIN_ACCOUNT || account > MAX_ACCOUNT) {
			throw new IllegalArgumentException("Test account number out of range: " + account);
		}
		String providerUid = PROVIDER_UID_PREFIX + account;
		LoginMember loginMember = this.memberRegistrationService
			.findBySocialAccount(AuthProvider.GOOGLE, providerUid)
			.orElseGet(() -> register(providerUid, account));
		Member member = this.memberRepository.findById(loginMember.memberId()).orElseThrow();
		if (!member.isActive()) {
			member.activate();
			member = this.memberRepository.save(member);
		}
		return new LoginMember(loginMember.memberId(), member.getRole(), member.getStatus(),
				loginMember.newlyRegistered());
	}

	private LoginMember register(String providerUid, int account) {
		SocialAccount socialAccount = new SocialAccount(AuthProvider.GOOGLE, providerUid, "테스트 회원 " + account, null,
				null);
		try {
			return this.memberRegistrationService.register(socialAccount);
		}
		catch (DataIntegrityViolationException ex) {
			// 같은 번호로 동시에 로그인하면 늦은 쪽의 가입이 고유 제약에 걸린다. 먼저 가입한 회원을 쓴다.
			return this.memberRegistrationService.findBySocialAccount(AuthProvider.GOOGLE, providerUid)
				.orElseThrow(() -> ex);
		}
	}

}
