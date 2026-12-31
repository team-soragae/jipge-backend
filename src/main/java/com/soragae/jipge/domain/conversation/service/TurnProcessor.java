package com.soragae.jipge.domain.conversation.service;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import com.soragae.jipge.domain.auth.token.TurnTokenService;
import com.soragae.jipge.domain.conversation.dto.CardPayload;
import com.soragae.jipge.domain.conversation.dto.ResultPayload;
import com.soragae.jipge.domain.conversation.dto.TurnAcceptRequest;
import com.soragae.jipge.domain.conversation.dto.TurnAcceptResponse;
import com.soragae.jipge.domain.conversation.dto.TurnAcceptResponse.RecentComponent;
import com.soragae.jipge.domain.conversation.dto.TurnAcceptResponse.RecentMessage;
import com.soragae.jipge.domain.conversation.dto.TurnAcceptResponse.Subject;
import com.soragae.jipge.domain.conversation.dto.TurnCompleteRequest;
import com.soragae.jipge.domain.conversation.dto.TurnCompleteResponse;
import com.soragae.jipge.domain.conversation.dto.TurnFailRequest;
import com.soragae.jipge.domain.conversation.entity.AnalysisResult;
import com.soragae.jipge.domain.conversation.entity.Conversation;
import com.soragae.jipge.domain.conversation.entity.Message;
import com.soragae.jipge.domain.conversation.entity.MessageRole;
import com.soragae.jipge.domain.conversation.entity.MessageStatus;
import com.soragae.jipge.domain.conversation.entity.ResultSource;
import com.soragae.jipge.domain.conversation.entity.Turn;
import com.soragae.jipge.domain.conversation.entity.TurnInputType;
import com.soragae.jipge.domain.conversation.entity.TurnStatus;
import com.soragae.jipge.domain.conversation.entity.UiComponent;
import com.soragae.jipge.domain.conversation.exception.ConversationErrorCode;
import com.soragae.jipge.domain.conversation.store.ConversationRecords;
import com.soragae.jipge.domain.conversation.support.ConversationProperties;
import com.soragae.jipge.domain.conversation.support.ConversationStateCodec;
import com.soragae.jipge.domain.conversation.support.ConversationStates;
import com.soragae.jipge.domain.conversation.support.ConversationStates.ShownResult;
import com.soragae.jipge.domain.conversation.support.SensitiveConditions;
import com.soragae.jipge.domain.conversation.support.Ulids;
import com.soragae.jipge.domain.member.dto.HousingProfileSnapshot;
import com.soragae.jipge.global.exception.BusinessException;
import com.soragae.jipge.global.exception.CommonErrorCode;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * 턴 접수·완료·실패의 공통 규칙(상태 설계서 4·6절). 회원과 비회원이 같은 규칙을 쓴다.
 *
 * <p>저장소({@link ConversationRecords})를 확정하는 일과 질문 수를 세는 일은 호출하는 쪽이 한다. 호출하는 쪽은 같은 대화를
 * 바꾸는 다른 요청이 처리 도중에 끼어들지 않게 해야 한다.
 */
@Component
class TurnProcessor {

	/** 카드 {@code props}의 크기 상한(64KB). */
	static final int MAX_PROPS_BYTES = 64 * 1024;

	/** 규칙·데이터 버전 개념이 없는 결과에 쓰는 값(jipge-ai 공통 계약 7.3절). */
	static final String NOT_APPLICABLE = "NOT_APPLICABLE";

	private static final Logger log = LoggerFactory.getLogger(TurnProcessor.class);

	private final TurnTokenService turnTokenService;

	private final ConversationStateCodec stateCodec;

	private final JsonMapper jsonMapper;

	private final ConversationProperties properties;

	private final Clock clock;

