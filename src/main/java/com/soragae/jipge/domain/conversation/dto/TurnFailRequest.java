package com.soragae.jipge.domain.conversation.dto;

import java.util.List;

import org.jspecify.annotations.Nullable;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import tools.jackson.databind.JsonNode;

/**
 * 턴 실패 보고({@code POST /internal/v1/turns/{turnId}/fail}).
 *
 * @param code 실패 코드(예: {@code AI_FAILED}, {@code TIMEOUT})
 * @param retryable 다시 시도하면 성공할 수 있는지. 저장하지 않는다.
 * @param partialText 중단되기 전까지 만든 답변. 있으면 중단된 답변으로 저장한다.
 * @param components 실패 전에 이미 보낸 카드
 * @param results 그 카드가 가리키는 결과
 * @param trace Tool 호출 기록
 */
public record TurnFailRequest(@NotBlank @Size(max = 40) String code, @Nullable Boolean retryable,
		@Nullable String partialText, @Nullable @Valid List<CardPayload> components,
		@Nullable @Valid List<ResultPayload> results, @Nullable JsonNode trace) {

}
