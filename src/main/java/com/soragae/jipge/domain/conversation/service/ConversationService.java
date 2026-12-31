package com.soragae.jipge.domain.conversation.service;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.soragae.jipge.domain.conversation.dto.ConversationCreatedResponse;
import com.soragae.jipge.domain.conversation.dto.ConversationDetailResponse;
import com.soragae.jipge.domain.conversation.dto.ConversationListResponse;
import com.soragae.jipge.domain.conversation.dto.MessagesResponse;
import com.soragae.jipge.domain.conversation.dto.MessagesResponse.ComponentItem;
import com.soragae.jipge.domain.conversation.dto.MessagesResponse.MessageItem;
import com.soragae.jipge.domain.conversation.entity.Conversation;
import com.soragae.jipge.domain.conversation.entity.ConversationStatus;
import com.soragae.jipge.domain.conversation.entity.Message;
import com.soragae.jipge.domain.conversation.entity.UiComponent;
import com.soragae.jipge.domain.conversation.repository.ConversationRepository;
import com.soragae.jipge.domain.conversation.repository.MessageRepository;
import com.soragae.jipge.domain.conversation.repository.PinRepository;
import com.soragae.jipge.domain.conversation.repository.UiComponentRepository;
import com.soragae.jipge.domain.conversation.support.ConversationCursor;
import com.soragae.jipge.domain.conversation.support.ConversationStateCodec;
import com.soragae.jipge.domain.conversation.support.ConversationStates;
import com.soragae.jipge.domain.conversation.support.InitialConditions;
import com.soragae.jipge.domain.conversation.support.Ulids;
import com.soragae.jipge.domain.member.service.HousingProfileService;
import com.soragae.jipge.global.exception.BusinessException;
import com.soragae.jipge.global.exception.CommonErrorCode;

import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * 회원의 대화를 만들고, 목록·상세·기록을 조회하고, 삭제한다(REQ-012, REQ-019, REQ-060).
 *
 * <p>비회원 대화는 Valkey에 두며 {@link GuestConversationService}가 다룬다.
 */
@Service
public class ConversationService {

	/** 대화 기록을 한 번에 읽는 기본 개수. */
	public static final int DEFAULT_PAGE_SIZE = 50;

	/** 대화 기록과 대화 목록을 한 번에 읽는 상한. */
	public static final int MAX_PAGE_SIZE = 100;

	/** 대화 목록을 한 번에 읽는 기본 개수(API 명세). */
	public static final int DEFAULT_LIST_SIZE = 20;

	private static final Logger log = LoggerFactory.getLogger(ConversationService.class);

	private final ConversationRepository conversationRepository;

	private final MessageRepository messageRepository;

	private final UiComponentRepository uiComponentRepository;

	private final PinRepository pinRepository;

	private final HousingProfileService housingProfileService;

	private final ConversationStateCodec stateCodec;

	private final JsonMapper jsonMapper;

	private final Clock clock;

	public ConversationService(ConversationRepository conversationRepository, MessageRepository messageRepository,
			UiComponentRepository uiComponentRepository, PinRepository pinRepository,
			HousingProfileService housingProfileService, ConversationStateCodec stateCodec, JsonMapper jsonMapper,
			Clock clock) {
		this.conversationRepository = conversationRepository;
		this.messageRepository = messageRepository;
		this.uiComponentRepository = uiComponentRepository;
		this.pinRepository = pinRepository;
		this.housingProfileService = housingProfileService;
		this.stateCodec = stateCodec;
		this.jsonMapper = jsonMapper;
		this.clock = clock;
	}

	/**
	 * 새 대화를 만든다. 주거 프로필이 있으면 초기 조건으로 채운다(REQ-015). 이후 대화에서 조건을 바꿔도 프로필은 그대로다.
	 */
	@Transactional
	public ConversationCreatedResponse create(long memberId) {
		Instant now = Instant.now(this.clock);
		String conversationId = Ulids.next(Ulids.CONVERSATION_PREFIX, now.toEpochMilli());
		ObjectNode conditions = this.housingProfileService.findSnapshot(memberId)
			.map(InitialConditions::from)
			.orElseGet(this.jsonMapper::createObjectNode);
		ObjectNode state = ConversationStates.initial(conditions);
		Conversation conversation = this.conversationRepository.save(new Conversation(conversationId, memberId,
				this.stateCodec.encode(conversationId, state), now));
		return new ConversationCreatedResponse(conversationId, state, conversation.getStateVersion());
	}

