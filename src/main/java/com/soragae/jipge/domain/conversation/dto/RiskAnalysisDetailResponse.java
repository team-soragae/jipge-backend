package com.soragae.jipge.domain.conversation.dto;

import java.time.LocalDate;

import com.soragae.jipge.domain.conversation.entity.RiskLevel;

import tools.jackson.databind.JsonNode;

/**
 * 위험분석 이력 상세 응답({@code GET /api/v1/me/risk-analyses/{id}}). 저장된 값을 고치지 않고 그대로 준다(NFR-014).
 *
 * @param id 이력 ID
 * @param addressMasked 호수 일부를 가린 주소
 * @param deposit 보증금(원)
 * @param issuedDate 등기부 발급일
 * @param overallLevel 전체 등급
 * @param counts 등급별 항목 수
 * @param confirmedData 사용자가 확인한 추출값(개인 이름 마스킹)
 * @param report 보고서({@code analysis_results.output})
 * @param notice 원본 서류를 보관하지 않는다는 안내(D-19)
 */
public record RiskAnalysisDetailResponse(long id, String addressMasked, long deposit, LocalDate issuedDate,
		RiskLevel overallLevel, Counts counts, JsonNode confirmedData, JsonNode report, String notice) {

	/**
	 * 필드 이름은 위험분석 카드({@code RiskReportCard})의 {@code counts}와 같다(OCR·위험분석 설계서 9.2절).
	 *
	 * @param signal 위험 신호 있음
	 * @param checkNeeded 확인 필요
	 * @param unknown 확인 불가
	 */
	public record Counts(int signal, int checkNeeded, int unknown) {

	}

}
