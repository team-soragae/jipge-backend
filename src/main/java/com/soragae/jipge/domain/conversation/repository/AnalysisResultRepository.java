package com.soragae.jipge.domain.conversation.repository;

import org.springframework.data.jpa.repository.JpaRepository;

import com.soragae.jipge.domain.conversation.entity.AnalysisResult;

/**
 * Tool 실행 결과 저장소.
 */
public interface AnalysisResultRepository extends JpaRepository<AnalysisResult, String> {

}
