package com.soragae.jipge.domain.conversation.repository;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.soragae.jipge.domain.conversation.entity.Conversation;

import jakarta.persistence.LockModeType;

/**
 * 대화 저장소.
 */
public interface ConversationRepository extends JpaRepository<Conversation, String> {

	/**
	 * 대화 행을 잠그고 읽는다({@code SELECT ... FOR UPDATE}). 턴 접수·완료처럼 메시지 순번을 매기거나 대화 상태를 바꾸는
	 * 트랜잭션은 이 메서드로 시작해, 같은 대화에 대한 요청이 하나씩 처리되게 한다.
	 */
	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("select c from Conversation c where c.id = :id")
	Optional<Conversation> findByIdForUpdate(@Param("id") String id);

}
