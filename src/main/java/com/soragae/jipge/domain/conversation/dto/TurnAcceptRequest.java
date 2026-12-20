package com.soragae.jipge.domain.conversation.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import tools.jackson.databind.JsonNode;

/**
 * 턴 접수 요청({@code POST /internal/v1/conversations/{id}/turns}).
 *
 * @param clientMessageId 클라이언트가 만든 요청 ID. 같은 값으로 다시 보내면 새 턴을 만들지 않는다(NFR-029).
 * @param input 입력. {@code type}은 message, onboarding, action 중 하나다(API 명세 "input 형식").
 */
public record TurnAcceptRequest(@NotBlank @Size(max = 64) String clientMessageId, @NotNull JsonNode input) {

}
