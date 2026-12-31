package com.soragae.jipge.domain.conversation.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import com.soragae.jipge.domain.conversation.dto.TurnAcceptRequest;
import com.soragae.jipge.domain.conversation.dto.TurnAcceptResponse;
import com.soragae.jipge.domain.conversation.dto.TurnAcceptResponse.Subject;
import com.soragae.jipge.domain.conversation.dto.TurnCompleteRequest;
import com.soragae.jipge.domain.conversation.dto.TurnCompleteResponse;
import com.soragae.jipge.domain.conversation.dto.TurnFailRequest;
import com.soragae.jipge.domain.conversation.entity.Turn;
import com.soragae.jipge.domain.conversation.exception.ConversationErrorCode;
import com.soragae.jipge.domain.conversation.repository.TurnRepository;
import com.soragae.jipge.domain.conversation.service.TurnProcessor.AcceptedTurn;
import com.soragae.jipge.domain.conversation.store.ConversationRecords;
import com.soragae.jipge.domain.conversation.store.MemberConversationStore;
import com.soragae.jipge.domain.member.exception.MemberErrorCode;
import com.soragae.jipge.domain.member.quota.MemberQuotaService;
import com.soragae.jipge.domain.member.service.HousingProfileService;
import com.soragae.jipge.global.exception.BusinessException;
import com.soragae.jipge.global.exception.CommonErrorCode;

/**
 * FastAPI의 회원 턴 접수와 모든 턴의 완료·실패 보고를 처리한다(API 명세 "Spring 내부 API", 상태 설계서 4·6절).
 *
 * <pre>
 * 턴 접수 → 턴(RUNNING)과 사용자 메시지 저장, 현재 대화 상태와 최근 메시지 응답
 * 완료 보고 → AI 메시지·결과·카드·대화 상태를 한 트랜잭션으로 저장, 턴 COMPLETED
 * 실패 보고 → 이미 보낸 카드와 중단된 답변만 저장, 대화 상태는 그대로, 턴 FAILED
 * </pre>
 *
 * <p>세 처리 모두 대화 행을 잠그고 시작한다. 같은 대화의 요청이 하나씩 처리되어 메시지 순번이 겹치지 않고, 실행 중 턴
 * 검사와 턴 저장 사이에 다른 턴이 끼어들지 않는다.
 *
 * <p>턴 규칙은 {@link TurnProcessor}에 있다. 비회원의 턴은 {@link GuestTurnService}가 처리하며, 완료·실패 보고에는 턴 ID만
 * 있으므로 DB에 없는 턴이면 그쪽으로 넘긴다.
 */
@Service
public class TurnService {

	private static final Logger log = LoggerFactory.getLogger(TurnService.class);

	private final TurnRepository turnRepository;

	private final MemberConversationStore store;

	private final TurnProcessor turnProcessor;

	private final GuestTurnService guestTurnService;

	private final HousingProfileService housingProfileService;

	private final MemberQuotaService memberQuotaService;

	public TurnService(TurnRepository turnRepository, MemberConversationStore store, TurnProcessor turnProcessor,
			GuestTurnService guestTurnService, HousingProfileService housingProfileService,
			MemberQuotaService memberQuotaService) {
		this.turnRepository = turnRepository;
		this.store = store;
		this.turnProcessor = turnProcessor;
		this.guestTurnService = guestTurnService;
		this.housingProfileService = housingProfileService;
		this.memberQuotaService = memberQuotaService;
	}

	/**
	 * 턴을 접수한다. 같은 {@code clientMessageId}로 다시 오면 새 턴을 만들지 않고 처음 접수한 턴을 돌려준다(NFR-029).
	 *
	 * <p>접수한 턴은 하루 사용량에 1회로 세고, 실패하거나 중단되면 돌려준다. 거부한 요청과 재전송은 세지 않는다(NFR-036).
	 *
	 * @param memberId 세션 JWT에서 꺼낸 회원 ID
	 * @throws BusinessException {@link CommonErrorCode#NOT_FOUND}·{@link CommonErrorCode#FORBIDDEN_RESOURCE}: 대화 확인 실패.
	 *         {@link ConversationErrorCode#TURN_IN_PROGRESS}: 같은 대화에서 턴 실행 중.
	 *         {@link ConversationErrorCode#STATE_VERSION_CONFLICT}: {@code expectedStateVersion}이 현재 버전과 다름.
	 *         {@link CommonErrorCode#VALIDATION_FAILED}: {@code input} 형식 오류.
	 *         {@link MemberErrorCode#QUOTA_EXCEEDED}: 하루 질문 상한 초과.
	 *         {@link MemberErrorCode#RATE_LIMITED}: 1분 질문 상한 초과(외부 테스트 전용).
	 */
	@Transactional
	public TurnAcceptResponse accept(long memberId, String conversationId, TurnAcceptRequest request) {
		ConversationRecords records = this.store.lock(conversationId).orElse(null);
		if (records == null) {
			throw new BusinessException(CommonErrorCode.NOT_FOUND);
		}
		ConversationService.requireOwned(records.conversation(), memberId);
		AcceptedTurn accepted = this.turnProcessor.accept(records, Subject.member(memberId),
				this.housingProfileService.findSnapshot(memberId).orElse(null), request);
		if (accepted.replayed()) {
			return accepted.response();
		}

		// Valkey 카운터는 트랜잭션과 함께 되돌아가지 않는다. 저장이 실패한 요청을 세지 않도록 DB에 모두 쓴 뒤 마지막에 센다.
		// 상한을 넘으면 예외로 롤백되어 턴이 남지 않는다.
		records.flush();
		Turn turn = accepted.turn();
		this.memberQuotaService.consumeMinute(memberId);
		this.memberQuotaService.consume(memberId, turn.getStartedAt(),
				accepted.interrupted().stream().map(Turn::getStartedAt).toList());
		log.info("Turn accepted: turnId={}, conversationId={}, inputType={}", turn.getId(), conversationId,
				turn.getInputType());
		return accepted.response();
	}

