package com.soragae.jipge.domain.member.service;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.soragae.jipge.domain.member.dto.MemberUpdateRequest;
import com.soragae.jipge.domain.member.entity.Member;
import com.soragae.jipge.domain.member.entity.MemberProfile;
import com.soragae.jipge.domain.member.repository.MemberProfileRepository;
import com.soragae.jipge.domain.member.repository.MemberRepository;
import com.soragae.jipge.global.exception.BusinessException;
import com.soragae.jipge.global.exception.CommonErrorCode;

/**
 * 닉네임과 첫 로그인 온보딩 완료 여부를 저장한다(REQ-005).
 */
@Service
public class MemberUpdateService {

	private final MemberRepository memberRepository;

	private final MemberProfileRepository memberProfileRepository;

	public MemberUpdateService(MemberRepository memberRepository, MemberProfileRepository memberProfileRepository) {
		this.memberRepository = memberRepository;
		this.memberProfileRepository = memberProfileRepository;
	}

	/**
	 * 보낸 항목만 바꾼다. 회원 행을 잠가, 동시에 들어온 탈퇴와 겹쳐도 지워진 회원을 고치지 않게 한다.
	 *
	 * @throws BusinessException {@link CommonErrorCode#SESSION_EXPIRED}: 세션은 남아 있는데 회원이 없을 때(탈퇴)
	 */
	@Transactional
	public void update(long memberId, MemberUpdateRequest request) {
		Member member = this.memberRepository.findByIdForUpdate(memberId)
			.orElseThrow(() -> new BusinessException(CommonErrorCode.SESSION_EXPIRED));
		if (Boolean.TRUE.equals(request.onboardingCompleted())) {
			member.completeOnboarding();
		}
		if (request.nickname() != null) {
			MemberProfile profile = this.memberProfileRepository.findById(memberId)
				.orElseThrow(() -> new IllegalStateException("Member profile is missing: memberId=" + memberId));
			profile.changeNickname(request.nickname());
		}
	}

}
