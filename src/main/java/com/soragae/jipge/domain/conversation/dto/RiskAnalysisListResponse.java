package com.soragae.jipge.domain.conversation.dto;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

import org.jspecify.annotations.Nullable;

import com.soragae.jipge.domain.conversation.entity.RiskLevel;

/**
 * 위험분석 이력 목록 응답({@code GET /api/v1/me/risk-analyses}).
 *
 * @param items 최근에 분석한 순서의 이력
 * @param nextCursor 다음 쪽을 읽을 때 {@code cursor}로 보낼 값. 더 없으면 {@code null}이다.
 */
public record RiskAnalysisListResponse(List<Item> items, @Nullable String nextCursor) {

	/**
	 * @param id 이력 ID
	 * @param resultId 보고서가 담긴 결과 ID
	 * @param addressMasked 호수 일부를 가린 주소
	 * @param deposit 보증금(원)
	 * @param issuedDate 등기부 발급일
	 * @param overallLevel 전체 등급
	 * @param createdAt 분석한 시각
	 */
	public record Item(long id, String resultId, String addressMasked, long deposit, LocalDate issuedDate,
			RiskLevel overallLevel, Instant createdAt) {

	}

}