	/**
	 * 턴 완료 보고를 저장한다. AI 메시지, 결과, 카드, 대화 상태를 한 트랜잭션으로 저장하므로 일부만 저장된 상태가 생기지
	 * 않는다(상태 설계서 6.2절).
	 *
	 * <p>이미 완료한 턴에 같은 보고가 다시 오면(재시도) 저장하지 않고 처음 결과를 돌려준다.
	 *
	 * @throws BusinessException {@link CommonErrorCode#NOT_FOUND}: 없는 턴.
	 *         {@link ConversationErrorCode#TURN_NOT_RUNNING}: 이미 실패·중단 처리된 턴.
	 *         {@link ConversationErrorCode#STATE_VERSION_CONFLICT}: {@code baseStateVersion}이 현재 버전과 다름.
	 *         {@link CommonErrorCode#VALIDATION_FAILED}: {@code state}·카드·결과 검사 실패. 재시도해도 같으므로 FastAPI는
	 *         실패 보고로 끝낸다.
	 */
	@Transactional
	public TurnCompleteResponse complete(String turnId, TurnCompleteRequest request) {
		Turn turn = this.turnRepository.findById(turnId).orElse(null);
		if (turn == null) {
			return this.guestTurnService.complete(turnId, request);
		}
		return this.turnProcessor.complete(lock(turn), turn, request);
	}

	/**
	 * 턴 실패 보고를 저장한다. 실패 전에 이미 보낸 카드와 중단된 답변은 남기고, 대화 상태는 바꾸지 않는다(NFR-007,
	 * 상태 설계서 6.3절). 이미 끝난 턴이면 아무것도 하지 않는다.
	 *
	 * <p>답변 실패는 사용자 잘못이 아니므로 하루 사용량 1회를 돌려준다.
	 *
	 * @throws BusinessException {@link CommonErrorCode#NOT_FOUND}: 없는 턴.
	 */
	@Transactional
	public void fail(String turnId, TurnFailRequest request) {
		Turn turn = this.turnRepository.findById(turnId).orElse(null);
		if (turn == null) {
			this.guestTurnService.fail(turnId, request);
			return;
		}
		ConversationRecords records = lock(turn);
		if (this.turnProcessor.fail(records, turn, request)) {
			refundAfterCommit(records.conversation().getMemberId(), turn);
		}
	}

	/**
	 * 실패가 DB에 확정된 뒤 사용량을 돌려준다. 커밋 전에 돌려주면, 커밋이 실패해 보고가 다시 왔을 때 두 번 돌려준다.
	 * 이미 저장한 실패 보고를 오류로 응답하지 않도록 Valkey 장애는 로그만 남긴다.
	 */
	private void refundAfterCommit(long memberId, Turn turn) {
		TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {

			@Override
			public void afterCommit() {
				try {
					TurnService.this.memberQuotaService.refund(memberId, turn.getStartedAt());
				}
				catch (DataAccessException ex) {
					log.error("Quota refund failed: turnId={}", turn.getId(), ex);
				}
			}

		});
	}

	/** 턴의 대화를 잠근 뒤 턴을 다시 읽어, 잠금을 기다리는 동안 바뀐 상태를 반영한다. */
	private ConversationRecords lock(Turn turn) {
		ConversationRecords records = this.store.lock(turn.getConversationId())
			.orElseThrow(() -> new BusinessException(CommonErrorCode.NOT_FOUND));
		this.store.refresh(turn);
		return records;
	}

}
