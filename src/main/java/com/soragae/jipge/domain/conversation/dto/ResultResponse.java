package com.soragae.jipge.domain.conversation.dto;

import java.time.Instant;

import org.jspecify.annotations.Nullable;

import tools.jackson.databind.JsonNode;

/**
 * 결과 상세 응답({@code GET /api/v1/results/{resultId}}). 저장된 Tool 실행 결과를 고치지 않고 그대로 준다(NFR-014).
 *
 * @param id 결과 ID
 * @param tool Tool 이름
 * @param input 계산 입력 전체
 * @param output 계산 출력 전체
 * @param isWhatIf 가정 조건으로 계산한 결과인지
 * @param stateVersion 계산에 쓴 대화 조건 버전. 탭에서 실행한 결과는 {@code null}이다.
 * @param ruleVersion 규칙 버전
 * @param dataVersion 데이터 기준
 * @param createdAt 저장 시각
 */
public record ResultResponse(String id, String tool, JsonNode input, JsonNode output, boolean isWhatIf,
		@Nullable Integer stateVersion, String ruleVersion, String dataVersion, Instant createdAt) {

}
