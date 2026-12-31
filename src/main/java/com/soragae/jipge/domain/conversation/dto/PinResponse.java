package com.soragae.jipge.domain.conversation.dto;

import java.time.Instant;

import com.soragae.jipge.domain.conversation.entity.UiComponentStatus;

import tools.jackson.databind.JsonNode;

/**
 * 핀 목록의 항목({@code GET /api/v1/me/pins}).
 *
 * @param pinId 핀 ID
 * @param componentId 고정한 카드 ID
 * @param conversationId 카드가 있는 대화 ID. 카드를 고르면 이 대화로 이동한다(REQ-009).
 * @param type 카드 종류
 * @param schemaVersion 카드 형식 버전. 프론트엔드는 {@code type}과 함께 보고 카드를 고른다.
 * @param props 카드 내용
 * @param fallbackText 카드를 그릴 수 없을 때 보여 줄 요약
 * @param status {@code SUPERSEDED}면 화면에 "이전 조건 기준"으로 표시한다(REQ-023).
 * @param pinnedAt 고정한 시각
 */
public record PinResponse(long pinId, String componentId, String conversationId, String type,
		int schemaVersion, JsonNode props, String fallbackText, UiComponentStatus status, Instant pinnedAt) {

}
