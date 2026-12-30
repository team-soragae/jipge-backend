package com.soragae.jipge.domain.conversation.service;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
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
import org.springframework.dao.DataAccessException;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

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
import com.soragae.jipge.domain.conversation.repository.AnalysisResultRepository;
import com.soragae.jipge.domain.conversation.repository.ConversationRepository;
import com.soragae.jipge.domain.conversation.repository.MessageRepository;
import com.soragae.jipge.domain.conversation.repository.TurnRepository;
import com.soragae.jipge.domain.conversation.repository.UiComponentRepository;
import com.soragae.jipge.domain.conversation.support.ConversationProperties;
import com.soragae.jipge.domain.conversation.support.ConversationStateCodec;
import com.soragae.jipge.domain.conversation.support.ConversationStates;
import com.soragae.jipge.domain.conversation.support.SensitiveConditions;
import com.soragae.jipge.domain.conversation.support.Ulids;
import com.soragae.jipge.domain.member.exception.MemberErrorCode;
import com.soragae.jipge.domain.member.quota.MemberQuotaService;
import com.soragae.jipge.domain.member.service.HousingProfileService;
import com.soragae.jipge.global.exception.BusinessException;
import com.soragae.jipge.global.exception.CommonErrorCode;

import jakarta.persistence.EntityManager;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * FastAPI의 턴 접수·완료·실패 보고를 처리한다(API 명세 "Spring 내부 API", 상태 설계서 4·6절).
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
 * <p>M1 범위에서 하지 않는 것: 사용량 검사(#13), 비회원 저장소(#12).
 */
@Service
public class TurnService {

	/** 카드 {@code props}의 크기 상한(64KB). */
	static final int MAX_PROPS_BYTES = 64 * 1024;

	/** 규칙·데이터 버전 개념이 없는 결과에 쓰는 값(jipge-ai 공통 계약 7.3절). */
	static final String NOT_APPLICABLE = "NOT_APPLICABLE";

	private static final Logger log = LoggerFactory.getLogger(TurnService.class);

	private final ConversationRepository conversationRepository;

	private final TurnRepository turnRepository;

	private final MessageRepository messageRepository;

	private final UiComponentRepository uiComponentRepository;

	private final AnalysisResultRepository analysisResultRepository;

	private final EntityManager entityManager;

	private final TurnTokenService turnTokenService;

	private final HousingProfileService housingProfileService;

	private final MemberQuotaService memberQuotaService;

	private final ConversationStateCodec stateCodec;

	private final JsonMapper jsonMapper;

	private final ConversationProperties properties;

	private final Clock clock;

	public TurnService(ConversationRepository conversationRepository, TurnRepository turnRepository,
			MessageRepository messageRepository, UiComponentRepository uiComponentRepository,
			AnalysisResultRepository analysisResultRepository, EntityManager entityManager,
			TurnTokenService turnTokenService, HousingProfileService housingProfileService,
			MemberQuotaService memberQuotaService, ConversationStateCodec stateCodec, JsonMapper jsonMapper,
			ConversationProperties properties, Clock clock) {
		this.conversationRepository = conversationRepository;
		this.turnRepository = turnRepository;
		this.messageRepository = messageRepository;
		this.uiComponentRepository = uiComponentRepository;
		this.analysisResultRepository = analysisResultRepository;
		this.entityManager = entityManager;
		this.turnTokenService = turnTokenService;
		this.housingProfileService = housingProfileService;
		this.memberQuotaService = memberQuotaService;
		this.stateCodec = stateCodec;
		this.jsonMapper = jsonMapper;
		this.properties = properties;
		this.clock = clock;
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
	 */
	@Transactional
	public TurnAcceptResponse accept(long memberId, String conversationId, TurnAcceptRequest request) {
		Conversation conversation = ConversationService
			.requireOwned(this.conversationRepository.findByIdForUpdate(conversationId).orElse(null), memberId);

		Turn existing = this.turnRepository
			.findByConversationIdAndClientMessageId(conversationId, request.clientMessageId())
			.orElse(null);
		if (existing != null) {
			Message userMessage = this.messageRepository
				.findFirstByTurnIdAndRoleOrderBySeqDesc(existing.getId(), MessageRole.USER)
				.orElseThrow(() -> new IllegalStateException("User message is missing: turnId=" + existing.getId()));
			log.info("Turn accept replayed: turnId={}, status={}", existing.getId(), existing.getStatus());
			return toAcceptResponse(memberId, conversation, existing, userMessage);
		}

		Instant now = Instant.now(this.clock);
		TurnInput input = TurnInput.parse(request.input());
		if (input.expectedStateVersion() != null && input.expectedStateVersion() != conversation.getStateVersion()) {
			throw new BusinessException(ConversationErrorCode.STATE_VERSION_CONFLICT);
		}
		List<Instant> interrupted = endStaleRunningTurns(conversationId, now);

		Turn turn = this.turnRepository.save(new Turn(Ulids.next(Ulids.TURN_PREFIX, now.toEpochMilli()),
				conversationId, request.clientMessageId(), input.type(), conversation.getStateVersion(), now));
		Message userMessage = this.messageRepository
			.save(new Message(Ulids.next(Ulids.MESSAGE_PREFIX, now.toEpochMilli()), conversationId, turn.getId(),
					this.messageRepository.findMaxSeq(conversationId) + 1, MessageRole.USER, input.text(),
					toStoredPayload(input.payload()),
					MessageStatus.COMPLETE, now));
		if (input.type() == TurnInputType.MESSAGE) {
			conversation.assignTitleIfAbsent(input.text());
		}
		conversation.touch(now);
		TurnAcceptResponse response = toAcceptResponse(memberId, conversation, turn, userMessage);

		// Valkey 카운터는 트랜잭션과 함께 되돌아가지 않는다. 저장이 실패한 요청을 세지 않도록 DB에 모두 쓴 뒤 마지막에 센다.
		// 상한을 넘으면 예외로 롤백되어 턴이 남지 않는다.
		this.entityManager.flush();
		this.memberQuotaService.consume(memberId, now, interrupted);
		log.info("Turn accepted: turnId={}, conversationId={}, inputType={}", turn.getId(), conversationId,
				input.type());
		return response;
	}

	/** 카드 제출값을 저장할 JSON으로 만든다. 소득·자산은 대화 상태에만 암호화해 두므로 여기서는 뺀다(상태 설계서 2절). */
	private @Nullable String toStoredPayload(@Nullable JsonNode payload) {
		if (payload == null) {
			return null;
		}
		return this.jsonMapper.writeValueAsString(SensitiveConditions.removeFrom(payload));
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
	 *         {@link CommonErrorCode#VALIDATION_FAILED}: {@code state}·카드 검사 실패. 재시도해도 같으므로 FastAPI는
	 *         실패 보고로 끝낸다.
	 */
	@Transactional
	public TurnCompleteResponse complete(String turnId, TurnCompleteRequest request) {
		LockedTurn locked = lockTurn(turnId);
		Turn turn = locked.turn();
		Conversation conversation = locked.conversation();
		if (turn.getStatus() == TurnStatus.COMPLETED) {
			Message saved = this.messageRepository
				.findFirstByTurnIdAndRoleOrderBySeqDesc(turnId, MessageRole.ASSISTANT)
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
		Message assistantMessage = saveAssistantMessage(turn, request.assistantMessage(), MessageStatus.COMPLETE, now);
		saveResultsAndCards(conversation, turn, assistantMessage, request.results(), request.components(),
				request.supersedes(), now);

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
	 * 턴 실패 보고를 저장한다. 실패 전에 이미 보낸 카드와 중단된 답변은 남기고, 대화 상태는 바꾸지 않는다(NFR-007,
	 * 상태 설계서 6.3절). 이미 끝난 턴이면 아무것도 하지 않는다.
	 *
	 * <p>답변 실패는 사용자 잘못이 아니므로 하루 사용량 1회를 돌려준다.
	 *
	 * @throws BusinessException {@link CommonErrorCode#NOT_FOUND}: 없는 턴.
	 */
	@Transactional
	public void fail(String turnId, TurnFailRequest request) {
		LockedTurn locked = lockTurn(turnId);
		Turn turn = locked.turn();
		if (!turn.isRunning()) {
			log.info("Turn failure ignored: turnId={}, status={}", turnId, turn.getStatus());
			return;
		}
		Instant now = Instant.now(this.clock);
		String partialText = (request.partialText() == null) ? "" : request.partialText();
		if (!partialText.isBlank() || sizeOf(request.components()) > 0) {
			Message partial = saveAssistantMessage(turn, partialText, MessageStatus.PARTIAL, now);
			saveResultsAndCards(locked.conversation(), turn, partial, request.results(), request.components(), null,
					now);
			locked.conversation().touch(now);
		}
		turn.fail(request.code(), toJson(request.trace()), now);
		refundAfterCommit(locked.conversation().getMemberId(), turn);
		log.info("Turn failed: turnId={}, code={}, components={}", turnId, request.code(),
				sizeOf(request.components()));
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

	/** 턴과 그 대화를 잠그고 읽는다. 대화를 잠근 뒤 턴을 다시 읽어, 잠금을 기다리는 동안 바뀐 상태를 반영한다. */
	private LockedTurn lockTurn(String turnId) {
		Turn turn = this.turnRepository.findById(turnId)
			.orElseThrow(() -> new BusinessException(CommonErrorCode.NOT_FOUND));
		Conversation conversation = this.conversationRepository.findByIdForUpdate(turn.getConversationId())
			.orElseThrow(() -> new BusinessException(CommonErrorCode.NOT_FOUND));
		this.entityManager.refresh(turn);
		return new LockedTurn(turn, conversation);
	}

	/**
	 * 실행 중 턴이 있으면 접수를 막는다. 다만 보고 없이 제한 시간이 지난 턴은 중단 처리하고 새 턴을 받는다. 작업자가
	 * 멈췄거나 FastAPI가 재시작한 경우이며, 별도 배치 없이 다음 접수 때 판정한다(상태 설계서 4.2절).
	 *
	 * @return 중단 처리한 턴들의 접수 시각
	 */
	private List<Instant> endStaleRunningTurns(String conversationId, Instant now) {
		List<Instant> interrupted = new ArrayList<>();
		for (Turn running : this.turnRepository.findByConversationIdAndStatus(conversationId, TurnStatus.RUNNING)) {
			if (running.getStartedAt().plus(this.properties.runningTurnTimeout()).isAfter(now)) {
				throw new BusinessException(ConversationErrorCode.TURN_IN_PROGRESS);
			}
			running.interrupt(now);
			interrupted.add(running.getStartedAt());
			log.warn("Stale running turn interrupted: turnId={}, startedAt={}", running.getId(),
					running.getStartedAt());
		}
		return interrupted;
	}

	private Message saveAssistantMessage(Turn turn, String content, MessageStatus status, Instant now) {
		return this.messageRepository
			.save(new Message(Ulids.next(Ulids.MESSAGE_PREFIX, now.toEpochMilli()), turn.getConversationId(),
					turn.getId(), this.messageRepository.findMaxSeq(turn.getConversationId()) + 1,
					MessageRole.ASSISTANT, content, null, status, now));
	}

	/** 결과를 먼저 저장하고(카드가 결과를 가리킨다) 카드를 저장한 뒤, 이전 조건 카드를 표시한다. */
	private void saveResultsAndCards(Conversation conversation, Turn turn, Message message,
			@Nullable List<ResultPayload> results, @Nullable List<CardPayload> cards,
			@Nullable List<String> supersedes, Instant now) {
		Set<String> knownResultIds = saveResults(conversation, turn, results, now);
		// 카드 ID → 그 카드가 대신하는 이전 카드 ID 목록. 보고 전체의 supersedes[]는 대신하는 카드를 알 수 없다.
		Map<String, List<String>> supersededBy = new LinkedHashMap<>();
		int seq = this.uiComponentRepository.findMaxSeq(conversation.getId());
		for (CardPayload card : (cards == null) ? List.<CardPayload>of() : cards) {
			String props = this.jsonMapper.writeValueAsString(card.props());
			if (props.getBytes(StandardCharsets.UTF_8).length > MAX_PROPS_BYTES
					|| this.uiComponentRepository.existsById(card.componentId())) {
				log.warn("Card rejected: turnId={}, componentId={}", turn.getId(), card.componentId());
				throw new BusinessException(CommonErrorCode.VALIDATION_FAILED);
			}
			this.uiComponentRepository.save(new UiComponent(card.componentId(), conversation.getId(), message.getId(),
					resolveResultId(conversation, turn, card, knownResultIds), card.type(),
					Objects.requireNonNullElse(card.schemaVersion(), 1), props, card.fallbackText(), ++seq, now));
			if (card.supersedes() != null && !card.supersedes().isEmpty()) {
				supersededBy.put(card.componentId(), card.supersedes());
			}
		}
		this.uiComponentRepository.flush();

		Set<String> handled = new HashSet<>();
		supersededBy.forEach((newId, oldIds) -> {
			this.uiComponentRepository.findByConversationIdAndIdIn(conversation.getId(), oldIds)
				.forEach((old) -> old.supersede(newId));
			handled.addAll(oldIds);
		});
		if (supersedes != null) {
			List<String> rest = supersedes.stream().filter((id) -> !handled.contains(id)).toList();
			this.uiComponentRepository.findByConversationIdAndIdIn(conversation.getId(), rest)
				.forEach((old) -> old.supersede(null));
		}
	}

	/** @return 이 보고에서 저장했거나 이미 저장되어 있던 결과 ID */
	private Set<String> saveResults(Conversation conversation, Turn turn, @Nullable List<ResultPayload> results,
			Instant now) {
		Set<String> saved = new HashSet<>();
		for (ResultPayload result : (results == null) ? List.<ResultPayload>of() : results) {
			if (saved.add(result.resultId()) && !this.analysisResultRepository.existsById(result.resultId())) {
				this.analysisResultRepository.save(new AnalysisResult(result.resultId(), conversation.getMemberId(),
						conversation.getId(), turn.getId(), ResultSource.CHAT, result.tool(),
						Objects.requireNonNullElse(result.schemaVersion(), 1),
						this.jsonMapper.writeValueAsString(result.input()),
						this.jsonMapper.writeValueAsString(result.output()), result.stateVersion(),
						result.profileVersion(), Boolean.TRUE.equals(result.isWhatIf()),
						Objects.requireNonNullElse(result.ruleVersion(), NOT_APPLICABLE),
						Objects.requireNonNullElse(result.dataVersion(), NOT_APPLICABLE), now));
			}
		}
		this.analysisResultRepository.flush();
		return saved;
	}

	/**
	 * 카드가 가리키는 결과 ID를 확인한다. 저장된 결과가 없으면 {@code null}로 저장한다.
	 *
	 * <p>[확인] 명세대로라면 결과 카드의 결과는 같은 보고의 {@code results[]}에 있어야 한다. M1 목업은 결과 없이 카드만
	 * 보내므로, 얇은 연결을 막지 않도록 거부하지 않고 결과 연결만 뺀다. 결과 저장을 붙이면 검사 실패(422)로 바꾼다.
	 */
	private @Nullable String resolveResultId(Conversation conversation, Turn turn, CardPayload card,
			Set<String> knownResultIds) {
		String resultId = card.resultId();
		if (resultId == null || knownResultIds.contains(resultId)) {
			return resultId;
		}
		boolean ownedByMember = this.analysisResultRepository.findById(resultId)
			.filter((result) -> result.getMemberId() == conversation.getMemberId())
			.isPresent();
		if (!ownedByMember) {
			log.warn("Card saved without result link: turnId={}, componentId={}, resultId={}", turn.getId(),
					card.componentId(), resultId);
			return null;
		}
		return resultId;
	}

	private TurnAcceptResponse toAcceptResponse(long memberId, Conversation conversation, Turn turn,
			Message userMessage) {
		return new TurnAcceptResponse(turn.getId(), userMessage.getId(),
				this.turnTokenService.issue(turn.getId()), Subject.member(memberId),
				this.housingProfileService.findSnapshot(memberId).orElse(null), conversation.getStateVersion(),
				this.stateCodec.decode(conversation.getId(), conversation.getState()),
				recentMessages(conversation.getId(), turn.getId()));
	}

	/** 방금 접수한 턴을 뺀 최근 턴들의 메시지를 오래된 순으로 모은다. 카드는 요약 필드만 담는다. */
	private List<RecentMessage> recentMessages(String conversationId, String currentTurnId) {
		List<String> turnIds = this.turnRepository
			.findByConversationIdAndIdNotOrderByStartedAtDescIdDesc(conversationId, currentTurnId,
					PageRequest.ofSize(this.properties.recentTurns()))
			.stream()
			.map(Turn::getId)
			.toList();
		if (turnIds.isEmpty()) {
			return List.of();
		}
		List<Message> messages = new ArrayList<>(this.messageRepository.findByTurnIdInOrderBySeqAsc(turnIds));
		messages.sort(Comparator.comparingInt(Message::getSeq));
		Map<String, List<UiComponent>> componentsByMessage = this.uiComponentRepository
			.findByMessageIdInOrderBySeqAsc(messages.stream().map(Message::getId).toList())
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

	private record LockedTurn(Turn turn, Conversation conversation) {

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
