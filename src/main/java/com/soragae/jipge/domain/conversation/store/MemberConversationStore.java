package com.soragae.jipge.domain.conversation.store;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Component;

import com.soragae.jipge.domain.conversation.entity.AnalysisResult;
import com.soragae.jipge.domain.conversation.entity.Conversation;
import com.soragae.jipge.domain.conversation.entity.Message;
import com.soragae.jipge.domain.conversation.entity.MessageRole;
import com.soragae.jipge.domain.conversation.entity.Turn;
import com.soragae.jipge.domain.conversation.entity.TurnStatus;
import com.soragae.jipge.domain.conversation.entity.UiComponent;
import com.soragae.jipge.domain.conversation.entity.UiComponentStatus;
import com.soragae.jipge.domain.conversation.repository.AnalysisResultRepository;
import com.soragae.jipge.domain.conversation.repository.ConversationRepository;
import com.soragae.jipge.domain.conversation.repository.MessageRepository;
import com.soragae.jipge.domain.conversation.repository.TurnRepository;
import com.soragae.jipge.domain.conversation.repository.UiComponentRepository;

import jakarta.persistence.EntityManager;

/**
 * 회원의 대화를 DB에서 읽고 쓴다. 모든 메서드는 호출하는 쪽의 트랜잭션 안에서 부른다.
 */
@Component
public class MemberConversationStore {

	private final ConversationRepository conversationRepository;

	private final TurnRepository turnRepository;

	private final MessageRepository messageRepository;

	private final UiComponentRepository uiComponentRepository;

	private final AnalysisResultRepository analysisResultRepository;

	private final EntityManager entityManager;

	public MemberConversationStore(ConversationRepository conversationRepository, TurnRepository turnRepository,
			MessageRepository messageRepository, UiComponentRepository uiComponentRepository,
			AnalysisResultRepository analysisResultRepository, EntityManager entityManager) {
		this.conversationRepository = conversationRepository;
		this.turnRepository = turnRepository;
		this.messageRepository = messageRepository;
		this.uiComponentRepository = uiComponentRepository;
		this.analysisResultRepository = analysisResultRepository;
		this.entityManager = entityManager;
	}

	/** 대화 행을 잠그고 읽는다. 같은 대화의 요청은 트랜잭션이 끝날 때까지 기다린다. */
	public Optional<ConversationRecords> lock(String conversationId) {
		return this.conversationRepository.findByIdForUpdate(conversationId).map(Records::new);
	}

	/** 대화를 잠근 뒤 턴을 다시 읽어, 잠금을 기다리는 동안 바뀐 상태를 반영한다. */
	public void refresh(Turn turn) {
		this.entityManager.refresh(turn);
	}

	private final class Records implements ConversationRecords {

		private final Conversation conversation;

		private final String conversationId;

		Records(Conversation conversation) {
			this.conversation = conversation;
			this.conversationId = conversation.getId();
		}

		@Override
		public Conversation conversation() {
			return this.conversation;
		}

		@Override
		public Optional<Turn> findTurnByClientMessageId(String clientMessageId) {
			return MemberConversationStore.this.turnRepository
				.findByConversationIdAndClientMessageId(this.conversationId, clientMessageId);
		}

		@Override
		public List<Turn> findRunningTurns() {
			return MemberConversationStore.this.turnRepository.findByConversationIdAndStatus(this.conversationId,
					TurnStatus.RUNNING);
		}

		@Override
		public List<Message> findRecentMessages(String excludedTurnId, int turnCount) {
			List<String> turnIds = MemberConversationStore.this.turnRepository
				.findByConversationIdAndIdNotOrderByStartedAtDescIdDesc(this.conversationId, excludedTurnId,
						PageRequest.ofSize(turnCount))
				.stream()
				.map(Turn::getId)
				.toList();
			if (turnIds.isEmpty()) {
				return List.of();
			}
			List<Message> messages = new ArrayList<>(
					MemberConversationStore.this.messageRepository.findByTurnIdInOrderBySeqAsc(turnIds));
			messages.sort(Comparator.comparingInt(Message::getSeq));
			return messages;
		}

		@Override
		public Optional<Message> findLastMessage(String turnId, MessageRole role) {
			return MemberConversationStore.this.messageRepository.findFirstByTurnIdAndRoleOrderBySeqDesc(turnId, role);
		}

		@Override
		public int lastMessageSeq() {
			return MemberConversationStore.this.messageRepository.findMaxSeq(this.conversationId);
		}

		@Override
		public int lastComponentSeq() {
			return MemberConversationStore.this.uiComponentRepository.findMaxSeq(this.conversationId);
		}

		@Override
		public List<UiComponent> findComponentsOfMessages(Collection<String> messageIds) {
			return MemberConversationStore.this.uiComponentRepository.findByMessageIdInOrderBySeqAsc(messageIds);
		}

		@Override
		public List<UiComponent> findComponents(Collection<String> componentIds) {
			return MemberConversationStore.this.uiComponentRepository.findByConversationIdAndIdIn(this.conversationId,
					componentIds);
		}

		@Override
		public List<UiComponent> findActiveComponents(String type) {
			return MemberConversationStore.this.uiComponentRepository
				.findByConversationIdAndTypeAndStatusOrderBySeqAsc(this.conversationId, type, UiComponentStatus.ACTIVE);
		}

		@Override
		public Optional<Turn> findTurnOfMessage(String messageId) {
			return MemberConversationStore.this.messageRepository.findById(messageId)
				.map(Message::getTurnId)
				.flatMap(MemberConversationStore.this.turnRepository::findById);
		}

		@Override
		public boolean componentExists(String componentId) {
			return MemberConversationStore.this.uiComponentRepository.existsById(componentId);
		}

		@Override
		public boolean resultExists(String resultId) {
			return MemberConversationStore.this.analysisResultRepository.existsById(resultId);
		}

		@Override
		public boolean ownsResult(String resultId) {
			return MemberConversationStore.this.analysisResultRepository.findById(resultId)
				.filter((result) -> result.getMemberId() == this.conversation.getMemberId())
				.isPresent();
		}

		@Override
		public void add(Turn turn) {
			MemberConversationStore.this.turnRepository.save(turn);
		}

		@Override
		public void add(Message message) {
			MemberConversationStore.this.messageRepository.save(message);
		}

		@Override
		public void add(AnalysisResult result) {
			MemberConversationStore.this.analysisResultRepository.save(result);
		}

		@Override
		public void add(UiComponent component) {
			MemberConversationStore.this.uiComponentRepository.save(component);
		}

		@Override
		public void flush() {
			MemberConversationStore.this.entityManager.flush();
		}

	}

}
