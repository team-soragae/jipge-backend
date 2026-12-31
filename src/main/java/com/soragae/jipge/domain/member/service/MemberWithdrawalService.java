package com.soragae.jipge.domain.member.service;

import java.time.Clock;
import java.time.Instant;
import java.util.Objects;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.soragae.jipge.domain.conversation.repository.AnalysisResultRepository;
import com.soragae.jipge.domain.conversation.repository.ConversationRepository;
import com.soragae.jipge.domain.conversation.repository.UiComponentRepository;
import com.soragae.jipge.domain.member.entity.Member;
import com.soragae.jipge.domain.member.repository.MemberRepository;
import com.soragae.jipge.global.exception.BusinessException;
import com.soragae.jipge.global.exception.CommonErrorCode;

/**
 * 회원 탈퇴를 처리한다(REQ-006, D-13).
 *
 * <p><b>외부 테스트 전용 동작이다. {@code dev}에 병합하지 않는다.</b> 대화는 서비스 개선을 위해 익명 보관용 회원 행으로
 * 옮겨 정해진 기간 동안 남긴다. 누구의 대화였는지는 남기지 않는다.
 *
 * <p>회원 행을 삭제하면 프로필, 소득·자산, 동의 기록, 핀, 위험분석 이력, 탭 실행 결과가 DB의
 * {@code ON DELETE CASCADE}로 함께 지워진다. 로그인 수단도 지워지므로 같은 구글 계정으로 다시 로그인하면 새 계정이 된다.
 */
@Service
public class MemberWithdrawalService {

	private static final Logger log = LoggerFactory.getLogger(MemberWithdrawalService.class);

	private final MemberRepository memberRepository;

	private final ConversationRepository conversationRepository;

	private final AnalysisResultRepository analysisResultRepository;

	private final UiComponentRepository uiComponentRepository;

	private final WithdrawalProperties properties;

	private final Clock clock;

	public MemberWithdrawalService(MemberRepository memberRepository, ConversationRepository conversationRepository,
			AnalysisResultRepository analysisResultRepository, UiComponentRepository uiComponentRepository,
			WithdrawalProperties properties, Clock clock) {
		this.memberRepository = memberRepository;
		this.conversationRepository = conversationRepository;
		this.analysisResultRepository = analysisResultRepository;
		this.uiComponentRepository = uiComponentRepository;
		this.properties = properties;
		this.clock = clock;
	}

	/**
	 * 대화만 익명으로 옮기고 회원과 나머지 데이터를 모두 삭제한다. 로그인 상태는 호출하는 쪽이 삭제가 커밋된 뒤에 끝낸다.
	 *
	 * @throws BusinessException {@link CommonErrorCode#SESSION_EXPIRED}: 세션은 남아 있는데 회원이 없을 때(이미 탈퇴)
	 */
	@Transactional
	public void withdraw(long memberId) {
		Member member = this.memberRepository.findByIdForUpdate(memberId)
			.orElseThrow(() -> new BusinessException(CommonErrorCode.SESSION_EXPIRED));
		if (this.conversationRepository.existsByMemberId(memberId)) {
			keepConversations(memberId);
		}
		this.memberRepository.delete(member);
		log.info("Member withdrawn: memberId={}", memberId);
	}

	/** 옮긴 행의 번호는 로그에 남기지 않는다. 남기면 탈퇴한 회원과 대화를 다시 이을 수 있다. */
	private void keepConversations(long memberId) {
		long anonymousId = Objects.requireNonNull(this.memberRepository.saveAndFlush(Member.createPending()).getId());
		this.uiComponentRepository.detachResultsOutsideConversations(memberId);
		this.conversationRepository.moveAll(memberId, anonymousId);
		this.analysisResultRepository.moveConversationResults(memberId, anonymousId);
	}

	/**
	 * 보관 기간이 지난 탈퇴 회원의 대화를 지운다. 서버가 켜지고 한 주기가 지난 뒤부터 주기마다 실행한다.
	 *
	 * @return 지운 익명 보관용 행 수
	 */
	@Scheduled(initialDelayString = "${jipge.withdrawal.purge-interval}",
			fixedDelayString = "${jipge.withdrawal.purge-interval}")
	public int purgeExpired() {
		int purged = this.memberRepository
			.deleteAnonymousCreatedUntil(Instant.now(this.clock).minus(this.properties.conversationRetention()));
		if (purged > 0) {
			log.info("Withdrawn members' conversations purged: members={}", purged);
		}
		return purged;
	}

}
