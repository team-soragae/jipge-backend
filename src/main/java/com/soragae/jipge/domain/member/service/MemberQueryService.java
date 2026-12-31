package com.soragae.jipge.domain.member.service;

import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.soragae.jipge.domain.member.dto.MeResponse;
import com.soragae.jipge.domain.member.entity.Member;
import com.soragae.jipge.domain.member.entity.MemberProfile;
import com.soragae.jipge.domain.member.quota.MemberQuotaService;
import com.soragae.jipge.domain.member.repository.MemberProfileRepository;
import com.soragae.jipge.domain.member.repository.MemberRepository;
import com.soragae.jipge.global.exception.BusinessException;
import com.soragae.jipge.global.exception.CommonErrorCode;

/**
 * 회원 정보를 조회한다(REQ-005).
 */
@Service
public class MemberQueryService {

	private final MemberRepository memberRepository;

	private final MemberProfileRepository memberProfileRepository;

	private final MemberQuotaService memberQuotaService;

	private final ConsentService consentService;

	public MemberQueryService(MemberRepository memberRepository, MemberProfileRepository memberProfileRepository,
			MemberQuotaService memberQuotaService, ConsentService consentService) {
		this.memberRepository = memberRepository;
		this.memberProfileRepository = memberProfileRepository;
		this.memberQuotaService = memberQuotaService;
		this.consentService = consentService;
	}

	/** 회원이 있는지 확인한다. 탈퇴한 회원은 행이 없다. */
	@Transactional(readOnly = true)
	public boolean exists(long memberId) {
		return this.memberRepository.existsById(memberId);
	}

	/**
	 * 내 정보를 조회한다. 권한과 가입 단계는 세션 JWT의 값이 아니라 DB의 현재 값을 돌려준다(약관 동의 직후처럼 JWT를
	 * 아직 재발급하지 않았을 때도 최신 상태를 보여 준다).
	 *
	 * @throws BusinessException {@link CommonErrorCode#SESSION_EXPIRED}: 세션은 남아 있는데 회원이 없을 때(탈퇴).
	 */
	@Transactional(readOnly = true)
	public MeResponse getMe(long memberId) {
		Member member = this.memberRepository.findById(memberId)
			.orElseThrow(() -> new BusinessException(CommonErrorCode.SESSION_EXPIRED));
		MemberProfile profile = this.memberProfileRepository.findById(memberId)
			.orElseThrow(() -> new IllegalStateException("Member profile is missing: memberId=" + memberId));
		return new MeResponse(memberId, profile.getNickname(), profile.getEmail(), profile.getProfileImageUrl(),
				member.getRole(), member.getStatus(), member.isOnboardingCompleted(),
				member.isActive() ? this.consentService.findReconsentTermsIds(memberId) : List.of(),
				new MeResponse.Usage(this.memberQuotaService.dailyLimit(),
						this.memberQuotaService.usedToday(memberId)));
	}

}
