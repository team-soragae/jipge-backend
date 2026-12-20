package com.soragae.jipge.domain.conversation.dto;

import java.util.List;

import org.jspecify.annotations.Nullable;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import tools.jackson.databind.JsonNode;

/**
 * 내부 보고의 카드 하나. SSE {@code card} 이벤트와 같은 필드다(Agent 인터페이스 명세 6.1절).
 *
 * @param componentId 카드 ID({@code cmp_} + ULID). FastAPI가 만든다.
 * @param type 카드 유형
 * @param resultId 결과 카드가 보여 주는 결과 ID. 입력 카드는 {@code null}이다.
 * @param schemaVersion {@code props} 형식 버전. 없으면 1로 저장한다.
 * @param props 카드 데이터. 64KB 이하
 * @param supersedes 이 카드 때문에 이전 조건 카드가 되는 카드 ID 목록
 * @param fallbackText 카드 요약. 입력 카드도 채운다.
 */
public record CardPayload(@NotBlank @Size(max = 30) String componentId, @NotBlank @Size(max = 50) String type,
		@Nullable @Size(max = 30) String resultId, @Nullable Integer schemaVersion, @NotNull JsonNode props,
		@Nullable List<String> supersedes, @NotBlank @Size(max = 500) String fallbackText) {

}
