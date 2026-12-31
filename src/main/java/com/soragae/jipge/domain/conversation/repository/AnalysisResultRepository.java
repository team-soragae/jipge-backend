package com.soragae.jipge.domain.conversation.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.soragae.jipge.domain.conversation.entity.AnalysisResult;

/**
 * Tool 실행 결과 저장소.
 */
public interface AnalysisResultRepository extends JpaRepository<AnalysisResult, String> {

	/** 대화에서 만든 결과만 다른 회원 행으로 옮긴다. 탭 실행과 위험분석 결과는 대화가 없어 옮기지 않는다. */
	@Modifying(flushAutomatically = true)
	@Query("update AnalysisResult r set r.memberId = :toId where r.memberId = :fromId and r.conversationId is not null")
	int moveConversationResults(@Param("fromId") long fromId, @Param("toId") long toId);

}
