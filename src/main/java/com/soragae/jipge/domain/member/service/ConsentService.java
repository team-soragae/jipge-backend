package com.soragae.jipge.domain.member.service;

import java.time.Clock;
import java.time.Instant;
import java.util.Collection;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.soragae.jipge.domain.member.dto.ConsentRequest.Agreement;
import com.soragae.jipge.domain.member.dto.TermsResponse;
import com.soragae.jipge.domain.member.entity.Member;
import com.soragae.jipge.domain.member.entity.MemberConsent;
import com.soragae.jipge.domain.member.entity.MemberStatus;
import com.soragae.jipge.domain.member.entity.Terms;
import com.soragae.jipge.domain.member.entity.TermsType;
import com.soragae.jipge.domain.member.repository.MemberConsentRepository;
import com.soragae.jipge.domain.member.repository.MemberRepository;
import com.soragae.jipge.domain.member.repository.TermsRepository;
import com.soragae.jipge.global.exception.BusinessException;
import com.soragae.jipge.global.exception.CommonErrorCode;

/**
 * 약관 목록과 약관 동의를 처리한다(REQ-061, D-18).
 *
 * <pre>
 * 필수 약관(이용약관, 개인정보 수집·이용, 만 14세 이상 확인)에 모두 동의 → 회원을 이용 가능 상태(ACTIVE)로 바꿈
 * 만 14세 이상 확인에 동의하지 않음(가입 전 회원)                         → 가입을 취소하고 회원을 삭제
 * 그 밖의 경우                                                            → 동의한 약관만 기록하고 가입 전 상태 유지
 * </pre>
 *
 * <p>동의한 약관만 행으로 남긴다. 약관을 개정하면 새 버전 행이 생기고, 동의 기록은 동의한 버전을 가리키므로 어느 버전에
 * 동의했는지가 이력으로 남는다.
 *
 * <p>[확인] 약관이 개정되어도 이미 가입을 마친 회원에게 다시 동의를 받지는 않는다. 재동의 정책이 정해지면 추가한다.
 */
@Service
public class ConsentService {

	private static final Logger log = LoggerFactory.getLogger(ConsentService.class);

	private final TermsRepository termsRepository;

	private final MemberConsentRepository memberConsentRepository;

	private final MemberRepository memberRepository;

	private final Clock clock;

	public ConsentService(TermsRepository termsRepository, MemberConsentRepository memberConsentRepository,
			MemberRepository memberRepository, Clock clock) {
		this.termsRepository = termsRepository;
		this.memberConsentRepository = memberConsentRepository;
		this.memberRepository = memberRepository;
		this.clock = clock;
	}

	/** 유형별로 지금 시행 중인 약관을 유형 순서(이용약관, 개인정보, 만 14세)로 돌려준다. */
	@Transactional(readOnly = true)
	public List<TermsResponse> getTerms() {
		return termsInEffect().stream().map(TermsResponse::from).toList();
	}

