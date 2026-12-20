package com.soragae.jipge.domain.conversation.dto;

import org.jspecify.annotations.Nullable;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import tools.jackson.databind.JsonNode;

/**
 * 내부 보고의 Tool 실행 결과 하나. {@code analysis_results} 한 행이 된다.
 *
 * <p>[확인] API 명세에는 {@code results[]}의 항목 형식이 없다. 테이블 정의서 11절의 컬럼과 jipge-ai 공통 계약 7.4절의
 * 저장 컬럼 매핑을 camelCase로 옮겼다. 소민과 형식을 확정하면 명세에 적는다.
 *
 * @param resultId 결과 ID({@code res_} + ULID). FastAPI가 만든다.
 * @param tool 저장용 Tool 이름(예: {@code recommend_regions})
 * @param schemaVersion 저장 형식 버전. 없으면 1로 저장한다.
 * @param input 계산 입력 전체. 소득·자산은 구간값만 담는다.
 * @param output 계산 출력 전체
 * @param stateVersion 계산에 쓴 대화 조건 버전
 * @param profileVersion 계산에 쓴 프로필 버전
 * @param isWhatIf 가정 조건으로 계산했는지. 없으면 {@code false}다.
 * @param ruleVersion 규칙 버전. 없으면 {@code NOT_APPLICABLE}로 저장한다.
 * @param dataVersion 데이터 기준. 없으면 {@code NOT_APPLICABLE}로 저장한다.
 */
public record ResultPayload(@NotBlank @Size(max = 30) String resultId, @NotBlank @Size(max = 50) String tool,
		@Nullable Integer schemaVersion, @NotNull JsonNode input, @NotNull JsonNode output,
		@Nullable Integer stateVersion, @Nullable Integer profileVersion, @Nullable Boolean isWhatIf,
		@Nullable @Size(max = 30) String ruleVersion, @Nullable @Size(max = 30) String dataVersion) {

}
