package com.soragae.jipge.domain.conversation.repository;

import java.util.Collection;
import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.soragae.jipge.domain.conversation.entity.UiComponent;
import com.soragae.jipge.domain.conversation.entity.UiComponentStatus;

/**
 * 카드 저장소.
 */
public interface UiComponentRepository extends JpaRepository<UiComponent, String> {

	/** 대화의 마지막 카드 순번. 카드가 없으면 0이다. 대화 행을 잠근 트랜잭션 안에서 호출한다. */
	@Query("select coalesce(max(c.seq), 0) from UiComponent c where c.conversationId = :conversationId")
	int findMaxSeq(@Param("conversationId") String conversationId);

	List<UiComponent> findByMessageIdInOrderBySeqAsc(Collection<String> messageIds);

	/** 이 대화에 속한 카드만 찾는다. 다른 대화의 카드 ID가 섞여 와도 건드리지 않기 위함이다. */
	List<UiComponent> findByConversationIdAndIdIn(String conversationId, Collection<String> ids);

	/** 대화에서 유형과 상태가 같은 카드를 순번 순으로 읽는다. */
	List<UiComponent> findByConversationIdAndTypeAndStatusOrderBySeqAsc(String conversationId, String type,
			UiComponentStatus status);

	/** 회원의 대화 밖 결과(위험분석 등)를 가리키는 카드에서 결과 연결만 뺀다. 연결이 남으면 그 결과를 지울 수 없다. */
	@Modifying(flushAutomatically = true)
	@Query("""
			update UiComponent c set c.resultId = null
			where c.resultId in (
			  select r.id from AnalysisResult r where r.memberId = :memberId and r.conversationId is null)""")
	int detachResultsOutsideConversations(@Param("memberId") long memberId);

}
