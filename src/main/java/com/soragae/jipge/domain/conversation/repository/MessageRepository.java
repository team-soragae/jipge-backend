package com.soragae.jipge.domain.conversation.repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.soragae.jipge.domain.conversation.entity.Message;
import com.soragae.jipge.domain.conversation.entity.MessageRole;

/**
 * 메시지 저장소.
 */
public interface MessageRepository extends JpaRepository<Message, String> {

	/** 대화의 마지막 메시지 순번. 메시지가 없으면 0이다. 대화 행을 잠근 트랜잭션 안에서 호출한다. */
	@Query("select coalesce(max(m.seq), 0) from Message m where m.conversationId = :conversationId")
	int findMaxSeq(@Param("conversationId") String conversationId);

	/** 순번이 {@code beforeSeq}보다 작은 메시지를 최신 것부터 읽는다. */
	List<Message> findByConversationIdAndSeqLessThanOrderBySeqDesc(String conversationId, int beforeSeq,
			Pageable pageable);

	List<Message> findByTurnIdInOrderBySeqAsc(Collection<String> turnIds);

	Optional<Message> findFirstByTurnIdAndRoleOrderBySeqDesc(String turnId, MessageRole role);

}
