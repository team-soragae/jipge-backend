package com.soragae.jipge.domain.conversation.dto;

import java.time.Instant;

import tools.jackson.databind.JsonNode;

/**
 * 핀 목록의 항목({@code GET /api/v1/me/pins}).
 *
 * @param pinId 핀 ID
 * @param componentId 고정한 카드 ID
 * @param conversationId 카드가 있는 대화 ID. 카드를 고르면 이 대화로 이동한다(REQ-009).
 * @param type 카드 종류
 * @param props 카드 내용
 * @param pinnedAt 고정한 시각
 */
public record PinResponse(long pinId, String componentId, String conversationId, String type, JsonNode props,
		Instant pinnedAt) {

}