	/**
	 * 회원의 대화 목록을 마지막 메시지가 최근인 순으로 조회한다(REQ-060). 삭제한 대화는 나오지 않는다.
	 *
	 * <p>프론트엔드는 새 대화 화면을 열 때 조건을 미리 채우려고 대화를 먼저 만든다. 아직 아무것도 보내지 않은 이런 대화는
	 * 뺀다. 조건 입력 카드만 제출한 대화는 제목이 없어도 나온다.
	 *
	 * @param cursor 앞 쪽 응답의 {@code nextCursor}. {@code null}이면 첫 쪽이다.
	 * @param size 읽을 개수(1~{@value #MAX_PAGE_SIZE})
	 * @throws BusinessException {@link CommonErrorCode#VALIDATION_FAILED}: 서버가 준 값이 아닌 {@code cursor}.
	 */
	@Transactional(readOnly = true)
	public ConversationListResponse list(long memberId, @Nullable String cursor, int size) {
		// 한 개 더 읽어 다음 쪽이 있는지 확인한다.
		PageRequest page = PageRequest.ofSize(size + 1);
		List<Conversation> found;
		if (cursor == null) {
			found = this.conversationRepository.findFirstPage(memberId, ConversationStatus.ACTIVE, page);
		}
		else {
			ConversationCursor after = ConversationCursor.decode(cursor);
			found = this.conversationRepository.findPageAfter(memberId, ConversationStatus.ACTIVE,
					after.lastMessageAt(), after.id(), page);
		}
		boolean hasNext = found.size() > size;
		List<Conversation> conversations = hasNext ? found.subList(0, size) : found;
		String nextCursor = null;
		if (hasNext) {
			Conversation last = conversations.get(conversations.size() - 1);
			nextCursor = new ConversationCursor(last.getLastMessageAt(), last.getId()).encode();
		}
		return new ConversationListResponse(conversations.stream()
			.map((conversation) -> new ConversationListResponse.Item(conversation.getId(), conversation.getTitle(),
					conversation.getLastMessageAt()))
			.toList(), nextCursor);
	}

	/**
	 * 대화의 제목과 현재 조건을 조회한다(REQ-023). 목록에서 고른 대화를 이어서 할 때 쓴다.
	 *
	 * @throws BusinessException {@link CommonErrorCode#NOT_FOUND}: 없거나 삭제된 대화.
	 *         {@link CommonErrorCode#FORBIDDEN_RESOURCE}: 다른 회원의 대화.
	 */
	@Transactional(readOnly = true)
	public ConversationDetailResponse get(long memberId, String conversationId) {
		Conversation conversation = requireOwned(this.conversationRepository.findById(conversationId).orElse(null),
				memberId);
		return new ConversationDetailResponse(conversation.getId(), conversation.getTitle(),
				this.stateCodec.decode(conversationId, conversation.getState()), conversation.getStateVersion(),
				conversation.getLastMessageAt());
	}

	/**
	 * 대화를 삭제한다. 그 대화의 카드를 고정한 핀도 함께 지운다(REQ-060, D-15).
	 *
	 * <p>대화 행은 삭제 표시만 하고 7일 뒤 배치가 지운다(테이블 정의서 7절). 삭제한 대화는 목록·상세·기록 조회와 턴 접수에서
	 * 없는 대화로 다룬다. 대화 행을 잠가, 동시에 들어온 턴 접수·완료와 순서가 섞이지 않게 한다.
	 *
	 * @throws BusinessException {@link CommonErrorCode#NOT_FOUND}: 없거나 이미 삭제된 대화.
	 *         {@link CommonErrorCode#FORBIDDEN_RESOURCE}: 다른 회원의 대화.
	 */
	@Transactional
	public void delete(long memberId, String conversationId) {
		Conversation conversation = requireOwned(
				this.conversationRepository.findByIdForUpdate(conversationId).orElse(null), memberId);
		int pins = this.pinRepository.deleteByConversationId(conversationId);
		conversation.delete(Instant.now(this.clock));
		log.info("Conversation deleted: conversationId={}, pins={}", conversationId, pins);
	}

