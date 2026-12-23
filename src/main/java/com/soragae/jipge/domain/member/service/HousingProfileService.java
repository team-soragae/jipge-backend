package com.soragae.jipge.domain.member.service;

import java.util.Objects;
import java.util.Optional;
import java.util.function.Consumer;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.soragae.jipge.domain.member.dto.HousingProfileResponse;
import com.soragae.jipge.domain.member.dto.HousingProfileSnapshot;
import com.soragae.jipge.domain.member.dto.HousingProfileUpdateRequest;
import com.soragae.jipge.domain.member.entity.HousingProfile;
import com.soragae.jipge.domain.member.entity.TermsType;
import com.soragae.jipge.domain.member.exception.MemberErrorCode;
import com.soragae.jipge.domain.member.repository.HousingProfileRepository;
import com.soragae.jipge.domain.member.repository.MemberConsentRepository;
import com.soragae.jipge.domain.member.repository.MemberRepository;
import com.soragae.jipge.global.exception.BusinessException;
import com.soragae.jipge.global.exception.CommonErrorCode;

/**
 * 주거 프로필을 조회·저장하고 소득·자산을 삭제한다(REQ-008, D-11).
 *
 * <p>프로필을 바꾸는 처리는 모두 회원 행을 잠그고 시작한다. 처음 저장할 때는 잠글 프로필 행이 없고, 소득·자산 저장과
 * 민감정보 동의 철회가 겹치면 철회한 뒤에 값이 남을 수 있기 때문이다.
 *
 * <p>소득·자산은 로그에 남기지 않는다.
 */
@Service
public class HousingProfileService {

	private static final Logger log = LoggerFactory.getLogger(HousingProfileService.class);

	private final HousingProfileRepository housingProfileRepository;

	private final MemberRepository memberRepository;

	private final MemberConsentRepository memberConsentRepository;

	public HousingProfileService(HousingProfileRepository housingProfileRepository, MemberRepository memberRepository,
			MemberConsentRepository memberConsentRepository) {
		this.housingProfileRepository = housingProfileRepository;
		this.memberRepository = memberRepository;
		this.memberConsentRepository = memberConsentRepository;
	}

	/** 내 프로필을 조회한다. 저장한 적이 없으면 모든 항목이 비어 있고 버전이 0이다. */
	@Transactional(readOnly = true)
	public HousingProfileResponse getProfile(long memberId) {
		HousingProfile profile = this.housingProfileRepository.findById(memberId)
			.orElseGet(() -> new HousingProfile(memberId));
		return HousingProfileResponse.of(profile, hasSensitiveConsent(memberId));
	}

	/** 판정용 프로필을 찾는다. 저장한 적이 없으면 비어 있다. */
	@Transactional(readOnly = true)
	public Optional<HousingProfileSnapshot> findSnapshot(long memberId) {
		return this.housingProfileRepository.findById(memberId).map(HousingProfileSnapshot::from);
	}

	/**
	 * FastAPI에 줄 판정용 프로필을 조회한다. 저장한 적이 없으면 모든 항목이 비어 있고 버전이 0이다.
	 *
	 * @throws BusinessException {@link CommonErrorCode#NOT_FOUND}: 없는 회원.
	 */
	@Transactional(readOnly = true)
	public HousingProfileSnapshot getSnapshot(long memberId) {
		if (!this.memberRepository.existsById(memberId)) {
			throw new BusinessException(CommonErrorCode.NOT_FOUND);
		}
		return findSnapshot(memberId)
			.orElseGet(() -> HousingProfileSnapshot.from(new HousingProfile(memberId)));
	}

	/**
	 * 보낸 항목만 저장하고 버전을 1 올린다.
	 *
	 * @return 저장한 뒤의 버전
	 * @throws BusinessException {@link MemberErrorCode#SENSITIVE_CONSENT_REQUIRED}: 민감정보 동의 없이 소득·자산을 보냄.
	 *         {@link MemberErrorCode#PROFILE_VERSION_CONFLICT}: 조회한 뒤에 프로필이 바뀜.
	 *         {@link CommonErrorCode#SESSION_EXPIRED}: 세션은 남아 있는데 회원이 없음.
	 */
	@Transactional
	public int update(long memberId, HousingProfileUpdateRequest request) {
		lockMember(memberId);
		if (request.savesFinancial() && !hasSensitiveConsent(memberId)) {
			throw new BusinessException(MemberErrorCode.SENSITIVE_CONSENT_REQUIRED);
		}
		HousingProfile profile = this.housingProfileRepository.findById(memberId)
			.orElseGet(() -> new HousingProfile(memberId));
		if (!Objects.equals(request.getExpectedVersion(), profile.getVersion())) {
			throw new BusinessException(MemberErrorCode.PROFILE_VERSION_CONFLICT);
		}
		applyIfSent(request.getRegionCode(), profile::changeRegionCode);
		applyIfSent(request.getRegionName(), profile::changeRegionName);
		applyIfSent(request.getDepositMax(), profile::changeDepositMax);
		applyIfSent(request.getMonthlyRentMax(), profile::changeMonthlyRentMax);
		applyIfSent(request.getMaintenanceFeeMax(), profile::changeMaintenanceFeeMax);
		applyIfSent(request.getBirthYear(), profile::changeBirthYear);
		applyIfSent(request.getResidenceCode(), profile::changeResidenceCode);
		applyIfSent(request.getResidenceName(), profile::changeResidenceName);
		applyIfSent(request.getHouseholdSize(), profile::changeHouseholdSize);
		applyIfSent(request.getIncome(), profile::changeIncome);
		applyIfSent(request.getAssets(), profile::changeAssets);
		applyIfSent(request.getOwnsHouse(), profile::changeOwnsHouse);
		applyIfSent(request.getIsHouseholdHead(), profile::changeHouseholdHead);
		applyIfSent(request.getMaritalStatus(), profile::changeMaritalStatus);
		applyIfSent(request.getCarValue(), profile::changeCarValue);
		profile.increaseVersion();
		this.housingProfileRepository.save(profile);
		log.info("Housing profile saved: memberId={}, version={}", memberId, profile.getVersion());
		return profile.getVersion();
	}

	/**
	 * 소득·자산만 지운다. 저장한 값이 없으면 아무것도 바꾸지 않는다. 이미 시작한 대화의 조건에 들어간 값은 그 대화에 남으며
	 * 대화 삭제·탈퇴 때 지워진다(상태 설계서 2절).
	 */
	@Transactional
	public void deleteFinancial(long memberId) {
		lockMember(memberId);
		this.housingProfileRepository.findById(memberId).filter(HousingProfile::hasFinancial).ifPresent((profile) -> {
			profile.changeIncome(null);
			profile.changeAssets(null);
			profile.increaseVersion();
			log.info("Housing profile financial data deleted: memberId={}, version={}", memberId,
					profile.getVersion());
		});
	}

	private void lockMember(long memberId) {
		this.memberRepository.findByIdForUpdate(memberId)
			.orElseThrow(() -> new BusinessException(CommonErrorCode.SESSION_EXPIRED));
	}

	private boolean hasSensitiveConsent(long memberId) {
		return this.memberConsentRepository.existsActive(memberId, TermsType.SENSITIVE);
	}

	private static <T> void applyIfSent(@Nullable Optional<T> value, Consumer<@Nullable T> change) {
		if (value != null) {
			change.accept(value.orElse(null));
		}
	}

}