	TurnProcessor(TurnTokenService turnTokenService, ConversationStateCodec stateCodec, JsonMapper jsonMapper,
			ConversationProperties properties, Clock clock) {
		this.turnTokenService = turnTokenService;
		this.stateCodec = stateCodec;
		this.jsonMapper = jsonMapper;
		this.properties = properties;
		this.clock = clock;
	}

	/**
	 * 턴과 사용자 메시지를 추가한다. 같은 {@code clientMessageId}로 이미 접수했으면 아무것도 바꾸지 않고 그 턴을 돌려준다.
	 *
	 * @param profile 판정용 주거 프로필. 비회원이거나 저장한 적이 없으면 {@code null}이다.
	 * @throws BusinessException {@link TurnService#accept} 참고(질문 상한 제외)
	 */
	AcceptedTurn accept(ConversationRecords records, Subject subject, @Nullable HousingProfileSnapshot profile,
			TurnAcceptRequest request) {
		Conversation conversation = records.conversation();
		Turn existing = records.findTurnByClientMessageId(request.clientMessageId()).orElse(null);
		if (existing != null) {
			Message userMessage = records.findLastMessage(existing.getId(), MessageRole.USER)
				.orElseThrow(() -> new IllegalStateException("User message is missing: turnId=" + existing.getId()));
			log.info("Turn accept replayed: turnId={}, status={}", existing.getId(), existing.getStatus());
			return new AcceptedTurn(toAcceptResponse(records, subject, profile, existing, userMessage, true), existing,
					true, List.of());
		}

		Instant now = Instant.now(this.clock);
		TurnInput input = TurnInput.parse(request.input());
		if (input.expectedStateVersion() != null && input.expectedStateVersion() != conversation.getStateVersion()) {
			throw new BusinessException(ConversationErrorCode.STATE_VERSION_CONFLICT);
		}
		List<Turn> interrupted = endStaleRunningTurns(records, now);

		Turn turn = new Turn(Ulids.next(Ulids.TURN_PREFIX, now.toEpochMilli()), conversation.getId(),
				request.clientMessageId(), input.type(), conversation.getStateVersion(), now);
		records.add(turn);
		Message userMessage = new Message(Ulids.next(Ulids.MESSAGE_PREFIX, now.toEpochMilli()), conversation.getId(),
				turn.getId(), records.lastMessageSeq() + 1, MessageRole.USER, input.text(),
				toStoredPayload(input.payload()), MessageStatus.COMPLETE, now);
		records.add(userMessage);
		if (input.type() == TurnInputType.MESSAGE) {
			conversation.assignTitleIfAbsent(input.text());
		}
		conversation.touch(now);
		return new AcceptedTurn(toAcceptResponse(records, subject, profile, turn, userMessage, false), turn, false,
				interrupted);
	}

	/** 카드 제출값을 저장할 JSON으로 만든다. 소득·자산은 대화 상태에만 암호화해 두므로 여기서는 뺀다(상태 설계서 2절). */
	private @Nullable String toStoredPayload(@Nullable JsonNode payload) {
		if (payload == null) {
			return null;
		}
		return this.jsonMapper.writeValueAsString(SensitiveConditions.removeFrom(payload));
	}

