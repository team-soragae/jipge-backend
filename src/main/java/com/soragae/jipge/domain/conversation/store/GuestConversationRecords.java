package com.soragae.jipge.domain.conversation.store;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.function.Predicate;

import com.soragae.jipge.domain.conversation.entity.AnalysisResult;
import com.soragae.jipge.domain.conversation.entity.Conversation;
import com.soragae.jipge.domain.conversation.entity.Message;
import com.soragae.jipge.domain.conversation.entity.MessageRole;
import com.soragae.jipge.domain.conversation.entity.Turn;
import com.soragae.jipge.domain.conversation.entity.UiComponent;
import com.soragae.jipge.domain.conversation.entity.UiComponentStatus;

/**
 * 읽어 온 비회원 대화. 바꾼 내용은 메모리에만 있다가 {@link GuestConversationStore#save}에서 한 번에 저장된다.
 */
public final class GuestConversationRecords implements ConversationRecords {

	private final String guestId;

	/** 읽었을 때의 저장 번호. 저장할 때 그대로인지 확인해 다른 요청의 변경을 덮어쓰지 않는다. */
	private final long version;

	private final GuestConversation data;

	/** 이 비회원의 결과가 이미 저장되어 있는지 확인하는 조회. */
	private final Predicate<String> storedResult;

	private final List<AnalysisResult> newResults = new ArrayList<>();

	GuestConversationRecords(String guestId, long version, GuestConversation data, Predicate<String> storedResult) {
		this.guestId = guestId;
		this.version = version;
		this.data = data;
		this.storedResult = storedResult;
	}

	String guestId() {
		return this.guestId;
	}

	long version() {
		return this.version;
	}

	List<AnalysisResult> newResults() {
		return this.newResults;
	}

	/** 저장된 형식 그대로의 대화. 회원 계정으로 옮길 때 쓴다. */
	public GuestConversation data() {
		return this.data;
	}

	/** 턴을 ID로 찾는다. */
	public Optional<Turn> findTurn(String turnId) {
		return this.data.turns().stream().filter((turn) -> turn.getId().equals(turnId)).findFirst();
	}

	@Override
	public Conversation conversation() {
		return this.data.conversation();
	}

	@Override
	public Optional<Turn> findTurnByClientMessageId(String clientMessageId) {
		return this.data.turns()
			.stream()
			.filter((turn) -> turn.getClientMessageId().equals(clientMessageId))
			.findFirst();
	}

	@Override
	public List<Turn> findRunningTurns() {
		return this.data.turns().stream().filter(Turn::isRunning).toList();
	}

	@Override
	public List<Message> findRecentMessages(String excludedTurnId, int turnCount) {
		List<String> turnIds = this.data.turns()
			.stream()
			.map(Turn::getId)
			.filter((id) -> !id.equals(excludedTurnId))
			.toList();
		List<String> recent = turnIds.subList(Math.max(0, turnIds.size() - turnCount), turnIds.size());
		return this.data.messages().stream().filter((message) -> recent.contains(message.getTurnId())).toList();
	}

	@Override
	public Optional<Message> findLastMessage(String turnId, MessageRole role) {
		return this.data.messages()
			.stream()
			.filter((message) -> message.getTurnId().equals(turnId) && message.getRole() == role)
			.reduce((earlier, later) -> later);
	}

	@Override
	public int lastMessageSeq() {
		return this.data.messages().isEmpty() ? 0 : this.data.messages().getLast().getSeq();
	}

	@Override
	public int lastComponentSeq() {
		return this.data.components().isEmpty() ? 0 : this.data.components().getLast().getSeq();
	}

	@Override
	public List<UiComponent> findComponentsOfMessages(Collection<String> messageIds) {
		return this.data.components()
			.stream()
			.filter((component) -> messageIds.contains(component.getMessageId()))
			.toList();
	}

	@Override
	public List<UiComponent> findComponents(Collection<String> componentIds) {
		return this.data.components()
			.stream()
			.filter((component) -> componentIds.contains(component.getId()))
			.toList();
	}

	@Override
	public List<UiComponent> findActiveComponents(String type) {
		return this.data.components()
			.stream()
			.filter((component) -> component.getType().equals(type)
					&& component.getStatus() == UiComponentStatus.ACTIVE)
			.toList();
	}

	@Override
	public Optional<Turn> findTurnOfMessage(String messageId) {
		return this.data.messages()
			.stream()
			.filter((message) -> message.getId().equals(messageId))
			.findFirst()
			.flatMap((message) -> findTurn(message.getTurnId()));
	}

	@Override
	public boolean componentExists(String componentId) {
		return !findComponents(List.of(componentId)).isEmpty();
	}

	@Override
	public boolean resultExists(String resultId) {
		return this.storedResult.test(resultId);
	}

	/** 결과 키에 비회원 ID가 들어 있으므로, 저장되어 있으면 이 비회원의 것이다. */
	@Override
	public boolean ownsResult(String resultId) {
		return resultExists(resultId);
	}

	@Override
	public void add(Turn turn) {
		this.data.turns().add(turn);
	}

	@Override
	public void add(Message message) {
		this.data.messages().add(message);
	}

	@Override
	public void add(AnalysisResult result) {
		this.newResults.add(result);
		this.data.resultIds().add(result.getId());
	}

	@Override
	public void add(UiComponent component) {
		this.data.components().add(component);
		if (component.getResultId() != null) {
			this.data.resultIds().add(component.getResultId());
		}
	}

	/** 저장은 {@link GuestConversationStore#save}에서 한 번에 하므로 할 일이 없다. */
	@Override
	public void flush() {
	}

}
