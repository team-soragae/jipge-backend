package com.soragae.jipge.domain.conversation.service;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import com.soragae.jipge.domain.conversation.entity.AnalysisResult;
import com.soragae.jipge.domain.conversation.entity.Turn;
import com.soragae.jipge.domain.conversation.entity.UiComponent;
import com.soragae.jipge.domain.conversation.repository.AnalysisResultRepository;
import com.soragae.jipge.domain.conversation.repository.ConversationRepository;
import com.soragae.jipge.domain.conversation.repository.MessageRepository;
import com.soragae.jipge.domain.conversation.repository.TurnRepository;
import com.soragae.jipge.domain.conversation.repository.UiComponentRepository;
import com.soragae.jipge.domain.conversation.store.GuestConversation;
import com.soragae.jipge.domain.conversation.store.GuestConversationRecords;
import com.soragae.jipge.domain.conversation.store.GuestConversationStore;
import com.soragae.jipge.domain.guest.GuestQuota;
import com.soragae.jipge.domain.guest.GuestSessionService;

/**
 * 로그인한 비회원의 현재 대화를 회원 계정으로 옮긴다(REQ-016, D-16, 상태 설계서 8절).
 *
 * <pre>
 * 실행 중 턴을 중단 처리(Valkey) → 대화·턴·메시지·결과·카드를 회원 ID를 붙여 DB에 저장 → 옮긴 키 삭제
 * </pre>
 *
 * <p>ID와 조건 버전, 암호화한 조건까지 그대로 옮긴다. 조건 암호문은 대화 ID에만 묶여 있어 그대로 읽을 수 있다. DB 저장에
 * 실패하면 Valkey의 원본은 만료될 때까지 남는다.
 *
 * <p>대화 없이 탭에서 실행한 결과는 옮기지 않는다. 명세가 옮기라고 한 것은 현재 대화와 딸린 데이터다.
 */
@Service
public class GuestMigrationService {

	/** 이전하는 사이 완료·실패 보고가 끼어들 수 있는 횟수보다 넉넉하게 둔다. */
	private static final int MAX_ATTEMPTS = 10;

	private static final Logger log = LoggerFactory.getLogger(GuestMigrationService.class);

	private final GuestSessionService guestSessionService;

	private final GuestConversationStore store;

	private final GuestQuota guestQuota;

	private final ConversationRepository conversationRepository;

	private final TurnRepository turnRepository;

	private final MessageRepository messageRepository;

	private final AnalysisResultRepository analysisResultRepository;

	private final UiComponentRepository uiComponentRepository;

	private final TransactionTemplate transactionTemplate;

	private final Clock clock;

	public GuestMigrationService(GuestSessionService guestSessionService, GuestConversationStore store,
			GuestQuota guestQuota, ConversationRepository conversationRepository, TurnRepository turnRepository,
			MessageRepository messageRepository, AnalysisResultRepository analysisResultRepository,
			UiComponentRepository uiComponentRepository, TransactionTemplate transactionTemplate, Clock clock) {
		this.guestSessionService = guestSessionService;
		this.store = store;
		this.guestQuota = guestQuota;
		this.conversationRepository = conversationRepository;
		this.turnRepository = turnRepository;
		this.messageRepository = messageRepository;
		this.analysisResultRepository = analysisResultRepository;
		this.uiComponentRepository = uiComponentRepository;
		this.transactionTemplate = transactionTemplate;
		this.clock = clock;
	}

	/**
	 * 비회원의 현재 대화를 회원에게 옮긴다. 세션이 끝났거나 질문한 대화가 없으면 아무것도 하지 않는다.
	 *
	 * @param guestId 비회원 쿠키 값
	 * @param viewedId 로그인을 누를 때 보고 있던 대화 ID. 모르면 {@code null}이다.
	 * @return 옮긴 대화 ID
	 */
	public Optional<String> move(String guestId, long memberId, @Nullable String viewedId) {
		if (this.guestSessionService.find(guestId).isEmpty()) {
			return Optional.empty();
		}
		GuestConversationRecords records = endRunningTurns(guestId, viewedId).orElse(null);
		if (records == null) {
			return Optional.empty();
		}
		String conversationId = records.conversation().getId();
		this.transactionTemplate.executeWithoutResult((status) -> {
			// 지난번에 DB 저장까지 끝나고 키 삭제만 실패했으면 이미 있다. 다시 넣지 않고 키만 지운다.
			if (!this.conversationRepository.existsById(conversationId)) {
				insert(records.data(), findResults(guestId, records.data()), memberId);
			}
		});
		this.store.deleteMoved(records);
		log.info("Guest conversation moved: memberId={}, conversationId={}, turns={}", memberId, conversationId,
				records.data().turns().size());
		return Optional.of(conversationId);
	}

	/**
	 * 옮길 대화의 실행 중 턴을 중단 처리하고 질문 수를 돌려준다. 옮기기 전에 Valkey에 먼저 저장해, 이전하는 사이에 도착한
	 * 완료 보고가 옮기지 않은 답변을 저장하고 성공으로 응답하지 않게 한다.
	 */
	private Optional<GuestConversationRecords> endRunningTurns(String guestId, @Nullable String viewedId) {
		for (int attempt = 0; attempt < MAX_ATTEMPTS; attempt++) {
			GuestConversationRecords records = this.store.findConversationToMove(guestId, viewedId).orElse(null);
			if (records == null) {
				return Optional.empty();
			}
			List<Turn> running = records.findRunningTurns();
			if (running.isEmpty()) {
				return Optional.of(records);
			}
			Instant now = Instant.now(this.clock);
			running.forEach((turn) -> turn.interrupt(now));
			if (this.store.save(records, this.guestQuota.refund(running.stream().map(Turn::getId).toList()))) {
				return Optional.of(records);
			}
		}
		throw new IllegalStateException("Guest conversation kept changing while moving");
	}

	private List<AnalysisResult> findResults(String guestId, GuestConversation data) {
		List<AnalysisResult> results = new ArrayList<>();
		data.resultIds().forEach((id) -> this.store.findResult(guestId, id).ifPresent(results::add));
		return results;
	}

	/** 외래 키가 가리키는 쪽부터 저장한다. */
	private void insert(GuestConversation data, List<AnalysisResult> results, long memberId) {
		data.conversation().assignTo(memberId);
		results.forEach((result) -> result.assignTo(memberId));
		this.conversationRepository.saveAndFlush(data.conversation());
		this.turnRepository.saveAllAndFlush(data.turns());
		this.messageRepository.saveAllAndFlush(data.messages());
		this.analysisResultRepository.saveAllAndFlush(results);

		// 이전 조건 카드는 뒤에 만든 카드를 가리킨다. 가리키는 카드가 아직 없으므로 모두 넣은 뒤 연결한다.
		Map<UiComponent, String> supersededBy = new LinkedHashMap<>();
		for (UiComponent component : data.components()) {
			String newId = component.detachSupersededBy();
			if (newId != null) {
				supersededBy.put(component, newId);
			}
		}
		this.uiComponentRepository.saveAllAndFlush(data.components());
		supersededBy.forEach(UiComponent::supersede);
	}

}
