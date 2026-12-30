package com.soragae.jipge.domain.conversation.service;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Set;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.soragae.jipge.domain.conversation.dto.CardPayload;
import com.soragae.jipge.domain.conversation.entity.UiComponent;
import com.soragae.jipge.domain.conversation.repository.UiComponentRepository;
import com.soragae.jipge.domain.conversation.store.ConversationRecords;
import com.soragae.jipge.domain.conversation.store.MemberConversationStore;

import tools.jackson.databind.json.JsonMapper;

/**
 * 대화에서 시작한 위험분석의 결과 카드({@code RiskReportCard})를 저장한다(OCR·위험분석 설계서 9.4절).
 *
 * <p>"분석 진행"은 턴이 아니어서 새 메시지가 없다. 그래서 사용자가 분석을 시작한 입력 카드({@code RiskReviewCard})가 딸린 AI
 * 메시지에 결과 카드를 붙인다.
 *
 * <p>보고서와 이력은 카드보다 중요하다. 카드를 붙일 수 없으면 예외를 던지지 않고 카드만 생략한다.
 */
@Service
public class RiskReportCardService {

	private static final Logger log = LoggerFactory.getLogger(RiskReportCardService.class);

	private final UiComponentRepository uiComponentRepository;

	private final MemberConversationStore store;

	private final JsonMapper jsonMapper;

	public RiskReportCardService(UiComponentRepository uiComponentRepository, MemberConversationStore store,
			JsonMapper jsonMapper) {
		this.uiComponentRepository = uiComponentRepository;
		this.store = store;
		this.jsonMapper = jsonMapper;
	}

	/**
	 * 결과 카드를 입력 카드와 같은 메시지에 추가한다. 이미 저장한 카드는 건너뛴다(재전송). 결과를 먼저 저장한 트랜잭션 안에서
	 * 부른다.
	 *
	 * @param conversationId 보고에 담긴 대화 ID. 있으면 입력 카드의 대화와 같아야 한다.
	 * @param inputComponentId 분석을 시작한 입력 카드. 위험분석 탭에서 시작했으면 {@code null}이다.
	 * @param reportedResultIds 같은 보고로 저장한 결과. 카드는 이 중 하나를 가리켜야 한다.
	 */
	@Transactional(propagation = Propagation.MANDATORY)
	public void save(long memberId, @Nullable String conversationId, @Nullable String inputComponentId,
			List<CardPayload> cards, Set<String> reportedResultIds, Instant now) {
		if (inputComponentId == null) {
			log.info("Run components not stored: no input component, count={}", cards.size());
			return;
		}
		UiComponent input = this.uiComponentRepository.findById(inputComponentId)
			.filter((component) -> component.getType().equals(UiComponent.RISK_REVIEW_CARD))
			.orElse(null);
		if (input == null || (conversationId != null && !conversationId.equals(input.getConversationId()))) {
			log.warn("Run components not stored: input component not found, inputComponentId={}", inputComponentId);
			return;
		}
		// 같은 대화의 턴 완료와 카드 순번이 겹치지 않도록 대화를 잠근다
		ConversationRecords records = this.store.lock(input.getConversationId())
			.filter((found) -> found.conversation().isActive() && found.conversation().isOwnedBy(memberId))
			.orElse(null);
		if (records == null) {
			log.warn("Run components not stored: conversation is deleted or not owned, inputComponentId={}",
					inputComponentId);
			return;
		}
		int seq = records.lastComponentSeq();
		for (CardPayload card : cards) {
			if (records.componentExists(card.componentId())) {
				log.info("Run component already stored: componentId={}", card.componentId());
				continue;
			}
			String props = this.jsonMapper.writeValueAsString(card.props());
			if (!card.type().equals(UiComponent.RISK_REPORT_CARD) || card.resultId() == null
					|| !reportedResultIds.contains(card.resultId())
					|| props.getBytes(StandardCharsets.UTF_8).length > TurnProcessor.MAX_PROPS_BYTES) {
				log.warn("Run component rejected: componentId={}, type={}, resultId={}", card.componentId(),
						card.type(), card.resultId());
				continue;
			}
			records.add(new UiComponent(card.componentId(), input.getConversationId(), input.getMessageId(),
					card.resultId(), card.type(), Objects.requireNonNullElse(card.schemaVersion(), 1), props,
					card.fallbackText(), ++seq, now));
			// 같은 보고에 같은 카드가 두 번 들어 있어도 한 번만 저장한다
			records.flush();
		}
	}

}
