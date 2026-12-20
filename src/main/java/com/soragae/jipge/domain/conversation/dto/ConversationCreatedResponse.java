package com.soragae.jipge.domain.conversation.dto;

import tools.jackson.databind.JsonNode;

/**
 * 새 대화 응답({@code POST /api/v1/conversations}).
 *
 * @param conversationId 대화 ID({@code c_} + ULID)
 * @param state 초기 대화 상태
 * @param stateVersion 조건 버전. 새 대화는 0이다.
 */
public record ConversationCreatedResponse(String conversationId, JsonNode state, int stateVersion) {

}