	/**
	 * AI 메시지, 결과, 카드, 대화 상태를 반영하고 턴을 완료한다. 이미 완료한 턴이면 아무것도 바꾸지 않고 처음 결과를 돌려준다.
	 *
	 * @throws BusinessException {@link TurnService#complete} 참고
	 */
	TurnCompleteResponse complete(ConversationRecords records, Turn turn, TurnCompleteRequest request) {
		String turnId = turn.getId();
		Conversation conversation = records.conversation();
		if (turn.getStatus() == TurnStatus.COMPLETED) {
			Message saved = records.findLastMessage(turnId, MessageRole.ASSISTANT)
				.orElseThrow(() -> new IllegalStateException("Assistant message is missing: turnId=" + turnId));
			log.info("Turn completion replayed: turnId={}", turnId);
			return new TurnCompleteResponse(saved.getId(),
					Objects.requireNonNullElse(turn.getResultStateVersion(), conversation.getStateVersion()));
		}
		if (!turn.isRunning()) {
			log.info("Late turn completion ignored: turnId={}, status={}", turnId, turn.getStatus());
			throw new BusinessException(ConversationErrorCode.TURN_NOT_RUNNING);
		}
		if (request.baseStateVersion() != conversation.getStateVersion()) {
			throw new BusinessException(ConversationErrorCode.STATE_VERSION_CONFLICT);
		}
		String violation = ConversationStates.findViolation(request.state(),
				this.jsonMapper.writeValueAsString(request.state()));
		if (violation != null) {
			log.warn("Turn completion rejected: turnId={}, reason={}", turnId, violation);
			throw new BusinessException(CommonErrorCode.VALIDATION_FAILED);
		}

		Instant now = Instant.now(this.clock);
		Message assistantMessage = saveAssistantMessage(records, turn, request.assistantMessage(),
				MessageStatus.COMPLETE, now);
		saveResultsAndCards(records, turn, assistantMessage, request.results(), request.components(),
				request.supersedes(), true, now);

		boolean conditionsChanged = ConversationStates
			.conditionsChanged(this.stateCodec.decode(conversation.getId(), conversation.getState()), request.state());
		conversation.updateState(this.stateCodec.encode(conversation.getId(), request.state()),
				Objects.requireNonNullElse(request.stateSchemaVersion(), conversation.getStateSchemaVersion()),
				conditionsChanged);
		conversation.touch(now);
		turn.complete(conversation.getStateVersion(), toJson(request.trace()),
				intOf(request.timings(), "firstEventMs"), intOf(request.timings(), "totalMs"), now);
		log.info("Turn completed: turnId={}, stateVersion={}, components={}", turnId, conversation.getStateVersion(),
				sizeOf(request.components()));
		return new TurnCompleteResponse(assistantMessage.getId(), conversation.getStateVersion());
	}

	/**
	 * 이미 보낸 카드와 중단된 답변을 남기고 턴을 실패로 끝낸다. 이미 끝난 턴이면 아무것도 바꾸지 않는다.
	 *
	 * @return 이번 보고로 실패 처리했는지. 실패 처리했으면 호출하는 쪽이 질문 수를 돌려준다.
	 */
	boolean fail(ConversationRecords records, Turn turn, TurnFailRequest request) {
		if (!turn.isRunning()) {
			log.info("Turn failure ignored: turnId={}, status={}", turn.getId(), turn.getStatus());
			return false;
		}
		Instant now = Instant.now(this.clock);
		String partialText = (request.partialText() == null) ? "" : request.partialText();
		if (!partialText.isBlank() || sizeOf(request.components()) > 0) {
			Message partial = saveAssistantMessage(records, turn, partialText, MessageStatus.PARTIAL, now);
			saveResultsAndCards(records, turn, partial, request.results(), request.components(), null, false, now);
			records.conversation().touch(now);
		}
		turn.fail(request.code(), toJson(request.trace()), now);
		log.info("Turn failed: turnId={}, code={}, components={}", turn.getId(), request.code(),
				sizeOf(request.components()));
		return true;
	}

	/**
	 * 실행 중 턴이 있으면 접수를 막는다. 다만 보고 없이 제한 시간이 지난 턴은 중단 처리하고 새 턴을 받는다. 작업자가
	 * 멈췄거나 FastAPI가 재시작한 경우이며, 별도 배치 없이 다음 접수 때 판정한다(상태 설계서 4.2절).
	 *
	 * @return 중단 처리한 턴들
	 */
	private List<Turn> endStaleRunningTurns(ConversationRecords records, Instant now) {
		List<Turn> interrupted = records.findRunningTurns();
		for (Turn running : interrupted) {
			if (running.getStartedAt().plus(this.properties.runningTurnTimeout()).isAfter(now)) {
				throw new BusinessException(ConversationErrorCode.TURN_IN_PROGRESS);
			}
			running.interrupt(now);
			log.warn("Stale running turn interrupted: turnId={}, startedAt={}", running.getId(),
					running.getStartedAt());
		}
		return interrupted;
	}

