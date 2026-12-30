package com.soragae.jipge.domain.conversation.service;

import java.time.Clock;
import java.time.Instant;
import java.util.List;

import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;

import com.soragae.jipge.domain.conversation.dto.ConversationCreatedResponse;
import com.soragae.jipge.domain.conversation.dto.ConversationDetailResponse;
import com.soragae.jipge.domain.conversation.dto.MessagesResponse;
import com.soragae.jipge.domain.conversation.entity.Conversation;
import com.soragae.jipge.domain.conversation.entity.Message;
import com.soragae.jipge.domain.conversation.store.GuestConversation;
import com.soragae.jipge.domain.conversation.store.GuestConversationRecords;
import com.soragae.jipge.domain.conversation.store.GuestConversationStore;
import com.soragae.jipge.domain.conversation.support.ConversationStateCodec;
import com.soragae.jipge.domain.conversation.support.ConversationStates;
import com.soragae.jipge.domain.conversation.support.Ulids;
import com.soragae.jipge.domain.guest.GuestErrorCode;
import com.soragae.jipge.domain.guest.GuestSessionService;
import com.soragae.jipge.global.exception.BusinessException;
import com.soragae.jipge.global.exception.CommonErrorCode;

import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * 비회원의 대화를 만들고 조회한다(REQ-016). 대화 목록과 삭제는 회원만 쓴다(NFR-002).
 *
 * <p>모든 메서드는 비회원 세션이 끝났으면 {@link GuestErrorCode#GUEST_EXPIRED}로 거부한다.
 */
@Service
public class GuestConversationService {

	private final GuestSessionService guestSessionService;

	private final GuestConversationStore store;

	private final ConversationStateCodec stateCodec;

	private final JsonMapper jsonMapper;

	private final Clock clock;

	public GuestConversationService(GuestSessionService guestSessionService, GuestConversationStore store,
			ConversationStateCodec stateCodec, JsonMapper jsonMapper, Clock clock) {
		this.guestSessionService = guestSessionService;
		this.store = store;
		this.stateCodec = stateCodec;
		this.jsonMapper = jsonMapper;
		this.clock = clock;
	}

	/** 새 대화를 만든다. 비회원은 프로필이 없으므로 초기 조건은 비어 있다. 사용한 질문 수는 그대로다. */
	public ConversationCreatedResponse create(String guestId) {
		this.guestSessionService.require(guestId);
		Instant now = Instant.now(this.clock);
		String conversationId = Ulids.next(Ulids.CONVERSATION_PREFIX, now.toEpochMilli());
		ObjectNode state = ConversationStates.initial(this.jsonMapper.createObjectNode());
		Conversation conversation = Conversation.forGuest(conversationId,
				this.stateCodec.encode(conversationId, state), now);
		this.store.create(guestId, GuestConversation.create(conversation));
		return new ConversationCreatedResponse(conversationId, state, conversation.getStateVersion());
	}

	/**
	 * 대화의 제목과 현재 조건을 조회한다.
	 *
	 * @throws BusinessException {@link CommonErrorCode#NOT_FOUND}: 없거나 이 비회원의 대화가 아님
	 */
	public ConversationDetailResponse get(String guestId, String conversationId) {
		Conversation conversation = require(guestId, conversationId).conversation();
		return new ConversationDetailResponse(conversation.getId(), conversation.getTitle(),
				this.stateCodec.decode(conversationId, conversation.getState()), conversation.getStateVersion(),
				conversation.getLastMessageAt());
	}

	/**
	 * 대화 기록을 카드와 함께 조회한다. 규칙은 회원과 같다({@link ConversationService#getMessages}).
	 *
	 * @throws BusinessException {@link CommonErrorCode#NOT_FOUND}: 없거나 이 비회원의 대화가 아님
	 */
	public MessagesResponse getMessages(String guestId, String conversationId, @Nullable Integer before, int size) {
		GuestConversation found = require(guestId, conversationId).data();
		List<Message> earlier = found.messages()
			.stream()
			.filter((message) -> before == null || message.getSeq() < before)
			.toList();
		int from = Math.max(0, earlier.size() - size);
		return ConversationService.toMessagesResponse(earlier.subList(from, earlier.size()), from > 0,
				found.components(), this.jsonMapper);
	}

	private GuestConversationRecords require(String guestId, String conversationId) {
		this.guestSessionService.require(guestId);
		return this.store.find(guestId, conversationId)
			.orElseThrow(() -> new BusinessException(CommonErrorCode.NOT_FOUND));
	}

}
