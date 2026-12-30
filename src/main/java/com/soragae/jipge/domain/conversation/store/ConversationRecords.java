package com.soragae.jipge.domain.conversation.store;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

import com.soragae.jipge.domain.conversation.entity.AnalysisResult;
import com.soragae.jipge.domain.conversation.entity.Conversation;
import com.soragae.jipge.domain.conversation.entity.Message;
import com.soragae.jipge.domain.conversation.entity.MessageRole;
import com.soragae.jipge.domain.conversation.entity.Turn;
import com.soragae.jipge.domain.conversation.entity.UiComponent;

/**
 * 턴을 처리하는 동안 읽고 쓰는 대화 하나의 데이터. 회원은 DB, 비회원은 Valkey에 저장하며 턴 규칙은 이 인터페이스만 보고
 * 하나로 쓴다(상태 설계서 8절 "저장소 인터페이스 하나, 구현 둘").
 *
 * <p>찾은 엔티티를 바꾸면 저장 대상에 포함된다. 실제로 확정하는 시점은 구현마다 다르다. 회원은 트랜잭션 커밋, 비회원은
 * {@link GuestConversationStore#save}다.
 */
public interface ConversationRecords {

	Conversation conversation();

	/** 같은 요청으로 이미 접수한 턴을 찾는다(중복 실행 방지, NFR-029). */
	Optional<Turn> findTurnByClientMessageId(String clientMessageId);

	List<Turn> findRunningTurns();

	/** 최근 턴의 메시지를 오래된 순으로 읽는다. 특정 턴(방금 접수한 턴)은 뺀다. */
	List<Message> findRecentMessages(String excludedTurnId, int turnCount);

	/** 턴의 메시지 중 역할이 같은 마지막 메시지. */
	Optional<Message> findLastMessage(String turnId, MessageRole role);

	/** 마지막 메시지 순번. 메시지가 없으면 0이다. */
	int lastMessageSeq();

	/** 마지막 카드 순번. 카드가 없으면 0이다. */
	int lastComponentSeq();

	/** 메시지에 딸린 카드를 순번 순으로 읽는다. */
	List<UiComponent> findComponentsOfMessages(Collection<String> messageIds);

	/** 이 대화에 속한 카드만 찾는다. 다른 대화의 카드 ID가 섞여 와도 건드리지 않기 위함이다. */
	List<UiComponent> findComponents(Collection<String> componentIds);

	/** 유형이 같은 카드 중 현재 유효한({@code ACTIVE}) 카드를 순번 순으로 읽는다. */
	List<UiComponent> findActiveComponents(String type);

	/** 메시지를 만든 턴을 찾는다. */
	Optional<Turn> findTurnOfMessage(String messageId);

	boolean componentExists(String componentId);

	boolean resultExists(String resultId);

	/** 이 대화의 주인이 가진 결과인지 확인한다. */
	boolean ownsResult(String resultId);

	void add(Turn turn);

	void add(Message message);

	void add(AnalysisResult result);

	void add(UiComponent component);

	/** 지금까지 추가한 것을 저장소에 먼저 보내, 뒤에 저장할 것이 가리킬 수 있게 한다. */
	void flush();

}
