package com.soragae.jipge.domain.conversation.repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import com.soragae.jipge.domain.conversation.entity.Conversation;
import com.soragae.jipge.domain.conversation.entity.ConversationStatus;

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

	/**
	 * 회원의 대화 목록 첫 쪽. 마지막 메시지가 최근인 순이고, 시각이 같으면 ID가 큰 순이다. 메시지가 없는 빈 대화는 뺀다.
	 */
	@Query("""
			select c from Conversation c
			where c.memberId = :memberId and c.status = :status
			  and exists (select 1 from Message m where m.conversationId = c.id)
			order by c.lastMessageAt desc, c.id desc""")
	List<Conversation> findFirstPage(@Param("memberId") long memberId, @Param("status") ConversationStatus status,
			Pageable pageable);

	/** 회원의 대화 목록에서 {@code lastMessageAt}·{@code id}보다 뒤에 오는 쪽을 같은 조건과 순서로 읽는다. */
	@Query("""
			select c from Conversation c
			where c.memberId = :memberId and c.status = :status
			  and (c.lastMessageAt < :lastMessageAt or (c.lastMessageAt = :lastMessageAt and c.id < :id))
			  and exists (select 1 from Message m where m.conversationId = c.id)
			order by c.lastMessageAt desc, c.id desc""")
	List<Conversation> findPageAfter(@Param("memberId") long memberId, @Param("status") ConversationStatus status,
			@Param("lastMessageAt") Instant lastMessageAt, @Param("id") String id, Pageable pageable);

	boolean existsByMemberId(long memberId);

	/** 회원의 모든 대화를 다른 회원 행으로 옮긴다. 삭제하고 정리를 기다리는 대화도 옮긴다. */
	@Modifying(flushAutomatically = true)
	@Query("update Conversation c set c.memberId = :toId where c.memberId = :fromId")
	int moveAll(@Param("fromId") long fromId, @Param("toId") long toId);

	/** {@code cutoff}까지 삭제한 대화의 ID를 먼저 삭제한 순으로 읽는다. */
	@Query("""
			select c.id from Conversation c
			where c.status = com.soragae.jipge.domain.conversation.entity.ConversationStatus.DELETED
			  and c.deletedAt <= :cutoff
			order by c.deletedAt, c.id""")
	List<String> findIdsDeletedUntil(@Param("cutoff") Instant cutoff);

	/**
	 * {@code cutoff}까지 삭제한 대화의 행을 지운다. 딸린 행은 DB가 함께 지운다(ON DELETE CASCADE).
	 *
	 * @return 지운 대화 수(0 또는 1)
	 */
	@Transactional
	@Modifying
	@Query("""
			delete from Conversation c
			where c.id = :id
			  and c.status = com.soragae.jipge.domain.conversation.entity.ConversationStatus.DELETED
			  and c.deletedAt <= :cutoff""")
	int purge(@Param("id") String id, @Param("cutoff") Instant cutoff);

}
