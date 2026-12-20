package com.soragae.jipge.domain.conversation.repository;

import org.springframework.data.jpa.repository.JpaRepository;

import com.soragae.jipge.domain.conversation.entity.RiskAnalysis;

/**
 * 위험분석 이력 저장소.
 */
public interface RiskAnalysisRepository extends JpaRepository<RiskAnalysis, Long> {

	/** 결과 하나에 이력은 하나다. 완료 보고가 다시 왔을 때 중복 저장을 막는 데 쓴다. */
	boolean existsByResultId(String resultId);

}