	private static Message saveAssistantMessage(ConversationRecords records, Turn turn, String content,
			MessageStatus status, Instant now) {
		Message message = new Message(Ulids.next(Ulids.MESSAGE_PREFIX, now.toEpochMilli()), turn.getConversationId(),
				turn.getId(), records.lastMessageSeq() + 1, MessageRole.ASSISTANT, content, null, status, now);
		records.add(message);
		return message;
	}

	/**
	 * 결과를 먼저 저장하고(카드가 결과를 가리킨다) 카드를 저장한 뒤, 이전 조건 카드를 표시한다.
	 *
	 * @param strict 쓸 수 없는 결과 ID를 만났을 때 보고를 거부할지. 완료 보고는 거부한다(422). 실패 보고는 턴을 끝내는 마지막
	 *        수단이라, 거부하면 턴이 실행 중으로 남고 중단된 답변도 잃는다. 그래서 그 결과를 빼고 저장한다.
	 */
	private void saveResultsAndCards(ConversationRecords records, Turn turn, Message message,
			@Nullable List<ResultPayload> results, @Nullable List<CardPayload> cards,
			@Nullable List<String> supersedes, boolean strict, Instant now) {
		Set<String> knownResultIds = saveResults(records, turn, results, strict, now);
		// 카드 ID → 그 카드가 대신하는 이전 카드 ID 목록. 보고 전체의 supersedes[]는 대신하는 카드를 알 수 없다.
		Map<String, List<String>> supersededBy = new LinkedHashMap<>();
		int seq = records.lastComponentSeq();
		for (CardPayload card : (cards == null) ? List.<CardPayload>of() : cards) {
			String props = this.jsonMapper.writeValueAsString(card.props());
			if (props.getBytes(StandardCharsets.UTF_8).length > MAX_PROPS_BYTES
					|| records.componentExists(card.componentId())) {
				log.warn("Card rejected: turnId={}, componentId={}", turn.getId(), card.componentId());
				throw new BusinessException(CommonErrorCode.VALIDATION_FAILED);
			}
			records.add(new UiComponent(card.componentId(), turn.getConversationId(), message.getId(),
					resolveResultId(records, turn, card, knownResultIds, strict), card.type(),
					Objects.requireNonNullElse(card.schemaVersion(), 1), props, card.fallbackText(), ++seq, now));
			if (card.supersedes() != null && !card.supersedes().isEmpty()) {
				supersededBy.put(card.componentId(), card.supersedes());
			}
		}
		records.flush();

		Set<String> handled = new HashSet<>();
		supersededBy.forEach((newId, oldIds) -> {
			records.findComponents(oldIds).forEach((old) -> old.supersede(newId));
			handled.addAll(oldIds);
		});
		if (supersedes != null) {
			List<String> rest = supersedes.stream().filter((id) -> !handled.contains(id)).toList();
			records.findComponents(rest).forEach((old) -> old.supersede(null));
		}
	}