	/**
	 * 약관 동의를 반영한다.
	 *
	 * <p>가입을 취소한 경우에도 예외를 던지지 않고 결과로 알린다. 예외를 던지면 회원 삭제가 롤백되기 때문이다. 호출하는
	 * 쪽이 로그인 상태를 끝내고 403 {@code UNDER_14}로 응답한다.
	 *
	 * @param memberId 동의하는 회원
	 * @param agreements 약관별 동의 여부
	 * @return 동의를 반영한 결과
	 * @throws BusinessException {@link CommonErrorCode#SESSION_EXPIRED}: 세션은 남아 있는데 회원이 없을 때.
	 *         {@link CommonErrorCode#VALIDATION_FAILED}: 지금 시행 중인 약관이 아닌 ID, 같은 약관을 두 번 보냄.
	 */
	@Transactional
	public Outcome agree(long memberId, List<Agreement> agreements) {
		Member member = this.memberRepository.findByIdForUpdate(memberId)
			.orElseThrow(() -> new BusinessException(CommonErrorCode.SESSION_EXPIRED));
		Map<Long, Terms> inEffect = termsInEffect().stream()
			.collect(Collectors.toMap((terms) -> Objects.requireNonNull(terms.getId()), (terms) -> terms));
		Map<Long, Boolean> answers = toAnswers(agreements, inEffect.keySet());

		if (!member.isActive() && declinedAge14(answers, inEffect.values())) {
			// 프로필·로그인 수단·동의 기록은 DB의 ON DELETE CASCADE로 함께 지워진다.
			this.memberRepository.delete(member);
			log.info("Signup canceled: age confirmation declined, memberId={}", memberId);
			return Outcome.SIGNUP_CANCELED;
		}

		Set<Long> agreedBefore = this.memberConsentRepository.findTermsIdsByMemberId(memberId);
		answers.forEach((termsId, agreed) -> {
			if (agreed && !agreedBefore.contains(termsId)) {
				this.memberConsentRepository.save(new MemberConsent(member, inEffect.get(termsId)));
			}
		});
		// 이미 가입을 마친 회원이 필수 약관에 "동의하지 않음"을 보내도 동의를 거두지 않는다. 필수 동의를 거두는 방법은 탈퇴다.
		if (!member.isActive() && agreedToAllRequired(inEffect.values(), agreedBefore, answers)) {
			member.activate();
			log.info("Signup completed: memberId={}", memberId);
			return Outcome.ACTIVATED;
		}
		return member.isActive() ? Outcome.ALREADY_ACTIVE : Outcome.PENDING;
	}

	/** 유형마다 한 건만 남긴다. 시행 시각이 같은 버전이 둘이면 나중에 추가된 행을 쓴다. */
	private List<Terms> termsInEffect() {
		Map<TermsType, Terms> latest = new EnumMap<>(TermsType.class);
		for (Terms terms : this.termsRepository.findInEffect(Instant.now(this.clock))) {
			latest.put(terms.getType(), terms);
		}
		return latest.values().stream().sorted(Comparator.comparing(Terms::getType)).toList();
	}

	private static Map<Long, Boolean> toAnswers(List<Agreement> agreements, Set<Long> termsIdsInEffect) {
		Map<Long, Boolean> answers = new LinkedHashMap<>();
		for (Agreement agreement : agreements) {
			if (!termsIdsInEffect.contains(agreement.termsId())
					|| answers.put(agreement.termsId(), agreement.agreed()) != null) {
				throw new BusinessException(CommonErrorCode.VALIDATION_FAILED);
			}
		}
		return answers;
	}

	/** 만 14세 이상 확인에 "동의하지 않음"을 명시해 보냈는지. 보내지 않은 것은 아직 답하지 않은 것으로 본다. */
	private static boolean declinedAge14(Map<Long, Boolean> answers, Collection<Terms> inEffect) {
		return inEffect.stream()
			.filter((terms) -> terms.getType() == TermsType.AGE_14)
			.anyMatch((terms) -> Boolean.FALSE.equals(answers.get(terms.getId())));
	}

	private static boolean agreedToAllRequired(Collection<Terms> inEffect, Set<Long> agreedBefore,
			Map<Long, Boolean> answers) {
		return inEffect.stream()
			.filter(Terms::isRequired)
			.allMatch((terms) -> agreedBefore.contains(terms.getId()) || Boolean.TRUE.equals(answers.get(terms.getId())));
	}

	/** 약관 동의를 반영한 결과. */
	public enum Outcome {

		/** 필수 약관에 모두 동의해 방금 가입을 마쳤다. 세션 JWT를 다시 발급해야 한다. */
		ACTIVATED(MemberStatus.ACTIVE),
		/** 이미 가입을 마친 회원이다. */
		ALREADY_ACTIVE(MemberStatus.ACTIVE),
		/** 필수 약관이 남아 가입 전 상태다. */
		PENDING(MemberStatus.PENDING),
		/** 만 14세 이상 확인에 동의하지 않아 가입을 취소하고 회원을 삭제했다. */
		SIGNUP_CANCELED(MemberStatus.PENDING);

		private final MemberStatus memberStatus;

		Outcome(MemberStatus memberStatus) {
			this.memberStatus = memberStatus;
		}

		public MemberStatus memberStatus() {
			return this.memberStatus;
		}

	}

}
