package com.soragae.jipge.domain.conversation.dto;

import java.util.List;

import org.jspecify.annotations.Nullable;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import tools.jackson.databind.JsonNode;

/**
 * 턴 완료 보고({@code POST /internal/v1/turns/{turnId}/complete}).
 *
 * @param assistantMessage AI 답변 본문
 * @param components 이번 턴에 보낸 카드
 * @param results 카드가 가리키는 Tool 실행 결과
 * @param supersedes 이전 조건 카드가 되는 카드 ID 목록. 카드별 {@code supersedes}와 합쳐 처리한다.
 * @param baseStateVersion 턴 접수 때 받은 조건 버전. 현재 버전과 다르면 저장하지 않는다.
 * @param state 새 대화 상태. 최상위 키와 크기만 검사한다(상태 설계서 3.3절).
 * @param stateSchemaVersion {@code state} 형식 버전. 없으면 기존 값을 유지한다.
 * @param trace Tool 호출 기록
 * @param timings 처리 시간. [확인] 키 이름이 명세에 없어 {@code firstEventMs}, {@code totalMs}를 읽는다.
 */
public record TurnCompleteRequest(@NotNull String assistantMessage, @Nullable @Valid List<CardPayload> components,
		@Nullable @Valid List<ResultPayload> results, @Nullable List<String> supersedes,
		@NotNull Integer baseStateVersion, @NotNull JsonNode state, @Nullable Integer stateSchemaVersion,
		@Nullable JsonNode trace, @Nullable JsonNode timings) {

}
