package com.soragae.jipge.domain.conversation.service;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.jspecify.annotations.Nullable;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.soragae.jipge.domain.conversation.dto.ConversationCreatedResponse;
import com.soragae.jipge.domain.conversation.dto.MessagesResponse;
import com.soragae.jipge.domain.conversation.dto.MessagesResponse.ComponentItem;
import com.soragae.jipge.domain.conversation.dto.MessagesResponse.MessageItem;
import com.soragae.jipge.domain.conversation.entity.Conversation;
import com.soragae.jipge.domain.conversation.entity.Message;
import com.soragae.jipge.domain.conversation.entity.UiComponent;
import com.soragae.jipge.domain.conversation.repository.ConversationRepository;
import com.soragae.jipge.domain.conversation.repository.MessageRepository;
import com.soragae.jipge.domain.conversation.repository.UiComponentRepository;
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
 * 회원의 대화를 만들고 기록을 조회한다(REQ-012, REQ-019).
 *
 * <p>비회원 대화는 Valkey에 두며 #12에서 추가한다. 그 전까지 이 서비스는 회원 대화만 다룬다.
 */
@Service
public class ConversationService {

	/** 대화 기록을 한 번에 읽는 기본 개수와 상한. */
	public static final int DEFAULT_PAGE_SIZE = 50;

	public static final int MAX_PAGE_SIZE = 100;

	private final ConversationRepository conversationRepository;

	private final MessageRepository messageRepository;

	private final UiComponentRepository uiComponentRepository;

	private final HousingProfileService housingProfileService;

	private final ConversationStateCodec stateCodec;

	private final JsonMapper jsonMapper;

	private final Clock clock;

	public ConversationService(ConversationRepository conversationRepository, MessageRepository messageRepository,
			UiComponentRepository uiComponentRepository, HousingProfileService housingProfileService,
			ConversationStateCodec stateCodec, JsonMapper jsonMapper, Clock clock) {
		this.conversationRepository = conversationRepository;
		this.messageRepository = messageRepository;
		this.uiComponentRepository = uiComponentRepository;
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

		Map<String, List<UiComponent>> componentsByMessage = this.uiComponentRepository
			.findByMessageIdInOrderBySeqAsc(page.stream().map(Message::getId).toList())
			.stream()
			.collect(Collectors.groupingBy(UiComponent::getMessageId));
		List<MessageItem> messages = page.stream()
			.map((message) -> new MessageItem(message.getId(), message.getSeq(), message.getRole(),
					message.getContent(), message.getStatus(),
					componentsByMessage.getOrDefault(message.getId(), List.of()).stream().map(this::toItem).toList()))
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

	private ComponentItem toItem(UiComponent component) {
		return new ComponentItem(component.getId(), component.getType(), component.getResultId(),
				component.getSchemaVersion(), this.jsonMapper.readTree(component.getProps()),
				component.getFallbackText(), component.getStatus());
	}

}
