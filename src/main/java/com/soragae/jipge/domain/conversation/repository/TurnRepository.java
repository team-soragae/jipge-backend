package com.soragae.jipge.domain.conversation.repository;

import java.util.List;
import java.util.Optional;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import com.soragae.jipge.domain.conversation.entity.Turn;
import com.soragae.jipge.domain.conversation.entity.TurnStatus;

/**
 * 턴 저장소.
 */
public interface TurnRepository extends JpaRepository<Turn, String> {

	/** 같은 요청으로 이미 접수한 턴을 찾는다(중복 실행 방지, NFR-029). */
	Optional<Turn> findByConversationIdAndClientMessageId(String conversationId, String clientMessageId);

	List<Turn> findByConversationIdAndStatus(String conversationId, TurnStatus status);

	/** 대화의 턴을 최근 것부터 읽는다. 특정 턴(방금 접수한 턴)은 뺀다. */
	List<Turn> findByConversationIdAndIdNotOrderByStartedAtDescIdDesc(String conversationId, String excludedId,
			Pageable pageable);

}