	/**
	 * 새 결과를 저장한다. 이 대화의 주인이 이미 가진 결과면 다시 저장하지 않는다(NFR-014).
	 *
	 * @return 이 보고에서 저장했거나 이미 저장되어 있던 결과 ID
	 * @throws BusinessException {@link CommonErrorCode#VALIDATION_FAILED}: {@code strict}인데 다른 회원의 결과와 같은 ID
	 */
	private Set<String> saveResults(ConversationRecords records, Turn turn, @Nullable List<ResultPayload> results,
			boolean strict, Instant now) {
		Set<String> saved = new HashSet<>();
		for (ResultPayload result : (results == null) ? List.<ResultPayload>of() : results) {
			boolean exists = records.resultExists(result.resultId());
			if (exists && !records.ownsResult(result.resultId())) {
				log.warn("Result id belongs to another member: turnId={}, resultId={}, rejected={}", turn.getId(),
						result.resultId(), strict);
				if (strict) {
					throw new BusinessException(CommonErrorCode.VALIDATION_FAILED);
				}
				continue;
			}
			if (saved.add(result.resultId()) && !exists) {
				records.add(new AnalysisResult(result.resultId(), records.conversation().getMemberId(),
						turn.getConversationId(), turn.getId(), ResultSource.CHAT, result.tool(),
						Objects.requireNonNullElse(result.schemaVersion(), 1),
						this.jsonMapper.writeValueAsString(result.input()),
						this.jsonMapper.writeValueAsString(result.output()), result.stateVersion(),
						result.profileVersion(), Boolean.TRUE.equals(result.isWhatIf()),
						Objects.requireNonNullElse(result.ruleVersion(), NOT_APPLICABLE),
						Objects.requireNonNullElse(result.dataVersion(), NOT_APPLICABLE), now));
			}
		}
		records.flush();
		return saved;
	}

	/**
	 * 카드가 가리키는 결과 ID를 확인한다. 같은 보고의 {@code results[]}에 있거나 이 대화의 주인이 이미 가진 결과여야 한다.
	 *
	 * @return 확인한 결과 ID. 입력 카드이거나, {@code strict}가 아닌데 쓸 수 없는 결과면 {@code null}이다.
	 * @throws BusinessException {@link CommonErrorCode#VALIDATION_FAILED}: {@code strict}인데 쓸 수 없는 결과
	 */
	private @Nullable String resolveResultId(ConversationRecords records, Turn turn, CardPayload card,
			Set<String> knownResultIds, boolean strict) {
		String resultId = card.resultId();
		if (resultId == null || knownResultIds.contains(resultId)) {
			return resultId;
		}
		if (!records.ownsResult(resultId)) {
			log.warn("Card points to an unusable result: turnId={}, componentId={}, resultId={}, rejected={}",
					turn.getId(), card.componentId(), resultId, strict);
			if (strict) {
				throw new BusinessException(CommonErrorCode.VALIDATION_FAILED);
			}
			return null;
		}
		return resultId;
	}

	private TurnAcceptResponse toAcceptResponse(ConversationRecords records, Subject subject,
			@Nullable HousingProfileSnapshot profile, Turn turn, Message userMessage, boolean replayed) {
		Conversation conversation = records.conversation();
		return new TurnAcceptResponse(turn.getId(), userMessage.getId(),
				this.turnTokenService.issue(turn.getId()), subject, profile, conversation.getStateVersion(),
				ConversationStates.withShownResults(
						this.stateCodec.decode(conversation.getId(), conversation.getState()), riskReports(records)),
				recentMessages(records, turn.getId()), replayed);
	}

	/**
	 * 대화에 붙은 위험분석 결과 카드(OCR·위험분석 설계서 9.4절). 이 카드는 턴 완료 보고가 아니라 실행 완료 보고로 저장되어
	 * {@code state}에 없으므로, 턴을 시작할 때 합쳐 보내 AI가 보고서를 찾을 수 있게 한다.
	 */
	private static List<ShownResult> riskReports(ConversationRecords records) {
		return records.findActiveComponents(UiComponent.RISK_REPORT_CARD)
			.stream()
			.map((card) -> new ShownResult(card.getId(), card.getResultId(), card.getType(),
					stateVersionOf(records, card)))
			.toList();
	}

	/** 카드가 딸린 메시지를 만든 턴의 조건 버전. 실패한 턴은 완료 버전이 없어 접수 때의 버전을 쓴다. */
	private static int stateVersionOf(ConversationRecords records, UiComponent card) {
		Turn turn = records.findTurnOfMessage(card.getMessageId())
			.orElseThrow(() -> new IllegalStateException("Turn is missing: componentId=" + card.getId()));
		return Objects.requireNonNullElse(turn.getResultStateVersion(), turn.getBaseStateVersion());
	}

