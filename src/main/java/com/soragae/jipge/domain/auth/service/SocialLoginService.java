package com.soragae.jipge.domain.auth.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;

import com.soragae.jipge.domain.member.dto.LoginMember;
import com.soragae.jipge.domain.member.dto.SocialAccount;
import com.soragae.jipge.domain.member.service.MemberRegistrationService;

/**
 * 소셜 로그인으로 확인한 계정의 회원을 돌려준다. 처음 로그인한 계정이면 자동으로 가입시킨다(REQ-001, D-07).
 *
 * <p>트랜잭션을 직접 열지 않는다. 회원 도메인 서비스의 조회·가입이 각자 트랜잭션을 가지므로, 가입이 고유 제약에 걸려
 * 롤백된 뒤에도 새 트랜잭션으로 다시 조회할 수 있다.
 */
@Service
public class SocialLoginService {

	private static final Logger log = LoggerFactory.getLogger(SocialLoginService.class);

	private final MemberRegistrationService memberRegistrationService;

	public SocialLoginService(MemberRegistrationService memberRegistrationService) {
		this.memberRegistrationService = memberRegistrationService;
	}

	/**
	 * 소셜 계정에 연결된 회원을 찾고, 없으면 가입시킨다.
	 *
	 * <p>같은 새 계정의 로그인 요청이 거의 동시에 두 번 들어오면(새로고침 등) 늦은 쪽의 가입은 고유 제약에 걸린다. 이때는
	 * 먼저 가입한 회원을 다시 조회해 같은 회원으로 로그인시키며, 회원이 중복 생성되지 않는다.
	 *
	 * @param account 제공자가 확인한 계정 정보
	 * @return 로그인할 회원
	 * @throws DataIntegrityViolationException 가입이 고유 제약 외의 이유로 실패해 다시 조회해도 회원이 없을 때
	 */
	public LoginMember loginOrRegister(SocialAccount account) {
		return memberRegistrationService.findBySocialAccount(account.provider(), account.providerUid())
			.orElseGet(() -> register(account));
	}

	private LoginMember register(SocialAccount account) {
		try {
			LoginMember member = memberRegistrationService.register(account);
			log.info("Member registered by social login: memberId={}, provider={}", member.memberId(),
					account.provider());
			return member;
		}
		catch (DataIntegrityViolationException ex) {
			LoginMember member = memberRegistrationService
				.findBySocialAccount(account.provider(), account.providerUid())
				.orElseThrow(() -> ex);
			log.info("Concurrent social sign-up resolved to existing member: memberId={}, provider={}",
					member.memberId(), account.provider());
			return member;
		}
	}

}