	/**
	 * 대화 기록을 카드와 함께 조회한다. 최신 메시지부터 {@code size}개를 가져와 오래된 순으로 돌려준다.
	 *
	 * @param before 이 순번보다 앞선 메시지만 읽는다. {@code null}이면 가장 최근 메시지부터 읽는다.
	 * @param size 읽을 개수(1~{@value #MAX_PAGE_SIZE})
	 * @throws BusinessException {@link CommonErrorCode#NOT_FOUND}: 없거나 삭제된 대화.
	 *         {@link CommonErrorCode#FORBIDDEN_RESOURCE}: 다른 회원의 대화.
	 */
	@Transactional(readOnly = true)
	public MessagesResponse getMessages(long memberId, String conversationId, @Nullable Integer before, int size) {
		requireOwned(this.conversationRepository.findById(conversationId).orElse(null), memberId);
		int beforeSeq = (before != null) ? before : Integer.MAX_VALUE;
		// 한 개 더 읽어 더 오래된 메시지가 남았는지 확인한다.
		List<Message> page = new ArrayList<>(this.messageRepository
			.findByConversationIdAndSeqLessThanOrderBySeqDesc(conversationId, beforeSeq, PageRequest.ofSize(size + 1)));
		boolean hasMore = page.size() > size;
		if (hasMore) {
			page.remove(page.size() - 1);
		}
		page.sort(Comparator.comparingInt(Message::getSeq));

		return toMessagesResponse(page, hasMore,
				this.uiComponentRepository.findByMessageIdInOrderBySeqAsc(page.stream().map(Message::getId).toList()),
				this.jsonMapper);
	}

	/**
	 * 메시지에 딸린 카드를 붙여 대화 기록 응답을 만든다. 비회원 대화 기록도 같은 형식을 쓴다.
	 *
	 * @param page 오래된 순 메시지
	 * @param components 순번 순 카드. {@code page}에 없는 메시지의 카드는 무시한다.
	 */
	static MessagesResponse toMessagesResponse(List<Message> page, boolean hasMore, List<UiComponent> components,
			JsonMapper jsonMapper) {
		Map<String, List<UiComponent>> componentsByMessage = components.stream()
			.collect(Collectors.groupingBy(UiComponent::getMessageId));
		List<MessageItem> messages = page.stream()
			.map((message) -> new MessageItem(message.getId(), message.getSeq(), message.getRole(),
					message.getContent(), message.getStatus(),
					componentsByMessage.getOrDefault(message.getId(), List.of())
						.stream()
						.map((component) -> toItem(component, jsonMapper))
						.toList()))
			.toList();
		return new MessagesResponse(messages, hasMore);
	}

	/**
	 * 대화가 있고 요청한 회원의 것인지 확인한다(NFR-003). 턴 서비스도 같은 규칙을 쓴다.
	 *
	 * @return 확인한 대화
	 */
	static Conversation requireOwned(@Nullable Conversation conversation, long memberId) {
		if (conversation == null || !conversation.isActive()) {
			throw new BusinessException(CommonErrorCode.NOT_FOUND);
		}
		if (!conversation.isOwnedBy(memberId)) {
			throw new BusinessException(CommonErrorCode.FORBIDDEN_RESOURCE);
		}
		return conversation;
	}

	private static ComponentItem toItem(UiComponent component, JsonMapper jsonMapper) {
		return new ComponentItem(component.getId(), component.getType(), component.getResultId(),
				component.getSchemaVersion(), jsonMapper.readTree(component.getProps()),
				component.getFallbackText(), component.getStatus());
	}

}