	/** 방금 접수한 턴을 뺀 최근 턴들의 메시지를 오래된 순으로 모은다. 카드는 요약 필드만 담는다. */
	private List<RecentMessage> recentMessages(ConversationRecords records, String currentTurnId) {
		List<Message> messages = records.findRecentMessages(currentTurnId, this.properties.recentTurns());
		Map<String, List<UiComponent>> componentsByMessage = records
			.findComponentsOfMessages(messages.stream().map(Message::getId).toList())
			.stream()
			.collect(Collectors.groupingBy(UiComponent::getMessageId));
		return messages.stream()
			.map((message) -> new RecentMessage(message.getRole(), message.getContent(), message.getStatus(),
					componentsByMessage.getOrDefault(message.getId(), List.of())
						.stream()
						.map((component) -> new RecentComponent(component.getId(), component.getType(),
								component.getStatus(), component.getResultId(), component.getFallbackText()))
						.toList()))
			.toList();
	}

	private @Nullable String toJson(@Nullable JsonNode node) {
		return (node == null || node.isNull()) ? null : this.jsonMapper.writeValueAsString(node);
	}

	private static @Nullable Integer intOf(@Nullable JsonNode node, String name) {
		JsonNode value = (node == null) ? null : node.get(name);
		return (value != null && value.isIntegralNumber() && value.canConvertToInt()) ? value.intValue() : null;
	}

	private static int sizeOf(@Nullable List<?> list) {
		return (list == null) ? 0 : list.size();
	}

	/**
	 * 접수한 턴.
	 *
	 * @param replayed 이미 접수한 요청의 재전송인지. 재전송이면 바뀐 것이 없다.
	 * @param interrupted 이번 접수 때 중단 처리한 턴들. 새 턴과 함께 저장하고 질문 수를 돌려준다.
	 */
	record AcceptedTurn(TurnAcceptResponse response, Turn turn, boolean replayed, List<Turn> interrupted) {

	}

	/**
	 * 턴 입력(API 명세 "input 형식").
	 *
	 * @param text 사용자 메시지 본문. 일반 질문만 있고, 온보딩·카드 제출은 빈 문자열이다.
	 * @param payload 온보딩·카드 제출값 전체. 일반 질문은 {@code null}이다.
	 * @param expectedStateVersion 온보딩·카드 제출이 기준으로 삼은 조건 버전. 일반 질문은 {@code null}이다.
	 */
	private record TurnInput(TurnInputType type, String text, @Nullable JsonNode payload,
			@Nullable Integer expectedStateVersion) {

		static TurnInput parse(JsonNode input) {
			JsonNode typeNode = input.get("type");
			if (!input.isObject() || typeNode == null || !typeNode.isString()) {
				throw new BusinessException(CommonErrorCode.VALIDATION_FAILED);
			}
			TurnInputType type;
			try {
				type = TurnInputType.valueOf(typeNode.asString().toUpperCase(Locale.ROOT));
			}
			catch (IllegalArgumentException ex) {
				throw new BusinessException(CommonErrorCode.VALIDATION_FAILED);
			}
			if (type == TurnInputType.MESSAGE) {
				JsonNode text = input.get("text");
				if (text == null || !text.isString() || text.asString().isBlank()) {
					throw new BusinessException(CommonErrorCode.VALIDATION_FAILED);
				}
				return new TurnInput(type, text.asString(), null, null);
			}
			JsonNode expected = input.get("expectedStateVersion");
			if (expected == null || !expected.isIntegralNumber() || !expected.canConvertToInt()) {
				throw new BusinessException(CommonErrorCode.VALIDATION_FAILED);
			}
			return new TurnInput(type, "", input, expected.intValue());
		}

	}

}
