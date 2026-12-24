package com.soragae.jipge.domain.member.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.soragae.jipge.domain.member.entity.Member;
import com.soragae.jipge.domain.member.repository.MemberRepository;
import com.soragae.jipge.global.exception.BusinessException;
import com.soragae.jipge.global.exception.CommonErrorCode;

/**
 * 회원 탈퇴를 처리한다(REQ-006, D-13).
 *
 * <p>회원 행을 삭제하면 프로필, 소득·자산, 동의 기록, 대화, 핀, 위험분석 이력이 DB의 {@code ON DELETE CASCADE}로 함께
 * 지워진다. 로그인 수단도 지워지므로 같은 구글 계정으로 다시 로그인하면 새 계정이 된다.
 */
@Service
public class MemberWithdrawalService {

	private static final Logger log = LoggerFactory.getLogger(MemberWithdrawalService.class);

	private final MemberRepository memberRepository;

	public MemberWithdrawalService(MemberRepository memberRepository) {
		this.memberRepository = memberRepository;
	}

	/**
	 * 회원과 회원에 딸린 데이터를 모두 삭제한다. 로그인 상태는 호출하는 쪽이 삭제가 커밋된 뒤에 끝낸다.
	 *
	 * @throws BusinessException {@link CommonErrorCode#SESSION_EXPIRED}: 세션은 남아 있는데 회원이 없을 때(이미 탈퇴)
	 */
	@Transactional
	public void withdraw(long memberId) {
		Member member = this.memberRepository.findByIdForUpdate(memberId)
			.orElseThrow(() -> new BusinessException(CommonErrorCode.SESSION_EXPIRED));
		this.memberRepository.delete(member);
		log.info("Member withdrawn: memberId={}", memberId);
	}

}
