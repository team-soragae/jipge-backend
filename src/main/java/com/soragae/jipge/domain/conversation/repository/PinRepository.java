package com.soragae.jipge.domain.conversation.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.soragae.jipge.domain.conversation.entity.Pin;

/**
 * 핀 저장소.
 */
public interface PinRepository extends JpaRepository<Pin, Long> {

	/**
	 * 대화에 속한 카드의 핀을 모두 지운다. 대화를 삭제할 때 쓴다(D-15).
	 *
	 * @return 지운 핀 수
	 */
	@Modifying
	@Query("""
			delete from Pin p
			where p.componentId in (select c.id from UiComponent c where c.conversationId = :conversationId)""")
	int deleteByConversationId(@Param("conversationId") String conversationId);

	long countByMemberId(long memberId);

}
