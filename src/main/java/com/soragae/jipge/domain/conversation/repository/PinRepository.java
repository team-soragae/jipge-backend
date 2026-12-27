package com.soragae.jipge.domain.conversation.repository;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.soragae.jipge.domain.conversation.entity.Pin;

/**
 * 핀 저장소.
 */
public interface PinRepository extends JpaRepository<Pin, Long> {

	/** 회원의 핀을 최근에 고정한 순으로 읽는다. 시각이 같으면 나중에 만든 핀이 먼저다. */
	List<Pin> findByMemberIdOrderByPinnedAtDescIdDesc(long memberId);

	Optional<Pin> findByMemberIdAndComponentId(long memberId, String componentId);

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

}
