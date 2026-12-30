package com.soragae.jipge.domain.conversation.dto;

import java.time.LocalDate;
import java.util.List;

import org.jspecify.annotations.Nullable;

import com.soragae.jipge.domain.conversation.entity.RiskLevel;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import tools.jackson.databind.JsonNode;

/**
 * 실행 완료 보고({@code POST /internal/v1/runs/complete}). 탭에서 실행한 Tool 결과와 위험분석 결과를 저장한다.
 *
 * @param subject 실행한 사용자. 턴 접수 응답의 {@code subject}와 같은 형식이다.
 * @param results Tool 실행 결과. 하나 이상이어야 한다.
 * @param riskAnalysis 위험분석 이력. 위험분석 실행일 때만 보낸다.
 * @param conversationId 대화에서 시작한 실행이면 그 대화 ID
 * @param inputComponentId 분석을 시작한 입력 카드({@code RiskReviewCard}) ID. 위험분석 탭에서 시작했으면 없다.
 * @param components 결과 카드. {@code inputComponentId}가 있을 때만 그 카드와 같은 메시지에 저장한다.
 */
public record RunCompleteRequest(@NotNull @Valid Subject subject, @NotEmpty @Valid List<ResultPayload> results,
		@Nullable @Valid RiskAnalysisPayload riskAnalysis, @Nullable @Size(max = 30) String conversationId,
		@Nullable @Size(max = 30) String inputComponentId, @Nullable @Valid List<CardPayload> components) {

	/**
	 * @param type {@code MEMBER} 또는 {@code GUEST}
	 * @param id 회원 ID 또는 비회원 ID
	 */
	public record Subject(@NotBlank String type, @NotBlank String id) {

	}

	/**
	 * 위험분석 이력 한 건. {@code risk_analyses} 한 행이 된다.
	 *
	 * <p>[확인] API 명세에 {@code riskAnalysis}의 형식이 없어 테이블 정의서 13절의 컬럼을 camelCase로 옮겼다. 화영과
	 * 형식을 확정하면 명세에 적는다.
	 *
	 * @param resultId 보고서가 담긴 결과 ID. 같은 보고의 {@code results[]}에 있어야 한다.
	 * @param addressMasked 목록 표시용 주소. 호수 일부를 가린 값이어야 한다.
	 * @param deposit 보증금(원)
	 * @param issuedDate 등기부 발급일
	 * @param overallLevel 전체 등급
	 * @param signalCount 위험 신호 있음 항목 수. 없으면 0이다.
	 * @param checkCount 확인 필요 항목 수. 없으면 0이다.
	 * @param unknownCount 확인 불가 항목 수. 없으면 0이다.
	 * @param confirmedData 사용자가 확인한 추출값. 개인 이름은 마스킹하고 주민번호는 넣지 않는다.
	 */
	public record RiskAnalysisPayload(@NotBlank @Size(max = 30) String resultId,
			@NotBlank @Size(max = 200) String addressMasked, @NotNull @PositiveOrZero Long deposit,
			@NotNull LocalDate issuedDate, @NotNull RiskLevel overallLevel, @Nullable @PositiveOrZero Integer signalCount,
			@Nullable @PositiveOrZero Integer checkCount, @Nullable @PositiveOrZero Integer unknownCount,
			@NotNull JsonNode confirmedData) {

	}

}
