package com.soragae.jipge.domain.conversation.repository;

import java.time.Instant;
import java.util.List;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.soragae.jipge.domain.conversation.entity.RiskAnalysis;

/**
 * 위험분석 이력 저장소.
 */
public interface RiskAnalysisRepository extends JpaRepository<RiskAnalysis, Long> {

	/** 결과 하나에 이력은 하나다. 완료 보고가 다시 왔을 때 중복 저장을 막는 데 쓴다. */
	boolean existsByResultId(String resultId);

	/** 회원의 이력 목록 첫 쪽. 최근에 분석한 순이고, 시각이 같으면 ID가 큰 순이다. */
	List<RiskAnalysis> findByMemberIdOrderByCreatedAtDescIdDesc(long memberId, Pageable pageable);

	/** 회원의 이력 목록에서 {@code createdAt}·{@code id}보다 뒤에 오는 쪽을 같은 순서로 읽는다. */
	@Query("""
			select r from RiskAnalysis r
			where r.memberId = :memberId
			  and (r.createdAt < :createdAt or (r.createdAt = :createdAt and r.id < :id))
			order by r.createdAt desc, r.id desc""")
	List<RiskAnalysis> findPageAfter(@Param("memberId") long memberId, @Param("createdAt") Instant createdAt,
			@Param("id") long id, Pageable pageable);

}
